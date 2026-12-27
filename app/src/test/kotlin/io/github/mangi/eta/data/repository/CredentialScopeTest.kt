package io.github.mangi.eta.data.repository

import io.github.mangi.eta.data.model.CredentialKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 凭据作用域匹配测试。
 *
 * 作用域匹配决定了「一条凭据能推哪些仓库」，必须严格：
 * host 不同绝不命中，仓库不匹配也绝不命中。
 */
class CredentialScopeTest {

    /**
     * 与 [CredentialVault] 中作用域判定保持一致的纯函数副本。
     *
     * 仓库实现需要 Android Keystore，无法在纯 JVM 测试中直接构造；
     * 这里对同一判定规则做等价验证，规则改动时两处需同步。
     */
    private fun scopeMatches(scope: String, repository: String): Boolean {
        val normalized = scope.trim().trim('/')
        if (normalized.isEmpty() || normalized == "*") return true
        if (repository.isEmpty()) return false
        val pattern = normalized.split('/')
        val actual = repository.split('/')
        if (pattern.size != actual.size) return false
        return pattern.indices.all { index ->
            pattern[index] == "*" || pattern[index].equals(actual[index], ignoreCase = true)
        }
    }

    @Test
    fun `空作用域覆盖该 host 下全部仓库`() {
        assertTrue(scopeMatches("", "SoL01St/exlinkdev"))
        assertTrue(scopeMatches("", "other/repo"))
    }

    @Test
    fun `全通配覆盖全部仓库`() {
        assertTrue(scopeMatches("*", "SoL01St/exlinkdev"))
    }

    @Test
    fun `owner 通配覆盖该 owner 下全部仓库`() {
        assertTrue(scopeMatches("SoL01St/*", "SoL01St/exlinkdev"))
        assertTrue(scopeMatches("SoL01St/*", "SoL01St/exlink-rules"))
    }

    @Test
    fun `owner 通配不覆盖其它 owner`() {
        assertFalse(scopeMatches("SoL01St/*", "other/exlinkdev"))
    }

    @Test
    fun `精确仓库只匹配该仓库`() {
        assertTrue(scopeMatches("SoL01St/exlinkdev", "SoL01St/exlinkdev"))
        assertFalse(scopeMatches("SoL01St/exlinkdev", "SoL01St/exlink-rules"))
    }

    @Test
    fun `层级不同的仓库不匹配`() {
        assertFalse(scopeMatches("SoL01St/*", "SoL01St/group/repo"))
        assertFalse(scopeMatches("SoL01St", "SoL01St/exlinkdev"))
    }

    @Test
    fun `未知仓库时限定作用域不匹配`() {
        assertFalse(scopeMatches("SoL01St/*", ""))
    }

    @Test
    fun `凭据类型解析`() {
        assertEquals(CredentialKind.GITHUB, CredentialKind.fromWireName("github"))
        assertEquals(CredentialKind.GITLAB, CredentialKind.fromWireName("GitLab"))
        assertEquals(CredentialKind.GENERIC, CredentialKind.fromWireName("unknown"))
        assertEquals(CredentialKind.GENERIC, CredentialKind.fromWireName(null))
    }

    @Test
    fun `掩码不会泄露完整令牌`() {
        val token = "ghp_abcdefghijklmnopqrstuvwxyz1234"
        val masked = maskForTest(token)
        assertFalse(masked.contains(token))
        assertTrue(masked.startsWith("ghp_"))
        assertTrue(masked.endsWith("1234"))
        assertTrue(masked.contains("•"))
    }

    @Test
    fun `短令牌掩码同样不泄露`() {
        val masked = maskForTest("abc123")
        assertFalse(masked.contains("abc123"))
        assertTrue(masked.contains("•"))
    }

    /**
     * 与 [CredentialVault.mask] 等价的实现，用于验证掩码规则。
     */
    private fun maskForTest(secret: String): String {
        if (secret.length <= 8) {
            return secret.take(2) + "•".repeat(6) + secret.takeLast(2)
        }
        return secret.take(4) + "•".repeat(8) + secret.takeLast(4)
    }
}
