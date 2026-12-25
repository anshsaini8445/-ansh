package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

fun contrastContentColor(background: Color): Color =
    if (background.luminance() > 0.42f) Color.Black else Color.White

data class StudioThemePalette(
    val name: String,
    val primary: Color,
    val secondary: Color,
    val background: Color,
    val surface: Color,
    val glassAlpha: Float = 0.24f
)

val StudioThemes: List<StudioThemePalette> = LiquidThemeCatalog.ALL_60_THEMES

@Composable
fun HybridPlayerTheme(
    themeName: String = "Hybrid Emerald",
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val palette = LiquidThemeCatalog.resolveTheme(context, themeName)

    val colorScheme = darkColorScheme(
        primary = palette.primary,
        secondary = palette.secondary,
        background = palette.background,
        surface = palette.surface,
        onPrimary = contrastContentColor(palette.primary),
        onSecondary = contrastContentColor(palette.secondary),
        onBackground = Color.White,
        onSurface = Color.White
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
