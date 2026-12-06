package com.geoauto.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType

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
    fun portableConfigurationRejectsUnknownOrSecretFields() {
        val json = """{"schemaVersion":1,"endpoints":[{"name":"Weather","url":"https://example.test/ogc","token":"secret"}],"layerPresets":[],"unitPreference":"METRIC"}"""
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.decode(json)
        }
    }

    @Test
    fun inMemoryOgcConfigurationRetainsAppliedEndpointAndLayers() {
        val layers = listOf(
            MapLayerConfig(
                id = "wind",
                name = "Wind",
                urlTemplate = "https://example.test/tiles/{z}/{y}/{x}",
                type = MapLayerType.RASTER,
                sourceLayer = null,
                opacity = 0.75f,
                enabled = true,
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE
            )
        )

        LiveGeoRepository.configureOgcLayers("https://example.test/ogc", layers)

        val state = LiveGeoRepository.state.value
        assertEquals("https://example.test/ogc", state.ogcBaseUrl)
        assertEquals(layers, state.ogcLayers)
    }

    @Test
    fun ogcMapConfigurationRoundTripsCompleteLayerSettings() {
        val configuration = OgcMapConfiguration(
            endpoint = "https://tiles.example.test/ogc",
            layers = listOf(
                MapLayerConfig(
                    id = "satcorps",
                    name = "Cloud particle size",
                    urlTemplate = "https://tiles.example.test/{z}/{y}/{x}?time=2026-12-05T19%3A00",
                    type = MapLayerType.RASTER,
                    sourceLayer = null,
                    cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                    minZoom = 2.0,
                    maxZoom = 16.0,
                    opacity = 0.65f,
                    enabled = false
                )
            )
        )
        assertEquals(configuration, OgcMapConfigurationCodec.decode(OgcMapConfigurationCodec.encode(configuration)))
    }

    @Test
    fun ogcMapConfigurationRejectsInlineEndpointAndTileSecrets() {
        assertThrows(IllegalArgumentException::class.java) {
            OgcMapConfigurationCodec.encode(OgcMapConfiguration("https://user:pass@example.test/ogc", emptyList()))
        }
        val layer = MapLayerConfig(
            id = "private",
            name = "Private",
            urlTemplate = "https://tiles.example.test/{z}/{y}/{x}?api_key=secret",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE
        )
        assertThrows(IllegalArgumentException::class.java) {
            OgcMapConfigurationCodec.encode(OgcMapConfiguration("https://example.test/ogc", listOf(layer)))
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
