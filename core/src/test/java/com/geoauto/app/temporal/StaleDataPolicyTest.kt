package com.geoauto.app.temporal

import com.geoauto.app.networking.ServerClockInterceptor
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class StaleDataPolicyTest {
    @Test
    fun tenMinuteThresholdIsInclusive() {
        val dataTime = Instant.parse("2026-12-07T00:00:00Z")

        assertFalse(
            StaleDataPolicy.isStale(
                dataTimestamp = dataTime,
                deviceNow = dataTime.plusSeconds(599)
            )
        )
        assertTrue(
            StaleDataPolicy.isStale(
                dataTimestamp = dataTime,
                deviceNow = dataTime.plusSeconds(600)
            )
        )
        assertTrue(
            StaleDataPolicy.isStale(
                dataTimestamp = dataTime,
                deviceNow = dataTime.plus(Duration.ofMinutes(15))
            )
        )
        assertTrue(StaleDataPolicy.isStale(dataTimestamp = null, deviceNow = dataTime))
    }

    @Test
    fun anchorsEvaluationToHttpDateServerClockOffset() {
        val serverNow = Instant.parse("2026-12-06T14:00:00Z")
        // Device clock is 20 minutes fast compared to server UTC
        val deviceNow = serverNow.plus(Duration.ofMinutes(20))
        val clockInterceptor = ServerClockInterceptor(clockEpochMs = { deviceNow.toEpochMilli() })

        val client = OkHttpClient.Builder()
            .addInterceptor(clockInterceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Date", "Sun, 06 Dec 2026 14:00:00 GMT")
                    .body("".toResponseBody())
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://api.weather.gov/time").build()).execute().close()

        // Data is 5 minutes old relative to server time (25 min relative to skewed device clock) -> NOT stale
        val freshFrame = serverNow.minus(Duration.ofMinutes(5))
        assertFalse(StaleDataPolicy.isStale(freshFrame, clockInterceptor, deviceNow))

        // Data is exactly 10 minutes old relative to server time -> stale
        val boundaryFrame = serverNow.minus(Duration.ofMinutes(10))
        assertTrue(StaleDataPolicy.isStale(boundaryFrame, clockInterceptor, deviceNow))
    }
}
