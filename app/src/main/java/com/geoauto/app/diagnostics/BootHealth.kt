package com.geoauto.app.diagnostics

import android.content.Context

/** Process-wide crash-loop state. Call [recordStart] from Application.onCreate. */
object BootHealth {
    @Volatile
    var safeMode: Boolean = false
        private set

    private var guard: CrashLoopSafeModeGuard? = null

    @Synchronized
    fun recordStart(context: Context) {
        val g = CrashLoopSafeModeGuard(SharedPreferencesBootHealthStore(context)).also { guard = it }
        safeMode = g.onAppStart()
    }

    @Synchronized
    fun markHealthy() {
        guard?.markBootHealthy()
        safeMode = false
    }
}