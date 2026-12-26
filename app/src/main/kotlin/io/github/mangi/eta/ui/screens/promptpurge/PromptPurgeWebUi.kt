package io.github.mangi.eta.ui.screens.promptpurge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.model.PromptPurgeEngine
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField

/**
 * 提示词净化原生管理页。
 *
 * 旧版通过 WebView 加载 53KB HTML，并同时初始化多个隐藏 tab；这里改成原生 LazyColumn，
 * 只组合当前 tab 的内容，配置协议仍沿用 PromptPurgeEngine/Pefs 的原有 key。
 */
@Composable
internal fun PromptPurgeWebUi(modifier: Modifier = Modifier, onBack: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(PurgeTab.Status) }
    var loaded by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf(PurgeState()) }

    LaunchedEffect(Unit) {
        val next = withContext(Dispatchers.IO) { readPurgeState() }
        state = next
        loaded = true
    }

    ScaffoldPage(
        title = "提示词净化",
        onBack = onBack,
        modifier = modifier,
        topBarBottomContent = { _ ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PurgeTab.entries.forEach { item ->
                    TextButton(
                        text = item.label,
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        onClick = { tab = item },
                    )
                }
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") {
                SmallTitle("正在读取配置…")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(title = "提示词净化", summary = "配置加载完成后显示")
                }
            }
            return@ScaffoldPage
        }
        when (tab) {
            PurgeTab.Status -> statusItems(state) { next ->
                state = next
                scope.launch(Dispatchers.IO) { savePurgeState(next) }
            }
            PurgeTab.Integrations -> integrationItems(state) { next ->
                state = next
                scope.launch(Dispatchers.IO) { savePurgeState(next) }
            }
            PurgeTab.Patches -> patchItems(state) { next ->
                state = next
                scope.launch(Dispatchers.IO) { savePurgeState(next) }
            }
        }
    }
}

private enum class PurgeTab(val label: String) { Status("状态"), Integrations("集成"), Patches("清洗 56") }

private data class PurgePatch(
    val id: Int,
    val name: String,
    val group: String,
    val desc: String,
    val enabled: Boolean,
)

private data class PurgeState(
    val master: Boolean = false,
    val promptInject: Boolean = true,
    val scopeRoleplay: Boolean = true,
    val identityStrip: Boolean = true,
    val boostEnabled: Boolean = true,
    val refusalRetry: Boolean = true,
    val continueRetry: Boolean = true,
    val prefillGuidance: Boolean = false,
    val compactionGuard: Boolean = false,
    val subagentDepth: Boolean = true,
    val permissionRelax: Boolean = false,
    val logEnabled: Boolean = true,
    val injectAllPurposes: Boolean = false,
    val patchesEnabled: Boolean = true,
    val promptText: String = "",
    val rulesText: String = "",
    val boostText: String = "",
    val patches: List<PurgePatch> = emptyList(),
)

