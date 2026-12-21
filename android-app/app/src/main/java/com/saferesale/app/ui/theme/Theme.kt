package com.saferesale.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// ── Dark Color Scheme (eclassify dark) ─────────────────────────────────────────
private val DarkColorScheme = darkColorScheme(
    primary             = BrandLime,
    onPrimary           = Color(0xFF001316),
    primaryContainer    = Color(0xFF344D19),
    onPrimaryContainer  = Color(0xFFDEFFAB),
    secondary           = BrandLime,
    onSecondary         = Color(0xFF0C1E14),
    secondaryContainer  = Color(0xFF354A1F),
    onSecondaryContainer= Color(0xFFE8FFC9),
    tertiary            = PendingBlue,
    onTertiary          = Color(0xFFFFFFFF),
    tertiaryContainer   = Color(0xFF0C5D9C),
    onTertiaryContainer = Color(0xFFE9F6DF),
    error               = Color(0xFFFFB4AB),
    onError             = Color(0xFF690005),
    errorContainer      = Color(0xFF93000A),
    onErrorContainer    = Color(0xFFFFDAD6),
    background          = Color(0xFF091316),
    onBackground        = Color(0xFFFDFDFD),
    surface             = Color(0xFF102023),
    onSurface           = Color(0xFFFDFDFD),
    surfaceVariant      = Color(0xFF203033),
    onSurfaceVariant    = Color(0xFFBFCBC5),
    outline             = Color(0xFF3A3A44),
    outlineVariant      = Color(0xFF2A2A34),
    scrim               = Color(0xFF000000),
    inverseSurface      = Color(0xFFFDFDFD),
    inverseOnSurface    = Color(0xFF102023),
    inversePrimary      = TerritoryAccent,
)

// ── Light Color Scheme (eclassify light) ───────────────────────────────────────
private val LightColorScheme = lightColorScheme(
    primary             = TerritoryAccent,
    onPrimary           = Color(0xFFFFFFFF),
    primaryContainer    = Color(0xFFB9F540),
    onPrimaryContainer  = Color(0xFF061418),
    secondary           = ForthAccent,
    onSecondary         = Color(0xFFFFFFFF),
    secondaryContainer  = Color(0xFFECF7D8),
    onSecondaryContainer= Color(0xFF0C1E14),
    tertiary            = PendingBlue,
    onTertiary          = Color(0xFFFFFFFF),
    tertiaryContainer   = Color(0xFFE9F6DF),
    onTertiaryContainer = Color(0xFF172817),
    error               = Color(0xFFBA1A1A),
    onError             = Color(0xFFFFFFFF),
    errorContainer      = Color(0xFFFFDAD6),
    onErrorContainer    = Color(0xFF410002),
    surfaceTint         = Color.Transparent,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurface,
    surfaceContainer    = LightSurfaceVar,
    surfaceContainerHigh = LightSurfaceVar,
    surfaceContainerHighest = LightSurfaceVar,
    background          = LightBackground,
    onBackground        = LightOnSurface,
    surface             = LightSurface,
    onSurface           = LightOnSurface,
    surfaceVariant      = LightSurfaceVar,
    onSurfaceVariant    = LightTextAccent,
    outline             = LightOutline,
    outlineVariant      = LightOutlineVar,
    scrim               = Color(0xFF000000),
    inverseSurface      = LightOnSurface,
    inverseOnSurface    = LightSurface,
    inversePrimary      = TerritoryAccent,
)

val LocalIsDarkTheme = compositionLocalOf { true }

@Composable
fun CoreVTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography  = CoreVTypography,
        shapes      = CoreVShapes,
        content     = content
    )
}
