package com.geoauto.app.data

import com.geoauto.app.catalog.CatalogEdrEndpoint
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.geo.GeoPoint
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class EdrEndpointResolverAndFallbackTest {
    @Test fun supportedUsPointRoutesOnlyToNws() {
        val plan = EdrEndpointResolverAndFallback.resolvePlan(null, -75.5602, 39.0707)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_ONLY, plan.strategy)
        assertTrue(plan.primaryUrl.startsWith("https://api.weather.gov/points/39.0707,-75.5602"))
        assertNull(plan.fallbackUrl)
    }

    @Test fun unsupportedPointsMakeNoRequestPlan() {
        listOf(43.6532 to -79.3832, 25.6866 to -100.3161, 52.52 to 13.405).forEach { (lat, lon) ->
            val plan = EdrEndpointResolverAndFallback.resolvePlan(null, lon, lat)
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.UNSUPPORTED_REGION, plan.strategy)
            assertTrue(plan.primaryUrl.isEmpty())
        }
    }

    @Test fun customEdrIsSelectedWhenExtentMatchesAndNeverFallsBack() {
        val extent = listOf(-130.0, 20.0, -60.0, 55.0)
        val plan = EdrEndpointResolverAndFallback.resolvePlan("https://weather.example/collections/surface", -104.0, 39.0, extent)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, plan.strategy)
        assertNull(plan.fallbackUrl)
        assertTrue(plan.primaryUrl.endsWith("f=json"))
        val outside = EdrEndpointResolverAndFallback.resolvePlan("https://weather.example/collections/surface", 13.0, 52.0, extent)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.UNSUPPORTED_REGION, outside.strategy)
    }

    @Test fun antimeridianExtentAndMissingExtentAreSupported() {
        assertTrue(EdrEndpointResolverAndFallback.spatialExtentContains(listOf(170.0, -20.0, -170.0, 20.0), 179.0, 0.0))
        assertTrue(EdrEndpointResolverAndFallback.spatialExtentContains(listOf(170.0, -20.0, -170.0, 20.0), -179.0, 0.0))
        assertFalse(EdrEndpointResolverAndFallback.spatialExtentContains(listOf(170.0, -20.0, -170.0, 20.0), 0.0, 0.0))
        assertTrue(EdrEndpointResolverAndFallback.spatialExtentContains(null, 0.0, 0.0))
    }

    @Test fun customEndpointAttributionAndExtentArePassedThrough() {
        val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)
        val endpoint = CatalogEdrEndpoint("metar", "METAR", "https://weather.example/collections/metar", attribution = "Example", spatialExtent = listOf(-130.0, 20.0, -60.0, 55.0))
        val plan = service.resolvePlan(endpoint.baseCollectionUrl, endpoint.id, GeoPoint(39.0, -104.0), endpoint)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, plan.plan.strategy)
        assertEquals("Example", plan.initialAttribution)
        assertEquals("https://weather.example", plan.edrBaseUrl)
        assertEquals("metar", plan.edrCollectionId)
    }

    @Test fun crs84IsLongitudeFirstAndHttpCustomEndpointRejected() = runBlocking {
        assertEquals("POINT(-75.56020 39.07070)", EdrEndpointResolverAndFallback.formatCrs84PointWkt(-75.5602, 39.0707))
        val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)
        val resolved = service.resolvePlan("http://weather.example", "metar", GeoPoint(39.0, -104.0))
        assertTrue(service.identify(resolved) is IdentifyState.Failed)
    }
}
