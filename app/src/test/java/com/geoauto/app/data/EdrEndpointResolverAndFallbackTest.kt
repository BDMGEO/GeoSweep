package com.geoauto.app.data

import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.geo.GeoPoint
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdrEndpointResolverAndFallbackTest {

    @Test
    fun resolvedPointKeepsProtocolSpecificCoordinateOrder() {
        val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)
        val point = GeoPoint(latitude = 39.0707, longitude = -75.5602)
        val request = service.resolvePlan("https://demo.pygeoapi.io/master", "icoads-sst", point)
        assertEquals(point, request.point)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO, request.plan.strategy)
        assertTrue(request.plan.primaryUrl.startsWith("https://api.weather.gov/points/39.0707,-75.5602"))
        assertTrue(request.plan.fallbackUrl.orEmpty().startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(request.plan.fallbackUrl.orEmpty().contains("latitude=39.07&longitude=-75.56"))
    }

    @Test
    fun usInlandUsesNwsPrimaryWithOpenMeteoFallback() {
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "https://demo.pygeoapi.io/master/collections/icoads-sst",
            lon = -75.5602,
            lat = 39.0707,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO, plan.strategy)
        assertTrue(plan.primaryUrl.startsWith("https://api.weather.gov/points/39.0707,-75.5602"))
        assertTrue(plan.fallbackUrl!!.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(plan.fallbackUrl.contains("current=temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m"))
        assertTrue(plan.fallbackUrl.contains("wind_speed_unit=ms&timezone=UTC"))
        assertFalse(plan.fallbackUrl.contains("edr.geosweep.app"))
    }

    @Test
    fun nonUsInlandRoutesDirectlyToOpenMeteoNeverBrokenDefaults() {
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "https://api.weather.gc.ca/collections/weather:rdpa:10km:24f",
            lon = 13.4050,
            lat = 52.5200,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT, plan.strategy)
        assertFalse(plan.primaryUrl.contains("icoads-sst"))
        assertFalse(plan.primaryUrl.contains("api.weather.gc.ca"))
        assertFalse(plan.primaryUrl.contains("edr.geosweep.app"))
        assertTrue(plan.primaryUrl.startsWith("https://api.open-meteo.com/v1/forecast?latitude=52.52&longitude=13.41"))
        assertNull(plan.fallbackUrl)
    }

    @Test
    fun tightenedConusPolygonExcludesCanadaMexicoAndBahamasInsideBoundingBox() {
        // Points inside the old rectangular box (24.3..49.4, -125.0..-66.8) but outside US NWS coverage
        val nonUsPoints = listOf(
            "Toronto, Canada" to (-79.3832 to 43.6532),
            "Montreal, Canada" to (-73.5673 to 45.5017),
            "Ottawa, Canada" to (-75.6972 to 45.4215),
            "Vancouver, Canada" to (-123.1207 to 49.2827),
            "Monterrey, Mexico" to (-100.3161 to 25.6866),
            "Nassau, Bahamas" to (-77.3554 to 25.0443),
        )
        for ((name, coords) in nonUsPoints) {
            val (lon, lat) = coords
            assertFalse("$name should NOT be inside US NWS bounds", EdrEndpointResolverAndFallback.isWithinUsNwsBounds(lat, lon))
            val plan = EdrEndpointResolverAndFallback.resolvePlan(null, lon, lat)
            assertEquals("$name should route directly to Open-Meteo", EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT, plan.strategy)
        }

        // Major US cities and territories remain inside NWS coverage
        val usPoints = listOf(
            "Dover, DE" to (-75.5602 to 39.0707),
            "Denver, CO" to (-104.9903 to 39.7392),
            "Seattle, WA" to (-122.3321 to 47.6062),
            "Miami, FL" to (-80.1918 to 25.7617),
            "New York, NY" to (-74.0060 to 40.7128),
            "Boston, MA" to (-71.0589 to 42.3601),
            "San Diego, CA" to (-117.1611 to 32.7157),
            "Honolulu, HI" to (-157.8583 to 21.3069),
            "Anchorage, AK" to (-149.9003 to 61.2181),
            "San Juan, PR" to (-66.1057 to 18.4655),
        )
        for ((name, coords) in usPoints) {
            val (lon, lat) = coords
            assertTrue("$name SHOULD be inside US NWS bounds", EdrEndpointResolverAndFallback.isWithinUsNwsBounds(lat, lon))
            val plan = EdrEndpointResolverAndFallback.resolvePlan(null, lon, lat)
            assertEquals("$name should route NWS primary", EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO, plan.strategy)
        }
    }

    @Test
    fun customUserEdrEndpointIsPreservedVerbatim() {
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "https://my-pygeoapi.example.org/collections/metar/",
            lon = -104.9903,
            lat = 39.7392,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, plan.strategy)
        assertEquals(
            "https://my-pygeoapi.example.org/collections/metar/position?coords=POINT(-104.99030%2039.73920)&f=json",
            plan.primaryUrl,
        )
    }

    @Test
    fun nonHttpsCustomUserEdrEndpointIsRejectedByPointIdentifyService() = runBlocking {
        val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)
        val point = GeoPoint(latitude = 39.7392, longitude = -104.9903)
        val resolved = service.resolvePlan("http://insecure-ogc.example.org", "metar", point)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, resolved.plan.strategy)
        val outcome = service.identify(resolved, requestId = 7L)
        assertTrue(outcome is IdentifyState.Failed)
        assertTrue(outcome.summary.contains("HTTPS"))
    }

    @Test
    fun crs84FormattingIsLongitudeFirstAndLocaleSafe() {
        assertEquals("POINT(-75.56020 39.07070)", EdrEndpointResolverAndFallback.formatCrs84PointWkt(-75.5602, 39.0707))
    }

    @Test
    fun legacyBridgeOpenMeteoAndNwsUrlsWithTrailingSlashAreNotTreatedAsCustom() {
        val usLegacyBridgePlan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "https://edr.geosweep.app/collections/surface-weather/",
            lon = -75.5602,
            lat = 39.0707,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO, usLegacyBridgePlan.strategy)
        assertTrue(usLegacyBridgePlan.fallbackUrl!!.contains("api.open-meteo.com/v1/forecast"))

        val usNwsPlan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "  ${EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL}/  ",
            lon = -75.5602,
            lat = 39.0707,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO, usNwsPlan.strategy)
        assertTrue(usNwsPlan.fallbackUrl!!.contains("api.open-meteo.com/v1/forecast"))

        val nonUsOpenMeteoPlan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "${EdrEndpointResolverAndFallback.OPEN_METEO_FORECAST_URL}/",
            lon = 13.4050,
            lat = 52.5200,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT, nonUsOpenMeteoPlan.strategy)
        assertNull(nonUsOpenMeteoPlan.fallbackUrl)
    }

    @Test
    fun borderCitiesAndNearbyForeignCitiesUseExpectedRouting() {
        val inside = listOf(25.9017 to -97.4975, 31.7619 to -106.485, 42.3314 to -83.0458,
            24.5551 to -81.78, 48.7519 to -122.4787, 44.8012 to -68.7778)
        val outside = listOf(42.3149 to -83.0364, 32.5149 to -117.0382, 43.6532 to -79.3832)
        inside.forEach { (lat, lon) -> assertTrue("$lat,$lon", EdrEndpointResolverAndFallback.isWithinUsNwsBounds(lat, lon)) }
        outside.forEach { (lat, lon) -> assertFalse("$lat,$lon", EdrEndpointResolverAndFallback.isWithinUsNwsBounds(lat, lon)) }
        assertFalse(EdrEndpointResolverAndFallback.isWithinUsNwsBounds(Double.NaN, 0.0))
        assertFalse(EdrEndpointResolverAndFallback.isWithinUsNwsBounds(0.0, Double.POSITIVE_INFINITY))
        assertTrue(EdrEndpointResolverAndFallback.isWithinUsNwsBounds(48.99, -100.0))
        assertFalse(EdrEndpointResolverAndFallback.isWithinUsNwsBounds(49.01, -100.0))
        listOf(13.4757 to 144.7489, 15.185 to 145.75, -14.2756 to -170.702,
            18.3419 to -64.9307, 52.8913355 to 173.0359961, 61.2181 to -149.9003).forEach { (lat, lon) ->
            assertTrue("Territory or Alaska $lat,$lon", EdrEndpointResolverAndFallback.isWithinUsNwsBounds(lat, lon))
        }
    }

    @Test
    fun legacyMigrationMatchesExactHttpsOriginAndPath() = runBlocking {
        val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)
        val point = GeoPoint(latitude = 39.0707, longitude = -75.5602)
        for (url in listOf("http://edr.geosweep.app", "https://example.org/edr.geosweep.app",
            "https://edr.geosweep.app.example.org", "https://edr.geosweep.app@other.example")) {
            val resolved = service.resolvePlan(url, "weather", point)
            assertEquals(url, EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, resolved.plan.strategy)
        }
        val bad = service.resolvePlan("http://example.org/edr.geosweep.app", "weather", point)
        assertTrue(service.identify(bad) is IdentifyState.Failed)
        val userInfo = service.resolvePlan("https://user:pass@example.org", "weather", point)
        assertTrue(service.identify(userInfo) is IdentifyState.Failed)
        for (url in listOf("https://edr.geosweep.app", "https://edr.geosweep.app/collections/surface-weather")) {
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO,
                service.resolvePlan(url, "surface-weather", point).plan.strategy)
        }
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT,
            service.resolvePlan(EdrEndpointResolverAndFallback.OPEN_METEO_FORECAST_URL, "open-meteo-global-direct", point).plan.strategy)
    }
}
