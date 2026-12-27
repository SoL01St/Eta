package io.github.mangi.eta.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.data.model.CredentialKind
import io.github.mangi.eta.data.model.VaultAuditEntry
import io.github.mangi.eta.data.model.VaultCredential
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 通用安全凭据库。
 *
 * 设计要点：
 * - 明文只存在于内存中的 [Secret] 实例里，落盘一律是 Android Keystore AES/GCM 密文；
 * - 元数据（label/host/scope/掩码）单独存一份明文 JSON，列表页无需解密任何凭据；
 * - 密文文件名是 id 的 SHA-256，AAD 绑定 id，防止密文被换绑到别的条目；
 * - 没有「读取明文」的公开入口，明文只能由执行层按需短时取出。
 */
internal class CredentialVault(context: Context) {

    private val appContext = context.applicationContext
    private val metadataFile = AtomicFile(File(appContext.noBackupFilesDir, "$METADATA_FILE"))
    private val secretDirectory = File(appContext.noBackupFilesDir, "vault_secrets")
    private val auditFile = AtomicFile(File(appContext.noBackupFilesDir, "$AUDIT_FILE"))
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 凭据元数据；不含明文。 */
    @Serializable
    private data class Metadata(
        val id: String,
        val label: String,
        val kind: String,
        val host: String,
        val scope: String,
        val maskedSecret: String,
        val createdAt: Long,
        val lastUsedAt: Long = 0L,
    )

    /** 审计记录；刻意不含明文。 */
    @Serializable
    private data class Audit(
        val id: String,
        val credentialId: String,
        val credentialLabel: String,
        val host: String,
        val scope: String,
        val repository: String,
        val action: String,
        val success: Boolean,
        val timestamp: Long,
    )

    /** 内存中的凭据明文句柄，只能在执行层按需短时持有。 */
    internal class Secret internal constructor(
        internal val credentialId: String,
        value: String,
    ) {
        /** 明文副本；执行层用完应调用 [clear] 主动清零。 */
        internal var value: String = value
            private set

        /** 主动清零内存中的明文副本。 */
        fun clear() {
            value = ""
        }
    }

    @Synchronized
    fun list(): List<VaultCredential> =
        readMetadata()
            .map { it.toCredential() }
            .sortedByDescending { it.createdAt }

    /** 按 id 取出条目元数据；不存在返回 null。 */
    @Synchronized
    fun find(id: String): VaultCredential? =
        readMetadata().firstOrNull { it.id == id }?.toCredential()

    /**
     * 新增或替换一条凭据。
     *
     * @param secret 明文，仅在本次调用内存活；落盘为密文。
     */
    @Synchronized
    fun upsert(
        id: String,
        label: String,
        kind: CredentialKind,
        host: String,
        scope: String,
        secret: String,
    ): VaultCredential {
        val normalizedSecret = secret.trim()
        val normalizedId = id.trim().ifEmpty { "cred_" + java.util.UUID.randomUUID().toString().replace("-", "") }
        val normalizedHost = host.trim().lowercase().ifEmpty { "github.com" }
        val normalizedScope = scope.trim()
        require(normalizedHost.isNotEmpty()) { "服务域名不能为空" }

        val existing = readMetadata().firstOrNull { it.id == normalizedId }
        // 替换时令牌留空表示保留原令牌，不覆盖密文。
        if (normalizedSecret.isEmpty() && existing == null) {
            throw IllegalArgumentException("新增凭据时令牌不能为空")
        }
        val keepExistingSecret = normalizedSecret.isEmpty() && existing != null
        val metadata = Metadata(
            id = normalizedId,
            label = label.trim().ifEmpty { normalizedHost },
            kind = kind.wireName,
            host = normalizedHost,
            scope = normalizedScope,
            maskedSecret = if (keepExistingSecret) existing!!.maskedSecret else mask(normalizedSecret),
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            lastUsedAt = existing?.lastUsedAt ?: 0L,
        )
        if (!keepExistingSecret) {
            writeSecret(normalizedId, normalizedSecret)
        }
        val updated = readMetadata().filterNot { it.id == normalizedId } + metadata
        writeMetadata(updated)
        return metadata.toCredential()
    }

