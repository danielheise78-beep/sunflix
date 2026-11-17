package com.example.sunflix.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/** Sunflix nutzt immer ein dunkles Kino-Design – die Farben kommen aus dem gewählten Skin. */
@Composable
fun SunflixTheme(skin: Skin = SkinState.current, content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = skin.primary,
        onPrimary = skin.onPrimary,
        secondary = skin.secondary,
        onSecondary = skin.onPrimary,
        tertiary = skin.highlight,
        background = skin.background,
        onBackground = Color.White,
        surface = skin.background,
        onSurface = Color.White,
        surfaceVariant = skin.surfaceHigh,
        onSurfaceVariant = skin.muted,
        surfaceContainer = skin.surface,
        surfaceContainerHigh = skin.surfaceHigh,
        error = Color(0xFFFF6B6B),
    )
    // Skalierung der gesamten Oberfläche (Einstellungen → Layout & Skalierung)
    val base = androidx.compose.ui.platform.LocalDensity.current
    val factor = com.example.sunflix.data.AppLayout.effectiveScale(androidx.compose.ui.platform.LocalContext.current)
    CompositionLocalProvider(
        LocalSkin provides skin,
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density * factor, base.fontScale),
    ) {
        MaterialTheme(colorScheme = colors, typography = Typography, content = content)
    }
}
