package com.geoauto.app.config

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import com.geoauto.app.data.OgcConfigStore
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
    fun portableConfigurationMatchesPublishedJsonSchema() {
        val schemaFile = File("../site/schemas/portable-config.v1.schema.json").takeIf(File::exists)
            ?: File("site/schemas/portable-config.v1.schema.json")
        assertTrue("Expected schema file at ${schemaFile.path}", schemaFile.exists())

        val schema = JSONObject(schemaFile.readText())
        val requiredRoot = schema.getJSONArray("required").let { arr ->
            (0 until arr.length()).map { arr.getString(it) }.toSet()
        }
        val schemaProps = schema.getJSONObject("properties").keys().asSequence().toSet()
        val unitEnums = schema.getJSONObject("properties")
            .getJSONObject("unitPreference")
            .getJSONArray("enum")
            .let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() }

        val config = PortableConfig(
            endpoints = listOf(PortableOgcEndpoint("Weather", "https://ogc.example.org", "surface_obs")),
            layerPresets = listOf(PortableLayerPreset("Self-Hosted Radar", true, 0.75f)),
            unitPreference = UnitPreference.IMPERIAL
        )
        val encoded = PortableConfigCodec.encode(config)
        val payload = JSONObject(encoded)
        val payloadKeys = payload.keys().asSequence().toSet()

        assertEquals(requiredRoot, payloadKeys)
        assertTrue(schemaProps.containsAll(payloadKeys))
        assertEquals(1, payload.getInt("schemaVersion"))
        assertTrue(payload.getString("unitPreference") in unitEnums)

        val epSchema = schema.getJSONObject("properties").getJSONObject("endpoints").getJSONObject("items")
        val epAllowed = epSchema.getJSONObject("properties").keys().asSequence().toSet()
        val epObj = payload.getJSONArray("endpoints").getJSONObject(0)
        assertTrue(epAllowed.containsAll(epObj.keys().asSequence().toSet()))
        assertTrue(epObj.getString("url").startsWith("https://"))

        val lpSchema = schema.getJSONObject("properties").getJSONObject("layerPresets").getJSONObject("items")
        val lpRequired = lpSchema.getJSONArray("required").let { arr ->
            (0 until arr.length()).map { arr.getString(it) }.toSet()
        }
        val lpObj = payload.getJSONArray("layerPresets").getJSONObject(0)
        assertEquals(lpRequired, lpObj.keys().asSequence().toSet())
        assertEquals(config, PortableConfigCodec.decode(encoded))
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
    fun portableConfigurationRejectsCredentialFieldsEmbeddedInUrlPath() {
        listOf(
            "https://example.test/ogc/api_key/private-value",
            "https://example.test/ogc/access_token/opaque-value",
            "https://example.test/ogc/client_secret/opaque-value",
            "https://example.test/ogc/auth_token/opaque-value",
            "https://example.test/ogc/x-api-key/opaque-value",
            "https://example.test/ogc/session_id/opaque-value",
            "https://example.test/ogc/password=private-value",
            "https://example.test/ogc%3Ftoken%3Dprivate-value"
        ).forEach { url ->
            assertThrows(IllegalArgumentException::class.java) {
                PortableConfigCodec.encode(
                    PortableConfig(
                        endpoints = listOf(PortableOgcEndpoint("Private", url)),
                        layerPresets = emptyList(),
                        unitPreference = UnitPreference.METRIC
                    )
                )
            }
        }
    }

    @Test
    fun portableConfigurationRequiresExplicitReviewForOpaquePathSegmentsWithoutChangingSchema() {
        val url = "https://example.test/collections/opaqueSegmentThatLooksLikeSecret1234567890"
        val config = PortableConfig(
            endpoints = listOf(PortableOgcEndpoint("Private collection", url)),
            layerPresets = emptyList(),
            unitPreference = UnitPreference.METRIC
        )

        assertTrue(PortableConfigCodec.requiresPathConfirmation(url))
        assertThrows(IllegalArgumentException::class.java) { PortableConfigCodec.encode(config) }
        val encoded = PortableConfigCodec.encode(config, confirmedOpaquePathUrls = setOf(url))
        assertEquals(config, PortableConfigCodec.decode(encoded))
        assertEquals(
            setOf("schemaVersion", "endpoints", "layerPresets", "unitPreference"),
            JSONObject(encoded).keys().asSequence().toSet()
        )
        assertFalse(PortableConfigCodec.requiresPathConfirmation("https://example.test/collections/surface-weather"))
    }

    @Test
    fun portableConfigurationDecodesNullCollectionIdAsNull() {
        val json = """{"schemaVersion":1,"endpoints":[{"name":"Weather","url":"https://example.test/ogc","collectionId":null}],"layerPresets":[],"unitPreference":"METRIC"}"""
        val decoded = PortableConfigCodec.decode(json)
        assertEquals(null, decoded.endpoints.single().collectionId)
    }

    @Test
    fun portableConfigurationRejectsUnknownOrSecretFields() {
        val json = """{"schemaVersion":1,"endpoints":[{"name":"Weather","url":"https://example.test/ogc","token":"secret"}],"layerPresets":[],"unitPreference":"METRIC"}"""
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.decode(json)
        }
    }

    @Test
    fun portableConfigurationEnforcesPayloadCapsNameLengthAndHttpsScheme() {
        val oversized = "{" + " ".repeat(PortableConfigCodec.MAX_JSON_LENGTH + 1) + "}"
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.decode(oversized)
        }

        val tooManyEndpoints = PortableConfig(
            endpoints = (0..PortableConfigCodec.MAX_ENDPOINTS).map {
                PortableOgcEndpoint("Endpoint $it", "https://example.test/ogc/$it")
            },
            layerPresets = emptyList(),
            unitPreference = UnitPreference.METRIC
        )
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(tooManyEndpoints)
        }

        val tooManyPresets = PortableConfig(
            endpoints = emptyList(),
            layerPresets = (0..PortableConfigCodec.MAX_LAYER_PRESETS).map {
                PortableLayerPreset("Preset $it", true, 0.5f)
            },
            unitPreference = UnitPreference.METRIC
        )
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(tooManyPresets)
        }

        val longName = "a".repeat(PortableConfigCodec.MAX_NAME_LENGTH + 1)
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(
                PortableConfig(
                    endpoints = listOf(PortableOgcEndpoint(longName, "https://example.test/ogc")),
                    layerPresets = emptyList(),
                    unitPreference = UnitPreference.METRIC
                )
            )
        }

        // Rejects non-loopback cleartext HTTP and non-numeric loopback hosts, permits 127.0.0.1.
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(
                PortableConfig(
                    endpoints = listOf(PortableOgcEndpoint("Plaintext", "http://example.test/ogc")),
                    layerPresets = emptyList(),
                    unitPreference = UnitPreference.METRIC
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(
                PortableConfig(
                    endpoints = listOf(PortableOgcEndpoint("Localhost", "http://localhost:8080/ogc")),
                    layerPresets = emptyList(),
                    unitPreference = UnitPreference.METRIC
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(
                PortableConfig(
                    endpoints = listOf(PortableOgcEndpoint("IPv6Loopback", "http://[::1]:8080/ogc")),
                    layerPresets = emptyList(),
                    unitPreference = UnitPreference.METRIC
                )
            )
        }
        val loopbackConfig = PortableConfig(
            endpoints = listOf(PortableOgcEndpoint("Local", "http://127.0.0.1:8080/ogc")),
            layerPresets = emptyList(),
            unitPreference = UnitPreference.METRIC
        )
        assertEquals(loopbackConfig, PortableConfigCodec.decode(PortableConfigCodec.encode(loopbackConfig)))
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

        val configStore = OgcConfigStore()
        configStore.configureOgcLayers("https://example.test/ogc", layers)

        val state = configStore.state.value
        assertEquals("https://example.test/ogc", state.ogcBaseUrl)
        assertEquals(layers, state.ogcLayers)
    }

    @Test
    fun ogcMapConfigurationRejectsExtendedInlineQuerySecrets() {
        val secretTemplates = listOf(
            "https://tiles.example.test/{z}/{y}/{x}?client_secret=abc",
            "https://tiles.example.test/{z}/{y}/{x}?x-api-key=abc",
            "https://tiles.example.test/{z}/{y}/{x}?auth_token=abc",
            "https://tiles.example.test/{z}/{y}/{x}?session_id=abc",
            "https://tiles.example.test/{z}/{y}/{x}?token%3dabc",
        )
        for (template in secretTemplates) {
            val configuration = OgcMapConfiguration(
                endpoint = "https://tiles.example.test/ogc",
                layers = listOf(
                    MapLayerConfig(
                        id = "regional-radar",
                        name = "Regional radar",
                        urlTemplate = template,
                        type = MapLayerType.RASTER,
                        sourceLayer = null,
                        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                        opacity = 0.75f,
                        enabled = true,
                    )
                )
            )
            assertThrows("Expected rejection for $template", IllegalArgumentException::class.java) {
                OgcMapConfigurationCodec.encode(configuration)
            }
        }
    }

    @Test
    fun ogcMapConfigurationRoundTripsCompleteLayerSettings() {
        val configuration = OgcMapConfiguration(
            endpoint = "https://tiles.example.test/ogc",
            layers = listOf(
                MapLayerConfig(
                    id = "regional-radar",
                    name = "Regional radar",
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
        assertThrows(IllegalArgumentException::class.java) {
            UnitConverter.convert(
                Double.MAX_VALUE,
                PhysicalUnit.METERS_PER_SECOND,
                PhysicalUnit.KILOMETERS_PER_HOUR
            )
        }
        val rule = ThresholdRule("wind", 20.0, ThresholdDirection.AT_OR_ABOVE)
        val tracker = ThresholdAlertTracker(listOf(rule))
        assertEquals(emptyList<ThresholdRule>(), tracker.update(mapOf("wind" to 19.9)))
        assertEquals(listOf(rule), tracker.update(mapOf("wind" to 20.0)))
        assertEquals(emptyList<ThresholdRule>(), tracker.update(mapOf("wind" to 21.0)))
        tracker.update(mapOf("wind" to 10.0))
        assertEquals(listOf(rule), tracker.update(mapOf("wind" to 22.0)))
    }
}
