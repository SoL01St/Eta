package io.github.mangi.eta.ui.screens.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AccessibilityProtectionClient
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.agent.voice.AssistantControlClient
import io.github.mangi.eta.agent.voice.AssistantRoleHelper
import io.github.mangi.eta.config.PowerAssistantTarget
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.mind.MindMarkdownStructuredCodec
import io.github.mangi.eta.data.mind.MindSettings
import io.github.mangi.eta.data.mind.MindVaultRepository
import io.github.mangi.eta.data.mind.MindVolume
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.StartupConversationMode
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.data.update.AppLatestRelease
import io.github.mangi.eta.data.update.AppUpdateChecker
import io.github.mangi.eta.ui.state.EnhancementSettingsHistory
import io.github.mangi.eta.ui.components.AgentRoundBudgetDialog
import io.github.mangi.eta.ui.components.formatRoundBudgetSummary
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.LanguagePreference
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.setValue

@Composable
private fun PromptPurgeCombinedPreference(
    context: Context,
    prefs: SharedPreferences?,
    onOpen: () -> Unit,
    selected: Boolean,
    history: EnhancementSettingsHistory,
) {
    val key = Prefs.Keys.PROMPT_PURGE_ENABLED
    var checked by remember(prefs) {
        mutableStateOf(prefs?.getBoolean(key, false) ?: history.checked(key, false))
    }
    DisposableEffect(prefs) {
        val target = prefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, changedKey ->
            if (changedKey == key) checked = changed.getBoolean(key, false)
        }
        target.registerOnSharedPreferenceChangeListener(listener)
        onDispose { target.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    BasicComponent(
        title = stringResource(R.string.prompt_purge_title),
        summary = if (checked) "已启用 · 注入提示词并应用清洗规则" else "已关闭 · 注入与清洗均不生效",
        modifier = Modifier.clickable(onClick = onOpen),
        endActions = {
            top.yukonga.miuix.kmp.basic.Switch(
                checked = checked,
                enabled = prefs != null,
                onCheckedChange = { value ->
                    val target = prefs
                    if (target != null && putBooleanSync(target, key, value)) {
                        checked = value
                        history.recordCommittedBoolean(key, value)
                        Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
                    } else if (target != null) Toast.makeText(context, context.getString(R.string.settings_write_failed), Toast.LENGTH_SHORT).show()
                },
            )
        },
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        content()
    }
}

private data class SettingsSystemStatus(
    val accessibilityGranted: Boolean = false,
    val accessibilityProtectionEnabled: Boolean = false,
    val activeFocusCount: Int = 0,
)

@Volatile
private var cachedSettingsSystemStatus: SettingsSystemStatus? = null

/**
 * 模块配置界面。
 *
 * 开关默认值由 [Prefs.Keys.BOOLEAN_DEFAULTS] 统一定义。Eta Runtime 自己消费的开关写入
 * App 本地配置；仅 Hook 消费的开关通过 RemotePreferences 提交到 LSPosed。
 */
@Composable
internal fun SettingsScreen(
    context: Context,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
    selectedRoute: AppRoute? = null,
) {
    SettingsPageContent(
        context = context,
        selectedRoute = selectedRoute,
        onNavigate = onNavigate,
        onBack = onBack,
    )
}

@Composable
private fun SettingsPageContent(
    context: Context,
    selectedRoute: AppRoute?,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val enhancementHistory = remember(context.applicationContext) { EnhancementSettingsHistory(context) }
    var hasConnectedFramework by remember { mutableStateOf(enhancementHistory.hasConnected) }

    // 无障碍状态走异步查询，避免首帧进入设置页时在主线程触发同步 Binder IPC。
    var systemStatus by remember {
        mutableStateOf(cachedSettingsSystemStatus ?: SettingsSystemStatus())
    }
    val accessibilityGranted = systemStatus.accessibilityGranted
    val accessibilityProtectionEnabled = systemStatus.accessibilityProtectionEnabled
    var accessibilityProtectionPending by remember { mutableStateOf(false) }

    // 关于组：版本信息与更新检查。结果对话框在列表外渲染，状态需要页面级 owner。
    val appVersionName = BuildConfig.VERSION_NAME
    val appVersionSummary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val openUrl: (String) -> Unit = { url ->
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    var retainedUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    if (availableUpdate != null) retainedUpdate = availableUpdate
    val checkForUpdate: () -> Unit = {
        if (!checkingUpdate) {
            checkingUpdate = true
            coroutineScope.launch {
                val release = runCatching {
                    withContext(Dispatchers.IO) { AppUpdateChecker.fetchLatest() }
                }.getOrNull()
                checkingUpdate = false
                when {
                    release == null -> Toast.makeText(
                        context.applicationContext,
                        context.getString(R.string.ui_update_check_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                    AppUpdateChecker.isNewer(release.version, appVersionName) -> availableUpdate = release
                    else -> Toast.makeText(
                        context.applicationContext,
                        context.getString(R.string.ui_update_already_latest),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // Provider / Model 选中状态展示
    val initialProviders = remember { ProviderRepository.cachedProviders() }
    val initialProviderId = remember { RuntimeConfigRepository.cachedSelectedProviderId() }
    val initialModelId = remember { RuntimeConfigRepository.cachedSelectedModelId() }
    val initialStartupMode = remember {
        RuntimeConfigRepository.cachedStartupConversationMode()
            ?: StartupConversationMode.NEW_CONVERSATION
    }
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = initialProviders)
    val selectedProviderId by RuntimeConfigRepository.selectedProviderIdFlow()
        .collectAsStateWithLifecycle(initialValue = initialProviderId)
    val selectedModelId by RuntimeConfigRepository.selectedModelIdFlow()
        .collectAsStateWithLifecycle(initialValue = initialModelId)
    val startupConversationMode by RuntimeConfigRepository.startupConversationModeFlow()
        .collectAsStateWithLifecycle(initialValue = initialStartupMode)
    remember(context.applicationContext) {
        SettingsDataStore.init(context.applicationContext)
        true
    }
    val mindSettings by SettingsDataStore.mindSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = MindSettings())
    val memoryEnabled by SettingsDataStore.memoryEnabledFlow()
        .collectAsStateWithLifecycle(initialValue = true)
    val mindEntryBadge: String? = when {
        !mindSettings.enabled && !memoryEnabled ->
            stringResource(R.string.mind_settings_summary_disabled)
        mindSettings.enabled && systemStatus.activeFocusCount > 0 ->
            stringResource(R.string.mind_settings_badge_tracking, systemStatus.activeFocusCount)
        else -> null
    }
    val startupConversationModes = StartupConversationMode.entries
    val startupConversationItems = listOf(
        stringResource(R.string.settings_startup_conversation_new),
        stringResource(R.string.settings_startup_conversation_resume),
    )
    val onStartupConversationModeSelect: (Int) -> Unit = { index ->
        startupConversationModes.getOrNull(index)?.let { mode ->
            coroutineScope.launch {
                RuntimeConfigRepository.setStartupConversationMode(mode)
            }
        }
    }
    val selectedProvider = remember(providers, selectedProviderId) {
        providers.find { it.id == selectedProviderId }
    }
    val selectedModel = remember(selectedProvider, selectedModelId) {
        selectedProvider?.models?.find { it.id == selectedModelId }
    }
    val providerSummary = selectedProvider?.let { provider ->
        val providerDisplayName = BuiltinProviders.defaultNameRes(provider.id, provider.name)?.let { stringResource(it) } ?: provider.name
        "$providerDisplayName / ${selectedModel?.displayName ?: stringResource(R.string.settings_model_not_selected)}"
    } ?: stringResource(R.string.settings_not_configured)

    // prefs 绑定到 XposedService：service 到达时切换到 RemotePreferences（跨进程提交到
    // LSPosed 数据库）；未就绪时保持 null，UI 禁止修改。
    var prefs by remember {
        mutableStateOf(Prefs.cachedRemotePreferencesForUi(EtaApp.serviceInstance))
    }
    val agentPrefs = remember { Prefs.localAgentPreferences() }
    val pickerState = remember(providers, selectedProviderId, selectedModelId) {
        AgentModelPickerProjector.project(providers, selectedProviderId, selectedModelId)
    }
    val effectivePrimary = remember(providers, pickerState.selectedModel?.id) {
        providers.enabledModel(pickerState.selectedModel?.id)
    }
    val effectiveCapabilities = remember(effectivePrimary) {
        effectivePrimary?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val effortOptions = remember(effectiveCapabilities) {
        effectiveCapabilities?.selectableEfforts.orEmpty()
    }
    val providerDefaultLabel = stringResource(R.string.conversation_title_settings_reasoning_provider_default)
    val effortLabels = remember(effortOptions, providerDefaultLabel) {
        effortOptions.map { effort ->
            when (effort) {
                ReasoningEffort.DEFAULT -> providerDefaultLabel
                else -> effort.displayName
            }
        }
    }
    var savedDefaultEffort by remember(agentPrefs) {
        mutableStateOf(Prefs.defaultReasoningEffort(agentPrefs, respectThinkingSwitch = false))
    }
    var thinkingEnabledByDefault by remember(agentPrefs) {
        mutableStateOf(agentPrefs?.getBoolean(Prefs.Keys.AGENT_THINKING_ENABLED, true) ?: true)
    }
    DisposableEffect(agentPrefs) {
        val targetPrefs = agentPrefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, key ->
            if (key == Prefs.Keys.AGENT_DEFAULT_REASONING_EFFORT) {
                savedDefaultEffort = Prefs.defaultReasoningEffort(changedPrefs, respectThinkingSwitch = false)
            } else if (key == Prefs.Keys.AGENT_THINKING_ENABLED) {
                thinkingEnabledByDefault = changedPrefs.getBoolean(Prefs.Keys.AGENT_THINKING_ENABLED, true)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val effectiveSelectedEffort = remember(effectiveCapabilities, savedDefaultEffort) {
        effectiveCapabilities?.normalize(savedDefaultEffort) ?: ReasoningEffort.DEFAULT
    }
    val selectedEffortIndex = remember(effortOptions, effectiveSelectedEffort) {
        effortOptions.indexOf(effectiveSelectedEffort).takeIf { it >= 0 } ?: 0
    }
    val onDefaultEffortSelect: (Int) -> Unit = { index ->
        val chosen = effortOptions.getOrNull(index)
        val targetPrefs = agentPrefs
        if (chosen != null && targetPrefs != null) {
            if (putStringSync(targetPrefs, Prefs.Keys.AGENT_DEFAULT_REASONING_EFFORT, chosen.wireValue)) {
                savedDefaultEffort = chosen
                Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
            } else {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val defaultEffortTitle = stringResource(R.string.settings_default_reasoning_effort)
    val defaultEffortUnsupported = stringResource(R.string.conversation_title_settings_reasoning_unsupported)
    val defaultEffortEnabled = agentPrefs != null && effortOptions.size > 1 && thinkingEnabledByDefault
    var powerAssistantTarget by remember(prefs) {
        mutableStateOf(prefs?.let(Prefs::powerAssistantTarget) ?: enhancementHistory.powerTarget())
    }
    val openAssistantSettings: () -> Unit = {
        if (!AssistantRoleHelper.openSystemSettings(context)) {
            Toast.makeText(context, context.getString(R.string.settings_open_assistant_failed), Toast.LENGTH_SHORT).show()
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val refreshSystemStatuses: () -> Unit = {
        coroutineScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val activeFocusCount = runCatching {
                    val focusSnap = MindVaultRepository.snapshot(context, MindVolume.FOCUS)
                    MindMarkdownStructuredCodec.parse(focusSnap.content)
                        .findSection(MindMarkdownStructuredCodec.FOCUS_SECTION_ACTIVE)
                        ?.items
                        ?.size
                        ?: 0
                }.getOrDefault(0)
                SettingsSystemStatus(
                    accessibilityGranted = isAgentAccessibilityEnabled(context),
                    accessibilityProtectionEnabled = AccessibilityProtectionClient.isEnabled(context),
                    activeFocusCount = activeFocusCount,
                )
            }
            cachedSettingsSystemStatus = snapshot
            systemStatus = snapshot
        }
    }
    LaunchedEffect(Unit) {
        refreshSystemStatuses()
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSystemStatuses()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(prefs) {
        val targetPrefs = prefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, key ->
            if (key == Prefs.Keys.POWER_KEY_ASSISTANT_TARGET || key == Prefs.Keys.POWER_KEY_TAKEOVER) {
                powerAssistantTarget = Prefs.powerAssistantTarget(changedPrefs)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    DisposableEffect(Unit) {
        var lastService = EtaApp.serviceInstance
        val initialCached = Prefs.cachedRemotePreferencesForUi(lastService)
        if (initialCached != null) {
            prefs = initialCached
            hasConnectedFramework = true
        }
        val listener = object : EtaApp.ServiceStateListener {
            override fun onServiceStateChanged(service: io.github.libxposed.service.XposedService?) {
                if (service === lastService && prefs != null) return
                lastService = service
                coroutineScope.launch {
                    val resolvedPrefs = withContext(Dispatchers.IO) {
                        Prefs.remotePreferencesForUi(service).also { connected ->
                            if (connected != null) {
                                enhancementHistory.captureConnected(connected)
                            }
                            Prefs.reconcileAgentPreferences(service)
                            RuntimeConfigRepository.ensureDefaults(service)
                        }
                    }
                    prefs = resolvedPrefs
                    if (resolvedPrefs != null) {
                        hasConnectedFramework = true
                    }
                }
            }
        }
        EtaApp.addServiceStateListener(listener, notifyImmediately = initialCached == null)
        onDispose { EtaApp.removeServiceStateListener(listener) }
    }
    val powerAssistantTargets = PowerAssistantTarget.entries
    val powerAssistantItems = powerAssistantTargets.map { target -> target.displayName() }
    val onPowerTargetSelect: (Int) -> Unit = { index ->
        val target = powerAssistantTargets.getOrNull(index)
        val targetPrefs = prefs
        if (target != null && targetPrefs != null) {
            if (putStringSync(
                    prefs = targetPrefs,
                    key = Prefs.Keys.POWER_KEY_ASSISTANT_TARGET,
                    value = target.persistedValue,
                )
            ) {
                powerAssistantTarget = target
                enhancementHistory.recordCommittedTarget(target)
                val autoConfigDefault = Prefs.Keys.BOOLEAN_DEFAULTS
                    .getValue(Prefs.Keys.ASSISTANT_AUTO_CONFIG)
                AssistantControlClient.syncSelection(
                    context = context,
                    target = target,
                    autoConfig = targetPrefs.getBoolean(Prefs.Keys.ASSISTANT_AUTO_CONFIG, autoConfigDefault),
                )
            } else {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val onAccessibilityProtectionToggle: (Boolean) -> Unit = { enabled ->
        if (!accessibilityProtectionPending) {
            accessibilityProtectionPending = true
            AccessibilityProtectionClient.setEnabled(
                context = context,
                enabled = enabled,
            ) { result ->
                accessibilityProtectionPending = false
                val updated = systemStatus.copy(
                    accessibilityProtectionEnabled = result.enabled,
                    accessibilityGranted = isAgentAccessibilityEnabled(context),
                )
                cachedSettingsSystemStatus = updated
                systemStatus = updated
                val failureMessage = when (result.status) {
                    AccessibilityProtectionClient.ControlStatus.APPLIED -> null
                    AccessibilityProtectionClient.ControlStatus.UNAVAILABLE ->
                        context.getString(R.string.accessibility_protection_unavailable)
                    AccessibilityProtectionClient.ControlStatus.REJECTED ->
                        context.getString(R.string.accessibility_protection_rejected)
                }
                if (failureMessage != null) {
                    Toast.makeText(
                        context.applicationContext,
                        failureMessage,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    var roundBudget by remember(agentPrefs) { mutableStateOf(Prefs.roundBudget(agentPrefs)) }
    val roundBudgetTitle = stringResource(R.string.round_budget_title)
    val roundBudgetSummary = formatRoundBudgetSummary(roundBudget)
    var showRoundBudgetDialog by remember { mutableStateOf(false) }
    DisposableEffect(agentPrefs) {
        val target = agentPrefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, key ->
            if (key == Prefs.Keys.AGENT_ROUND_BUDGET_JSON) roundBudget = Prefs.roundBudget(changed)
        }
        target.registerOnSharedPreferenceChangeListener(listener)
        onDispose { target.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var settingsSearchQuery by rememberSaveable { mutableStateOf("") }

    ScaffoldPage(
        title = stringResource(R.string.ui_set_up_7debf9),
        onBack = onBack,
        overlay = {
            AgentRoundBudgetDialog(
                show = showRoundBudgetDialog,
                currentBudget = roundBudget,
                backdrop = currentGlassOverlayBackdrop(),
                onDismiss = { showRoundBudgetDialog = false },
                onSave = { updated ->
                    if (Prefs.setRoundBudget(updated, EtaApp.serviceInstance)) {
                        roundBudget = updated
                        showRoundBudgetDialog = false
                    } else Toast.makeText(context, context.getString(R.string.settings_write_failed), Toast.LENGTH_SHORT).show()
                },
            )
            val activeUpdate = availableUpdate ?: retainedUpdate
            GlassDialog(
                show = availableUpdate != null,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.ui_update_available_title),
                summary = activeUpdate?.let { update ->
                    stringResource(R.string.ui_update_available_message, update.version, appVersionName)
                },
                onDismissRequest = { availableUpdate = null },
                onDismissFinished = { if (availableUpdate == null) retainedUpdate = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.ui_update_go_download),
                    confirmEnabled = activeUpdate != null,
                    onCancel = { availableUpdate = null },
                    onConfirm = {
                        val target = activeUpdate
                        availableUpdate = null
                        if (target != null) openUrl(target.url)
                    },
                )
            }
        },
    ) {
        item(key = "settings_search_bar") {
            val searchShape = androidx.compose.foundation.shape.CircleShape
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .height(48.dp)
                    .clip(searchShape)
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .border(0.5.dp, MiuixTheme.colorScheme.dividerLine, searchShape)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(18.dp),
                )
                androidx.compose.foundation.text.BasicTextField(
                    value = settingsSearchQuery,
                    onValueChange = { settingsSearchQuery = it },
                    singleLine = true,
                    textStyle = MiuixTheme.textStyles.body2.copy(
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MiuixTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                )
                if (settingsSearchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { settingsSearchQuery = "" },
                    )
                }
            }
        }
        item(key = "section_agent_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_model_provider_e8c7f5),  providerSummary, stringResource(R.string.token_usage_title), stringResource(R.string.token_usage_settings_summary), "token 用量 统计", stringResource(R.string.ui_deep_thinking_enabled_by_default_c032d6), "思考 thinking effort", defaultEffortTitle, defaultEffortUnsupported, stringResource(R.string.settings_llm_providers), roundBudgetTitle, roundBudgetSummary, "rounds", "budget", "轮数", "预算")) {
            SmallTitle(stringResource(R.string.settings_llm_providers))
                    }
        }
        item(key = "section_agent") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_model_provider_e8c7f5),  providerSummary, stringResource(R.string.token_usage_title), stringResource(R.string.token_usage_settings_summary), "token 用量 统计", stringResource(R.string.ui_deep_thinking_enabled_by_default_c032d6), "思考 thinking effort", defaultEffortTitle, defaultEffortUnsupported, stringResource(R.string.settings_llm_providers), roundBudgetTitle, roundBudgetSummary, "rounds", "budget", "轮数", "预算")) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_model_provider_e8c7f5),  providerSummary)) {
    ArrowPreference(
                        title = stringResource(R.string.ui_model_provider_e8c7f5),
                        summary = providerSummary,
                        onClick = { onNavigate(AppRoute.ModelProviders) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ModelProviders),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.token_usage_title), stringResource(R.string.token_usage_settings_summary),  "token 用量 统计")) {
    ArrowPreference(
                        title = stringResource(R.string.token_usage_title),
                        summary = stringResource(R.string.token_usage_settings_summary),
                        onClick = { onNavigate(AppRoute.TokenUsage) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.TokenUsage),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_deep_thinking_enabled_by_default_c032d6),  "思考 thinking effort")) {
    SwitchPref(
                        context = context,
                        prefs = agentPrefs,
                        title = stringResource(R.string.ui_deep_thinking_enabled_by_default_c032d6),
                        key = Prefs.Keys.AGENT_THINKING_ENABLED,
                        history = enhancementHistory,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, defaultEffortTitle, defaultEffortUnsupported)) {
    if (effortOptions.size > 1) {
                        GlassDropdownPreference(
                            title = defaultEffortTitle,
                            items = effortLabels,
                            selectedIndex = selectedEffortIndex,
                            backdrop = currentGlassOverlayBackdrop(),
                            enabled = defaultEffortEnabled,
                            onSelectedIndexChange = onDefaultEffortSelect,
                        )
                    } else {
                        BasicComponent(
                            title = defaultEffortTitle,
                            summary = defaultEffortUnsupported,
                            enabled = false,
                        )
                    }
                }
                if (settingsRowMatches(settingsSearchQuery, roundBudgetTitle, roundBudgetSummary, "rounds", "budget", "轮数", "预算")) {
                    BasicComponent(
                        title = roundBudgetTitle,
                        summary = roundBudgetSummary,
                        modifier = Modifier.clickable { showRoundBudgetDialog = true },
                    )
                }
            }
                    }
        }

        item(key = "section_conversation_memory_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_startup_conversation),  stringResource(R.string.settings_auto_compaction), stringResource(R.string.settings_auto_compaction_summary), stringResource(R.string.conversation_title_settings_title), stringResource(R.string.ui_memory_b55ff5), stringResource(R.string.settings_conversation_memory))) {
            SmallTitle(stringResource(R.string.settings_conversation_memory))
                    }
        }
        item(key = "section_conversation_memory") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_startup_conversation),  stringResource(R.string.settings_auto_compaction), stringResource(R.string.settings_auto_compaction_summary), stringResource(R.string.conversation_title_settings_title), stringResource(R.string.ui_memory_b55ff5), stringResource(R.string.settings_conversation_memory))) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_startup_conversation))) {
    GlassDropdownPreference(
                        title = stringResource(R.string.settings_startup_conversation),
                        items = startupConversationItems,
                        selectedIndex = startupConversationModes.indexOf(startupConversationMode).coerceAtLeast(0),
                        backdrop = currentGlassOverlayBackdrop(),
                        onSelectedIndexChange = onStartupConversationModeSelect,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_auto_compaction), stringResource(R.string.settings_auto_compaction_summary))) {
    SwitchPref(
                        context = context,
                        prefs = agentPrefs,
                        title = stringResource(R.string.settings_auto_compaction),
                        summary = stringResource(R.string.settings_auto_compaction_summary),
                        key = Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED,
                        history = enhancementHistory,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.conversation_title_settings_title))) {
    ArrowPreference(
                        title = stringResource(R.string.conversation_title_settings_title),
                        onClick = { onNavigate(AppRoute.ConversationTitleSettings) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ConversationTitleSettings),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.mind_studio_title), stringResource(R.string.mind_settings_entry_summary), stringResource(R.string.ui_memory_b55ff5))) {
    ArrowPreference(
                        title = stringResource(R.string.mind_studio_title),
                        summary = stringResource(R.string.mind_settings_entry_summary),
                        endActions = {
                            if (mindEntryBadge != null) {
                                Text(
                                    text = mindEntryBadge,
                                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            }
                        },
                        onClick = { onNavigate(AppRoute.Memory) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Memory),
                    )
                }
            }
                    }
        }

        item(key = "section_extensions_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.prompt_purge_title), stringResource(R.string.prompt_purge_summary), stringResource(R.string.prompt_purge_manage), stringResource(R.string.prompt_purge_manage_summary), stringResource(R.string.prompt_purge_title), stringResource(R.string.prompt_purge_summary), stringResource(R.string.prompt_purge_manage), stringResource(R.string.prompt_purge_manage_summary), stringResource(R.string.route_skills), stringResource(R.string.settings_skills_summary),  stringResource(R.string.route_plugins), stringResource(R.string.settings_plugins_summary), "插件 连接器 plugin connector", stringResource(R.string.route_mcp_servers), stringResource(R.string.settings_mcp_servers_summary), "mcp 服务", stringResource(R.string.ui_misc_route_subagents), stringResource(R.string.settings_subagents_summary), stringResource(R.string.conversation_dock_characters), stringResource(R.string.settings_characters_summary), stringResource(R.string.route_scheduled_tasks), stringResource(R.string.settings_extensions))) {
            SmallTitle(stringResource(R.string.settings_extensions))
                    }
        }
        item(key = "section_extensions") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.prompt_purge_title), stringResource(R.string.prompt_purge_summary), stringResource(R.string.prompt_purge_manage), stringResource(R.string.prompt_purge_manage_summary), stringResource(R.string.prompt_purge_title), stringResource(R.string.prompt_purge_summary), stringResource(R.string.prompt_purge_manage), stringResource(R.string.prompt_purge_manage_summary), stringResource(R.string.route_skills), stringResource(R.string.settings_skills_summary),  stringResource(R.string.route_plugins), stringResource(R.string.settings_plugins_summary), "插件 连接器 plugin connector", stringResource(R.string.route_mcp_servers), stringResource(R.string.settings_mcp_servers_summary), "mcp 服务", stringResource(R.string.ui_misc_route_subagents), stringResource(R.string.settings_subagents_summary), stringResource(R.string.conversation_dock_characters), stringResource(R.string.settings_characters_summary), stringResource(R.string.route_scheduled_tasks), stringResource(R.string.settings_extensions))) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.prompt_purge_title), stringResource(R.string.prompt_purge_summary), "提示词净化 破甲 purge")) {
                    PromptPurgeCombinedPreference(
                        context = context,
                        prefs = agentPrefs,
                        onOpen = { onNavigate(AppRoute.PromptPurge) },
                        selected = selectedRoute.matchesSettingsEntry(AppRoute.PromptPurge),
                        history = enhancementHistory,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.route_skills), stringResource(R.string.settings_skills_summary), "skills 技能")) {
    ArrowPreference(
                        title = stringResource(R.string.route_skills),
                        summary = stringResource(R.string.settings_skills_summary),
                        onClick = { onNavigate(AppRoute.Skills) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Skills),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.route_plugins), stringResource(R.string.settings_plugins_summary),  "插件 连接器 plugin connector")) {
    ArrowPreference(
                        title = stringResource(R.string.route_plugins),
                        summary = stringResource(R.string.settings_plugins_summary),
                        onClick = { onNavigate(AppRoute.Plugins) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Plugins),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.route_mcp_servers), stringResource(R.string.settings_mcp_servers_summary),  "mcp 服务")) {
    ArrowPreference(
                        title = stringResource(R.string.route_mcp_servers),
                        summary = stringResource(R.string.settings_mcp_servers_summary),
                        onClick = { onNavigate(AppRoute.McpServers) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.McpServers),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_misc_route_subagents), stringResource(R.string.settings_subagents_summary))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_misc_route_subagents),
                        summary = stringResource(R.string.settings_subagents_summary),
                        onClick = { onNavigate(AppRoute.Subagents) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Subagents),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.conversation_dock_characters), stringResource(R.string.settings_characters_summary))) {
    ArrowPreference(
                        title = stringResource(R.string.conversation_dock_characters),
                        summary = stringResource(R.string.settings_characters_summary),
                        onClick = { onNavigate(AppRoute.Characters) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Characters),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.route_scheduled_tasks))) {
    ArrowPreference(
                        title = stringResource(R.string.route_scheduled_tasks),
                        onClick = { onNavigate(AppRoute.ScheduledTasks) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ScheduledTasks),
                    )
                }
            }
                    }
        }

        item(key = "section_vault_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.vault_settings_group), stringResource(R.string.vault_settings_entry_title), stringResource(R.string.vault_settings_entry_summary), "credential", "credentials", "token", "凭据", "密钥", "令牌")) {
            SmallTitle(stringResource(R.string.vault_settings_group))
                    }
        }
        item(key = "section_vault") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.vault_settings_group), stringResource(R.string.vault_settings_entry_title), stringResource(R.string.vault_settings_entry_summary), "credential", "credentials", "token", "凭据", "密钥", "令牌")) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.vault_settings_entry_title), stringResource(R.string.vault_settings_entry_summary), "credential", "credentials", "token", "凭据", "密钥", "令牌")) {
    ArrowPreference(
                        title = stringResource(R.string.vault_settings_entry_title),
                        summary = stringResource(R.string.vault_settings_entry_summary),
                        onClick = { onNavigate(AppRoute.CredentialVault) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.CredentialVault),
                    )
                }
            }
                    }
        }

        item(key = "section_tools_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_tools_list),  stringResource(R.string.web_tools_settings_title), stringResource(R.string.image_gen_settings_title), stringResource(R.string.settings_virtual_display_title), stringResource(R.string.settings_virtual_display_summary), stringResource(R.string.ui_linux_tool_environment_314d22), stringResource(R.string.ui_tool_a72ef1))) {
            SmallTitle(stringResource(R.string.ui_tool_a72ef1))
                    }
        }
        item(key = "section_tools") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_tools_list),  stringResource(R.string.web_tools_settings_title), stringResource(R.string.image_gen_settings_title), stringResource(R.string.settings_virtual_display_title), stringResource(R.string.settings_virtual_display_summary), stringResource(R.string.ui_linux_tool_environment_314d22), stringResource(R.string.ui_tool_a72ef1))) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_tools_list))) {
    ArrowPreference(
                        title = stringResource(R.string.settings_tools_list),
                        onClick = { onNavigate(AppRoute.Tools) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Tools),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.web_tools_settings_title))) {
    ArrowPreference(
                        title = stringResource(R.string.web_tools_settings_title),
                        onClick = { onNavigate(AppRoute.WebToolsSettings) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.WebToolsSettings),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.image_gen_settings_title))) {
    ArrowPreference(
                        title = stringResource(R.string.image_gen_settings_title),
                        onClick = { onNavigate(AppRoute.ImageGenSettings) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ImageGenSettings),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_virtual_display_title), stringResource(R.string.settings_virtual_display_summary))) {
    SwitchPref(
                        context = context,
                        prefs = agentPrefs,
                        title = stringResource(R.string.settings_virtual_display_title),
                        summary = stringResource(R.string.settings_virtual_display_summary),
                        key = Prefs.Keys.AGENT_VIRTUAL_DISPLAY_ENABLED,
                        history = enhancementHistory,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_linux_tool_environment_314d22))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_linux_tool_environment_314d22),
                        onClick = { onNavigate(AppRoute.LinuxEnvironment) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.LinuxEnvironment),
                    )
                }
            }
                    }
        }

        item(key = "section_general_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.appearance_title), stringResource(R.string.appearance_summary),  "主题 深色 外观 theme dark", stringResource(R.string.speech_settings_title), "语言 language", stringResource(R.string.settings_keep_screen_on), stringResource(R.string.data_backup_title), "备份 恢复 backup", stringResource(R.string.settings_general))) {
            SmallTitle(stringResource(R.string.settings_general))
                    }
        }
        item(key = "section_general") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.appearance_title), stringResource(R.string.appearance_summary),  "主题 深色 外观 theme dark", stringResource(R.string.speech_settings_title), "语言 language", stringResource(R.string.settings_keep_screen_on), stringResource(R.string.data_backup_title), "备份 恢复 backup", stringResource(R.string.settings_general))) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.appearance_title), stringResource(R.string.appearance_summary),  "主题 深色 外观 theme dark")) {
    ArrowPreference(
                        title = stringResource(R.string.appearance_title),
                        summary = stringResource(R.string.appearance_summary),
                        onClick = { onNavigate(AppRoute.AppearanceSettings) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.AppearanceSettings),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.speech_settings_title))) {
    ArrowPreference(
                        title = stringResource(R.string.speech_settings_title),
                        onClick = { onNavigate(AppRoute.SpeechSettings) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.SpeechSettings),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, "语言 language")) {
                    LanguagePreference()
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.settings_keep_screen_on))) {
    SwitchPref(
                        context = context,
                        prefs = agentPrefs,
                        title = stringResource(R.string.settings_keep_screen_on),
                        key = Prefs.Keys.AGENT_KEEP_SCREEN_ON_ENABLED,
                        history = enhancementHistory,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.data_backup_title),  "备份 恢复 backup")) {
    ArrowPreference(
                        title = stringResource(R.string.data_backup_title),
                        onClick = { onNavigate(AppRoute.DataBackup) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.DataBackup),
                    )
                }
            }
                    }
        }

        item(key = "section_assistant_takeover_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_eta_system_assistant_003e9b),  stringResource(R.string.assistant_overlay_settings_title), stringResource(R.string.ui_long_press_the_power_button_1958d0), stringResource(R.string.ui_automatically_set_default_assistant_f86963), stringResource(R.string.settings_auto_default_assistant_summary), stringResource(R.string.ui_system_assistant_takes_over_f46043))) {
            SmallTitle(stringResource(R.string.ui_system_assistant_takes_over_f46043))
                    }
        }
        item(key = "section_assistant_takeover") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_eta_system_assistant_003e9b),  stringResource(R.string.assistant_overlay_settings_title), stringResource(R.string.ui_long_press_the_power_button_1958d0), stringResource(R.string.ui_automatically_set_default_assistant_f86963), stringResource(R.string.settings_auto_default_assistant_summary), stringResource(R.string.ui_system_assistant_takes_over_f46043))) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_eta_system_assistant_003e9b))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_eta_system_assistant_003e9b),
                        onClick = openAssistantSettings,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.assistant_overlay_settings_title))) {
    ArrowPreference(
                        title = stringResource(R.string.assistant_overlay_settings_title),
                        onClick = { onNavigate(AppRoute.AssistantOverlaySettings) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.AssistantOverlaySettings),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_long_press_the_power_button_1958d0), stringResource(R.string.ui_automatically_set_default_assistant_f86963), stringResource(R.string.settings_auto_default_assistant_summary))) {
    if (prefs != null || hasConnectedFramework) {
                        GlassDropdownPreference(
                            title = stringResource(R.string.ui_long_press_the_power_button_1958d0),
                            items = powerAssistantItems,
                            selectedIndex = powerAssistantTargets.indexOf(powerAssistantTarget),
                            backdrop = currentGlassOverlayBackdrop(),
                            onSelectedIndexChange = onPowerTargetSelect,
                            enabled = prefs != null,
                        )
                        SwitchPref(
                            context = context,
                            prefs = prefs,
                            title = stringResource(R.string.ui_automatically_set_default_assistant_f86963),
                            summary = stringResource(R.string.settings_auto_default_assistant_summary),
                            key = Prefs.Keys.ASSISTANT_AUTO_CONFIG,
                        )
                    }
                }
            }
                    }
        }

        if (prefs != null || hasConnectedFramework) {
            item(key = "section_circle_to_search_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_long_press_on_the_gesture_bar_triggers_a_circle_to_s_b80117),  stringResource(R.string.ui_long_press_with_two_fingers_to_trigger_a_circle_sear_ab597a), stringResource(R.string.ui_search_in_one_turn_179584))) {
                SmallTitle(stringResource(R.string.ui_search_in_one_turn_179584))
                        }
        }
            item(key = "section_circle_to_search") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_long_press_on_the_gesture_bar_triggers_a_circle_to_s_b80117),  stringResource(R.string.ui_long_press_with_two_fingers_to_trigger_a_circle_sear_ab597a), stringResource(R.string.ui_search_in_one_turn_179584))) {
                SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_long_press_on_the_gesture_bar_triggers_a_circle_to_s_b80117))) {
    SwitchPref(
                            context = context,
                            prefs = prefs,
                            title = stringResource(R.string.ui_long_press_on_the_gesture_bar_triggers_a_circle_to_s_b80117),
                            key = Prefs.Keys.GESTURE_BAR_CIRCLE_TO_SEARCH,
                        )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_long_press_with_two_fingers_to_trigger_a_circle_sear_ab597a))) {
    SwitchPref(
                            context = context,
                            prefs = prefs,
                            title = stringResource(R.string.ui_long_press_with_two_fingers_to_trigger_a_circle_sear_ab597a),
                            key = Prefs.Keys.DOUBLE_FINGER_CIRCLE_TO_SEARCH,
                        )
                }
            }
                        }
        }
        }

        item(key = "section_permissions_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_permission_health_3048bb),  stringResource(R.string.ui_accessibility_enhancement_tools_8fd257), stringResource(R.string.status_enabled), stringResource(R.string.status_disabled), stringResource(R.string.ui_enforce_accessibility_55e838), stringResource(R.string.settings_enforce_accessibility_summary), stringResource(R.string.capability_enhancements), stringResource(R.string.settings_permissions_enhancements))) {
            SmallTitle(stringResource(R.string.settings_permissions_enhancements))
                    }
        }
        item(key = "section_permissions") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_permission_health_3048bb),  stringResource(R.string.ui_accessibility_enhancement_tools_8fd257), stringResource(R.string.status_enabled), stringResource(R.string.status_disabled), stringResource(R.string.ui_enforce_accessibility_55e838), stringResource(R.string.settings_enforce_accessibility_summary), stringResource(R.string.capability_enhancements), stringResource(R.string.settings_permissions_enhancements))) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_permission_health_3048bb))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_permission_health_3048bb),
                        onClick = { onNavigate(AppRoute.Permissions) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Permissions),
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_accessibility_enhancement_tools_8fd257), stringResource(R.string.status_enabled), stringResource(R.string.status_disabled))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_accessibility_enhancement_tools_8fd257),
                        endActions = {
                            val enabled = accessibilityGranted || AgentAccessibilityService.isAvailable()
                            Text(
                                text = stringResource(
                                    if (enabled) R.string.status_enabled else R.string.status_disabled,
                                ),
                                fontSize = MiuixTheme.textStyles.body2.fontSize,
                                color = if (enabled) {
                                    MiuixTheme.colorScheme.onSurfaceVariantActions
                                } else {
                                    MiuixTheme.colorScheme.primary
                                },
                            )
                        },
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                                )
                            }
                        },
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_enforce_accessibility_55e838), stringResource(R.string.settings_enforce_accessibility_summary))) {
    if (prefs != null || hasConnectedFramework) {
                        SwitchPreference(
                            title = stringResource(R.string.ui_enforce_accessibility_55e838),
                            summary = stringResource(R.string.settings_enforce_accessibility_summary),
                            checked = accessibilityProtectionEnabled,
                            onCheckedChange = onAccessibilityProtectionToggle,
                            enabled = prefs != null && !accessibilityProtectionPending,
                        )
                    }
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.capability_enhancements))) {
    ArrowPreference(
                        title = stringResource(R.string.capability_enhancements),
                        onClick = { onNavigate(AppRoute.SystemEnhance) },
                        holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.SystemEnhance),
                    )
                }
            }
                    }
        }

        item(key = "section_about_title") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_about_version_title),  appVersionSummary, stringResource(R.string.ui_about_update_title), stringResource(R.string.ui_about_update_checking), stringResource(R.string.ui_about_feedback_title), stringResource(R.string.ui_about_github_star_title), stringResource(R.string.ui_about_github_star_hint), stringResource(R.string.ui_about_bed172))) {
            SmallTitle(stringResource(R.string.ui_about_bed172))
                    }
        }
        item(key = "section_about") {
            if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_about_version_title),  appVersionSummary, stringResource(R.string.ui_about_update_title), stringResource(R.string.ui_about_update_checking), stringResource(R.string.ui_about_feedback_title), stringResource(R.string.ui_about_github_star_title), stringResource(R.string.ui_about_github_star_hint), stringResource(R.string.ui_about_bed172))) {
            SettingsGroupCard {
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_about_version_title),  appVersionSummary)) {
    BasicComponent(
                        title = stringResource(R.string.ui_about_version_title),
                        summary = appVersionSummary,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_about_update_title), stringResource(R.string.ui_about_update_checking))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_about_update_title),
                        summary = if (checkingUpdate) {
                            stringResource(R.string.ui_about_update_checking)
                        } else {
                            null
                        },
                        enabled = !checkingUpdate,
                        onClick = checkForUpdate,
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_about_feedback_title))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_about_feedback_title),
                        onClick = { openUrl("https://github.com/Mangi-11/Eta/issues") },
                    )
                }
                if (settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_about_github_star_title), stringResource(R.string.ui_about_github_star_hint))) {
    ArrowPreference(
                        title = stringResource(R.string.ui_about_github_star_title),
                        summary = stringResource(R.string.ui_about_github_star_hint),
                        onClick = { openUrl("https://github.com/Mangi-11/Eta") },
                    )
                }
            }
                    }
        }
        item(key = "settings_search_empty") {
            if (settingsSearchQuery.isNotBlank() && !settingsRowMatches(settingsSearchQuery, stringResource(R.string.ui_model_provider_e8c7f5),  providerSummary, stringResource(R.string.token_usage_title), stringResource(R.string.token_usage_settings_summary), "token 用量 统计", stringResource(R.string.ui_deep_thinking_enabled_by_default_c032d6), "思考 thinking effort", defaultEffortTitle, defaultEffortUnsupported, stringResource(R.string.settings_startup_conversation), stringResource(R.string.settings_auto_compaction), stringResource(R.string.settings_auto_compaction_summary), stringResource(R.string.conversation_title_settings_title), stringResource(R.string.ui_memory_b55ff5), stringResource(R.string.route_skills), stringResource(R.string.settings_skills_summary), stringResource(R.string.route_plugins), stringResource(R.string.settings_plugins_summary), "插件 连接器 plugin connector", stringResource(R.string.route_mcp_servers), stringResource(R.string.settings_mcp_servers_summary), "mcp 服务", stringResource(R.string.ui_misc_route_subagents), stringResource(R.string.settings_subagents_summary), stringResource(R.string.conversation_dock_characters), stringResource(R.string.settings_characters_summary), stringResource(R.string.route_scheduled_tasks), stringResource(R.string.settings_tools_list), stringResource(R.string.web_tools_settings_title), stringResource(R.string.image_gen_settings_title), stringResource(R.string.settings_virtual_display_title), stringResource(R.string.settings_virtual_display_summary), stringResource(R.string.ui_linux_tool_environment_314d22), stringResource(R.string.appearance_title), stringResource(R.string.appearance_summary), "主题 深色 外观 theme dark", stringResource(R.string.speech_settings_title), "语言 language", stringResource(R.string.settings_keep_screen_on), stringResource(R.string.data_backup_title), "备份 恢复 backup", stringResource(R.string.ui_eta_system_assistant_003e9b), stringResource(R.string.assistant_overlay_settings_title), stringResource(R.string.ui_long_press_the_power_button_1958d0), stringResource(R.string.ui_automatically_set_default_assistant_f86963), stringResource(R.string.settings_auto_default_assistant_summary), stringResource(R.string.ui_long_press_on_the_gesture_bar_triggers_a_circle_to_s_b80117), stringResource(R.string.ui_long_press_with_two_fingers_to_trigger_a_circle_sear_ab597a), stringResource(R.string.ui_permission_health_3048bb), stringResource(R.string.ui_accessibility_enhancement_tools_8fd257), stringResource(R.string.status_enabled), stringResource(R.string.status_disabled), stringResource(R.string.ui_enforce_accessibility_55e838), stringResource(R.string.settings_enforce_accessibility_summary), stringResource(R.string.capability_enhancements), stringResource(R.string.ui_about_version_title), appVersionSummary, stringResource(R.string.ui_about_update_title), stringResource(R.string.ui_about_update_checking), stringResource(R.string.ui_about_feedback_title), stringResource(R.string.ui_about_github_star_title), stringResource(R.string.ui_about_github_star_hint))) {
                Text(
                    text = stringResource(R.string.settings_search_empty),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
                )
            }
        }
    }
}


