package io.github.mangi.eta.ui.screens.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.R
import io.github.mangi.eta.allin.AllInGatewayController
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val AllInRunningIndicatorGreen = Color(0xFF22C55E)

@Composable
internal fun AllInGatewayScreen(
    context: Context,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(AllInGatewayController.isEnabled(appContext)) }
    var running by remember { mutableStateOf(AllInGatewayController.isRunning()) }
    var busy by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var providerState by remember { mutableStateOf(AllInGatewayController.ProviderLinkState()) }
    var port by remember { mutableStateOf(AllInGatewayController.currentPort(appContext)) }
    val baseUrl = remember(port) { "http://127.0.0.1:$port/v1" }

    fun refresh() {
        enabled = AllInGatewayController.isEnabled(appContext)
        running = AllInGatewayController.isRunning()
        port = AllInGatewayController.currentPort(appContext)
    }

    fun refreshProviderState() {
        scope.launch {
            AllInGatewayController.refreshProviderEndpoint(appContext)
            providerState = AllInGatewayController.providerLinkState()
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        refreshProviderState()
    }
    // 开启后网关需要一点时间拉起前台服务，期间轮询运行态，让「进入 AllIn 面板」入口及时可用。
    LaunchedEffect(enabled) {
        if (enabled && !running) {
            repeat(20) {
                kotlinx.coroutines.delay(500)
                if (AllInGatewayController.isRunning()) {
                    running = true
                    port = AllInGatewayController.currentPort(appContext)
                    return@LaunchedEffect
                }
            }
        }
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        refreshProviderState()
        onPauseOrDispose { }
    }

    fun connectOrSyncProvider() {
        if (syncing) return
        syncing = true
        statusMessage = null
        scope.launch {
            try {
                val result = AllInGatewayController.ensureLocalProviderAndSync(appContext)
                statusMessage = when {
                    !result.syncAttempted -> context.getString(R.string.allin_msg_provider_created_offline)
                    result.syncError -> context.getString(R.string.allin_msg_provider_sync_failed)
                    else -> context.getString(R.string.allin_msg_provider_synced, result.syncedModels)
                }
                providerState = AllInGatewayController.providerLinkState()
            } catch (t: Throwable) {
                statusMessage = context.getString(R.string.allin_msg_provider_sync_failed)
            } finally {
                syncing = false
            }
        }
    }

    val subtitle = stringResource(R.string.allin_version_title) + " " + AllInGatewayController.EMBEDDED_VERSION
    val statusLine = when {
        busy -> stringResource(R.string.allin_status_switching)
        !enabled -> stringResource(R.string.allin_status_disabled)
        running -> stringResource(R.string.allin_status_running, port)
        else -> stringResource(R.string.allin_status_enabled_not_running)
    }
    val actionText = if (enabled) {
        stringResource(R.string.allin_action_disable)
    } else {
        stringResource(R.string.allin_action_enable)
    }

    ScaffoldPage(
        title = stringResource(R.string.allin_gateway_title),
        onBack = onBack,
    ) {
        item(key = "status-card") {
            AllInStatusCard(
                subtitle = subtitle,
                statusText = statusLine,
                running = enabled,
                busy = busy,
                message = statusMessage,
                actionText = actionText,
                actionEmphasized = !enabled,
                actionEnabled = !busy,
                onAction = {
                    val next = !enabled
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                AllInGatewayController.setEnabled(appContext, next)
                            }
                            enabled = next
                            running = AllInGatewayController.isRunning()
                            port = AllInGatewayController.currentPort(appContext)
                            AllInGatewayController.refreshProviderEndpoint(appContext)
                            providerState = AllInGatewayController.providerLinkState()
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }

        item(key = "manage-title") {
            SmallTitle(stringResource(R.string.magpie_group_manage))
        }
        item(key = "manage-card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                val panelEnabled = enabled && running && !busy
                ArrowPreference(
                    title = stringResource(R.string.allin_gateway_open_panel),
                    summary = if (panelEnabled) {
                        stringResource(R.string.allin_gateway_open_panel_summary)
                    } else {
                        stringResource(R.string.allin_gateway_open_panel_requires_gateway)
                    },
                    enabled = panelEnabled,
                    onClick = { AllInGatewayController.openPanel(context) },
                )
                val providerSummary = when {
                    !providerState.linked -> stringResource(R.string.allin_provider_link_summary_unlinked)
                    !providerState.enabled -> stringResource(
                        R.string.allin_provider_link_summary_disabled,
                        providerState.modelCount,
                    )
                    else -> stringResource(
                        R.string.allin_provider_link_summary_linked,
                        providerState.modelCount,
                    )
                }
                BasicComponent(
                    title = stringResource(R.string.allin_provider_link_title),
                    summary = providerSummary,
                    enabled = !syncing,
                    onClick = {
                        if (providerState.linked) {
                            onNavigate(AppRoute.ModelProviderDetail(AllInGatewayController.LOCAL_PROVIDER_ID))
                        } else {
                            connectOrSyncProvider()
                        }
                    },
                    endActions = {
                        TextButton(
                            text = when {
                                syncing -> stringResource(R.string.allin_provider_syncing)
                                providerState.linked -> stringResource(R.string.allin_provider_action_sync)
                                else -> stringResource(R.string.allin_provider_action_connect)
                            },
                            enabled = !syncing,
                            minWidth = 0.dp,
                            minHeight = 32.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = { connectOrSyncProvider() },
                        )
                    },
                )
            }
        }

        item(key = "maintenance-title") {
            SmallTitle(stringResource(R.string.magpie_group_maintenance))
        }
        item(key = "maintenance-card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                val copiedText = stringResource(R.string.magpie_copied)
                BasicComponent(
                    title = stringResource(R.string.magpie_gateway_url_title),
                    summary = baseUrl,
                    endActions = {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy),
                            contentDescription = null,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    },
                    onClick = {
                        val clip = ClipData.newPlainText("AllIn Gateway", baseUrl)
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                        Toast.makeText(appContext, copiedText, Toast.LENGTH_SHORT).show()
                    },
                )
                BasicComponent(
                    title = stringResource(R.string.allin_version_title),
                    summary = AllInGatewayController.EMBEDDED_VERSION,
                )
            }
        }
    }
}

@Composable
private fun AllInStatusCard(
    subtitle: String,
    statusText: String,
    running: Boolean,
    busy: Boolean,
    message: String?,
    actionText: String,
    actionEmphasized: Boolean,
    actionEnabled: Boolean,
    onAction: () -> Unit,
) {
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(top = 8.dp, bottom = 12.dp),
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_allin),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.allin_gateway_title),
                        style = MiuixTheme.textStyles.headline1,
                    )
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (busy) {
                    InfiniteProgressIndicator(size = 16.dp)
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (running) AllInRunningIndicatorGreen
                                else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
                            ),
                    )
                }
                Text(
                    text = statusText,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f),
                )
            }
            message?.let {
                Text(
                    text = it,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            TextButton(
                text = actionText,
                enabled = actionEnabled,
                onClick = onAction,
                modifier = Modifier.fillMaxWidth(),
                colors = if (actionEmphasized) {
                    ButtonDefaults.textButtonColorsPrimary()
                } else {
                    ButtonDefaults.textButtonColors()
                },
            )
        }
    }
}
