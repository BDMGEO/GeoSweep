package com.geoauto.app.ui.map

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.map.RangeRingGeometryBuilder
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.ui.components.RadarFreshnessStatus
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class HudStateAndBackoffTest {

    @Test
    fun fairUseBackoffPublishesCooldownStateFlowAndExpiresCleanly() {
        var nowMs = 1_700_000_000_000L
        val interceptor = FairUseBackoffInterceptor(clockEpochMs = { nowMs })
        assertNull(interceptor.activeCooldown.value)
        assertNull(interceptor.remainingCooldownSeconds())

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "45")
                    .body("rate limited".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://api.example.test/tiles/0/0/0").build()).execute().close()

        val active = interceptor.activeCooldown.value
        assertNotNull(active)
        assertEquals("api.example.test", active!!.host)
        assertEquals(45, interceptor.remainingCooldownSeconds())

        nowMs += 46_000L
        assertNull(interceptor.remainingCooldownSeconds())
        assertNull(interceptor.activeCooldown.value)
    }

    @Test
    fun rangeRingsSupportBothImperialAndMetricUnitsWithSameGeodesicRadii() {
        val imperial = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.IMPERIAL)
        val metric = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.METRIC)

        assertEquals(listOf("1 mi", "2.5 mi", "5 mi"), imperial.map { it.label })
        assertEquals(listOf("1.6 km", "4.0 km", "8.0 km"), metric.map { it.label })
        assertEquals(imperial.map { it.miles }, metric.map { it.miles })
        assertEquals(imperial.map { it.dashPattern }, metric.map { it.dashPattern })
    }

    @Test
    fun staleDataPolicyTransitionsLiveToStaleAtTenMinutes() {
        val now = Instant.parse("2026-12-07T02:00:00Z")
        val freshTs = Instant.parse("2026-12-07T01:55:00Z")
        val staleTs = Instant.parse("2026-12-07T01:50:00Z")

        val freshStatus = if (StaleDataPolicy.isStale(freshTs, deviceNow = now)) {
            RadarFreshnessStatus.STALE
        } else {
            RadarFreshnessStatus.LIVE
        }
        val staleStatus = if (StaleDataPolicy.isStale(staleTs, deviceNow = now)) {
            RadarFreshnessStatus.STALE
        } else {
            RadarFreshnessStatus.LIVE
        }

        assertEquals(RadarFreshnessStatus.LIVE, freshStatus)
        assertEquals(RadarFreshnessStatus.STALE, staleStatus)
        assertTrue(StaleDataPolicy.ageDuration(staleTs, deviceNow = now).toMinutes() == 10L)
    }
}