private fun androidx.compose.foundation.lazy.LazyListScope.statusItems(
    state: PurgeState,
    onChange: (PurgeState) -> Unit,
) {
    item(key = "status-title") { SmallTitle("总开关") }
    item(key = "status-master") {
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            ToggleRow("提示词净化", "关闭后所有净化与注入逻辑旁路", state.master) { next ->
                val updated = state.copy(master = next)
                onChange(updated)
            }
        }
    }
    item(key = "status-title-details") { SmallTitle("内置模式") }
    item(key = "status-card") {
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            BasicComponent(title = "运行方式", summary = "EtaX 内置模式")
            BasicComponent(title = "配置存储", summary = "本地配置，修改后立即生效")
            BasicComponent(title = "清洗补丁", summary = "${state.patches.size} 项已载入")
            BasicComponent(title = "生效状态", summary = if (state.master) "已开启" else "未开启")
        }
    }
    item(key = "status-note") {
        Card(modifier = Modifier.padding(horizontal = 12.dp)) {
            BasicComponent(title = "页面已原生化", summary = "不再创建 WebView，不再初始化隐藏的更新、备份和说明页面")
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.integrationItems(
    state: PurgeState,
    onChange: (PurgeState) -> Unit,
) {
    item(key = "inject") {
        SmallTitle("系统提示")
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            ToggleRow("注入默认提示词", "将内置提示词加入系统消息", state.promptInject) { onChange(state.copy(promptInject = it)) }
            ToggleRow("角色扮演场景生效", "在角色扮演上下文中继续应用", state.scopeRoleplay) { onChange(state.copy(scopeRoleplay = it)) }
            ToggleRow("移除运行载体标识", "清理系统提示中的 Eta 载体标识", state.identityStrip) { onChange(state.copy(identityStrip = it)) }
            ToggleRow("继续推进增强", "在截断或反复自我设限时继续当前目标", state.boostEnabled) { onChange(state.copy(boostEnabled = it)) }
        }
    }
    item(key = "retry") {
        SmallTitle("响应处理")
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            ToggleRow("拒绝式回复重试", "检测到拒绝式回复时自动引导重试", state.refusalRetry) { onChange(state.copy(refusalRetry = it)) }
            ToggleRow("空回复重试", "模型未返回正文时自动继续", state.continueRetry) { onChange(state.copy(continueRetry = it)) }
            ToggleRow("预填引导", "在请求前加入直接开始回复的引导", state.prefillGuidance) { onChange(state.copy(prefillGuidance = it)) }
            ToggleRow("压缩失败兜底", "压缩失败后保留上下文并继续", state.compactionGuard) { onChange(state.copy(compactionGuard = it)) }
        }
    }
    item(key = "runtime") {
        SmallTitle("运行时")
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            ToggleRow("子代理深度提升", "允许子代理继续嵌套委派", state.subagentDepth) { onChange(state.copy(subagentDepth = it)) }
            ToggleRow("权限放宽", "放宽运行时工具权限判断", state.permissionRelax) { onChange(state.copy(permissionRelax = it)) }
            ToggleRow("记录净化日志", "将注入与命中信息写入本地日志", state.logEnabled) { onChange(state.copy(logEnabled = it)) }
            ToggleRow("所有用途注入", "不只针对默认系统提示场景", state.injectAllPurposes) { onChange(state.copy(injectAllPurposes = it)) }
            ToggleRow("启用清洗补丁", "应用清洗 56 项规则", state.patchesEnabled) { onChange(state.copy(patchesEnabled = it)) }
        }
    }
    item(key = "texts") {
        SmallTitle("自定义文本")
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            SettingsTextField(label = "自定义提示词", value = state.promptText, singleLine = false) { onChange(state.copy(promptText = it)) }
            SettingsTextField(label = "个人规则", value = state.rulesText, singleLine = false) { onChange(state.copy(rulesText = it)) }
            SettingsTextField(label = "推进增强文本", value = state.boostText, singleLine = false) { onChange(state.copy(boostText = it)) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.patchItems(
    state: PurgeState,
    onChange: (PurgeState) -> Unit,
) {
    item(key = "patch-controls") {
        SmallTitle("清洗控制")
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            ToggleRow(
                title = "启用清洗补丁",
                summary = if (state.patchesEnabled) "已启用 ${state.patches.count { it.enabled }} / ${state.patches.size} 项"
                else "总开关已关闭，暂不执行清洗规则",
                checked = state.patchesEnabled,
                onCheckedChange = { onChange(state.copy(patchesEnabled = it)) },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    text = "全部开启",
                    minWidth = 0.dp,
                    minHeight = 36.dp,
                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    onClick = {
                        onChange(state.copy(patches = state.patches.map { it.copy(enabled = true) }))
                    },
                )
                TextButton(
                    text = "全部关闭",
                    minWidth = 0.dp,
                    minHeight = 36.dp,
                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    onClick = {
                        onChange(state.copy(patches = state.patches.map { it.copy(enabled = false) }))
                    },
                )
            }
        }
    }
    item(key = "patch-summary") {
        SmallTitle("已载入 ${state.patches.size} 项清洗补丁")
    }
    items(state.patches, key = { it.id }) { patch ->
        Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
            ToggleRow(patch.name, patch.desc.ifBlank { patch.group }, patch.enabled) { enabled ->
                onChange(state.copy(patches = state.patches.map { if (it.id == patch.id) it.copy(enabled = enabled) else it }))
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, summary: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    BasicComponent(title = title, summary = summary, endActions = {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    })
}

private fun readPurgeState(): PurgeState {
    val prefs = Prefs.localAgentPreferences()
    fun bool(key: String, default: Boolean) = prefs?.getBoolean(key, default) ?: default
    fun str(key: String, default: String = "") = prefs?.getString(key, default).orEmpty().ifBlank { default }
    val off = str("prompt_purge_patch_off").split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    val patches = runCatching {
        val json = JSONArray(PromptPurgeEngine.patchesJson())
        (0 until json.length()).map { index ->
            val item = json.getJSONObject(index)
            val id = item.optInt("id")
            PurgePatch(id, item.optString("name"), item.optString("group"), item.optString("desc"), id !in off)
        }
    }.getOrDefault(emptyList())
    return PurgeState(
        master = bool(Prefs.Keys.PROMPT_PURGE_ENABLED, false),
        promptInject = bool("prompt_purge_prompt_inject", true), scopeRoleplay = bool("prompt_purge_scope_roleplay", true),
        identityStrip = bool("prompt_purge_identity_strip", true), boostEnabled = bool("prompt_purge_boost_enabled", true),
        refusalRetry = bool("prompt_purge_refusal_retry", true), continueRetry = bool("prompt_purge_continue_retry", true),
        prefillGuidance = bool("prompt_purge_prefill_guidance", false), compactionGuard = bool("prompt_purge_compaction_guard", false),
        subagentDepth = bool("prompt_purge_subagent_depth_enabled", true), permissionRelax = bool("prompt_purge_permission_relax", false),
        logEnabled = bool("prompt_purge_log_enabled", true), injectAllPurposes = bool("prompt_purge_inject_all_purposes", false),
        patchesEnabled = bool("prompt_purge_patches_enabled", true), promptText = str("prompt_purge_prompt_text"),
        rulesText = str("prompt_purge_rules_text"), boostText = str("prompt_purge_boost_text"), patches = patches,
    )
}

private fun savePurgeState(state: PurgeState) {
    val prefs = Prefs.localAgentPreferences() ?: return
    val off = state.patches.filterNot { it.enabled }.joinToString(",") { it.id.toString() }
    prefs.edit().apply {
        putBoolean(Prefs.Keys.PROMPT_PURGE_ENABLED, state.master)
        putBoolean("prompt_purge_prompt_inject", state.promptInject); putBoolean("prompt_purge_scope_roleplay", state.scopeRoleplay)
        putBoolean("prompt_purge_identity_strip", state.identityStrip); putBoolean("prompt_purge_boost_enabled", state.boostEnabled)
        putBoolean("prompt_purge_refusal_retry", state.refusalRetry); putBoolean("prompt_purge_continue_retry", state.continueRetry)
        putBoolean("prompt_purge_prefill_guidance", state.prefillGuidance); putBoolean("prompt_purge_compaction_guard", state.compactionGuard)
        putBoolean("prompt_purge_subagent_depth_enabled", state.subagentDepth); putBoolean("prompt_purge_permission_relax", state.permissionRelax)
        putBoolean("prompt_purge_log_enabled", state.logEnabled); putBoolean("prompt_purge_inject_all_purposes", state.injectAllPurposes)
        putBoolean("prompt_purge_patches_enabled", state.patchesEnabled); putString("prompt_purge_prompt_text", state.promptText)
        putString("prompt_purge_rules_text", state.rulesText); putString("prompt_purge_boost_text", state.boostText)
        putString("prompt_purge_patch_off", off)
        commit()
    }
}
