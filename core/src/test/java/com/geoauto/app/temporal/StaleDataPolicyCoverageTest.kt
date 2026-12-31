package com.geoauto.app.temporal

import com.geoauto.app.networking.ServerClockInterceptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class StaleDataPolicyCoverageTest {
    @Test
    fun isStaleWithServerClockUsesDefaultDeviceNowAndThreshold() {
        val serverClock = ServerClockInterceptor()

        assertFalse(
            StaleDataPolicy.isStale(
                dataTimestamp = Instant.now().minusSeconds(60),
                serverClock = serverClock
            )
        )
        assertTrue(
            StaleDataPolicy.isStale(
                dataTimestamp = Instant.now().minus(Duration.ofMinutes(15)),
                serverClock = serverClock
            )
        )
    }

    @Test
    fun ageDurationUsesDefaultDeviceNowAndServerClockOffset() {
        val recentTimestamp = Instant.now().minusSeconds(30)

        val defaultAge = StaleDataPolicy.ageDuration(dataTimestamp = recentTimestamp)
        assertTrue(defaultAge >= Duration.ofSeconds(25))
        assertTrue(defaultAge < Duration.ofMinutes(5))

        val explicitNowAge = StaleDataPolicy.ageDuration(
            dataTimestamp = Instant.EPOCH,
            deviceNow = Instant.EPOCH.plusSeconds(42)
        )
        assertEquals(Duration.ofSeconds(42), explicitNowAge)

        val offsetOnlyAge = StaleDataPolicy.ageDuration(
            dataTimestamp = recentTimestamp,
            serverClockOffsetMs = 5_000L
        )
        assertTrue(offsetOnlyAge >= Duration.ofSeconds(30))
        assertTrue(offsetOnlyAge < Duration.ofMinutes(5))
    }
}
