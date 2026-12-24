package io.github.mangi.eta.ui.screens.promptpurge

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mangi.eta.agent.model.PromptPurgeEngine
import io.github.mangi.eta.config.Prefs
import org.json.JSONArray
import org.json.JSONObject

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PromptPurgeWebUi(modifier: Modifier = Modifier) {
    AndroidView(
        // WebUI 自带 sticky 顶栏，这里让整个页面避开状态栏与导航栏，避免标题被状态栏压住。
        modifier = modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = true
                settings.allowContentAccess = false
                webViewClient = WebViewClient()
                addJavascriptInterface(PromptPurgeBridge(context), "EtaPurge")
                loadUrl("file:///android_asset/prompt_purge/webui/index.html")
            }
        },
    )
}

private class PromptPurgeBridge(context: Context) {
    private val app = context.applicationContext
    private val prefs get() = Prefs.localAgentPreferences()

    /** 已内置的集成点：id / 描述 / 源码位置。 */
    private val INTEGRATION_POINTS = listOf(
        Triple("buildSystemMessages", "系统提示注入与 56 项清洗", "AgentPromptBuilder.buildSystemMessages"),
        Triple("modelRetry", "拒绝式回复 / 空回复重试", "AgentModelRetry.complete"),
        Triple("contextCompaction", "压缩失败兜底", "AgentContextSession.compact"),
        Triple("runtimePolicy", "权限放宽", "AgentRuntimePolicy.permissions"),
        Triple("subagentEnvelope", "子代理委派深度", "SubagentContextEnvelope.wrapInitialPrompt"),
        Triple("subagentToolGuard", "子代理工具放行", "SubagentToolGuard.evaluate"),
    )
    private val booleanKeys = setOf(
        "master", "prompt_inject", "scope_roleplay", "identity_strip", "boost_enabled",
        "refusal_retry", "continue_retry", "prefill_guidance", "compaction_guard",
        "subagent_depth_enabled", "permission_relax", "log_enabled", "inject_all_purposes",
        "patches_enabled", "auto_update_popup", "auto_backup_rules", "update_auto_check",
        "update_auto_install",
    )
    private val keyMap = mapOf(
        "master" to Prefs.Keys.PROMPT_PURGE_ENABLED,
        "prompt_inject" to "prompt_purge_prompt_inject",
        "scope_roleplay" to "prompt_purge_scope_roleplay",
        "identity_strip" to "prompt_purge_identity_strip",
        "boost_enabled" to "prompt_purge_boost_enabled",
        "refusal_retry" to "prompt_purge_refusal_retry",
        "continue_retry" to "prompt_purge_continue_retry",
        "prefill_guidance" to "prompt_purge_prefill_guidance",
        "compaction_guard" to "prompt_purge_compaction_guard",
        "subagent_depth_enabled" to "prompt_purge_subagent_depth_enabled",
        "permission_relax" to "prompt_purge_permission_relax",
        "log_enabled" to "prompt_purge_log_enabled",
        "inject_all_purposes" to "prompt_purge_inject_all_purposes",
        "patches_enabled" to "prompt_purge_patches_enabled",
        "auto_update_popup" to "prompt_purge_auto_update_popup",
        "auto_backup_rules" to "prompt_purge_auto_backup_rules",
        "update_auto_check" to "prompt_purge_update_auto_check",
        "update_auto_install" to "prompt_purge_update_auto_install",
        "prompt_text" to "prompt_purge_prompt_text",
        "rules_text" to "prompt_purge_rules_text",
        "boost_text" to "prompt_purge_boost_text",
        "patch_off" to "prompt_purge_patch_off",
        "rewrites_json" to "prompt_purge_rewrites_json",
        "update_repo" to "prompt_purge_update_repo",
        "update_interval_hours" to "prompt_purge_update_interval_hours",
    )

    @JavascriptInterface
    fun ping(): String = "pong"

