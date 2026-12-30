package com.geoauto.app.data

import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.geo.GeoPoint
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
        assertTrue(request.plan.primaryUrl.startsWith("https://api.weather.gov/points/39.0707,-75.5602"))
        assertTrue(request.plan.fallbackUrl.orEmpty().contains("POINT(-75.56020%2039.07070)"))
    }


    @Test
    fun usInlandUsesNwsPrimaryWithEdrBridgeFallback() {
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "https://demo.pygeoapi.io/master/collections/icoads-sst",
            lon = -75.5602,
            lat = 39.0707,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE, plan.strategy)
        assertTrue(plan.primaryUrl.startsWith("https://api.weather.gov/points/39.0707,-75.5602"))
        assertTrue(plan.fallbackUrl!!.contains("edr.geosweep.app/collections/surface-weather/position"))
        assertTrue(plan.fallbackUrl.contains("POINT(-75.56020%2039.07070)&f=json"))
    }

    @Test
    fun nonUsInlandNeverHitsBrokenIcoadsOrRdpa() {
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "https://api.weather.gc.ca/collections/weather:rdpa:10km:24f",
            lon = 13.4050,
            lat = 52.5200,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.GLOBAL_EDR_BRIDGE_DIRECT, plan.strategy)
        assertFalse(plan.primaryUrl.contains("icoads-sst"))
        assertFalse(plan.primaryUrl.contains("api.weather.gc.ca"))
        assertTrue(plan.primaryUrl.contains("POINT(13.40500%2052.52000)&f=json"))
        assertNull(plan.fallbackUrl)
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
    fun crs84FormattingIsLongitudeFirstAndLocaleSafe() {
        assertEquals("POINT(-75.56020 39.07070)", EdrEndpointResolverAndFallback.formatCrs84PointWkt(-75.5602, 39.0707))
    }

    @Test
    fun defaultBridgeAndNwsUrlsWithTrailingSlashAreNotTreatedAsCustom() {
        val usBridgePlan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "${EdrEndpointResolverAndFallback.DEFAULT_GEOSWEEP_EDR_COLLECTION_URL}/",
            lon = -75.5602,
            lat = 39.0707,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE, usBridgePlan.strategy)
        assertTrue(usBridgePlan.fallbackUrl!!.contains("edr.geosweep.app/collections/surface-weather/position"))

        val usNwsPlan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "  ${EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL}/  ",
            lon = -75.5602,
            lat = 39.0707,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE, usNwsPlan.strategy)
        assertTrue(usNwsPlan.fallbackUrl!!.contains("edr.geosweep.app/collections/surface-weather/position"))

        val nonUsBridgePlan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = "${EdrEndpointResolverAndFallback.DEFAULT_GEOSWEEP_EDR_COLLECTION_URL}/",
            lon = 13.4050,
            lat = 52.5200,
        )
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.GLOBAL_EDR_BRIDGE_DIRECT, nonUsBridgePlan.strategy)
        assertNull(nonUsBridgePlan.fallbackUrl)
    }
}
