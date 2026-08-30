package com.example.ativador_unitvfree.ui.theme

import android.app.Activity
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

private val DarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    secondary = NeonViolet,
    tertiary = NeonMagenta,
    background = DeepSpace,
    onBackground = NeonText,
    surface = DeepSpace2,
    onSurface = NeonText,
    surfaceVariant = Color(0xFF121736),
    onSurfaceVariant = NeonMuted,
    surfaceContainerHighest = Color(0xFF151B3D),
    outline = NeonCyan.copy(alpha = 0.4f)
)

private val LightColorScheme = lightColorScheme(
    primary = NeonBlueLight,
    secondary = NeonVioletLight,
    tertiary = NeonMagentaLight,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = Color(0xFFFFFFFF),
    onSurface = LightOnBackground,
    surfaceVariant = Color(0xFFE3EAF7),
    onSurfaceVariant = Color(0xFF4A5568)
)

@Composable
fun Ativador_unitvfreeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) {
        DarkColorScheme
    } else {
        LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}