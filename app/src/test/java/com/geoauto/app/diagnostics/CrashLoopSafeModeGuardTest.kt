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
        assertEquals(listOf(5L), store.data)
    }

    @Test
    fun clockRollbackWithMixedPastAndFutureEntriesResetsAndStillDetectsSubsequentCrashLoop() {
        var now = 10_000L
        val store = FakeStore().apply { data = listOf(9_000L, 9_500L, 50_000L) }
        val guard = CrashLoopSafeModeGuard(store, { now })

        // Future timestamp indicates clock rollback -> resets cleanly to current start only.
        assertFalse(guard.onAppStart())
        assertEquals(listOf(10_000L), store.data)

        // Subsequent real crash loop within window still triggers safe mode.
        now += 1_000L
        assertFalse(guard.onAppStart())
        now += 1_000L
        assertTrue(guard.onAppStart())
    }

    @Test
    fun corruptedPreferenceStringsAreParsedSafely() {
        assertEquals(
            emptyList<Long>(),
            SharedPreferencesBootHealthStore.parseTimestamps(null),
        )
        assertEquals(
            emptyList<Long>(),
            SharedPreferencesBootHealthStore.parseTimestamps(""),
        )
        assertEquals(
            emptyList<Long>(),
            SharedPreferencesBootHealthStore.parseTimestamps("corrupt,NaN,999999999999999999999999,-42"),
        )
        assertEquals(
            listOf(0L, 1_000L, 2_500L),
            SharedPreferencesBootHealthStore.parseTimestamps(" 0 , bad , -1 , 1000 ,, 2500 , "),
        )
    }
}
