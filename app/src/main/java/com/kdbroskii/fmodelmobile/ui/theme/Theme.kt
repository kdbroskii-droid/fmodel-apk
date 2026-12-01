package com.kdbroskii.fmodelmobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9BBEFF),
    secondary = Color(0xFFB7C9E8),
    background = Color(0xFF0D1422),
    surface = Color(0xFF172235)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1A5FD0),
    secondary = Color(0xFF4A5F80),
    background = Color(0xFFF5F7FB),
    surface = Color(0xFFFFFFFF)
)

@Composable
fun FModelMobileTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
