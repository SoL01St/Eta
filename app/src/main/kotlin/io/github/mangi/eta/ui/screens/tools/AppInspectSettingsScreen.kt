package io.github.mangi.eta.ui.screens.tools

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.inspect.AppInspectAppFilter
import io.github.mangi.eta.agent.inspect.AppInspectAppPickerModel
import io.github.mangi.eta.agent.inspect.AppInspectCalibrationProbe
import io.github.mangi.eta.agent.inspect.AppInspectConfig
import io.github.mangi.eta.agent.inspect.AppInspectPreferences
import io.github.mangi.eta.agent.inspect.AppInspectTier
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用透视（App Inspector）设置页：总开关、标准/高级档位、隐私开关与放行名单。
 * 安全边界：默认关闭、默认禁止所有应用；只有放行名单里的包才能被读取；
 * 高级模式必须明确确认风险后才生效；密码框与敏感字段始终隐藏（标准模式锁定）。
 */
@Composable
internal fun AppInspectSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { AppInspectPreferences.preferences(context) }
    var config by remember { mutableStateOf(AppInspectConfig.fromPreferences(prefs)) }
    var showAdvancedConfirm by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val rootGranted = remember { runCatching { RootAccess.isGranted }.getOrDefault(false) }

    fun save(updated: AppInspectConfig) {
        config = updated
        AppInspectConfig.saveToPreferences(prefs, updated)
    }

    val advanced = config.effectiveTier == AppInspectTier.ADVANCED

    ScaffoldPage(
        title = stringResource(R.string.app_inspect_settings_title),
        onBack = onBack,
        overlay = {
            GlassDialog(
                show = showAdvancedConfirm,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.app_inspect_tier_advanced_title),
                summary = stringResource(R.string.app_inspect_tier_advanced_summary),
                onDismissRequest = { showAdvancedConfirm = false },
                onDismissFinished = {},
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.app_inspect_advanced_badge_confirm),
                    destructive = true,
                    onCancel = { showAdvancedConfirm = false },
                    onConfirm = {
                        showAdvancedConfirm = false
                        save(config.copy(tier = AppInspectTier.ADVANCED, advancedRiskAccepted = true))
                    },
                )
            }
        },
    ) {
        if (!rootGranted) {
            item(key = "inspect_root_notice") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.app_inspect_root_missing_notice),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
        item(key = "inspect_enable") {
            Column {
                SmallTitle(stringResource(R.string.app_inspect_group_enable_mode))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.app_inspect_enable_title),
                        summary = stringResource(R.string.app_inspect_enable_summary),
                        checked = config.enabled,
                        enabled = rootGranted,
                        onCheckedChange = { enabled -> save(config.copy(enabled = enabled)) },
                    )
                    val backdrop = currentGlassOverlayBackdrop()
                    val tierItems = listOf(
                        stringResource(R.string.app_inspect_tier_standard_title),
                        stringResource(R.string.app_inspect_tier_advanced_title),
                    )
                    GlassDropdownPreference(
                        title = stringResource(R.string.app_inspect_override_tier_label),
                        items = tierItems,
                        selectedIndex = if (config.tier == AppInspectTier.ADVANCED) 1 else 0,
                        backdrop = backdrop,
                        onSelectedIndexChange = { index ->
                            if (index == 1 && !config.advancedRiskAccepted) {
                                showAdvancedConfirm = true
                            } else if (index == 0) {
                                save(
                                    config.copy(
                                        tier = AppInspectTier.STANDARD,
                                        allowSecureWindow = false,
                                    ),
                                )
                            } else {
                                save(config.copy(tier = AppInspectTier.ADVANCED))
                            }
                        },
                    )
                }
            }
        }
        item(key = "inspect_privacy") {
            Column {
                SmallTitle(stringResource(R.string.app_inspect_group_privacy))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.app_inspect_redact_sensitive_title),
                        summary = stringResource(
                            if (advanced) {
                                R.string.app_inspect_redact_sensitive_summary_adv
                            } else {
                                R.string.app_inspect_redact_sensitive_summary_std
                            },
                        ),
                        checked = config.effectiveRedactSensitiveFields,
                        enabled = advanced,
                        onCheckedChange = { value ->
                            save(config.copy(redactSensitiveFields = value))
                        },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.app_inspect_allow_secure_title),
                        summary = stringResource(
                            if (advanced) {
                                R.string.app_inspect_allow_secure_summary_adv
                            } else {
                                R.string.app_inspect_allow_secure_summary_std
                            },
                        ),
                        checked = config.effectiveAllowSecureWindow,
                        enabled = advanced,
                        onCheckedChange = { value ->
                            save(config.copy(allowSecureWindow = value))
                        },
                    )
                }
            }
        }
        item(key = "inspect_allowlist") {
            Column {
                SmallTitle(stringResource(R.string.app_inspect_group_allowlist))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.app_inspect_allowlist_label),
                        summary = if (config.allowedPackages.isEmpty()) {
                            stringResource(R.string.app_inspect_allowlist_none)
                        } else {
                            stringResource(R.string.app_inspect_allowlist_count, config.allowedPackages.size)
                        },
                        modifier = Modifier.clickable { showPicker = true },
                    )
                }
            }
        }
        item(key = "inspect_maintenance") {
            Column {
                SmallTitle(stringResource(R.string.app_inspect_group_maintenance))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.app_inspect_calibration_summary),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }

    if (showPicker) {
        AppInspectAllowlistPickerDialog(
            context = context,
            selected = config.allowedPackages,
            onDismiss = { showPicker = false },
            onConfirm = { packages ->
                showPicker = false
                save(config.copy(allowedPackages = packages))
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppInspectAllowlistPickerDialog(
    context: android.content.Context,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var working by remember { mutableStateOf(selected) }
    var apps by remember { mutableStateOf<List<AppInspectLoadedApp>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf(AppInspectAppFilter.ALL) }
    val queryState = rememberTextFieldState("")
    val query = queryState.text.toString()
    val colors = MiuixTheme.colorScheme

    LaunchedEffect(Unit) {
        val loaded = AppInspectInstalledAppsLoader.load(context, selected).getOrNull().orEmpty()
        val entries = AppInspectAppPickerModel.normalizeEntries(loaded.map { it.entry }, selected)
        val iconByPackage = loaded.associate { it.entry.packageName to it.icon }
        apps = entries.map { entry -> AppInspectLoadedApp(entry, iconByPackage[entry.packageName]) }
        loading = false
    }

    val iconByPackage = remember(apps) { apps.associate { it.entry.packageName to it.icon } }
    val entries = remember(apps) { apps.map { it.entry } }
    val filtered = remember(entries, query, filter, working) {
        AppInspectAppPickerModel.filterEntries(entries, query, filter, working)
    }
    val visiblePackages = filtered.map { it.packageName }
    val allVisibleSelected = visiblePackages.isNotEmpty() && visiblePackages.all { it in working }

    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = stringResource(R.string.app_inspect_picker_title),
        summary = stringResource(R.string.app_inspect_allowlist_picker_hint),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            GlassTextField(
                state = queryState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = stringResource(R.string.app_inspect_picker_search_hint),
                useLabelAsPlaceholder = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    ChoiceChip(
                        text = stringResource(R.string.app_inspect_picker_filter_all),
                        selected = filter == AppInspectAppFilter.ALL,
                        onClick = { filter = AppInspectAppFilter.ALL },
                        contentPaddingHorizontal = 8.dp,
                        contentPaddingVertical = 6.dp,
                    )
                    ChoiceChip(
                        text = stringResource(R.string.app_inspect_picker_filter_user),
                        selected = filter == AppInspectAppFilter.USER,
                        onClick = { filter = AppInspectAppFilter.USER },
                        contentPaddingHorizontal = 8.dp,
                        contentPaddingVertical = 6.dp,
                    )
                    ChoiceChip(
                        text = stringResource(R.string.app_inspect_picker_filter_system),
                        selected = filter == AppInspectAppFilter.SYSTEM,
                        onClick = { filter = AppInspectAppFilter.SYSTEM },
                        contentPaddingHorizontal = 8.dp,
                        contentPaddingVertical = 6.dp,
                    )
                    ChoiceChip(
                        text = stringResource(R.string.app_inspect_picker_filter_selected),
                        selected = filter == AppInspectAppFilter.SELECTED,
                        onClick = { filter = AppInspectAppFilter.SELECTED },
                        contentPaddingHorizontal = 8.dp,
                        contentPaddingVertical = 6.dp,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.app_inspect_picker_selected_count,
                        working.size,
                        filtered.size,
                    ),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(
                        if (allVisibleSelected) {
                            R.string.app_inspect_picker_deselect_all
                        } else {
                            R.string.app_inspect_picker_select_all
                        },
                    ),
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = visiblePackages.isNotEmpty()) {
                            working = if (allVisibleSelected) {
                                AppInspectAppPickerModel.clearVisible(working, visiblePackages)
                            } else {
                                AppInspectAppPickerModel.selectAllVisible(working, visiblePackages)
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .padding(top = 4.dp),
            ) {
                when {
                    loading -> item(key = "loading") {
                        Text(
                            text = stringResource(R.string.app_inspect_picker_loading),
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                        )
                    }
                    filtered.isEmpty() -> item(key = "empty") {
                        Text(
                            text = stringResource(R.string.app_inspect_picker_empty),
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                        )
                    }
                    else -> items(filtered, key = { it.packageName }) { entry ->
                        val checked = entry.packageName in working
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    working = AppInspectAppPickerModel.toggle(working, entry.packageName)
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            InspectAppIcon(iconByPackage[entry.packageName])
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.label,
                                    style = MiuixTheme.textStyles.body2,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = entry.packageName,
                                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                                    color = colors.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (entry.isSystem) {
                                Text(
                                    text = stringResource(R.string.app_inspect_picker_system_badge),
                                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.sp),
                                    color = colors.onSurfaceVariantSummary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(colors.surfaceContainerHigh)
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                            if (checked) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = colors.primary,
                                )
                            }
                        }
                    }
                }
            }
            DialogActions(
                confirmText = stringResource(R.string.app_inspect_picker_confirm_count, working.size),
                onCancel = onDismiss,
                onConfirm = { onConfirm(working) },
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun InspectAppIcon(bitmap: Bitmap?) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
        )
    } else {
        Spacer(Modifier.size(32.dp))
    }
}
