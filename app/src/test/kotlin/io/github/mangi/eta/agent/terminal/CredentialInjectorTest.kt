package io.github.mangi.eta.agent.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 凭据注入通道的纯逻辑测试。
 *
 * 覆盖两处最容易出错、又直接影响安全性的地方：
 * 远程地址解析（决定用哪条凭据）与输出脱敏（防止 token 流进日志）。
 */
class CredentialInjectorTest {

    @Test
    fun `解析 https 远程地址`() {
        val parsed = CredentialInjector.parseRemote("https://github.com/SoL01St/exlinkdev.git")
        assertEquals("github.com" to "SoL01St/exlinkdev", parsed)
    }

    @Test
    fun `解析 scp 形式远程地址`() {
        val parsed = CredentialInjector.parseRemote("git@github.com:SoL01St/exlinkdev.git")
        assertEquals("github.com" to "SoL01St/exlinkdev", parsed)
    }

    @Test
    fun `解析 ssh 远程地址`() {
        val parsed = CredentialInjector.parseRemote("ssh://git@gitlab.com/group/project.git")
        assertEquals("gitlab.com" to "group/project", parsed)
    }

    @Test
    fun `解析带端口与查询参数的地址`() {
        val parsed = CredentialInjector.parseRemote("https://git.example.com:8443/team/repo.git?x=1")
        assertEquals("git.example.com" to "team/repo", parsed)
    }

    @Test
    fun `无法解析的地址返回 null`() {
        assertNull(CredentialInjector.parseRemote("not a url"))
        assertNull(CredentialInjector.parseRemote(""))
    }

    @Test
    fun `脱敏会替换掉 token 明文`() {
        val token = "ghp_abcdefghijklmnopqrstuvwxyz1234"
        val text = "remote: failed to push, header Authorization: Bearer $token rejected"
        val redacted = CredentialInjector.redact(text, listOf(token))
        assertEquals(
            "remote: failed to push, header Authorization: Bearer *** rejected",
            redacted,
        )
    }

    @Test
    fun `过短的密钥不做脱敏以免误伤`() {
        val text = "abc def"
        assertEquals(text, CredentialInjector.redact(text, listOf("abc")))
    }

    @Test
    fun `多个密钥都会被替换`() {
        val first = "ghp_first_secret_value_0001"
        val second = "ghp_second_secret_value_0002"
        val redacted = CredentialInjector.redact("$first and $second", listOf(first, second))
        assertEquals("*** and ***", redacted)
    }
}
