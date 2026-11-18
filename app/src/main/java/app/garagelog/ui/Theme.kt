package app.garagelog.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.garagelog.Graph

/** One accent per tab, so each part of the app has its own color. */
object Accents {
    val Fuel = Color(0xFFFFB547)      // amber
    val Service = Color(0xFF5AA9FF)   // blue
    val Expenses = Color(0xFF4CD3A5)  // mint
    val Docs = Color(0xFFB794F6)      // lavender
    val Overview = Color(0xFFFF8A65)  // coral

    /** Colors for vehicle badges on the home screen. */
    val Badges = listOf(Fuel, Service, Expenses, Docs, Overview, Color(0xFFF06292), Color(0xFF4DD0E1))

    fun forTab(tab: Int): Color = when (tab) {
        Tabs.FUEL -> Fuel
        Tabs.SERVICE -> Service
        Tabs.EXPENSES -> Expenses
        Tabs.DOCS -> Docs
        else -> Overview
    }
}

private val Ink = Color(0xFF14171C)

private val DarkScheme = darkColorScheme(
    primary = Accents.Fuel,
    onPrimary = Ink,
    primaryContainer = Accents.Fuel,
    onPrimaryContainer = Ink,
    secondary = Accents.Service,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF233A55),
    onSecondaryContainer = Color(0xFFD6E6FF),
    tertiary = Accents.Expenses,
    onTertiary = Ink,
    background = Color(0xFF0F1318),
    onBackground = Color(0xFFE7EAF0),
    surface = Color(0xFF0F1318),
    onSurface = Color(0xFFE7EAF0),
    surfaceVariant = Color(0xFF232A35),
    onSurfaceVariant = Color(0xFFA9B2C0),
    surfaceContainerLowest = Color(0xFF0B0E12),
    surfaceContainerLow = Color(0xFF151A21),
    surfaceContainer = Color(0xFF181E26),
    surfaceContainerHigh = Color(0xFF1C232C),
    surfaceContainerHighest = Color(0xFF212934),
    outline = Color(0xFF4A5462),
    outlineVariant = Color(0xFF2E3642),
    error = Color(0xFFFF6B6B),
    onError = Ink
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFFB86E00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB0),
    onPrimaryContainer = Color(0xFF2B1700),
    secondary = Color(0xFF2F6FB3),
    tertiary = Color(0xFF138A66)
)

@Composable
fun GarageTheme(content: @Composable () -> Unit) {
    val dark = Graph.settings.alwaysDarkState.value || isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, content = content)
}

/** Re-colors primary elements (buttons, FAB, tab indicator, section titles) with an accent. */
@Composable
fun AccentTheme(accent: Color, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val scheme: ColorScheme = base.copy(
        primary = accent,
        onPrimary = Ink,
        primaryContainer = accent,
        onPrimaryContainer = Ink
    )
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, content = content)
}
