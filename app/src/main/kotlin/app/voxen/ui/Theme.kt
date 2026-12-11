package app.voxen.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** iOS-inspired palette, tuned past it: calmer backgrounds, one confident accent. */
data class VoxPalette(
    val background: Color,
    val card: Color,
    val accent: Color,
    val text: Color,
    val textMuted: Color,
    val danger: Color,
    val success: Color,
    val border: Color,
)

private val Light = VoxPalette(
    background = Color(0xFFF2F2F7),
    card = Color.White,
    accent = Color(0xFF0A84FF),
    text = Color(0xFF101014),
    textMuted = Color(0xFF8E8E93),
    danger = Color(0xFFFF3B30),
    success = Color(0xFF30D158),
    border = Color(0xFFE3E3E8),
)

private val Dark = VoxPalette(
    background = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    accent = Color(0xFF0A84FF),
    text = Color(0xFFF2F2F7),
    textMuted = Color(0xFF98989F),
    danger = Color(0xFFFF453A),
    success = Color(0xFF30D158),
    border = Color(0xFF2C2C2E),
)

val LocalVox = staticCompositionLocalOf { Light }

@Composable
fun vox(): VoxPalette = LocalVox.current

@Composable
fun VoxenTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val p = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(
        primary = p.accent, background = p.background, surface = p.card,
        onBackground = p.text, onSurface = p.text, error = p.danger,
        surfaceVariant = p.card, onSurfaceVariant = p.textMuted,
        secondaryContainer = p.accent.copy(alpha = 0.18f), onSecondaryContainer = p.text,
        outlineVariant = p.border,
    ) else lightColorScheme(
        primary = p.accent, background = p.background, surface = p.card,
        onBackground = p.text, onSurface = p.text, error = p.danger,
        surfaceVariant = p.card, onSurfaceVariant = p.textMuted,
        secondaryContainer = p.accent.copy(alpha = 0.12f), onSecondaryContainer = p.text,
        outlineVariant = p.border,
    )
    CompositionLocalProvider(LocalVox provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