    /**
     * 撤销一条凭据：删除密文（含备份与临时文件）并从元数据中移除。
     *
     * 撤销必须真正不可恢复，因此连 AtomicFile 的 .bak/.new 一并删除。
     */
    @Synchronized
    fun revoke(id: String): Boolean {
        val removed = readMetadata().filterNot { it.id == id }
        val existed = removed.size != readMetadata().size
        deleteSecret(id)
        writeMetadata(removed)
        return existed
    }

    /**
     * 执行层专用：取出明文句柄。仅在真正要注入时才调用。
     */
    @Synchronized
    fun secret(id: String): Secret? {
        val metadata = readMetadata().firstOrNull { it.id == id } ?: return null
        val plaintext = readSecret(metadata.id) ?: return null
        return Secret(metadata.id, plaintext)
    }

    /** 标记凭据最近被使用。 */
    @Synchronized
    fun markUsed(id: String) {
        val current = readMetadata()
        val updated = current.map { if (it.id == id) it.copy(lastUsedAt = System.currentTimeMillis()) else it }
        if (updated != current) writeMetadata(updated)
    }

    @Synchronized
    fun auditTrail(limit: Int = 50): List<VaultAuditEntry> =
        readAudit()
            .sortedByDescending { it.timestamp }
            .take(limit)
            .map {
                VaultAuditEntry(
                    id = it.id,
                    credentialId = it.credentialId,
                    credentialLabel = it.credentialLabel,
                    host = it.host,
                    scope = it.scope,
                    repository = it.repository,
                    action = it.action,
                    success = it.success,
                    timestamp = it.timestamp,
                )
            }

    /** 记录一次凭据使用；只写可追溯的最小信息，不含明文。 */
    @Synchronized
    fun recordAudit(
        credentialId: String,
        credentialLabel: String,
        host: String,
        scope: String,
        repository: String,
        action: String,
        success: Boolean,
    ) {
        val metadata = readMetadata().firstOrNull { it.id == credentialId }
        val entry = Audit(
            id = "audit_" + java.util.UUID.randomUUID().toString().replace("-", ""),
            credentialId = credentialId,
            credentialLabel = credentialLabel,
            host = host,
            scope = scope,
            repository = repository,
            action = action,
            success = success,
            timestamp = System.currentTimeMillis(),
        )
        val existing = readAudit()
        // 审计记录只保留最近 200 条，避免无限增长。
        writeAudit((existing + entry).takeLast(200))
        metadata?.let { markUsed(credentialId) }
    }

    // ---- 作用域匹配 ----

    /**
     * 按 host 与仓库路径查找可用凭据。
     *
     * 命中规则：host 完全相等，且 scope 覆盖给定仓库。
     * scope 为空表示不限仓库；owner 加通配覆盖该 owner 下全部仓库；`*` 覆盖全部。
     */
    @Synchronized
    fun match(host: String, repository: String?): VaultCredential? {
        val normalizedHost = host.trim().lowercase()
        if (normalizedHost.isEmpty()) return null
        val candidates = readMetadata()
            .filter { it.host == normalizedHost }
            .map { it.toCredential() }
        if (candidates.isEmpty()) return null
        val repo = repository?.trim()?.removeSuffix(".git")?.trim('/').orEmpty()
        val matched = candidates.filter { credential -> scopeMatches(credential.scope, repo) }
        // 作用域越具体的优先，便于同名多条凭据时命中更精确的那条。
        return matched.maxByOrNull { scopeSpecificity(it.scope) }
    }

    private fun scopeMatches(scope: String, repository: String): Boolean {
        val normalized = scope.trim().trim('/')
        if (normalized.isEmpty() || normalized == "*") return true
        if (repository.isEmpty()) return false
        val parts = normalized.split('/')
        val repoParts = repository.split('/')
        if (parts.size != repoParts.size) return false
        return parts.indices.all { index ->
            val pattern = parts[index]
            pattern == "*" || pattern.equals(repoParts[index], ignoreCase = true)
        }
    }

