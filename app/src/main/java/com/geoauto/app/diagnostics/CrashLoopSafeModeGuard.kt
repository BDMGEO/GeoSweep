package com.geoauto.app.diagnostics

import android.content.Context
import androidx.core.content.edit

/** Minimal persistence seam so crash-loop logic stays unit-testable without Android. */
interface BootHealthStore {
    fun loadFailureTimestamps(): List<Long>
    fun saveFailureTimestamps(timestamps: List<Long>)
}

/** SharedPreferences-backed store for process crash-loop tracking. */
class SharedPreferencesBootHealthStore(context: Context) : BootHealthStore {
    private val prefs = context.applicationContext
        .getSharedPreferences("geoauto_boot_health", Context.MODE_PRIVATE)

    override fun loadFailureTimestamps(): List<Long> =
        parseTimestamps(prefs.getString(KEY, ""))

    override fun saveFailureTimestamps(timestamps: List<Long>) {
        // commit(): the write must survive an immediate crash.
        prefs.edit(commit = true) {
            putString(KEY, timestamps.joinToString(","))
        }
    }

    internal companion object {
        private const val KEY = "start_timestamps_ms"

        internal fun parseTimestamps(raw: String?): List<Long> =
            raw.orEmpty()
                .split(',')
                .mapNotNull { token -> token.trim().toLongOrNull()?.takeIf { it >= 0L } }
    }
}

/**
 * Crash-loop watchdog (reviewed from the blockers pack, ADR-006 S-12).
 * Call [onAppStart] at UI launch and [markBootHealthy] once the first frame has been stable.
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
        val stored = store.loadFailureTimestamps()
        val recent = if (stored.any { it > now }) {
            // Wall clock rolled back (or stored data is from the future): reset cleanly.
            listOf(now)
        } else {
            stored.filter { now - it in 0..windowMs } + now
        }
        store.saveFailureTimestamps(recent)
        return recent.size >= threshold
    }

    fun markBootHealthy() = store.saveFailureTimestamps(emptyList())

    companion object {
        const val DEFAULT_THRESHOLD = 3
        const val DEFAULT_WINDOW_MS = 10_000L
    }
}
