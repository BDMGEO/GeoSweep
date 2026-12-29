package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks active single-frame fetch tokens per widget ID and provides a single shared
 * finalization path for recovering `keepPausedAfterLoad` state after completion or process death.
 */
internal object WidgetSingleFrameTokens {
    private val activeTokens = ConcurrentHashMap<Int, String>()

    fun register(appWidgetId: Int, token: String) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || token.isBlank()) return
        activeTokens[appWidgetId] = token
    }

    fun consumeIfMatching(appWidgetId: Int, fetchToken: String?): Boolean {
        if (fetchToken.isNullOrBlank()) return !activeTokens.containsKey(appWidgetId)
        return activeTokens.remove(appWidgetId, fetchToken)
    }

    fun clear(appWidgetId: Int) {
        activeTokens.remove(appWidgetId)
    }

    fun hasActive(appWidgetId: Int): Boolean = activeTokens.containsKey(appWidgetId)

    fun clearAllForTest() {
        activeTokens.clear()
    }

    /**
     * Clears `isFetchingSingleFrame` and restores `PAUSED` mode when either the matching
     * token completes or an orphaned loading state is detected with no active token.
     * Returns true if widget state was updated.
     */
    suspend fun finalizeIfNeeded(context: Context, appWidgetId: Int, fetchToken: String?): Boolean {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return false
        val matched = consumeIfMatching(appWidgetId, fetchToken)
        val orphaned = !matched && !hasActive(appWidgetId) &&
            WidgetViewportStore.get(context, appWidgetId).isFetchingSingleFrame
        if (matched || orphaned) {
            WidgetViewportStore.setFetchingSingleFrame(context, appWidgetId, false)
            WidgetViewportStore.setFeedMode(context, appWidgetId, WidgetFeedMode.PAUSED)
            return true
        }
        return false
    }
}
