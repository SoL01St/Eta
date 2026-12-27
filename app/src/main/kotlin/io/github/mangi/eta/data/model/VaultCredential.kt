package io.github.mangi.eta.data.model

/**
 * 通用安全凭据库条目。
 *
 * 明文只在 [io.github.mangi.eta.data.repository.CredentialVault] 内部短暂存在于内存，
 * 落盘一律是 Android Keystore 加密后的密文；界面与工具链只能看到 [maskedSecret]。
 */
internal data class VaultCredential(
    /** 稳定标识，密文文件名与作用域索引都以它为键。 */
    val id: String,
    /** 用户自定义名称，例如「GitHub-SoL01St」。 */
    val label: String,
    /** 凭据用途分类，决定注入通道与默认作用域。 */
    val kind: CredentialKind,
    /** 服务域名，例如 github.com；用于与 git remote host 匹配。 */
    val host: String,
    /**
     * 仓库作用域，支持 owner/repo、owner 加通配与全通配三种写法；
     * 空字符串表示该 host 下不限制仓库。
     */
    val scope: String,
    /** 掩码后的凭据展示值，界面永远只显示它。 */
    val maskedSecret: String,
    /** 创建时间戳（毫秒）。 */
    val createdAt: Long,
    /** 最近一次被注入使用的时间戳（毫秒），从未使用为 0。 */
    val lastUsedAt: Long = 0L,
)

/** 凭据用途分类。 */
internal enum class CredentialKind(val wireName: String) {
    /** GitHub Personal Access Token / GitHub App token。 */
    GITHUB("github"),

    /** GitLab Personal Access Token。 */
    GITLAB("gitlab"),

    /** 其它需要用户名密码或自定义 token 的服务。 */
    GENERIC("generic"),
    ;

    companion object {
        fun fromWireName(value: String?): CredentialKind =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: GENERIC
    }
}

/**
 * 凭据使用审计记录。刻意不含任何明文，只保留可追溯的最小信息。
 */
internal data class VaultAuditEntry(
    val id: String,
    val credentialId: String,
    val credentialLabel: String,
    val host: String,
    val scope: String,
    /** 目标仓库，形如 owner/repo；无法判定时为空。 */
    val repository: String,
    /** 执行结果摘要，例如「git push 成功」。 */
    val action: String,
    val success: Boolean,
    val timestamp: Long,
)
