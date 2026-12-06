package com.geoauto.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PortableConfigAndThresholdTest {
    @Test
    fun portableConfigurationRoundTripsOnlySupportedSettings() {
        val config = PortableConfig(
            endpoints = listOf(PortableOgcEndpoint("Weather", "https://example.test/ogc", "wind")),
            layerPresets = listOf(PortableLayerPreset("Road weather", true, 0.65f)),
            unitPreference = UnitPreference.IMPERIAL
        )
        assertEquals(config, PortableConfigCodec.decode(PortableConfigCodec.encode(config)))
    }

    @Test
    fun portableConfigurationRejectsCredentialBearingUrl() {
        val config = PortableConfig(
            endpoints = listOf(
                PortableOgcEndpoint("Private", "https://user:password@example.test/ogc?token=secret")
            ),
            layerPresets = emptyList(),
            unitPreference = UnitPreference.METRIC
        )
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(config)
        }
    }

    @Test
    fun unitConversionAndThresholdEntryAreStable() {
        assertEquals(
            62.137,
            UnitConverter.convert(
                100.0,
                PhysicalUnit.KILOMETERS_PER_HOUR,
                PhysicalUnit.MILES_PER_HOUR
            ),
            0.02
        )
        assertEquals(
            32.0,
            UnitConverter.convert(273.15, PhysicalUnit.KELVIN, PhysicalUnit.FAHRENHEIT),
            0.0001
        )
        val rule = ThresholdRule("wind", 20.0, ThresholdDirection.AT_OR_ABOVE)
        val tracker = ThresholdAlertTracker(listOf(rule))
        assertEquals(emptyList<ThresholdRule>(), tracker.update(mapOf("wind" to 19.9)))
        assertEquals(listOf(rule), tracker.update(mapOf("wind" to 20.0)))
        assertEquals(emptyList<ThresholdRule>(), tracker.update(mapOf("wind" to 21.0)))
        tracker.update(mapOf("wind" to 10.0))
        assertEquals(listOf(rule), tracker.update(mapOf("wind" to 22.0)))
    }
}
