package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.ui.components.chat.shell.FlatCircleIconButton
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette

@Composable
internal fun FlatSettingsTopBar(
    title: String,
    onBack: () -> Unit,
    trailingButton: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val safeInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(safeInsets)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .heightIn(min = 44.dp),
    ) {
        FlatCircleIconButton(
            onClick = onBack,
            size = 38.dp,
            palette = palette,
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = null,
                modifier = Modifier.padding(9.dp),
                tint = palette.textPrimary,
            )
        }
        Text(
            text = title,
            style = MiuixTheme.textStyles.title3.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 52.dp),
        )
        if (trailingButton != null) {
            Box(modifier = Modifier.align(Alignment.CenterEnd), contentAlignment = Alignment.Center) { trailingButton() }
        } else {
            Spacer(modifier = Modifier.width(38.dp).align(Alignment.CenterEnd))
        }
    }
}

@Composable
internal fun FlatSettingsSectionHeader(title: String, modifier: Modifier = Modifier) {
    val palette = rememberFlatChatPalette()
    Text(
        text = title,
        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
        color = palette.textSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 14.dp, bottom = 8.dp),
    )
}

@Composable
internal fun FlatSettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = rememberFlatChatPalette()
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(palette.surfaceElevated, shape)
            .border(0.5.dp, palette.borderSubtle, shape),
        content = content,
    )
}
