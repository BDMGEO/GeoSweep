package com.geoauto.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode {
    AUTO,
    NIGHT_HUD,
    DAYLIGHT,
}

@Composable
fun GeoSweepTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.AUTO -> isSystemInDarkTheme()
        ThemeMode.NIGHT_HUD -> true
        ThemeMode.DAYLIGHT -> false
    }
    GeoSweepTheme(darkTheme = useDarkTheme, content = content)
}

@Composable
fun GeoSweepTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // Deliberately disable wallpaper Dynamic Color so HUD contrast stays calibrated over
    // radar reflectivity, satellite imagery, and vector/raster basemaps.
    val colorScheme = if (darkTheme) GeoSweepDarkColorScheme else GeoSweepLightColorScheme
    val extendedColors = if (darkTheme) DarkGeoSweepExtendedColors else LightGeoSweepExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity()
            if (activity != null) {
                val insetsController = WindowCompat.getInsetsController(activity.window, view)
                insetsController.isAppearanceLightStatusBars = !darkTheme
                insetsController.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalGeoSweepExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = GeoSweepTypography,
            shapes = GeoSweepShapes,
            content = content
        )
    }
}

object GeoSweepTheme {
    val extendedColors: GeoSweepExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalGeoSweepExtendedColors.current
}

object GeoSweepThemeTokens {
    val colors: GeoSweepExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalGeoSweepExtendedColors.current
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
