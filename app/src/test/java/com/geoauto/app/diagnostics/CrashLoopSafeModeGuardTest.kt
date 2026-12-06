package com.geoauto.app.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLoopSafeModeGuardTest {
    private class FakeStore : BootHealthStore {
        var data: List<Long> = emptyList()
        override fun loadFailureTimestamps() = data
        override fun saveFailureTimestamps(timestamps: List<Long>) { data = timestamps }
    }

    @Test
    fun entersSafeModeOnThirdStartWithinWindow() {
        var now = 1_000L
        val guard = CrashLoopSafeModeGuard(FakeStore(), { now })
        assertFalse(guard.onAppStart())
        now += 2_000
        assertFalse(guard.onAppStart())
        now += 2_000
        assertTrue(guard.onAppStart())
    }

    @Test
    fun startsOutsideWindowAreForgotten() {
        var now = 0L
        val store = FakeStore()
        val guard = CrashLoopSafeModeGuard(store, { now })
        guard.onAppStart()
        now += 60_000
        guard.onAppStart()
        now += 60_000
        assertFalse(guard.onAppStart())
        assertEquals(1, store.data.size)
    }

    @Test
    fun healthyBootResetsCounter() {
        var now = 0L
        val guard = CrashLoopSafeModeGuard(FakeStore(), { now })
        guard.onAppStart(); now += 1_000
        guard.onAppStart(); now += 1_000
        guard.markBootHealthy()
        assertFalse(guard.onAppStart())
    }

    @Test
    fun clockGoingBackwardsDropsStaleEntries() {
        val store = FakeStore().apply { data = listOf(1_000_000L, 1_000_001L) }
        val guard = CrashLoopSafeModeGuard(store, { 5L })
        assertFalse(guard.onAppStart())
    }
}
