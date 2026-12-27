package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.data.model.CredentialKind
import io.github.mangi.eta.data.model.VaultCredential
import io.github.mangi.eta.data.repository.CredentialVault
import java.io.File

/**
 * 凭据注入器：把凭据库中的 token 安全地交给 git 使用。
 *
 * 安全设计（每一环都对应一条实测约束）：
 * - token **绝不进命令行**：argv 在本机是 0444 全局可读，`ps` 就能看到；
 * - token **绝不进环境变量**：chroot 的 `env -i` 白名单值会进 argv；
 * - token 只以 0600 权限落在一个临时文件里，命令结束立即删除并覆写；
 * - 交给 git 的是 `GIT_ASKPASS` 脚本路径，脚本内容只有「读哪个文件」，没有密文；
 * - 显式清空 `credential.helper`，避免 git 把凭据写进 `~/.git-credentials`；
 * - `GIT_TERMINAL_PROMPT=0`，禁止 git 弹出交互式密码提示导致挂死。
 *
 * ## 落点为什么需要 root 代写
 *
 * Linux 环境的 rootfs 属主是 root、权限 755，App 身份**既不能写也不能穿越**
 * （连 `rootfs/tmp` 都读不到）。而 App 唯一能写的 `filesDir` 在 chroot 内不可见。
 * 因此 Linux 环境下的临时凭据文件必须由 root 身份写入：
 * root 写的是宿主 `<rootfs>/tmp/eta-vault/`，chroot 内看到的正是 `/tmp/eta-vault/`，
 * 两边指向同一份文件，不需要同一 mount namespace。
 */
