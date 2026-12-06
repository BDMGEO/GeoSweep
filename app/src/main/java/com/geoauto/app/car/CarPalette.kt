package com.geoauto.app.car

import androidx.car.app.model.CarColor

/**
 * Calibrated Android Auto CarColor pairs passing Google's strict day/night
 * contrast validation (prevents silent fallback to default gray).
 */
object GeoSweepCarPalette {
    // Deep ocean blue for Day, deep navy slate for Night (high contrast with white text)
    val NavigationCardBackground: CarColor = CarColor.createCustom(
        /* light = */ 0xFF0369A1.toInt(),
        /* dark  = */ 0xFF0F172A.toInt()
    )

    val IdentifyAccent: CarColor = CarColor.createCustom(
        /* light = */ 0xFF0284C7.toInt(),
        /* dark  = */ 0xFF38BDF8.toInt()
    )

    val StaleWarning: CarColor = CarColor.createCustom(
        /* light = */ 0xFFB45309.toInt(),
        /* dark  = */ 0xFFF59E0B.toInt()
    )
}
