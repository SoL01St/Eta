package io.github.mangi.eta.agent.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StripCredentialHelperTest {

    @Test
    fun `去掉单引号包裹的 credential helper`() {
        val cmd = "git -c credential.helper='!f(){ echo username=SoL01St; echo password=\$T; };f' -c http.version=HTTP/1.1 push origin HEAD"
        val result = RootShellTerminalController.stripInlineCredentialHelper(cmd)
        assertEquals("git -c http.version=HTTP/1.1 push origin HEAD", result)
    }

    @Test
    fun `去掉双引号包裹的 credential helper`() {
        val cmd = """git -c "credential.helper=store --file=/tmp/x" push origin"""
        val result = RootShellTerminalController.stripInlineCredentialHelper(cmd)
        assertEquals("git push origin", result)
    }

    @Test
    fun `去掉不带引号的 credential helper`() {
        val cmd = "git -c credential.helper=store push origin"
        assertEquals("git push origin", RootShellTerminalController.stripInlineCredentialHelper(cmd))
    }

    @Test
    fun `保留无关的 git 参数`() {
        val cmd = "git -c http.postBuffer=524288000 push origin main"
        assertEquals(cmd, RootShellTerminalController.stripInlineCredentialHelper(cmd))
    }

    @Test
    fun `多个 credential helper 一并去掉`() {
        val cmd = "git -c credential.helper= -c credential.helper='!foo' push"
        val result = RootShellTerminalController.stripInlineCredentialHelper(cmd)
        assertFalse(result.contains("credential.helper"))
        assertTrue(result.contains("push"))
    }
}
