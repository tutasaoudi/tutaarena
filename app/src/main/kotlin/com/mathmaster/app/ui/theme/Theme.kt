package com.mathmaster.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Indigo = Color(0xFF2D5BD1)
val Teal = Color(0xFF0E9384)
val Amber = Color(0xFFE8A33D)
val Rose = Color(0xFFD64550)
val Violet = Color(0xFF7C5CD6)
val Green = Color(0xFF2E9E5B)
val Sky = Color(0xFF2B8CD9)

private val LightColors = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4FF),
    onPrimaryContainer = Color(0xFF11224F),
    secondary = Teal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC7F0EA),
    onSecondaryContainer = Color(0xFF05332E),
    tertiary = Violet,
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF12151C),
    surface = Color.White,
    onSurface = Color(0xFF12151C),
    surfaceVariant = Color(0xFFEDF0F7),
    onSurfaceVariant = Color(0xFF444B58),
    outline = Color(0xFFC3C9D6),
    error = Rose
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9DB2FF),
    onPrimary = Color(0xFF0B1734),
    primaryContainer = Color(0xFF1B2A55),
    onPrimaryContainer = Color(0xFFDCE4FF),
    secondary = Color(0xFF6FD8C9),
    onSecondary = Color(0xFF04302B),
    secondaryContainer = Color(0xFF0D4A43),
    onSecondaryContainer = Color(0xFFC7F0EA),
    tertiary = Color(0xFFC4B2FF),
    background = Color(0xFF0D1117),
    onBackground = Color(0xFFE7EAF0),
    surface = Color(0xFF151A22),
    onSurface = Color(0xFFE7EAF0),
    surfaceVariant = Color(0xFF1E2530),
    onSurfaceVariant = Color(0xFFAEB6C4),
    outline = Color(0xFF3A4250),
    error = Color(0xFFFF8A94)
)

@Composable
fun MathMasterTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content
    )
}
