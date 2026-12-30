package com.geoauto.app.temporal

import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.data.OgcEdrClient
import com.geoauto.app.networking.SixHourImageryCachePolicy
import com.geoauto.app.networking.TileReuseInterceptor
import com.geoauto.app.networking.TileTraffic
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PublishedScanTest {
    private val now = Instant.parse("2026-12-05T12:32:00Z")
    private val calls = AtomicInteger()
    private var elapsed = 0L
    private var valid = "2026-12-05T12:30:00Z"
    private var code = 200
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        calls.incrementAndGet()
        val body = """{"meta":{"site":"USCOMP","product":"N0Q","valid":"$valid"}}"""
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(if (chain.request().url.toString() == DefaultEndpoints.IEM_RADAR_METADATA) code else 404)
            .message("fixture").body(body.toResponseBody()).build()
    }.build()

    @Test
    fun metadataReachesSharedPacerWhileAllTileDispatcherSlotsAreBusy() = runBlocking {
        val busy = CountDownLatch(6)
        val release = CountDownLatch(1)
        val backoff = FairUseBackoffInterceptor()
        val shared = OkHttpClient.Builder()
            .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 6 })
            .addInterceptor { chain ->
                if (chain.request().url.toString() != DefaultEndpoints.IEM_RADAR_METADATA) {
                    busy.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                }
                chain.proceed(chain.request())
            }
            .addInterceptor(TileReuseInterceptor(SixHourImageryCachePolicy(), TileTraffic(), backoff))
            .addInterceptor(backoff)
            .addInterceptor(client.interceptors.single())
            .build()
        val jobs = List(7) { n ->
            async(start = CoroutineStart.UNDISPATCHED) {
                val url = IemRadarWmsUrlBuilder.build(timestamp = now.minusSeconds(600))
                    .replace("{bbox-epsg-3857}", "$n,0,${n + 1},1")
                OgcEdrClient.executeCancellable(shared.newCall(Request.Builder().url(url).build())).close()
            }
        }
        try {
            assertTrue(busy.await(3, TimeUnit.SECONDS))
            assertEquals(1, shared.dispatcher.queuedCallsCount())
            assertEquals(Instant.parse(valid), IemRadarScanClient(shared, { now }).latest())
            assertEquals(1, calls.get())
        } finally {
            release.countDown()
            jobs.awaitAll()
        }
    }

    @Test
    fun publishedScanCanBeatClockEstimateAndStartupSharesLookup() = runBlocking {
        var clock = now
        val scans = IemRadarScanClient(client, { clock }, { elapsed })
        val published = Instant.parse(valid)
        assertEquals(List(3) { published }, List(3) { async { scans.latest() } }.awaitAll())
        elapsed += 60_000_000_000L
        assertEquals(published, scans.latest())
        assertEquals(1, calls.get())
        clock = clock.plusSeconds(600)
        code = 429
        assertEquals(published, scans.latest())
        assertEquals(published, scans.latest())
        assertEquals(2, calls.get())
        code = 200
        elapsed += 60_000_000_000L
        valid = "2026-12-05T12:40:00Z"
        assertEquals(Instant.parse(valid), scans.latest())
    }

    @Test
    fun delayedPublicationWinsOverGuessAndInvalidMetadataUsesSafeFallback() = runBlocking {
        val scans = IemRadarScanClient(client, { now }, { elapsed })
        valid = "2026-12-05T12:20:00Z"
        assertEquals(Instant.parse(valid), scans.latest())
        for (bad in listOf("2026-12-05T12:35:00Z", "2026-12-05T12:29:00Z", "bad")) {
            valid = bad
            assertEquals(Instant.parse("2026-12-05T12:25:00Z"), IemRadarScanClient(client, { now }).latest())
        }
    }

    @Test
    fun collectionComesFromTheTilesAndOnlyPublishedPastScansAreUsed() {
        assertEquals("https://example.test/api" to "cloud:ir", tileCollection(
            "https://example.test/api/collections/cloud%3Air/tiles/WebMercatorQuad/{z}/{y}/{x}?f=png"
        ))
        assertNull(tileCollection("https://example.test/tiles/{z}/{y}/{x}"))
        val extent = parseTemporalExtent("""{"extent":{"temporal":{
            "interval":[["2026-12-05T12:00:00Z","2026-12-05T13:00:00Z"]],
            "values":["2026-12-05T12:17:00Z","2026-12-05T12:04:00Z","2026-12-05T12:33:00Z"]
        }}}""")
        val times = generateTimeline(now, Duration.ofMinutes(10), serverExtent = extent)
        assertEquals(listOf(Instant.parse("2026-12-05T12:04:00Z"), Instant.parse("2026-12-05T12:17:00Z")), times)
        assertEquals(times.takeLast(1), generateTimeline(now, Duration.ofMinutes(10), 1, extent))
        assertTrue(generateTimeline(now, Duration.ofMinutes(10), serverExtent = extent,
            observedTimestamps = listOf(now.plusSeconds(60))).isEmpty())
    }

    @Test
    fun generatedTimesRespectGapsAndNeverInsertAnOffGridBoundary() {
        val extent = parseTemporalExtent("""{"extent":{"temporal":{"interval":[
            ["2026-12-05T12:01:00Z","2026-12-05T12:39:00Z"],
            ["2026-12-05T12:01:00Z","2026-12-05T12:09:00Z"],
            ["2026-12-05T12:24:00Z","2026-12-05T12:39:00Z"]
        ]}}}""")
        assertEquals(listOf("02", "09", "25", "32").map { Instant.parse("2026-12-05T12:${it}:00Z") },
            generateTimeline(now.plusNanos(123456), Duration.ofMinutes(7), serverExtent = extent))
        val dense = generateTimeline(now, Duration.ofMillis(17))
        assertEquals(36, dense.size)
        assertTrue(dense.all { it.toEpochMilli() % 17 == 0L })
    }

    @Test
    fun staleTimeParametersAreReplacedRegardlessOfCase() {
        val url = TemporalTileUrlBuilder.build(
            "https://example.test/{z}/{y}/{x}?DATETIME=old&Time=old&f=json", now
        ).toHttpUrl()
        assertEquals(setOf("datetime", "f"), url.queryParameterNames)
        assertEquals(now.toString(), url.queryParameter("datetime"))
        val wms = IemRadarWmsUrlBuilder.build("${IemRadarWmsUrlBuilder.ENDPOINT}?time=old", now).toHttpUrl()
        assertNull(wms.queryParameter("time"))
        assertEquals(valid, wms.queryParameter("TIME"))
    }
}