    private fun scopeSpecificity(scope: String): Int {
        val normalized = scope.trim().trim('/')
        if (normalized.isEmpty() || normalized == "*") return 0
        return normalized.count { it != '*' }
    }

    // ---- 掩码 ----

    /**
     * 生成掩码：保留可辨识的前缀与末尾 4 位，中间固定长度圆点。
     * 短凭据只显示前 2 位与末 2 位，避免泄露过多。
     */
    private fun mask(secret: String): String {
        if (secret.length <= 8) {
            val head = secret.take(2)
            val tail = secret.takeLast(2)
            return "$head${"•".repeat(6)}$tail"
        }
        val head = secret.take(4)
        val tail = secret.takeLast(4)
        return "$head${"•".repeat(8)}$tail"
    }

    // ---- 元数据读写 ----

    private fun readMetadata(): List<Metadata> {
        val text = readText(metadataFile) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<Metadata>>(text)
        }.getOrElse { emptyList() }
    }

    private fun writeMetadata(items: List<Metadata>) {
        val payload = json.encodeToString(items)
        writeText(metadataFile, payload)
    }

    private fun readAudit(): List<Audit> {
        val text = readText(auditFile) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<Audit>>(text)
        }.getOrElse { emptyList() }
    }

    private fun writeAudit(items: List<Audit>) {
        writeText(auditFile, json.encodeToString(items))
    }

    // ---- 密文读写 ----

    private fun secretFile(id: String): AtomicFile {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(secretDirectory, "$hash.bin"))
    }

    private fun writeSecret(id: String, plaintext: String) {
        check(secretDirectory.isDirectory || secretDirectory.mkdirs()) {
            AppStrings.get(R.string.vault_err_secret_dir_failed, "凭据存储目录创建失败")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        val bytes = plaintext.toByteArray(Charsets.UTF_8)
        try {
            val payload = cipher.iv + cipher.doFinal(bytes)
            writeBytes(secretFile(id), payload)
        } finally {
            bytes.fill(0)
        }
    }

    private fun readSecret(id: String): String? {
        val payload = readBytes(secretFile(id)) ?: return null
        if (payload.size <= IV_SIZE) return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, payload, 0, IV_SIZE))
            cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
            val plaintext = cipher.doFinal(payload, IV_SIZE, payload.size - IV_SIZE)
            try {
                plaintext.toString(Charsets.UTF_8)
            } finally {
                plaintext.fill(0)
            }
        }.getOrNull()
    }

    private fun deleteSecret(id: String) {
        val file = secretFile(id)
        file.baseFile.delete()
        File(file.baseFile.path + ".bak").delete()
        File(file.baseFile.path + ".new").delete()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    // ---- 原子读写 ----

    private fun readText(file: AtomicFile): String? =
        readBytes(file)?.toString(Charsets.UTF_8)

    private fun readBytes(file: AtomicFile): ByteArray? = runCatching {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        file.openRead().use { it.readBytes() }
    }.getOrNull()

    private fun writeText(file: AtomicFile, text: String) {
        writeBytes(file, text.toByteArray(Charsets.UTF_8))
    }

    private fun writeBytes(file: AtomicFile, bytes: ByteArray) {
        runCatching {
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                stream.flush()
                file.finishWrite(stream)
            } catch (throwable: Throwable) {
                file.failWrite(stream)
                throw throwable
            }
        }.onFailure {
            throw IllegalStateException(
                AppStrings.get(R.string.vault_err_secret_save_failed, "凭据保存失败"),
                it,
            )
        }
    }

    private fun Metadata.toCredential(): VaultCredential = VaultCredential(
        id = id,
        label = label,
        kind = CredentialKind.fromWireName(kind),
        host = host,
        scope = scope,
        maskedSecret = maskedSecret,
        createdAt = createdAt,
        lastUsedAt = lastUsedAt,
    )

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "eta.credentials.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
        const val METADATA_FILE = "vault_metadata.json"
        const val AUDIT_FILE = "vault_audit.json"
    }
}
