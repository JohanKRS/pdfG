package com.johankrs.pdfg.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.johankrs.pdfg.R
import com.johankrs.pdfg.data.AppStore

/** Cores do layout D3 (aprovado). Dois temas: Contraste (escuro) e Selva (claro). */
@Immutable
data class PdColors(
    val dark: Boolean,
    val background: Color,
    val readerBackground: Color,
    val surface: Color,
    val raised: Color,
    val track: Color,
    val text: Color,
    val muted: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryText: Color,
    val inverse: Color,
    val onInverse: Color,
    val secondary: Color,
    val onSecondary: Color,
    val success: Color,
    val danger: Color,
    val currentHit: Color,
    val pageSheet: Color,
)

val ContrasteColors = PdColors(
    dark = true,
    background = Color(0xFF0E0E0E), readerBackground = Color(0xFF0E0E0E),
    surface = Color(0xFF1C1C1C), raised = Color(0xFF2A2A2A), track = Color(0xFF333333),
    text = Color(0xFFFFFFFF), muted = Color(0xFFB8B8B8),
    primary = Color(0xFFFF5A1F), onPrimary = Color(0xFF0E0E0E), primaryText = Color(0xFFFF7A45),
    inverse = Color(0xFFFFFFFF), onInverse = Color(0xFF0E0E0E),
    secondary = Color(0xFFFFD60A), onSecondary = Color(0xFF0E0E0E),
    success = Color(0xFF5BE08A), danger = Color(0xFFFF7A6B),
    currentHit = Color(0xFF3A2218), pageSheet = Color(0xFFFAFAFA),
)

val SelvaColors = PdColors(
    dark = false,
    background = Color(0xFFF4F3EE), readerBackground = Color(0xFFE8E7E0),
    surface = Color(0xFFFFFFFF), raised = Color(0xFFEFEEE8), track = Color(0xFFE2E1D9),
    text = Color(0xFF131A15), muted = Color(0xFF5E655F),
    primary = Color(0xFF1D7A45), onPrimary = Color(0xFFFFFFFF), primaryText = Color(0xFF166438),
    inverse = Color(0xFF131A15), onInverse = Color(0xFFFFFFFF),
    secondary = Color(0xFFB5DF52), onSecondary = Color(0xFF131A15),
    success = Color(0xFF1D7A45), danger = Color(0xFFC2362B),
    currentHit = Color(0xFFE2F0D6), pageSheet = Color(0xFFFFFFFF),
)

val LocalPd = staticCompositionLocalOf { ContrasteColors }

/** Acesso rápido às cores do tema atual: `Pd.c.primary`. */
object Pd {
    val c: PdColors
        @Composable get() = LocalPd.current
}

/** Figtree (escolha da Gisa): gordinha e com traço uniforme, sem junções finas. */
val AppFont = FontFamily(
    Font(R.font.figtree_medium, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
    Font(R.font.figtree_extrabold, FontWeight.ExtraBold),
)

/** Nada fino: 800 em títulos, rótulos e botões; 600-700 no texto. */
private fun typography(): Typography {
    fun st(size: Int, weight: FontWeight, line: Int) =
        TextStyle(fontFamily = AppFont, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)
    val xb = FontWeight.ExtraBold
    val sb = FontWeight.SemiBold
    return Typography(
        displayLarge = st(52, xb, 58), displayMedium = st(44, xb, 50), displaySmall = st(36, xb, 42),
        headlineLarge = st(34, xb, 40), headlineMedium = st(28, xb, 34), headlineSmall = st(24, xb, 30),
        titleLarge = st(21, xb, 27), titleMedium = st(17, xb, 23), titleSmall = st(15, xb, 20),
        bodyLarge = st(16, sb, 23), bodyMedium = st(14, sb, 20), bodySmall = st(13, sb, 18),
        labelLarge = st(15, xb, 20), labelMedium = st(13, xb, 17), labelSmall = st(11, xb, 15),
    )
}

@Composable
fun isDarkTheme(): Boolean {
    val data by AppStore.data.collectAsState()
    return when (data.settings.themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
}

@Composable
fun PdfgTheme(content: @Composable () -> Unit) {
    val dark = isDarkTheme()
    val c = if (dark) ContrasteColors else SelvaColors
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.primary, onPrimary = c.onPrimary,
        primaryContainer = c.raised, onPrimaryContainer = c.text,
        secondary = c.secondary, onSecondary = c.onSecondary,
        secondaryContainer = c.raised, onSecondaryContainer = c.text,
        tertiary = c.secondary, onTertiary = c.onSecondary,
        background = c.background, onBackground = c.text,
        surface = c.surface, onSurface = c.text,
        surfaceVariant = c.raised, onSurfaceVariant = c.muted,
        surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface,
        surfaceContainer = c.surface, surfaceContainerHigh = c.raised, surfaceContainerHighest = c.raised,
        surfaceBright = c.raised, surfaceDim = c.background,
        inverseSurface = c.inverse, inverseOnSurface = c.onInverse, inversePrimary = c.primaryText,
        outline = c.track, outlineVariant = c.track,
        error = c.danger, onError = c.onPrimary,
    )
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            window.decorView.setBackgroundColor(c.background.toArgb())
            val ctl = WindowCompat.getInsetsController(window, view)
            ctl.isAppearanceLightStatusBars = !dark
            ctl.isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalPd provides c) {
        MaterialTheme(colorScheme = scheme, typography = typography(), content = content)
    }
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
    0xFFFFD60A, 0xFFFFEB3B, 0xFFFFB74D, 0xFFFF9A6B, 0xFFF48FB1, 0xFFCE93D8,
    0xFF9FA8DA, 0xFF6CB8FF, 0xFF80DEEA, 0xFF5BE08A, 0xFFC5E1A5, 0xFFBDBDBD,
    0xFF212121, 0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF3949AB, 0xFF1E88E5,
    0xFF00897B, 0xFF43A047, 0xFFF4511E, 0xFF6D4C41, 0xFF546E7A, 0xFFFFFFFF,
)
