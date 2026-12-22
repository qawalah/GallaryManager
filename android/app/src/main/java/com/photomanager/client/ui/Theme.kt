package com.photomanager.client.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The web app's own palette, so the two do not look like different products.
 *
 * Dark by default and light when the phone is: the previous version was always
 * dark, which is right in a viewer and wrong on a form you fill in outdoors.
 * Not dynamic colour - the marks here ARE colours (red, yellow, green, blue,
 * purple) and a theme that recolours the interface around them makes "the blue
 * one" ambiguous.
 */
private val Dark = darkColorScheme(
    primary = Color(0xFF6EA0FF),
    onPrimary = Color(0xFF0B1220),
    secondary = Color(0xFF98A0AF),
    background = Color(0xFF111316),
    onBackground = Color(0xFFE8EAEE),
    surface = Color(0xFF1B1E24),
    onSurface = Color(0xFFE8EAEE),
    surfaceVariant = Color(0xFF232830),
    onSurfaceVariant = Color(0xFF98A0AF),
    outline = Color(0xFF6B7382),
    outlineVariant = Color(0xFF2B2F38),
    // Material's own defaults for these are mauve, which nothing here is.
    secondaryContainer = Color(0xFF26364F),
    onSecondaryContainer = Color(0xFFE8EAEE),
    surfaceContainer = Color(0xFF1B1E24),
    surfaceContainerHigh = Color(0xFF232830),
    surfaceContainerHighest = Color(0xFF1B1E24),
    error = Color(0xFFEF6D63),
)

private val Light = lightColorScheme(
    primary = Color(0xFF2C6BED),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF5D6470),
    background = Color(0xFFEEF1F5),
    onBackground = Color(0xFF1B1E23),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1E23),
    surfaceVariant = Color(0xFFE8EEFC),
    onSurfaceVariant = Color(0xFF5D6470),
    outline = Color(0xFF838C9B),
    outlineVariant = Color(0xFFDDE2EA),
    secondaryContainer = Color(0xFFD5E2FC),
    onSecondaryContainer = Color(0xFF1B1E23),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFFFFFFF),
    error = Color(0xFFB3261E),
)

/** The five label colours, exactly as the server names them. */
val MarkColours = listOf(
    "red" to Color(0xFFE5484D),
    "yellow" to Color(0xFFF5C400),
    "green" to Color(0xFF30A46C),
    "blue" to Color(0xFF3E63DD),
    "purple" to Color(0xFF8E4EC6),
)

@Composable
fun PhotoManagerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        content = content,
    )
}
