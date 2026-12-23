package com.geoauto.app.diagnostics

import android.content.Context

/**
 * Process-wide crash-loop state.
 *
 * Invoke [recordUiLaunch] (or [recordStart]) only from UI launch (`MainActivity.onCreate`) —
 * never from `Application.onCreate` — so background Glance widget updates, Android Auto car
 * sessions, or service starts do not falsely increment the UI crash-loop counter.
 */
object BootHealth {
    @Volatile
    var safeMode: Boolean = false
        private set

    private var guard: CrashLoopSafeModeGuard? = null
    private var recordedInProcess: Boolean = false

    /**
     * Records a UI launch once per process lifetime so configuration changes (such as screen
     * rotation recreating `MainActivity`) do not count as repeated crash starts.
     */
    @Synchronized
    fun recordUiLaunch(context: Context): Boolean {
        if (!recordedInProcess) {
            recordStart(context)
            recordedInProcess = true
        }
        return safeMode
    }

    /**
     * Records a UI start directly. Prefer [recordUiLaunch] from `MainActivity.onCreate` so
     * in-process activity recreations are deduplicated.
     */
    @Synchronized
    fun recordStart(context: Context) {
        val g = CrashLoopSafeModeGuard(SharedPreferencesBootHealthStore(context)).also { guard = it }
        safeMode = g.onAppStart()
    }

    /**
     * Read-only check for whether a crash loop is already persisted, without incrementing the
     * counter. Safe to call from `Application.onCreate` to avoid eager native initialization
     * while Safe Mode is active.
     */
    @Synchronized
    fun isSafeModePersisted(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        threshold: Int = CrashLoopSafeModeGuard.DEFAULT_THRESHOLD,
        windowMs: Long = CrashLoopSafeModeGuard.DEFAULT_WINDOW_MS,
    ): Boolean {
        val stored = SharedPreferencesBootHealthStore(context).loadFailureTimestamps()
        if (stored.any { it > nowMs }) return false
        return stored.count { nowMs - it in 0..windowMs } >= threshold
    }

    @Synchronized
    fun markHealthy() {
        guard?.markBootHealthy()
        safeMode = false
    }
}
