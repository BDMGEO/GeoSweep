package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.diagnostics.BootHealth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class WidgetSnapshotWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val requestedWidgetId = inputData.getInt(KEY_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val forceRefresh = inputData.getBoolean(KEY_FORCE_REFRESH, false)
        val keepPausedAfterLoad = inputData.getBoolean(KEY_KEEP_PAUSED_AFTER_LOAD, false)
        val fetchToken = inputData.getString(KEY_FETCH_TOKEN)

        if (!forceRefresh && !keepPausedAfterLoad && isPowerSaveMode(applicationContext)) {
            return Result.retry()
        }

        if (!AppServicesContainer.isInitialized) {
            if (BootHealth.isSafeModePersisted(applicationContext)) {
                if (keepPausedAfterLoad &&
                    requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID &&
                    consumeIfMatchingFetchToken(requestedWidgetId, fetchToken)
                ) {
                    WidgetViewportStore.setFetchingSingleFrame(applicationContext, requestedWidgetId, false)
                    WidgetViewportStore.setFeedMode(applicationContext, requestedWidgetId, WidgetFeedMode.PAUSED)
                    publishWidgetUpdate(applicationContext, requestedWidgetId)
                }
                return Result.success()
            }
            AppServicesContainer.initialize(applicationContext)
        }

        val anyOfflineFallback = try {
            renderAndPublishWidgets(
                context = applicationContext,
                requestedWidgetId = requestedWidgetId,
                forceRefresh = forceRefresh,
                keepPausedAfterLoad = keepPausedAfterLoad,
                skipPaused = !keepPausedAfterLoad,
                fetchToken = fetchToken,
            )
        } finally {
            if (keepPausedAfterLoad && requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                if (consumeIfMatchingFetchToken(requestedWidgetId, fetchToken)) {
                    WidgetViewportStore.setFetchingSingleFrame(applicationContext, requestedWidgetId, false)
                    WidgetViewportStore.setFeedMode(applicationContext, requestedWidgetId, WidgetFeedMode.PAUSED)
                    publishWidgetUpdate(applicationContext, requestedWidgetId)
                } else if (!hasActiveSingleFrameToken(requestedWidgetId) &&
                    WidgetViewportStore.get(applicationContext, requestedWidgetId).isFetchingSingleFrame
                ) {
                    // Recover orphaned LOADING... state after process death and preserve keepPausedAfterLoad.
                    WidgetViewportStore.setFetchingSingleFrame(applicationContext, requestedWidgetId, false)
                    WidgetViewportStore.setFeedMode(applicationContext, requestedWidgetId, WidgetFeedMode.PAUSED)
                    publishWidgetUpdate(applicationContext, requestedWidgetId)
                }
            }
        }
        return if (!keepPausedAfterLoad && anyOfflineFallback && shouldRetryOfflineFallback(runAttemptCount)) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        const val KEY_APP_WIDGET_ID = "app_widget_id"
        const val KEY_FORCE_REFRESH = "force_refresh"
        const val KEY_KEEP_PAUSED_AFTER_LOAD = "keep_paused_after_load"
        const val KEY_FETCH_TOKEN = "fetch_token"
        private const val UNIQUE_PERIODIC_WORK = "geoauto_widget_periodic_refresh"
        private const val ACTION_RENDER_AWAIT_TIMEOUT_MS = 8_000L
        private val immediateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val activeSingleFrameTokens = ConcurrentHashMap<Int, String>()
        private val widgetRenderMutexes = ConcurrentHashMap<Int, Mutex>()

        internal fun registerSingleFrameFetchToken(appWidgetId: Int, token: String) {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || token.isBlank()) return
            activeSingleFrameTokens[appWidgetId] = token
        }

        internal fun consumeIfMatchingFetchToken(appWidgetId: Int, fetchToken: String?): Boolean {
            if (fetchToken.isNullOrBlank()) return !activeSingleFrameTokens.containsKey(appWidgetId)
            return activeSingleFrameTokens.remove(appWidgetId, fetchToken)
        }

        internal fun clearSingleFrameFetchToken(appWidgetId: Int) {
            activeSingleFrameTokens.remove(appWidgetId)
        }

        internal fun hasActiveSingleFrameToken(appWidgetId: Int): Boolean =
            activeSingleFrameTokens.containsKey(appWidgetId)

        internal fun clearSingleFrameFetchTokensForTest() {
            activeSingleFrameTokens.clear()
        }

        private fun installedWidgetIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, GeoMapAppWidgetReceiver::class.java))

        fun hasInstalledWidgets(context: Context): Boolean =
            installedWidgetIds(context).isNotEmpty()

        internal fun isInstalled(context: Context, appWidgetId: Int): Boolean =
            appWidgetId in installedWidgetIds(context)

        internal suspend fun renderAndPublishWidgets(
            context: Context,
            requestedWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
            forceRefresh: Boolean = false,
            keepPausedAfterLoad: Boolean = false,
            skipPaused: Boolean = false,
            fetchToken: String? = null,
        ): Boolean {
            val appContext = context.applicationContext
            val installedIds = installedWidgetIds(appContext)
            val targetIds = if (requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                installedIds.filter { it == requestedWidgetId }
            } else {
                installedIds.toList()
            }
            if (targetIds.isEmpty()) return false

            var anyOfflineFallback = false
            for (widgetId in targetIds) {
                if (!isInstalled(appContext, widgetId)) continue
                val widgetMutex = widgetRenderMutexes.computeIfAbsent(widgetId) { Mutex() }
                widgetMutex.withLock {
                    if (!isInstalled(appContext, widgetId)) return@withLock
                    if (skipPaused && WidgetViewportStore.getFeedMode(appContext, widgetId) == WidgetFeedMode.PAUSED) {
                        return@withLock
                    }
                    try {
                        val rendered = WidgetSnapshotRenderer.renderToCacheFile(
                            context = appContext,
                            appWidgetId = widgetId,
                            forceRefresh = forceRefresh
                        )
                        if (rendered.offlineFallback) {
                            anyOfflineFallback = true
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        WidgetSnapshotRenderer.markFailedIfInstalled(appContext, widgetId)
                        anyOfflineFallback = true
                    } finally {
                        if (keepPausedAfterLoad) {
                            if (consumeIfMatchingFetchToken(widgetId, fetchToken)) {
                                WidgetViewportStore.setFetchingSingleFrame(appContext, widgetId, false)
                                WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.PAUSED)
                            } else if (!hasActiveSingleFrameToken(widgetId) &&
                                WidgetViewportStore.get(appContext, widgetId).isFetchingSingleFrame
                            ) {
                                WidgetViewportStore.setFetchingSingleFrame(appContext, widgetId, false)
                                WidgetViewportStore.setFeedMode(appContext, widgetId, WidgetFeedMode.PAUSED)
                            }
                        }
                    }
                }
            }
            publishWidgetUpdate(appContext, requestedWidgetId)
            return anyOfflineFallback
        }

        internal suspend fun publishWidgetUpdate(
            context: Context,
            requestedWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
        ) {
            val appContext = context.applicationContext
            val widget = GeoMapAppWidget()
            val manager = GlanceAppWidgetManager(appContext)
            val allGlanceIds = runCatching { manager.getGlanceIds(GeoMapAppWidget::class.java) }.getOrDefault(emptyList())
            val matchingIds = if (requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                allGlanceIds.filter { id ->
                    runCatching { manager.getAppWidgetId(id) }.getOrNull() == requestedWidgetId
                }
            } else {
                allGlanceIds
            }
            val nonce = System.currentTimeMillis()
            if (matchingIds.isNotEmpty()) {
                for (glanceId in matchingIds) {
                    runCatching {
                        updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                            prefs.toMutablePreferences().apply {
                                this[WIDGET_SYNC_NONCE_KEY] = nonce
                            }
                        }
                    }
                    runCatching { widget.update(appContext, glanceId) }
                }
                return
            }
            if (requestedWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { widget.updateAll(appContext) }
            }
        }

        fun cancelWidget(context: Context, appWidgetId: Int) {
            clearSingleFrameFetchToken(appWidgetId)
            WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(appWidgetId))
        }

        fun cancelPeriodicUpdates(context: Context, appWidgetId: Int) {
            WorkManager.getInstance(context).cancelUniqueWork(uniquePeriodicWorkName(appWidgetId))
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_WORK)
        }

        fun uniqueWorkName(appWidgetId: Int): String = "geosweep_widget_$appWidgetId"

        fun uniquePeriodicWorkName(appWidgetId: Int): String = "geosweep_widget_periodic_$appWidgetId"

        fun connectedConstraints(): Constraints =
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

        fun periodicSyncConstraints(): Constraints =
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build()

        internal fun isPowerSaveMode(context: Context): Boolean =
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true

        fun enqueueSingleLatestFrame(
            context: Context,
            appWidgetId: Int,
            keepPausedAfterLoad: Boolean = true,
            fetchToken: String? = null,
        ) {
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && !isInstalled(context, appWidgetId)) return
            if (keepPausedAfterLoad && !fetchToken.isNullOrBlank()) {
                registerSingleFrameFetchToken(appWidgetId, fetchToken)
            }
            val request = OneTimeWorkRequestBuilder<WidgetSnapshotWorker>()
                .setConstraints(connectedConstraints())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    DEFAULT_BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS,
                )
                .setInputData(
                    workDataOf(
                        KEY_APP_WIDGET_ID to appWidgetId,
                        KEY_FORCE_REFRESH to true,
                        KEY_KEEP_PAUSED_AFTER_LOAD to keepPausedAfterLoad,
                        KEY_FETCH_TOKEN to fetchToken,
                    ),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(appWidgetId),
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun schedulePeriodicUpdates(
            context: Context,
            appWidgetId: Int,
            intervalMinutes: Long = 15L,
        ) {
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && !isInstalled(context, appWidgetId)) return
            val request = PeriodicWorkRequestBuilder<WidgetSnapshotWorker>(
                normalizePeriodicInterval(intervalMinutes),
                TimeUnit.MINUTES,
            )
                .setConstraints(periodicSyncConstraints())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    DEFAULT_BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS,
                )
                .setInputData(workDataOf(KEY_APP_WIDGET_ID to appWidgetId))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                uniquePeriodicWorkName(appWidgetId),
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun enqueueNow(
            context: Context,
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
        ) {
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && !isInstalled(context, appWidgetId)) return
            val request = OneTimeWorkRequestBuilder<WidgetSnapshotWorker>()
                .setConstraints(connectedConstraints())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    DEFAULT_BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS,
                )
                .setInputData(workDataOf(KEY_APP_WIDGET_ID to appWidgetId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(appWidgetId),
                oneTimeWorkPolicy(),
                request
            )
        }

        /**
         * Renders and publishes the widget snapshot immediately in-process (bypassing
         * JobScheduler latency and working offline from disk cache) and enqueues
         * `NetworkType.CONNECTED` WorkManager recovery only if offline fallback occurs.
         */
        fun refreshNow(
            context: Context,
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
            forceRefresh: Boolean = false
        ) {
            val appContext = context.applicationContext
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && !isInstalled(appContext, appWidgetId)) return
            if (!forceRefresh && isPowerSaveMode(appContext)) {
                return
            }
            immediateScope.launch {
                val offlineFallback = runCatching {
                    renderAndPublishWidgets(
                        context = appContext,
                        requestedWidgetId = appWidgetId,
                        forceRefresh = forceRefresh,
                        skipPaused = true,
                    )
                }.getOrDefault(true)
                if (offlineFallback) {
                    val isPausedOrFetching = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && (
                        hasActiveSingleFrameToken(appWidgetId) ||
                            WidgetViewportStore.getFeedMode(appContext, appWidgetId) == WidgetFeedMode.PAUSED
                        )
                    if (!isPausedOrFetching) {
                        enqueueNow(appContext, appWidgetId)
                    }
                }
            }
        }

        /**
         * Executes an interactive widget action render immediately and awaits up to
         * [ACTION_RENDER_AWAIT_TIMEOUT_MS] so active `AppWidgetSession` button taps update on screen
         * right away without blocking forever if upstream tiles hang.
         */
        suspend fun refreshAndAwaitBounded(
            context: Context,
            appWidgetId: Int,
            forceRefresh: Boolean = false
        ) {
            val appContext = context.applicationContext
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && !isInstalled(appContext, appWidgetId)) return
            val job = immediateScope.launch {
                val offlineFallback = runCatching {
                    renderAndPublishWidgets(appContext, appWidgetId, forceRefresh)
                }.getOrDefault(true)
                if (offlineFallback) {
                    enqueueNow(appContext, appWidgetId)
                }
            }
            val finishedInTime = withTimeoutOrNull(ACTION_RENDER_AWAIT_TIMEOUT_MS) {
                job.join()
                true
            } ?: false
            if (!finishedInTime) {
                enqueueNow(appContext, appWidgetId)
            }
        }

        fun schedulePeriodic(context: Context, intervalMinutes: Long = 15L) {
            val request = PeriodicWorkRequestBuilder<WidgetSnapshotWorker>(
                normalizePeriodicInterval(intervalMinutes),
                TimeUnit.MINUTES
            )
                .setConstraints(periodicSyncConstraints())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    DEFAULT_BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        internal fun normalizePeriodicInterval(intervalMinutes: Long): Long =
            intervalMinutes.coerceAtLeast(15L)

        internal fun oneTimeWorkPolicy(): ExistingWorkPolicy = ExistingWorkPolicy.REPLACE

        internal fun shouldRetryOfflineFallback(runAttemptCount: Int): Boolean =
            runAttemptCount < MAX_OFFLINE_FALLBACK_RETRIES

        internal const val DEFAULT_BACKOFF_DELAY_SECONDS = 30L
        private const val MAX_OFFLINE_FALLBACK_RETRIES = 3
    }
}
