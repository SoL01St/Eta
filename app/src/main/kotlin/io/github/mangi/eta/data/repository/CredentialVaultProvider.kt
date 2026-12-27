package io.github.mangi.eta.data.repository

import android.content.Context

/**
 * 凭据库的进程级入口。
 *
 * 凭据库本身是 App 私有的，这里只做一次实例缓存，保证 UI、执行层与审计
 * 看到的是同一份数据与同一把 Keystore 密钥。
 */
internal object CredentialVaultProvider {
    @Volatile
    private var instance: CredentialVault? = null

    fun get(context: Context): CredentialVault =
        instance ?: synchronized(this) {
            instance ?: CredentialVault(context.applicationContext).also { instance = it }
        }
}
