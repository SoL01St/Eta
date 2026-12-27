package io.github.mangi.eta.ui.screens.credentials

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.CredentialKind
import io.github.mangi.eta.data.model.VaultAuditEntry
import io.github.mangi.eta.data.model.VaultCredential
import io.github.mangi.eta.data.repository.CredentialVerifier
import io.github.mangi.eta.data.repository.CredentialVaultProvider
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SecretVisibilityToggleButton
import io.github.mangi.eta.ui.components.SecureTextField
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.glassOverlayTextFieldColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 安全凭据库页面。
 *
 * 界面只显示掩码，没有任何回显明文的入口；可做的操作只有新增、替换与撤销。
 */
@Composable
internal fun CredentialVaultScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val vault = remember { CredentialVaultProvider.get(context) }
    val verifier = remember { CredentialVerifier(vault) }
    var verifyingId by remember { mutableStateOf<String?>(null) }
    var verifyResult by remember { mutableStateOf<CredentialVerifier.Result?>(null) }

    var credentials by remember { mutableStateOf(emptyList<VaultCredential>()) }
    var auditEntries by remember { mutableStateOf(emptyList<VaultAuditEntry>()) }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<VaultCredential?>(null) }
    var pendingRevoke by remember { mutableStateOf<VaultCredential?>(null) }
    var working by remember { mutableStateOf(false) }

    val labelState = remember { TextFieldState() }
    val secretState = remember { TextFieldState() }
    val hostState = remember { TextFieldState() }
    val scopeState = remember { TextFieldState() }
    var secretVisible by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(CredentialKind.GITHUB) }
    var error by remember { mutableStateOf<String?>(null) }

    val reload: () -> Unit = {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { vault.list() }
            val audit = withContext(Dispatchers.IO) { vault.auditTrail(30) }
            credentials = loaded
            auditEntries = audit
        }
    }

    androidx.compose.runtime.LaunchedEffect(Unit) { reload() }

    val resetForm: () -> Unit = {
        labelState.clearText()
        secretState.clearText()
        hostState.clearText()
        scopeState.clearText()
        secretVisible = false
        kind = CredentialKind.GITHUB
        error = null
    }

    val openEditor: (VaultCredential?) -> Unit = { target ->
        editing = target
        resetForm()
        if (target != null) {
            labelState.setTextCompat(target.label)
            hostState.setTextCompat(target.host)
            scopeState.setTextCompat(target.scope)
            kind = target.kind
        }
        showEditor = true
    }

    val confirmSave: () -> Unit = {
        val label = labelState.text.toString().trim()
        val secret = secretState.text.toString().trim()
        val host = hostState.text.toString().trim()
        val repoScope = scopeState.text.toString().trim()
        error = when {
            secret.isBlank() && editing == null -> resources.getString(R.string.vault_secret_hint)
            host.isBlank() -> resources.getString(R.string.vault_host_hint)
            else -> null
        }
        if (error == null) {
            scope.launch {
                working = true
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        vault.upsert(
                            id = editing?.id.orEmpty(),
                            label = label.ifBlank { host },
                            kind = kind,
                            host = host,
                            scope = repoScope,
                            secret = secret,
                        )
                    }
                }
                working = false
                result.onSuccess {
                    showEditor = false
                    resetForm()
                    Toast.makeText(context, R.string.vault_saved, Toast.LENGTH_SHORT).show()
                    reload()
                }.onFailure { failure ->
                    error = failure.message ?: resources.getString(R.string.vault_err_secret_save_failed)
                }
            }
        }
    }

    ScaffoldPage(
        title = stringResource(R.string.vault_route_title),
        onBack = onBack,
        actions = {
            TopBarActionButton(
                icon = MiuixIcons.Symbol.Add,
                contentDescription = stringResource(R.string.vault_add_title),
                onClick = { openEditor(null) },
            )
        },
        overlay = {
            GlassDialog(
                show = showEditor,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(
                    if (editing == null) R.string.vault_add_title else R.string.vault_edit_title,
                ),
                onDismissRequest = { if (!working) showEditor = false },
            ) {
                Column(modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        GlassTextField(
                            state = labelState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            label = stringResource(R.string.vault_label_hint),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SecureTextField(
                            state = secretState,
                            label = editing?.let { stringResource(R.string.vault_secret_saved_label, it.maskedSecret) }
                                ?: stringResource(R.string.vault_secret_hint),
                            visible = secretVisible,
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                SecretVisibilityToggleButton(
                                    visible = secretVisible,
                                    onToggle = { secretVisible = !secretVisible },
                                )
                            },
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.vault_kind_title),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                CredentialKind.entries.forEach { option ->
                                    val selected = kind == option
                                    TextButton(
                                        text = stringResource(
                                            when (option) {
                                                CredentialKind.GITHUB -> R.string.vault_kind_github
                                                CredentialKind.GITLAB -> R.string.vault_kind_gitlab
                                                CredentialKind.GENERIC -> R.string.vault_kind_generic
                                            },
                                        ),
                                        onClick = {
                                            kind = option
                                            when (option) {
                                                CredentialKind.GITHUB -> hostState.setTextCompat("github.com")
                                                CredentialKind.GITLAB -> hostState.setTextCompat("gitlab.com")
                                                CredentialKind.GENERIC -> {
                                                    val currentHost = hostState.text.toString().trim()
                                                    if (currentHost.isBlank() || currentHost == "github.com" || currentHost == "gitlab.com") {
                                                        hostState.clearText()
                                                    }
                                                }
                                            }
                                        },
                                        colors = if (selected) {
                                            ButtonDefaults.textButtonColorsPrimary()
                                        } else {
                                            ButtonDefaults.textButtonColors()
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        GlassTextField(
                            state = hostState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            label = stringResource(R.string.vault_host_hint),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        GlassTextField(
                            state = scopeState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            label = stringResource(R.string.vault_scope_hint),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FooterHint(text = stringResource(R.string.vault_scope_summary))
                        error?.let { message ->
                            Text(
                                text = message,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    ) {
                        TextButton(
                            text = stringResource(R.string.vault_cancel),
                            onClick = { showEditor = false },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.vault_save),
                            onClick = confirmSave,
                            enabled = !working,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            GlassDialog(
                show = verifyResult != null,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.vault_verify_result_title),
                onDismissRequest = { verifyResult = null },
            ) {
                val result = verifyResult
                if (result != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = result.summary,
                            style = MiuixTheme.textStyles.body1,
                            color = if (result.valid) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error,
                        )
                        result.scopes?.let {
                            Text(
                                text = "权限范围：" + it,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        result.detail?.let {
                            Text(
                                text = it,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                text = stringResource(R.string.vault_cancel),
                                onClick = { verifyResult = null },
                            )
                        }
                    }
                }
            }

            GlassDialog(
                show = pendingRevoke != null,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.vault_confirm_revoke_title),
                onDismissRequest = { pendingRevoke = null },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.vault_confirm_revoke_summary),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TextButton(
                            text = stringResource(R.string.vault_cancel),
                            onClick = { pendingRevoke = null },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.vault_confirm),
                            onClick = {
                                val target = pendingRevoke
                                pendingRevoke = null
                                if (target != null) {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { vault.revoke(target.id) }
                                        Toast.makeText(
                                            context,
                                            R.string.vault_revoked_toast,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        reload()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
    ) {
        item(key = "credentials") {
            SmallTitle(stringResource(R.string.vault_settings_entry_title))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (credentials.isEmpty()) {
                    ListEmptyState(
                        title = stringResource(R.string.vault_empty_title),
                        summary = stringResource(R.string.vault_empty_summary),
                        icon = MiuixIcons.Symbol.MoreConnections,
                        action = {
                            TextButton(
                                text = stringResource(R.string.vault_add_title),
                                onClick = { openEditor(null) },
                            )
                        },
                    )
                } else {
                    credentials.forEach { credential ->
                        ArrowPreference(
                            title = credential.label,
                            summary = buildString {
                                append(credential.maskedSecret)
                                append(" · ")
                                append(credential.host)
                                if (credential.scope.isNotBlank()) {
                                    append(" · ")
                                    append(credential.scope)
                                }
                            },
                            onClick = { openEditor(credential) },
                            endActions = {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        text = stringResource(
                                            if (verifyingId == credential.id) R.string.vault_verifying else R.string.vault_verify_button,
                                        ),
                                        onClick = {
                                            if (verifyingId != null) return@TextButton
                                            verifyingId = credential.id
                                            scope.launch {
                                                val result = verifier.verify(credential)
                                                verifyingId = null
                                                verifyResult = result
                                            }
                                        },
                                        minWidth = 0.dp,
                                        minHeight = 32.dp,
                                    )
                                    TextButton(
                                        text = stringResource(R.string.vault_delete),
                                        onClick = { pendingRevoke = credential },
                                        minWidth = 0.dp,
                                        minHeight = 32.dp,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }

        item(key = "audit") {
            SmallTitle(stringResource(R.string.vault_audit_title))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (auditEntries.isEmpty()) {
                    BasicComponent(
                        title = stringResource(R.string.vault_audit_empty),
                    )
                } else {
                    auditEntries.forEach { entry ->
                        BasicComponent(
                            title = stringResource(
                                R.string.vault_audit_entry,
                                entry.credentialLabel,
                                entry.timestamp.asAuditTime(),
                            ),
                            summary = buildString {
                                append(
                                    if (entry.success) {
                                        stringResource(R.string.vault_audit_success)
                                    } else {
                                        stringResource(R.string.vault_audit_failed)
                                    },
                                )
                                if (entry.repository.isNotBlank()) {
                                    append(" · ")
                                    append(stringResource(R.string.vault_audit_repository, entry.repository))
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 审计时间戳的简短展示。 */
private fun Long.asAuditTime(): String {
    val calendar = java.util.Calendar.getInstance()
    calendar.timeInMillis = this
    return String.format(
        java.util.Locale.getDefault(),
        "%02d-%02d %02d:%02d",
        calendar.get(java.util.Calendar.MONTH) + 1,
        calendar.get(java.util.Calendar.DAY_OF_MONTH),
        calendar.get(java.util.Calendar.HOUR_OF_DAY),
        calendar.get(java.util.Calendar.MINUTE),
    )
}

/** TextFieldState 的便捷写入。 */
private fun TextFieldState.setTextCompat(value: String) {
    edit { replace(0, length, value) }
}
