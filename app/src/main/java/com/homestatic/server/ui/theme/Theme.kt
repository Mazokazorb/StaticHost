package com.homestatic.server.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F6D5E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFF2EA),
    onPrimaryContainer = Color(0xFF052B24),
    secondary = Color(0xFF4A635E),
    background = Color(0xFFF6F8F7),
    surface = Color.White,
    surfaceVariant = Color(0xFFEAF0EE)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6CDAC4),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF005144),
    onPrimaryContainer = Color(0xFFCFF2EA),
    secondary = Color(0xFFB1CCC6),
    background = Color(0xFF101413),
    surface = Color(0xFF171C1B),
    surfaceVariant = Color(0xFF232B29)
)

@Composable
fun HomeStaticServerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colors,
        content = content
    )
}
