package com.geoauto.app.data

import android.app.Application
import com.geoauto.app.catalog.CatalogEdrEndpoint
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import com.geoauto.app.geo.GeoPoint
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PointIdentifyServiceCoverageTest {

    private fun mockHttp(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor(handler)).build()

    private fun jsonResponse(
        chain: Interceptor.Chain,
        body: String,
        code: Int = 200,
    ): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("Status $code")
        .header("Content-Type", "application/json")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    @Test
    fun resolvePlan_coversNwsUnsupportedCustomCatalogSplittingAndAttributionFallbacks() {
        runBlocking {
            val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)

            val nwsPlan = service.resolvePlan(
                edrBaseUrl = EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
                edrCollectionId = "obs",
                point = GeoPoint(40.0, -105.0),
            )
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_ONLY, nwsPlan.plan.strategy)
            assertNull(nwsPlan.initialAttribution)
            assertEquals(EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL, nwsPlan.edrBaseUrl)
            assertEquals("obs", nwsPlan.edrCollectionId)

            val unsupportedPlan = service.resolvePlan(
                edrBaseUrl = EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
                edrCollectionId = "obs",
                point = GeoPoint(52.52, 13.405),
            )
            assertEquals(
                EdrEndpointResolverAndFallback.IdentifyStrategy.UNSUPPORTED_REGION,
                unsupportedPlan.plan.strategy,
            )
            assertNull(unsupportedPlan.initialAttribution)

            val splitEndpoint = CatalogEdrEndpoint(
                id = "metar",
                title = "METAR",
                baseCollectionUrl = "https://weather.example/ogc/collections/metar",
                attribution = "Example Catalog",
            )
            val splitPlan = service.resolvePlan(
                edrBaseUrl = "https://ignored.example",
                edrCollectionId = "fallback-col",
                point = GeoPoint(40.0, -105.0),
                catalogEndpoint = splitEndpoint,
            )
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, splitPlan.plan.strategy)
            assertEquals("Example Catalog", splitPlan.initialAttribution)
            assertEquals("https://weather.example/ogc", splitPlan.edrBaseUrl)
            assertEquals("metar", splitPlan.edrCollectionId)

            val unsplitEndpoint = CatalogEdrEndpoint(
                id = "custom",
                title = "Custom",
                baseCollectionUrl = "https://weather.example/custom-edr",
                attribution = "   ",
            )
            val unsplitPlan = service.resolvePlan(
                edrBaseUrl = "https://edr.example.org/base",
                edrCollectionId = "fallback-col",
                point = GeoPoint(40.0, -105.0),
                catalogEndpoint = unsplitEndpoint,
            )
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, unsplitPlan.plan.strategy)
            assertEquals("edr.example.org", unsplitPlan.initialAttribution)
            assertEquals("https://weather.example/custom-edr", unsplitPlan.edrBaseUrl)
            assertEquals("fallback-col", unsplitPlan.edrCollectionId)

            val multiSegmentEndpoint = CatalogEdrEndpoint(
                id = "nested",
                title = "Nested",
                baseCollectionUrl = "https://weather.example/collections/a/b",
                attribution = "",
            )
            val invalidBasePlan = service.resolvePlan(
                edrBaseUrl = "not a valid uri",
                edrCollectionId = "fallback-col",
                point = GeoPoint(40.0, -105.0),
                catalogEndpoint = multiSegmentEndpoint,
            )
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, invalidBasePlan.plan.strategy)
            assertEquals("not a valid uri", invalidBasePlan.initialAttribution)
            assertEquals("https://weather.example/collections/a/b", invalidBasePlan.edrBaseUrl)
            assertEquals("fallback-col", invalidBasePlan.edrCollectionId)

            val directCustomPlan = service.resolvePlan(
                edrBaseUrl = "https://custom.example.org",
                edrCollectionId = "weather",
                point = GeoPoint(40.0, -105.0),
            )
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, directCustomPlan.plan.strategy)
            assertEquals("custom.example.org", directCustomPlan.initialAttribution)
            assertEquals("https://custom.example.org", directCustomPlan.edrBaseUrl)
            assertEquals("weather", directCustomPlan.edrCollectionId)
        }
    }

    @Test
    fun identify_unsupportedRegionReturnsNotFoundFailedStateWithNullAttribution() {
        runBlocking {
            val service = PointIdentifyService(
                httpClient = mockHttp { error("Unsupported region must not execute HTTP requests") },
                credentialProvider = NoOgcCredentialProvider,
            )
            val resolved = service.resolvePlan(
                edrBaseUrl = EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
                edrCollectionId = "obs",
                point = GeoPoint(52.52, 13.405),
            )
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.UNSUPPORTED_REGION, resolved.plan.strategy)

            val state = service.identify(resolved, requestId = 7L)
            assertTrue(state is IdentifyState.Failed)
            state as IdentifyState.Failed
            assertEquals(7L, state.requestId)
            assertNull(state.attribution)
            assertEquals(HttpURLConnection.HTTP_NOT_FOUND, state.result?.httpCode)
            assertFalse(state.result!!.retryable)
            assertTrue(state.summary.contains("No point telemetry available"))
        }
    }

    @Test
    fun identify_nwsOnlyQueriesNwsAndMapsSuccess() {
        runBlocking {
            val http = mockHttp { chain ->
                val path = chain.request().url.encodedPath
                when {
                    path.startsWith("/points/") -> jsonResponse(
                        chain,
                        """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/BOU/1,1/forecast/hourly"}}""",
                    )
                    path.endsWith("/forecast/hourly") -> jsonResponse(
                        chain,
                        """{"properties":{"periods":[{"startTime":"2026-12-29T18:00:00Z","temperature":18.5,"temperatureUnit":"C"}]}}""",
                    )
                    else -> jsonResponse(chain, "{}", code = 404)
                }
            }
            val service = PointIdentifyService(http, NoOgcCredentialProvider)
            val resolved = service.resolvePlan(
                edrBaseUrl = EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
                edrCollectionId = "obs",
                point = GeoPoint(39.74, -104.99),
            )
            assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_ONLY, resolved.plan.strategy)

            val state = service.identify(resolved, requestId = 11L)
            assertTrue(state is IdentifyState.Succeeded)
            state as IdentifyState.Succeeded
            assertEquals(11L, state.requestId)
            assertTrue(state.attribution.orEmpty().startsWith("NOAA / NWS Grid Forecast"))
            assertNotNull(state.coverage)
        }
    }

    @Test
    fun identify_customHttpsRejectsUnsafeUrlsAndAppliesCredentialsOnSuccess() {
        runBlocking {
            var appliedAuthHeader: String? = null
            val creds = object : OgcCredentialProvider {
                override fun apply(request: Request.Builder, url: HttpUrl) {
                    request.header("Authorization", "Bearer test-token")
                }
            }
            val coverageJson = """
                {
                  "type": "Coverage",
                  "domain": { "type": "Domain", "domainType": "Point", "axes": { "t": { "values": ["2026-12-07T12:00:00Z"] } } },
                  "parameters": { "temp": { "description": { "en": "Temp" }, "unit": { "symbol": "C" } } },
                  "ranges": { "temp": { "axisNames": ["t"], "shape": [1], "values": [21.5] } }
                }
            """.trimIndent()

            val service = PointIdentifyService(
                httpClient = mockHttp { chain ->
                    appliedAuthHeader = chain.request().header("Authorization")
                    jsonResponse(chain, coverageJson)
                },
                credentialProvider = creds,
            )

            for (badBase in listOf(
                "http://custom.example.org",
                "https://user:pass@custom.example.org",
                "https://custom.example.org?foo=bar",
                "https://custom.example.org#frag",
            )) {
                val plan = service.resolvePlan(badBase, "weather", GeoPoint(40.0, -105.0))
                val res = service.identify(plan, requestId = 1L)
                assertTrue("Expected Failed for $badBase", res is IdentifyState.Failed)
                res as IdentifyState.Failed
                assertTrue(res.summary.contains("HTTPS"))
                assertEquals(0, res.result?.httpCode)
                assertFalse(res.result!!.retryable)
            }

            val unparseableCatalogPlan = service.resolvePlan(
                edrBaseUrl = "not a valid uri",
                edrCollectionId = "weather",
                point = GeoPoint(40.0, -105.0),
                catalogEndpoint = CatalogEdrEndpoint(
                    id = "custom",
                    title = "Custom",
                    baseCollectionUrl = "https://weather.example/custom-edr",
                    attribution = "Example",
                ),
            )
            val nullParsedResolved = unparseableCatalogPlan.copy(edrBaseUrl = "not a valid uri")
            val nullParsedResult = service.identify(nullParsedResolved, requestId = 2L)
            assertTrue(nullParsedResult is IdentifyState.Failed)
            assertTrue(nullParsedResult.summary.contains("HTTPS"))

            val validPlan = service.resolvePlan("https://custom.example.org", "weather", GeoPoint(40.0, -105.0))
            val ok = service.identify(validPlan, requestId = 9L)
            assertTrue(ok is IdentifyState.Succeeded)
            ok as IdentifyState.Succeeded
            assertEquals(9L, ok.requestId)
            assertEquals("custom.example.org", ok.attribution)
            assertEquals("Bearer test-token", appliedAuthHeader)
            assertNotNull(ok.coverage)
        }
    }

    @Test
    fun identify_propagatesCancellationException() {
        runBlocking {
            val started = CountDownLatch(1)
            val finished = CountDownLatch(1)
            val release = CountDownLatch(1)
            val callCanceled = AtomicBoolean(false)

            val http = mockHttp { chain ->
                val call = chain.call()
                started.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (!call.isCanceled() && System.nanoTime() < deadline && release.count > 0) {
                    Thread.sleep(10)
                }
                callCanceled.set(call.isCanceled())
                finished.countDown()
                throw IOException("Canceled")
            }

            val service = PointIdentifyService(http, NoOgcCredentialProvider)
            val resolved = service.resolvePlan("https://custom.example.org", "weather", GeoPoint(40.0, -105.0))

            var caughtCancellation = false
            val job = launch(Dispatchers.Default) {
                try {
                    service.identify(resolved, requestId = 12L)
                } catch (_: CancellationException) {
                    caughtCancellation = true
                    throw CancellationException("propagated")
                }
            }

            assertTrue(started.await(3, TimeUnit.SECONDS))
            job.cancel()
            job.join()
            assertTrue(finished.await(3, TimeUnit.SECONDS))
            release.countDown()
            assertTrue(caughtCancellation)
            assertTrue(callCanceled.get())
        }
    }

    @Test
    @Config(shadows = [ThrowingMessageShadowOgcEdrClient::class])
    fun identify_unexpectedClientExceptionWithMessageMapsToRetryableFailedState() {
        runBlocking {
            val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)
            val resolved = service.resolvePlan("https://custom.example.org", "weather", GeoPoint(40.0, -105.0))

            val state = service.identify(resolved, requestId = 15L)
            assertTrue(state is IdentifyState.Failed)
            state as IdentifyState.Failed
            assertEquals(15L, state.requestId)
            assertEquals("custom.example.org", state.attribution)
            assertEquals("EDR Error: Unexpected EDR failure", state.summary)
            assertEquals(
                EdrResult.UpstreamError(httpCode = 0, message = "Unexpected EDR failure", retryable = true),
                state.result,
            )
        }
    }

    @Test
    @Config(shadows = [ThrowingNullMessageShadowOgcEdrClient::class])
    fun identify_unexpectedClientExceptionWithoutMessageUsesFallbackMessage() {
        runBlocking {
            val service = PointIdentifyService(OkHttpClient(), NoOgcCredentialProvider)
            val resolved = service.resolvePlan("https://custom.example.org", "weather", GeoPoint(40.0, -105.0))

            val state = service.identify(resolved, requestId = 16L)
            assertTrue(state is IdentifyState.Failed)
            state as IdentifyState.Failed
            assertEquals(16L, state.requestId)
            assertEquals("custom.example.org", state.attribution)
            assertEquals("EDR Error: Identify request failed", state.summary)
            assertEquals(
                EdrResult.UpstreamError(httpCode = 0, message = "Identify request failed", retryable = true),
                state.result,
            )
        }
    }

    @Test
    fun mapResultToIdentifyState_mapsAllEdrResultVariantsAndHttpCodes() {
        runBlocking {
            val successResult = EdrResult.Success(
                summary = "temp: 20.0 C",
                timestampIso = "2026-12-07T12:00:00Z",
                rawJson = "{}",
                coverage = null,
            )
            val succeeded = PointIdentifyService.mapResultToIdentifyState(1L, "attr", successResult)
            assertTrue(succeeded is IdentifyState.Succeeded)
            assertEquals("temp: 20.0 C", succeeded.summary)

            val rateLimited = PointIdentifyService.mapResultToIdentifyState(
                2L,
                "attr",
                EdrResult.RateLimited(retryAfterSeconds = 30L, message = "Slow down"),
            )
            assertTrue(rateLimited is IdentifyState.RateLimited)
            assertEquals("Rate limited (30s): Slow down", rateLimited.summary)

            val mapped404 = PointIdentifyService.mapResultToIdentifyState(
                3L,
                "host",
                EdrResult.UpstreamError(404, "Not Found", retryable = false),
            ) as IdentifyState.Failed
            assertEquals(3L, mapped404.requestId)
            assertEquals("host", mapped404.attribution)
            assertEquals(
                "No point telemetry available at this coordinate. Add a regional OGC API - EDR server in Map Layers.",
                mapped404.summary,
            )
            assertEquals(404, mapped404.result?.httpCode)

            val mapped400 = PointIdentifyService.mapResultToIdentifyState(
                4L,
                "host",
                EdrResult.UpstreamError(400, "Bad Request", retryable = false),
            ) as IdentifyState.Failed
            assertTrue(mapped400.summary.contains("Endpoint rejected EDR position query"))

            val mapped503 = PointIdentifyService.mapResultToIdentifyState(
                5L,
                "host",
                EdrResult.UpstreamError(503, "Service Unavailable", retryable = true),
            ) as IdentifyState.Failed
            assertEquals("Telemetry server temporarily busy. Retry shortly.", mapped503.summary)

            val mappedCode0 = PointIdentifyService.mapResultToIdentifyState(
                6L,
                "host",
                EdrResult.UpstreamError(0, "Local error", retryable = false),
            ) as IdentifyState.Failed
            assertEquals(6L, mappedCode0.requestId)
            assertEquals("EDR Error: Local error", mappedCode0.summary)
            assertEquals(0, mappedCode0.result?.httpCode)

            val mappedOffline = PointIdentifyService.mapResultToIdentifyState(
                7L,
                "host",
                EdrResult.Offline("No route"),
            ) as IdentifyState.Offline
            assertEquals("Offline: No route", mappedOffline.summary)
        }
    }

    @Implements(value = OgcEdrClient::class, isInAndroidSdk = false)
    class ThrowingMessageShadowOgcEdrClient {
        @Implementation
        fun __constructor__(
            httpClient: OkHttpClient,
            baseUrl: String,
            credentialProvider: OgcCredentialProvider,
        ) {
            throw IllegalStateException("Unexpected EDR failure")
        }
    }

    @Implements(value = OgcEdrClient::class, isInAndroidSdk = false)
    class ThrowingNullMessageShadowOgcEdrClient {
        @Implementation
        fun __constructor__(
            httpClient: OkHttpClient,
            baseUrl: String,
            credentialProvider: OgcCredentialProvider,
        ) {
            throw IllegalStateException()
        }
    }
}