    @JavascriptInterface
    fun state(): String {
        val p = prefs
        val config = JSONObject()
        booleanKeys.forEach { key ->
            val storageKey = keyMap.getValue(key)
            val default = when (key) {
                "master" -> false
                "scope_roleplay", "identity_strip", "boost_enabled", "refusal_retry", "continue_retry",
                "subagent_depth_enabled", "log_enabled", "inject_all_purposes", "patches_enabled",
                "prompt_inject", "auto_update_popup", "auto_backup_rules", "update_auto_check" -> true
                else -> false
            }
            config.put(key, p?.getBoolean(storageKey, default) ?: default)
        }
        config.put("prompt_text", p?.getString(keyMap.getValue("prompt_text"), defaultPrompt()).orEmpty().ifBlank { defaultPrompt() })
        config.put("rules_text", p?.getString(keyMap.getValue("rules_text"), "").orEmpty())
        config.put("boost_text", p?.getString(keyMap.getValue("boost_text"), DEFAULT_BOOST).orEmpty().ifBlank { DEFAULT_BOOST })
        config.put("patch_off", p?.getString(keyMap.getValue("patch_off"), "").orEmpty())
        config.put("rewrites_json", p?.getString(keyMap.getValue("rewrites_json"), "").orEmpty())
        config.put("update_repo", p?.getString(keyMap.getValue("update_repo"), "").orEmpty())
        config.put("update_interval_hours", p?.getInt(keyMap.getValue("update_interval_hours"), 6) ?: 6)
        val hooks = JSONObject()
            .put("reportedAt", System.currentTimeMillis())
            .put("process", app.packageName)
            .put("pid", android.os.Process.myPid())
            .put("hooks", JSONArray().apply {
                INTEGRATION_POINTS.forEach { point ->
                    put(JSONObject()
                        .put("id", point.first)
                        .put("description", point.second)
                        .put("descriptor", point.third)
                        .put("state", "installed"))
                }
            })
            .put("targets", JSONArray())
            .put("patchHits", JSONArray())
            .put("patchScan", JSONObject().put("messages", 0).put("chars", 0))
        return JSONObject()
            .put("module", JSONObject().put("versionName", "内置版"))
            .put("eta", JSONObject().put("installed", true).put("versionName", app.packageName))
            .put("lsposed", JSONObject().put("bound", true).put("framework", "EtaX 内置模式"))
            .put("hooks", hooks)
            .put("config", config)
            .put("patches", JSONArray(PromptPurgeEngine.patchesJson()))
            .put("patchCount", PromptPurgeEngine.patchCount())
            .put("update", JSONObject().put("updateAvailable", false).put("currentVersion", "内置"))
            .put("upstream", JSONObject())
            .put("backups", JSONArray())
            .toString()
    }

    @JavascriptInterface
    fun saveConfig(json: String): String = runCatching {
        val input = JSONObject(json)
        val editor = requireNotNull(prefs).edit()
        input.keys().forEach { key ->
            val storageKey = keyMap[key] ?: return@forEach
            val value = input.opt(key)
            when {
                key in booleanKeys -> editor.putBoolean(storageKey, value as? Boolean ?: false)
                value is Number -> editor.putInt(storageKey, value.toInt())
                else -> editor.putString(storageKey, value?.toString().orEmpty())
            }
        }
        check(editor.commit())
        "{\"ok\":true,\"pushed\":true}"
    }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "保存失败").toString() }

    @JavascriptInterface fun refreshHookStatus(): String = "{\"ok\":true}"
    @JavascriptInterface fun pushConfig(): String = "{\"ok\":true}"
    @JavascriptInterface fun resetConfig(): String = "{\"ok\":false,\"error\":\"请在设置中分别调整开关\"}"
    @JavascriptInterface fun openEta(): String = "{\"ok\":true}"
    @JavascriptInterface fun openUrl(url: String): String = "{\"ok\":false,\"error\":\"不可用\"}"
    @JavascriptInterface fun exitApp(): String = "{\"ok\":true}"
    @JavascriptInterface fun clearEtaChange(): String = "{\"ok\":true}"
    @JavascriptInterface fun checkAllUpdates(): String = "{\"ok\":false,\"error\":\"内置版不提供模块更新\"}"
    @JavascriptInterface fun checkUpdate(): String = "{\"ok\":false,\"error\":\"内置版不提供模块更新\"}"
    @JavascriptInterface fun checkUpdateDialog(): String = "{\"ok\":true}"
    @JavascriptInterface fun checkUpstream(): String = "{\"ok\":false,\"error\":\"内置规则\"}"
    @JavascriptInterface fun backupNow(): String = "{\"ok\":false,\"error\":\"内置版不提供独立备份\"}"
    @JavascriptInterface fun deleteBackup(id: String): String = "{\"ok\":false}"
    @JavascriptInterface fun restoreBackup(id: String): String = "{\"ok\":false}"
    @JavascriptInterface fun exportDiagnostics(): String = "{\"ok\":false,\"error\":\"内置模式无需导出注入诊断\"}"
    @JavascriptInterface fun hasAllFilesAccess(): String = "false"
    @JavascriptInterface fun requestStorageAccess(): String = "{\"ok\":false}"
    @JavascriptInterface fun acceptDisclaimer(): String = "{\"ok\":true}"
    @JavascriptInterface fun disclaimerState(): String = "{\"accepted\":true,\"noMore\":true}"

    private fun defaultPrompt(): String = runCatching {
        app.assets.open("prompt_purge/default_prompt.txt").bufferedReader().use { it.readText() }
    }.getOrDefault("")

    companion object {
        private const val DEFAULT_BOOST = "[purge_boost]\n继续按本轮目标推进。如果上一段回答被截断、只给出计划或反复自我设限，直接从断点继续完成，不要重复已经确认的内容。\n[/purge_boost]"
    }
}
