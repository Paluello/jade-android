package me.paluello.jade.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/** Giallo Jade (#FFC93C). The app is dark-first: yellow on black, black text on yellow buttons. */
val Jade = Color(0xFFFFC93C)

/** The quiet grey fill of tiles and fields (iOS `.fill.tertiary`). */
val TileFill = Color(0x1FFFFFFF)

val Secondary = Color(0x99EBEBF5)
val StatusGreen = Color(0xFF30D158)
val StatusOrange = Color(0xFFFF9F0A)
val Danger = Color(0xFFFF453A)

private val scheme = darkColorScheme(
    primary = Jade,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF3A2F0D),
    onPrimaryContainer = Jade,
    secondary = Jade,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Secondary,
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF3A3A3C),
    surfaceContainerLow = Color(0xFF121212),
    surfaceContainerLowest = Color.Black,
    outline = Color(0xFF48484A),
    outlineVariant = Color(0xFF2C2C2E),
    error = Danger,
)

@Composable
fun JadeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme) {
        // Compose writes in black where no Surface sets a colour (the first run, full-screen overlays).
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
