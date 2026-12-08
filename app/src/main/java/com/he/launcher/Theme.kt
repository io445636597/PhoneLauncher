package com.he.launcher

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8AB4F8),
            onPrimary = Color(0xFF0B1520),
            secondaryContainer = Color(0xFF2A3542),
            onSecondaryContainer = Color(0xFFE6EDF5),
            background = Color(0xFF101418),
            onBackground = Color(0xFFE6EDF5),
            surface = Color(0xFF1B2430),
            onSurface = Color(0xFFE6EDF5),
            outline = Color(0xFF47525F),
        ),
        content = content,
    )
}
