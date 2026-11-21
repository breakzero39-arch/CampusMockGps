package com.campusmock.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062331),
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFD7F2FF),
    secondary = Color(0xFFF59E0B),
    onSecondary = Color(0xFF2B1A00),
    secondaryContainer = Color(0xFF4A3208),
    onSecondaryContainer = Color(0xFFFFE7BD),
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF00281B),
    background = Color(0xFF0B0F14),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF111820),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF1B2530),
    onSurfaceVariant = Color(0xFFA9B7C6),
    outline = Color(0xFF3A4A5A),
    outlineVariant = Color(0xFF26323D),
    error = Color(0xFFFF7B72),
    onError = Color(0xFF3B0A07),
    errorContainer = Color(0xFF5C1913),
    onErrorContainer = Color(0xFFFFDAD6)
)

@Composable
fun CampusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = Typography(),
        content = content
    )
}
