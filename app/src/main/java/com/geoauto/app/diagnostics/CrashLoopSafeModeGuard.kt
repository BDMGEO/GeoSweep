package com.geoauto.app.diagnostics

import android.content.Context

/** Minimal persistence seam so crash-loop logic stays unit-testable without Android. */
interface BootHealthStore {
    fun loadFailureTimestamps(): List<Long>
    fun saveFailureTimestamps(timestamps: List<Long>)
}

/** SharedPreferences-backed store. Not wired into the app yet. */
class SharedPreferencesBootHealthStore(context: Context) : BootHealthStore {
    private val prefs = context.applicationContext
        .getSharedPreferences("geoauto_boot_health", Context.MODE_PRIVATE)

    override fun loadFailureTimestamps(): List<Long> =
        prefs.getString(KEY, "").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }

    override fun saveFailureTimestamps(timestamps: List<Long>) {
        // commit(): the write must survive an immediate crash.
        prefs.edit().putString(KEY, timestamps.joinToString(",")).commit()
    }

    private companion object { const val KEY = "start_timestamps_ms" }
}

/**
 * Crash-loop watchdog (reviewed from the blockers pack, ADR-006 S-12).
 * Call [onAppStart] at process start and [markBootHealthy] once the first frame has been stable.
 * Safe mode is entered when [threshold] starts happen without a healthy mark inside [windowMs].
 * Unlike the pack's plain counter, old unhealthy starts outside the window are forgotten so a
 * slow-burning failure over days does not trap the user in safe mode.
 */
class CrashLoopSafeModeGuard(
    private val store: BootHealthStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val threshold: Int = DEFAULT_THRESHOLD,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
) {
    /** Records this start; returns true when safe mode should be shown. */
    fun onAppStart(): Boolean {
        val now = clock()
        val recent = store.loadFailureTimestamps().filter { now - it in 0..windowMs } + now
        store.saveFailureTimestamps(recent)
        return recent.size >= threshold
    }

    fun markBootHealthy() = store.saveFailureTimestamps(emptyList())

    companion object {
        const val DEFAULT_THRESHOLD = 3
        const val DEFAULT_WINDOW_MS = 10_000L
    }
}
