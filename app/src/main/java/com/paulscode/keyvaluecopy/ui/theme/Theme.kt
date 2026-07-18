package com.paulscode.keyvaluecopy.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Bioluminescent dark scheme. The app is always dark to match the service — the
 * green accent is the whole identity, so we don't offer a light variant.
 */
private val KvcColors = darkColorScheme(
    primary = Neon,
    onPrimary = BgDeep,
    primaryContainer = NeonDim,
    onPrimaryContainer = BgDeep,
    secondary = NeonTeal,
    onSecondary = BgDeep,
    tertiary = NeonBright,
    onTertiary = BgDeep,
    background = BgPrimary,
    onBackground = TextPrimary,
    surface = BgCard,
    onSurface = TextPrimary,
    surfaceVariant = BgInput,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = BgModal,
    surfaceContainerHigh = BgCardHover,
    outline = TextDim,
    outlineVariant = BgCardHover,
    error = Danger,
    onError = TextWhite,
    errorContainer = DangerDim,
    inverseSurface = TextPrimary,
    inverseOnSurface = BgDeep,
    scrim = Color(0xCC000000),
)

@Composable
fun KeyValueCopyTheme(
    // Parameter kept for API familiarity, but the app is dark regardless.
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars =
                KvcColors.background.luminance() > 0.5f
        }
    }
    MaterialTheme(colorScheme = KvcColors, content = content)
}
