package app.geosweep.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

@Composable
fun GeoSweepTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // Deliberately use GeoSweep's calibrated instrument palette rather than wallpaper Dynamic Color
    // so HUD contrast stays predictable over radar reflectivity and satellite cloud imagery.
    val colorScheme = if (darkTheme) GeoSweepDarkColorScheme else GeoSweepLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = GeoSweepTypography,
        shapes = GeoSweepShapes,
        content = content
    )
}