private fun settingsRowMatches(query: String, vararg labels: String?): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    return labels.any { label -> label != null && label.contains(q, ignoreCase = true) }
}

@Composable
private fun SwitchPref(
    context: Context,
    prefs: SharedPreferences?,
    title: String,
    summary: String? = null,
    key: String,
    history: EnhancementSettingsHistory = remember(context.applicationContext) {
        EnhancementSettingsHistory(context)
    },
    onCommitted: ((Boolean) -> Unit)? = null,
) {
    val enabled = prefs != null
    val default = Prefs.Keys.BOOLEAN_DEFAULTS[key] ?: true
    var checked by remember(prefs, key) {
        mutableStateOf(prefs?.getBoolean(key, default) ?: history.checked(key, default))
    }
    DisposableEffect(prefs, key) {
        val targetPrefs = prefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, changedKey ->
            if (changedKey == key) {
                checked = changedPrefs.getBoolean(key, default)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val onToggle: (Boolean) -> Unit = { value ->
        val targetPrefs = prefs
        if (targetPrefs != null) {
            if (putBooleanSync(targetPrefs, key, value)) {
                checked = value
                history.recordCommittedBoolean(key, value)
                if (key in Prefs.Keys.LOCAL_AGENT_KEYS) {
                    Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
                }
                onCommitted?.invoke(value)
            } else {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    SwitchPreference(
        title = title,
        summary = summary,
        checked = checked,
        onCheckedChange = onToggle,
        enabled = enabled,
    )
}

private fun putBooleanSync(
    prefs: SharedPreferences,
    key: String,
    value: Boolean,
): Boolean =
    runCatching { prefs.edit().putBoolean(key, value).commit() }.getOrDefault(false)

private fun putStringSync(
    prefs: SharedPreferences,
    key: String,
    value: String,
): Boolean =
    runCatching { prefs.edit().putString(key, value).commit() }.getOrDefault(false)

@Composable
private fun PowerAssistantTarget.displayName(): String =
    when (this) {
        PowerAssistantTarget.OEM -> stringResource(R.string.power_assistant_system_default)
        PowerAssistantTarget.GEMINI -> "Gemini"
        PowerAssistantTarget.ETA -> "Eta"
    }

private fun isAgentAccessibilityEnabled(context: Context): Boolean {
    val expected = ComponentName(
        context,
        AgentAccessibilityService::class.java,
    ).flattenToString()
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ).orEmpty()
    return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
}

internal fun AppRoute?.matchesSettingsEntry(entry: AppRoute): Boolean =
    this?.settingsMasterEntry() == entry

private fun AppRoute.settingsMasterEntry(): AppRoute? = when (this) {
    AppRoute.ModelProviders,
    AppRoute.AllInGateway,
    is AppRoute.ModelProviderDetail,
    is AppRoute.ModelProviderNew,
    is AppRoute.ModelEditor,
    AppRoute.CommunityCatalog,
    is AppRoute.CommunityCatalogProvider,
    -> AppRoute.ModelProviders

    AppRoute.ConversationTitleSettings -> AppRoute.ConversationTitleSettings
    AppRoute.Memory -> AppRoute.Memory
    AppRoute.TokenUsage -> AppRoute.TokenUsage
    AppRoute.Plugins, is AppRoute.PluginDetail, is AppRoute.PluginPanel -> AppRoute.Plugins
    AppRoute.PromptPurge -> AppRoute.PromptPurge
    AppRoute.Skills -> AppRoute.Skills

    AppRoute.McpServers,
    is AppRoute.McpServerDetail,
    AppRoute.McpServerHost,
    AppRoute.McpServerCalls,
    -> AppRoute.McpServers

    AppRoute.Subagents -> AppRoute.Subagents

    AppRoute.Characters,
    is AppRoute.CharacterDetail,
    is AppRoute.CharacterEditor,
    AppRoute.CharacterPersona,
    is AppRoute.CharacterMemory,
    -> AppRoute.Characters

    AppRoute.ScheduledTasks,
    is AppRoute.ScheduledTaskDetail,
    is AppRoute.ScheduledTaskEditor,
    -> AppRoute.ScheduledTasks

    AppRoute.Tools -> AppRoute.Tools
    AppRoute.WebToolsSettings -> AppRoute.WebToolsSettings

    AppRoute.ImageGenSettings,
    AppRoute.ImageGenGallery,
    -> AppRoute.ImageGenSettings

    AppRoute.LinuxEnvironment,
    AppRoute.LocalMagpie,
    AppRoute.SharedFolders,
    is AppRoute.LinuxFiles,
    -> AppRoute.LinuxEnvironment

    AppRoute.AppearanceSettings -> AppRoute.AppearanceSettings

    AppRoute.SpeechSettings,
    AppRoute.SpeechRecognition,
    AppRoute.SpeechSynthesis,
    AppRoute.SpeechOss,
    -> AppRoute.SpeechSettings

    AppRoute.DataBackup -> AppRoute.DataBackup
    AppRoute.AssistantOverlaySettings -> AppRoute.AssistantOverlaySettings
    AppRoute.Permissions -> AppRoute.Permissions
    AppRoute.CredentialVault -> AppRoute.CredentialVault
    AppRoute.SystemEnhance -> AppRoute.SystemEnhance

    AppRoute.Home,
    is AppRoute.Browser,
    AppRoute.Terminal,
    AppRoute.Workspace,
    AppRoute.Settings,
    -> null
}
