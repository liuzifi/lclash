package com.lclash.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    surfaceTint = Color(0xFF1F5BD8),
    primary = Color(0xFF1F5BD8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0A2B68),
    secondary = Color(0xFF53627A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4EBF7),
    onSecondaryContainer = Color(0xFF172338),
    tertiary = Color(0xFF0F7F6C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC9F2E9),
    onTertiaryContainer = Color(0xFF00382F),
    error = Color(0xFFC02A2A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF2F5FA),
    onBackground = Color(0xFF171C26),
    surface = Color(0xFFF7F9FD),
    onSurface = Color(0xFF171C26),
    surfaceVariant = Color(0xFFE1E7F0),
    onSurfaceVariant = Color(0xFF4B5668),
    outline = Color(0xFF7A8598),
    outlineVariant = Color(0xFFD3DBE8),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF2C313C),
    inverseOnSurface = Color(0xFFEEF1F8),
    inversePrimary = Color(0xFFAAC4FF),
    surfaceDim = Color(0xFFD8DFEB),
    surfaceBright = Color(0xFFF7F9FD),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF7F9FD),
    surfaceContainerHigh = Color(0xFFEDF2F9),
    surfaceContainerHighest = Color(0xFFE4EAF3),
)

private val DarkColors = darkColorScheme(
    surfaceTint = Color(0xFFAEC6FF),
    primary = Color(0xFFAEC6FF),
    onPrimary = Color(0xFF062B6E),
    primaryContainer = Color(0xFF254A99),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFFBAC7DF),
    onSecondary = Color(0xFF243147),
    secondaryContainer = Color(0xFF2C3A50),
    onSecondaryContainer = Color(0xFFD7E2F8),
    tertiary = Color(0xFF83D9C8),
    onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF0B5448),
    onTertiaryContainer = Color(0xFFC9F2E9),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0C111C),
    onBackground = Color(0xFFE6EAF2),
    surface = Color(0xFF101624),
    onSurface = Color(0xFFE6EAF2),
    surfaceVariant = Color(0xFF283246),
    onSurfaceVariant = Color(0xFFB7C2D6),
    outline = Color(0xFF8894A9),
    outlineVariant = Color(0xFF334056),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFE6EAF2),
    inverseOnSurface = Color(0xFF2B313C),
    inversePrimary = Color(0xFF1F5BD8),
    surfaceDim = Color(0xFF0C111C),
    surfaceBright = Color(0xFF273041),
    surfaceContainerLowest = Color(0xFF0D141F),
    surfaceContainerLow = Color(0xFF121A28),
    surfaceContainer = Color(0xFF161F2E),
    surfaceContainerHigh = Color(0xFF1F2A3C),
    surfaceContainerHighest = Color(0xFF29364A),
)

internal enum class Palette(val id: String, val day: Color, val night: Color) {
    Blue("blue", LightColors.primary, DarkColors.primary),
    Zinc("zinc", Color(0xFF27272A), Color(0xFFE4E4E7)),
    Emerald("emerald", Color(0xFF047857), Color(0xFF6EE7B7)),
    Violet("violet", Color(0xFF6D28D9), Color(0xFFC4B5FD)),
    Rose("rose", Color(0xFFBE185D), Color(0xFFF9A8D4)),
    Amber("amber", Color(0xFF92400E), Color(0xFFFCD34D));

    val light by lazy { scheme(false) }
    val dark by lazy { scheme(true) }

    private fun scheme(dark: Boolean): androidx.compose.material3.ColorScheme {
        val base = if (dark) DarkColors else LightColors
        if (this == Blue) return base
        val accent = if (dark) night else day
        val paper = if (dark) Color(0xFF101012) else Color.White
        val ink = if (dark) Color(0xFFFAFAFA) else Color(0xFF18181B)
        fun tone(amount: Float) = accent.copy(alpha = amount).compositeOver(paper)
        fun neutral(amount: Float) = ink.copy(alpha = amount).compositeOver(tone(0.025f))
        return base.copy(
            primary = accent, onPrimary = paper, surfaceTint = accent,
            primaryContainer = tone(0.17f), onPrimaryContainer = ink,
            secondary = neutral(0.78f), onSecondary = paper,
            secondaryContainer = tone(0.11f), onSecondaryContainer = ink,
            tertiary = accent.copy(alpha = 0.72f).compositeOver(ink), onTertiary = paper,
            tertiaryContainer = tone(0.22f), onTertiaryContainer = ink,
            background = tone(0.05f), onBackground = ink,
            surface = tone(0.025f), onSurface = ink,
            surfaceVariant = neutral(0.09f), onSurfaceVariant = neutral(0.72f),
            outline = neutral(0.55f), outlineVariant = neutral(0.17f),
            inversePrimary = if (dark) day else night,
            inverseSurface = ink, inverseOnSurface = paper,
            surfaceDim = if (dark) paper else neutral(0.12f),
            surfaceBright = if (dark) neutral(0.16f) else paper,
            surfaceContainerLowest = paper,
            surfaceContainerLow = if (dark) neutral(0.03f) else paper,
            surfaceContainer = neutral(0.05f), surfaceContainerHigh = neutral(0.08f),
            surfaceContainerHighest = neutral(0.12f),
        )
    }

    companion object {
        fun resolve(id: String) = entries.firstOrNull { it.id == id } ?: Blue
    }
}

// Retain Android's CJK fallback; use fuller UI weights without bundling a
// proprietary desktop font. Code views keep their monospace family.
private val AppTypography = Typography().copy(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 24.sp, lineHeight = 31.sp, letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp, lineHeight = 27.sp, letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, lineHeight = 23.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 14.sp, lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp, lineHeight = 16.sp,
    ),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

/** App-relative font multiplier (1f keeps the system font scale unchanged). */
val LocalAppFontScale = staticCompositionLocalOf { 1f }

@Composable
fun LclashTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    palette: String = "blue",
    fontScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> Palette.resolve(palette).dark
        else -> Palette.resolve(palette).light
    }
    val view = LocalView.current
    val context = LocalContext.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = context.findActivity() ?: return@SideEffect
            WindowCompat.getInsetsController(activity.window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    val appFontScale = fontScale.takeIf { it.isFinite() }?.coerceIn(0.8f, 1.4f) ?: 1f
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * appFontScale),
        LocalAppFontScale provides appFontScale,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
