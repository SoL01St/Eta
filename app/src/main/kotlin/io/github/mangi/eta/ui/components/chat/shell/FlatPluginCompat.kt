package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Immutable
internal data class FlatChatPalette(
    val isDark: Boolean,
    val pageBackground: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val borderSubtle: Color,
    val shadowColor: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentBackground: Color,
    val accentForeground: Color,
    val disabledBackground: Color,
    val disabledForeground: Color,
)

@Composable
internal fun rememberFlatChatPalette(): FlatChatPalette {
    val c = MiuixTheme.colorScheme
    val dark = c.background.luminance() < 0.5f
    return FlatChatPalette(
        isDark = dark,
        pageBackground = c.background,
        surfaceElevated = c.surfaceContainer,
        surfaceMuted = c.surfaceVariant,
        borderSubtle = c.dividerLine.copy(alpha = 0.55f),
        shadowColor = Color.Black.copy(alpha = 0.08f),
        textPrimary = c.onSurface,
        textSecondary = c.onSurfaceVariantSummary,
        accentBackground = c.primary,
        accentForeground = c.onPrimary,
        disabledBackground = c.onSurface.copy(alpha = 0.08f),
        disabledForeground = c.onSurface.copy(alpha = 0.35f),
    )
}

@Composable
internal fun FlatCircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = 38.dp,
    contentDescription: String? = null,
    palette: FlatChatPalette = rememberFlatChatPalette(),
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(palette.surfaceMuted)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}
