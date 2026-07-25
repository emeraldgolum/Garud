package com.ottm.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val OttmColorScheme = darkColorScheme(
    primary = OttmOlive500,
    onPrimary = OttmWhite,
    secondary = OttmAmber500,
    onSecondary = OttmBlack,
    error = OttmRed600,
    onError = OttmWhite,
    background = OttmOlive900,
    onBackground = OttmSand200,
    surface = OttmOlive700,
    onSurface = OttmSand200,
)

@Composable
fun OttmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OttmColorScheme,
        typography = MaterialTheme.typography,
        content = content,
    )
}
