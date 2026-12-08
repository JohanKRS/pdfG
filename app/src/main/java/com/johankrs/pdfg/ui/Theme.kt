package com.johankrs.pdfg.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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

private val Light = lightColorScheme(
    primary = Color(0xFF3F51B5), secondary = Color(0xFF00897B), tertiary = Color(0xFFF9A825),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9FA8DA), secondary = Color(0xFF80CBC4), tertiary = Color(0xFFFFE082),
)

@Composable
fun PdfgTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun Long.toColor(): Color = Color(this.toInt())

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Paleta usada para escolher novas cores fixas. */
val PRESET_COLORS: List<Long> = listOf(
    0xFFFFEB3B, 0xFFFFF176, 0xFFFFB74D, 0xFFFF8A65, 0xFFF48FB1, 0xFFCE93D8,
    0xFF9FA8DA, 0xFF4FC3F7, 0xFF80DEEA, 0xFF8BC34A, 0xFFC5E1A5, 0xFFBDBDBD,
    0xFF212121, 0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF3949AB, 0xFF1E88E5,
    0xFF00897B, 0xFF43A047, 0xFFF4511E, 0xFF6D4C41, 0xFF546E7A, 0xFFFFFFFF,
)
