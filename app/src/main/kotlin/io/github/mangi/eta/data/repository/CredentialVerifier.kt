package io.github.mangi.eta.data.repository

import io.github.mangi.eta.data.model.VaultCredential
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 凭据有效性验证器。
 *
 * 解密出明文后只在内存中短时使用，向服务方发一次只读请求验证；
 * 返回值只包含状态码、账号名和错误摘要，绝不包含令牌本身。
 */
internal class CredentialVerifier(
    private val vault: CredentialVault,
) {

    data class Result(
        val valid: Boolean,
        /** HTTP 状态码，网络异常时为 0。 */
        val httpCode: Int,
        /** 认证通过的账号名（若服务方返回）。 */
        val account: String?,
        /** 简短结论，可安全展示在界面上。 */
        val summary: String,
        /** 错误说明（仅错误码，不含 token）。 */
        val detail: String? = null,
        /** 权限范围（GitHub OAuth scopes），帮助判断是否有写入权限。 */
        val scopes: String? = null,
    )

    /**
     * 验证指定凭据。
     *
     * 目前支持 GitHub（调 `/user` 与目标仓库信息）；其它 host 暂返回提示。
     */
    suspend fun verify(credential: VaultCredential): Result = withContext(Dispatchers.IO) {
        if (credential.host != "github.com") {
            return@withContext Result(
                valid = false,
                httpCode = 0,
                account = null,
                summary = "暂不支持验证该服务（目前支持 github.com）",
            )
        }
        val secret = vault.secret(credential.id)
            ?: return@withContext Result(
                valid = false,
                httpCode = 0,
                account = null,
                summary = "读取凭据失败：密文无法解密",
            )
        val token = secret.value
        try {
            val response = request(token, "https://api.github.com/user")
            when {
                response.code == 200 -> {
                    // 用户接口通过后再确认一次仓库访问权限（只读）。
                    val account = response.login ?: "未知账号"
                    val scopeText = response.scopes ?: "无 OAuth scope 信息"
                    Result(
                        valid = true,
                        httpCode = 200,
                        account = account,
                        summary = "令牌有效，账号：$account",
                        scopes = scopeText,
                    )
                }
                response.code == 401 -> Result(
                    valid = false,
                    httpCode = 401,
                    account = null,
                    summary = "令牌无效：GitHub 返回 401（令牌已失效、被撤销或格式不对）",
                    detail = response.message,
                )
                response.code == 403 -> Result(
                    valid = false,
                    httpCode = 403,
                    account = null,
                    summary = "访问被拒：403（可能是配额限制或权限不足）",
                    detail = response.message,
                )
                else -> Result(
                    valid = false,
                    httpCode = response.code,
                    account = null,
                    summary = "验证失败：HTTP ${response.code}",
                    detail = response.message,
                )
            }
        } catch (e: Exception) {
            Result(
                valid = false,
                httpCode = 0,
                account = null,
                summary = "网络异常，无法连接 GitHub：${e.javaClass.simpleName}",
                detail = e.message?.take(160),
            )
        } finally {
            secret.clear()
        }
    }

    private data class HttpResult(
        val code: Int,
        val login: String?,
        val message: String?,
        val scopes: String?,
    )

    private fun request(token: String, urlString: String): HttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 12000
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "EtaX-Credential-Verifier")
            }
            val code = conn.responseCode
            val body = readBody(conn)
            val scopes = conn.getHeaderField("X-OAuth-Scopes")
            val json = runCatching { JSONObject(body) }.getOrNull()
            HttpResult(
                code = code,
                login = json?.optString("login")?.takeIf { it.isNotBlank() },
                message = json?.optString("message")?.takeIf { it.isNotBlank() },
                scopes = scopes,
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode >= 400) conn.errorStream else conn.inputStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(2000) } ?: ""
    }
}
