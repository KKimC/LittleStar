package com.example.littlestar.core.design.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.example.littlestar.domain.model.AppTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColorScheme = lightColorScheme(
    primary = SageGreen,
    onPrimary = Surface,
    primaryContainer = SageGreenContainer,
    onPrimaryContainer = TextPrimary,
    secondary = SageGreenMuted,
    onSecondary = Surface,
    secondaryContainer = SageGreenContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = Color(0xFF86501E),
    onTertiary = Surface,
    tertiaryContainer = Color(0xFFFFE7BF),
    onTertiaryContainer = Color(0xFF673C14),
    background = Ivory,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceVariantSoft,
    onSurfaceVariant = TextSecondary,
    outline = OutlineSoft,
    outlineVariant = Color(0xFFDFE5DD),
    surfaceContainer = Color(0xFFF0F3ED),
    surfaceContainerHigh = Surface,
    surfaceContainerHighest = SurfaceVariantSoft,
    surfaceTint = SageGreen,
)

private val DarkColorScheme = darkColorScheme(
    primary = SageGreenDark,
    onPrimary = Color(0xFF073B2F),
    primaryContainer = Color(0xFF254F43),
    onPrimaryContainer = Color(0xFFD3F5E7),
    secondary = Color(0xFFB4D2C5),
    onSecondary = Color(0xFF1C362F),
    secondaryContainer = Color(0xFF30483F),
    onSecondaryContainer = Color(0xFFE0F5EB),
    tertiary = PianoGold,
    onTertiary = Color(0xFF432D10),
    tertiaryContainer = Color(0xFF523D20),
    onTertiaryContainer = Color(0xFFFFE5BA),
    background = IvoryDark,
    onBackground = Color(0xFFE8F2EB),
    surface = Color(0xFF192925),
    onSurface = Color(0xFFE8F2EB),
    surfaceVariant = Color(0xFF263832),
    onSurfaceVariant = Color(0xFFB6C8C0),
    outline = Color(0xFF93A59D),
    outlineVariant = Color(0xFF344A42),
    surfaceContainer = Color(0xFF1F302B),
    surfaceContainerHigh = Color(0xFF273B34),
    surfaceContainerHighest = Color(0xFF30443D),
    surfaceTint = SageGreenDark,
)

@Composable
fun PianoFlowTheme(theme: AppTheme = AppTheme.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (theme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = Shapes,
        content = content,
    )
}