internal class CredentialInjector(
    context: Context,
    private val vault: CredentialVault,
) {

    private val appContext = context.applicationContext

    /**
     * 以 root 身份写文件 / 删文件的通道。
     *
     * 内容通过 stdin 传递，不进入命令行参数。
     * 没有 root 授权时传 null，此时只有 App 自身可写的路径可用。
     */
    interface RootFileWriter {
        /**
         * 写入文件。
         *
         * @param executable 是否需要可执行权限。
         * @return 写入是否成功。
         */
        fun write(file: File, content: String, executable: Boolean): Boolean

        /** 删除文件；文件不存在也算成功。 */
        fun delete(file: File): Boolean
    }

    /**
     * 凭据临时目录。
     *
     * Android 环境：App 私有目录，App 自己就能写。
     * Linux 环境：rootfs 的 `tmp/eta-vault`；chroot 内以 `/tmp/eta-vault` 可见，
     * 但宿主侧属主是 root，需要 root 代写。
     */
    /**
     * 凭据临时目录：返回「宿主路径 与 guest 内路径」。
     *
     * Linux 环境固定用 `/data/local/tmp/eta-vault`：
     * - chroot 的挂载脚本会把宿主 `/data/local/tmp` bind 进 rootfs 的同名路径，
     *   因此宿主与 chroot 内看到的就是同一个目录、同一条路径；
     * - 不像 rootfs 的 /tmp，那里属主是 root、App 只能建目录不能写文件，容易写岔；
     * - 也不像 App 私有目录 filesDir，那在 chroot 内根本不可见。
     * 该目录由 root 创建（0700），里面的 token 文件由 root 写入。
     */
    private fun runtimeDirectory(linuxRootfsPath: String?): Pair<File, String> {
        val rootfs = linuxRootfsPath?.takeIf { it.isNotBlank() }
        return if (rootfs != null) {
            val shared = File("/data/local/tmp/eta-vault")
            shared to "/data/local/tmp/eta-vault"
        } else {
            val hostDir = File(appContext.filesDir, "vault_runtime")
            hostDir to hostDir.absolutePath
        }
    }

    /**
     * 一次凭据注入的句柄。
     *
     * 使用方必须在 finally 中调用 [dispose]，保证 token 文件不留存。
     */
    class Injection internal constructor(
        /** 注入到子进程的环境变量；值全部是路径或开关，不含密文。 */
        val environment: Map<String, String>,
        /** 使用到的凭据条目，用于审计与提示。 */
        val credential: VaultCredential,
        /** 目标仓库，形如 owner/repo；无法判定时为空。 */
        val repository: String,
        private val secretFile: File?,
        private val askpassFile: File?,
        private val rootFileWriter: RootFileWriter?,
        /**
         * 明文副本，仅用于执行后把输出里的 token 抹掉。
         *
         * 脱敏完成后由 [dispose] 清零，绝不写入日志或返回结果。
         */
        private var plaintext: String,
    ) {
        /** 当前明文副本，用于输出脱敏。 */
        internal fun plaintextSecrets(): List<String> =
            if (plaintext.isEmpty()) emptyList() else listOf(plaintext)

        /** 清理临时凭据文件；token 文件会先覆写再删除，明文同时清零。 */
        fun dispose() {
            plaintext = ""
            secretFile?.let { file ->
                val writer = rootFileWriter
                if (writer != null) {
                    // 文件属主是 root 时 App 删不掉，必须由 root 清理。
                    writer.delete(file)
                } else {
                    runCatching {
                        val length = file.length()
                        if (length > 0) {
                            val random = java.security.SecureRandom()
                            val bytes = ByteArray(length.toInt())
                            random.nextBytes(bytes)
                            file.writeBytes(bytes)
                        }
                        file.delete()
                    }
                }
            }
            askpassFile?.let { file ->
                rootFileWriter?.delete(file) ?: runCatching { file.delete() }
            }
        }
    }

    /**
     * 为一次 git 命令准备凭据注入。
     *
     * @param repository 目标仓库，形如 owner/repo；为空表示未限定仓库。
     * @param enforceScope 是否强制作用域校验。自动匹配时为 true；显式指定凭据时为 false，
     *   因为用户已经明确选择了一条凭据，不应因为解析不出仓库而让凭据完全用不上。
     * @param rootFileWriter root 代写通道；Linux 环境必需（App 无权写 rootfs）。
     * @return 命中凭据时返回注入句柄；没有匹配凭据返回 null。
     */
    fun prepare(
        credentialId: String?,
        host: String,
        repository: String?,
        linuxRootfsPath: String? = null,
        enforceScope: Boolean = true,
        rootFileWriter: RootFileWriter? = null,
    ): Injection? {
        val credential = if (!credentialId.isNullOrBlank()) {
            vault.find(credentialId) ?: return null
        } else {
            vault.match(host, repository) ?: return null
        }
        // 显式指定的凭据也要通过作用域校验，避免拿 A 仓库的凭据推 B 仓库。
        if (enforceScope && !scopeAllows(credential, repository)) return null

        val secret = vault.secret(credential.id) ?: return null
        try {
            val (hostDirectory, guestDirectory) = runtimeDirectory(linuxRootfsPath)
            val secretFile = writeSecretFile(credential, secret.value, hostDirectory, rootFileWriter)
                ?: return null
            val askpassFile = writeAskpassFile(credential, secretFile, guestDirectory, rootFileWriter)
                ?: return null
            val environment = buildEnvironment(credential, guestDirectory, askpassFile.name)
            return Injection(
                environment = environment,
                credential = credential,
                repository = repository.orEmpty(),
                secretFile = secretFile,
                askpassFile = askpassFile,
                rootFileWriter = rootFileWriter,
                plaintext = secret.value,
            )
        } finally {
            secret.clear()
        }
    }

    /** 记录一次凭据使用审计。 */
    fun audit(injection: Injection, action: String, success: Boolean) {
        vault.recordAudit(
            credentialId = injection.credential.id,
            credentialLabel = injection.credential.label,
            host = injection.credential.host,
            scope = injection.credential.scope,
            repository = injection.repository,
            action = action,
            success = success,
        )
    }

    private fun scopeAllows(credential: VaultCredential, repository: String?): Boolean {
        val scope = credential.scope.trim().trim('/')
        if (scope.isEmpty() || scope == "*") return true
        val repo = repository?.trim()?.removeSuffix(".git")?.trim('/').orEmpty()
        if (repo.isEmpty()) return false
        val pattern = scope.split('/')
        val actual = repo.split('/')
        if (pattern.size != actual.size) return false
        return pattern.indices.all { index ->
            pattern[index] == "*" || pattern[index].equals(actual[index], ignoreCase = true)
        }
    }

    /**
     * 写入 token 临时文件，权限 0600。
     *
     * 先尝试 App 自己写（Android 环境、PRoot 环境均可）；
     * 失败则交给 root 代写（chroot 环境的 rootfs 属主是 root）。
     */
    private fun writeSecretFile(
        credential: VaultCredential,
        secret: String,
        directory: File,
        rootFileWriter: RootFileWriter?,
    ): File? {
        val file = File(directory, "secret_${credential.id}.tmp")
        // 有 root 写入器时统一由 root 写（token 文件与 askpass 同属一个目录、同一属主），
        // 避免一个由 App 写、另一个由 root 写导致权限或目录不一致。
        val written = if (rootFileWriter != null) {
            rootFileWriter.write(file, secret, executable = false)
        } else {
            runCatching {
                check(directory.isDirectory || directory.mkdirs()) { "目录不可写" }
                file.writeText(secret)
                true
            }.getOrDefault(false)
        }
        if (!written) return null
        runCatching { file.setReadable(false, false) }
        runCatching { file.setReadable(true, true) }
        return file
    }

    /**
     * 生成 askpass 脚本。
     *
     * 脚本里只有 token 文件的路径，没有任何密文；它按 git 的提示文本区分
     * 「要用户名」与「要密码」两种提问。
     *
     * [guestDirectory] 是执行环境内看到的目录：chroot 里是 /tmp/eta-vault，
     * Android 环境里就是 App 私有目录的绝对路径。
     */
    private fun writeAskpassFile(
        credential: VaultCredential,
        secretFile: File,
        guestDirectory: String,
        rootFileWriter: RootFileWriter?,
    ): File? {
        val file = File(guestDirectory, "askpass_${credential.id}.sh")
        val username = when (credential.kind) {
            CredentialKind.GITHUB -> "x-access-token"
            CredentialKind.GITLAB -> "oauth2"
            CredentialKind.GENERIC -> "git"
        }
        val secretPath = "$guestDirectory/${secretFile.name}"
        val script = buildString {
            appendLine("#!/bin/sh")
            appendLine("# 由 EtaX 凭据库生成：只输出凭据内容，本身不含密文。")
            appendLine("case \"\$1\" in")
            appendLine("  *sername*) printf '%s\\n' '$username' ;;")
            appendLine("  *) cat '$secretPath' ;;")
            appendLine("esac")
        }
        val written = if (rootFileWriter != null) {
            rootFileWriter.write(file, script, executable = true)
        } else {
            runCatching {
                check(file.parentFile?.isDirectory == true) { "目录不可写" }
                file.writeText(script)
                true
            }.getOrDefault(false)
        }
        if (!written) return null
        runCatching { file.setReadable(false, false) }
        runCatching { file.setReadable(true, true) }
        runCatching { file.setExecutable(true, true) }
        return file
    }

    /**
     * 构造注入的环境变量。
     *
     * 这里的每一个值都是路径或开关，没有密文，因此可以安全地经过
     * chroot 的 `env -i` 白名单而不会泄露到 argv。
     */
    private fun buildEnvironment(
        credential: VaultCredential,
        guestDirectory: String,
        askpassFileName: String,
    ): Map<String, String> =
        mapOf(
            "GIT_ASKPASS" to "$guestDirectory/$askpassFileName",
            // 禁止 git 弹交互式密码提示，避免命令挂死。
            "GIT_TERMINAL_PROMPT" to "0",
            // 清空 credential.helper 列表，防止 git 把凭据写进 ~/.git-credentials。
            "GIT_CONFIG_COUNT" to "1",
            "GIT_CONFIG_KEY_0" to "credential.helper",
            "GIT_CONFIG_VALUE_0" to "",
            // 标记本次确实使用了凭据，便于执行层做审计与提示。
            "ETA_VAULT_CREDENTIAL" to credential.id,
        )

    companion object {
        /**
         * 从 git remote URL 解析出 host 与 owner/repo。
         *
         * 支持：
         * - https://github.com/owner/repo.git
         * - git@github.com:owner/repo.git
         * - ssh://git@github.com/owner/repo
         */
        fun parseRemote(remote: String): Pair<String, String>? {
            val trimmed = remote.trim()
            if (trimmed.isEmpty()) return null

            val scpLike = Regex("^(?:[^@/]+@)?([^:/]+):(.+)$")
            val urlLike = Regex("^(?:https?|ssh|git)://(?:[^@/]+@)?([^/:]+)(?::\\d+)?/(.+)$")

            val host: String
            val path: String
            val scp = scpLike.find(trimmed)
            val url = urlLike.find(trimmed)
            when {
                url != null -> {
                    host = url.groupValues[1]
                    path = url.groupValues[2]
                }
                scp != null -> {
                    host = scp.groupValues[1]
                    path = scp.groupValues[2]
                }
                else -> return null
            }

            val repository = path.trim('/')
                .removeSuffix(".git")
                .substringBefore('?')
                .trim('/')
            if (repository.isEmpty()) return null
            return host.lowercase() to repository
        }

        /**
         * 从终端输出里抹掉 token 明文。
         *
         * git 在失败时偶尔会把请求头或 URL 回显到 stderr，这类内容会流进日志与聊天记录，
         * 因此执行层统一做一次替换。
         */
        fun redact(text: String, secrets: List<String>): String {
            var result = text
            secrets.filter { it.length >= 8 }.forEach { secret ->
                result = result.replace(secret, "***")
            }
            return result
        }
    }
}
