package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.data.model.VaultCredential
import io.github.mangi.eta.data.repository.CredentialVaultProvider
import org.json.JSONArray
import org.json.JSONObject

/**
 * 凭据库只读工具。
 *
 * 只暴露掩码与作用域，绝不返回明文；模型据此判断该用哪条凭据，
 * 再把 id 传给 terminal 工具的 credential 参数。
 */
internal class CredentialTools(context: Context) {

    private val vault = CredentialVaultProvider.get(context)

    /** 列出可用凭据；只含掩码、作用域与使用时间。 */
    fun list(): String {
        val credentials = vault.list()
        val items = JSONArray()
        credentials.forEach { credential ->
            items.put(
                JSONObject()
                    .put("id", credential.id)
                    .put("label", credential.label)
                    .put("kind", credential.kind.wireName)
                    .put("host", credential.host)
                    .put("scope", credential.scope.ifBlank { "*" })
                    .put("masked_secret", credential.maskedSecret)
                    .put("last_used_at", credential.lastUsedAt),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "credential_list")
            .put("count", credentials.size)
            .put("credentials", items)
            .put(
                "hint",
                "把凭据 id 传给 terminal 工具的 credential 参数即可在命令执行期间短时注入；" +
                    "凭据明文不会出现在命令行、日志或对话中。",
            )
            .toString()
    }

    /** 审计记录：谁在什么时候用哪条凭据做了什么。 */
    fun audit(limit: Int): String {
        val entries = vault.auditTrail(limit.coerceIn(1, 200))
        val items = JSONArray()
        entries.forEach { entry ->
            items.put(
                JSONObject()
                    .put("credential_label", entry.credentialLabel)
                    .put("host", entry.host)
                    .put("scope", entry.scope)
                    .put("repository", entry.repository)
                    .put("action", entry.action)
                    .put("success", entry.success)
                    .put("timestamp", entry.timestamp),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "credential_audit")
            .put("count", entries.size)
            .put("entries", items)
            .toString()
    }
}
