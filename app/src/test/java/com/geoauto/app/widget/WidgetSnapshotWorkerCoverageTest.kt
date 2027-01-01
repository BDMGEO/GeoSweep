package com.geoauto.app.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.PowerManager
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.close
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.diagnostics.SharedPreferencesBootHealthStore
import com.geoauto.app.networking.SharedOkHttpFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetSnapshotWorkerCoverageTest {

    private lateinit var appContext: Context
    private var testWorkManager: WorkManagerImpl? = null

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        resetAppServices(appContext)
        WidgetSingleFrameTokens.clearAllForTest()
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(false)

        val directExecutor = Executor { it.run() }
        val config = Configuration.Builder()
            .setExecutor(directExecutor)
            .setTaskExecutor(directExecutor)
            .setGreedySchedulerEnabled(false)
            .build()
        val taskExecutor = WorkManagerTaskExecutor(directExecutor)
        testWorkManager = (Class.forName("androidx.work.impl.WorkManagerImplExtKt")
            .getMethod(
                "createTestWorkManager",
                Context::class.java,
                Configuration::class.java,
                TaskExecutor::class.java,
            )
            .invoke(null, appContext, config, taskExecutor) as WorkManagerImpl)
            .also { WorkManagerImpl.setDelegate(it) }
    }

    @After
    fun tearDown() {
        for (id in listOf(201, 202, 203, 204, 205)) {
            WidgetDecodedBitmapCache.invalidate(id)
        }
        Shadows.shadowOf(appContext.getSystemService(PowerManager::class.java))
            .setIsPowerSaveMode(false)
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        WidgetSingleFrameTokens.clearAllForTest()
        resetAppServices(appContext)
        testWorkManager?.let {
            runCatching { it.close() }
        }
        testWorkManager = null
        WorkManagerImpl.setDelegate(null)
    }

    @Test
    fun defaultArgumentEntryPoints_renderPublishAndScheduleWithDefaults() {
        runBlocking {
            val widgetId = 201
            bindWidget(widgetId)
            WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
            AppServicesContainer.initialize(appContext)
            setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.GREEN)) })

            val offlineFallback = WidgetSnapshotWorker.renderAndPublishWidgets(appContext)
            assertFalse(offlineFallback)
            assertTrue(WidgetViewportStore.frameFile(appContext, widgetId, createDir = false).isFile)

            WidgetSnapshotWorker.publishWidgetUpdate(appContext)

            val wm = WorkManager.getInstance(appContext)
            WidgetSnapshotWorker.enqueueSingleLatestFrame(appContext, widgetId)
            assertFalse(WidgetSnapshotWorker.hasActiveSingleFrameToken(widgetId))
            val singleInfos = wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId)).get()
            assertEquals(1, singleInfos.size)
            assertEquals(WorkInfo.State.ENQUEUED, singleInfos[0].state)
            assertEquals(NetworkType.CONNECTED, singleInfos[0].constraints.requiredNetworkType)

            WidgetSnapshotWorker.enqueueNow(appContext)
            val allInfos = wm.getWorkInfosForUniqueWork(
                WidgetSnapshotWorker.uniqueWorkName(AppWidgetManager.INVALID_APPWIDGET_ID)
            ).get()
            assertEquals(1, allInfos.size)
            assertEquals(WorkInfo.State.ENQUEUED, allInfos[0].state)
            assertEquals(NetworkType.CONNECTED, allInfos[0].constraints.requiredNetworkType)

            WidgetSnapshotWorker.schedulePeriodic(appContext)
            val periodicInfos = wm.getWorkInfosForUniqueWork("geoauto_widget_periodic_refresh").get()
            assertEquals(1, periodicInfos.size)
            assertEquals(WorkInfo.State.ENQUEUED, periodicInfos[0].state)
            assertEquals(NetworkType.UNMETERED, periodicInfos[0].constraints.requiredNetworkType)
            assertTrue(periodicInfos[0].constraints.requiresBatteryNotLow())
            assertEquals(15 * 60_000L, periodicInfos[0].periodicityInfo?.repeatIntervalMillis)
        }
    }

    @Test
    fun refreshNow_withDefaultArgumentsRendersInstalledWidget() {
        runBlocking {
            val widgetId = 202
            bindWidget(widgetId)
            WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
            AppServicesContainer.initialize(appContext)
            setAppHttpClient(fakeClient { chain -> pngResponse(chain.request(), createPngBytes(Color.BLUE)) })

            WidgetSnapshotWorker.refreshNow(appContext)

            awaitCondition(timeoutMs = 5_000L) {
                WidgetViewportStore.frameFile(appContext, widgetId, createDir = false).isFile
            }
            delay(50)
        }
    }

    @Test
    fun renderAndPublishWidgets_rethrowsCancellationException() {
        runBlocking {
            val widgetId = 203
            bindWidget(widgetId)
            WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
            AppServicesContainer.initialize(appContext)

            val enteredInterceptor = CompletableDeferred<Unit>()
            val releaseInterceptor = CountDownLatch(1)
            setAppHttpClient(fakeClient { chain ->
                enteredInterceptor.complete(Unit)
                releaseInterceptor.await(5, TimeUnit.SECONDS)
                errorResponse(chain.request(), 503)
            })

            var completionCause: Throwable? = null
            val job = launch(Dispatchers.Default) {
                WidgetSnapshotWorker.renderAndPublishWidgets(
                    context = appContext,
                    requestedWidgetId = widgetId,
                )
            }
            job.invokeOnCompletion { completionCause = it }

            try {
                withTimeout(5_000L) {
                    enteredInterceptor.await()
                }
                job.cancel()
                job.join()
            } finally {
                releaseInterceptor.countDown()
            }

            assertTrue(job.isCancelled)
            assertTrue(completionCause is CancellationException)
        }
    }

    @Test
    fun refreshAndAwaitBounded_enqueuesRecoveryWhenRenderTimesOut() {
        runBlocking {
            val widgetId = 204
            bindWidget(widgetId)
            WidgetViewportStore.updateDimensions(appContext, 240, 180, widgetId)
            WidgetViewportStore.markOfflineCached(appContext, widgetId, false)
            AppServicesContainer.initialize(appContext)

            val releaseInterceptor = CountDownLatch(1)
            setAppHttpClient(fakeClient { chain ->
                releaseInterceptor.await(15, TimeUnit.SECONDS)
                errorResponse(chain.request(), 503)
            })

            val recoveryId: java.util.UUID
            try {
                WidgetSnapshotWorker.refreshAndAwaitBounded(
                    context = appContext,
                    appWidgetId = widgetId,
                )
                val recoveryInfos = WorkManager.getInstance(appContext)
                    .getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId))
                    .get()
                assertEquals(1, recoveryInfos.size)
                assertEquals(WorkInfo.State.ENQUEUED, recoveryInfos[0].state)
                assertEquals(NetworkType.CONNECTED, recoveryInfos[0].constraints.requiredNetworkType)
                recoveryId = recoveryInfos[0].id
            } finally {
                releaseInterceptor.countDown()
            }

            val wm = WorkManager.getInstance(appContext)
            awaitCondition(timeoutMs = 5_000L) {
                runBlocking { WidgetViewportStore.get(appContext, widgetId).offlineCached } &&
                    wm.getWorkInfosForUniqueWork(WidgetSnapshotWorker.uniqueWorkName(widgetId)).get()
                        .any { it.state == WorkInfo.State.ENQUEUED && it.id != recoveryId }
            }
        }
    }

    private suspend fun awaitCondition(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            delay(25)
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    private fun bindWidget(appWidgetId: Int) {
        val manager = AppWidgetManager.getInstance(appContext)
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName(appContext, GeoMapAppWidgetReceiver::class.java)
        }
        Shadows.shadowOf(manager).addBoundWidget(appWidgetId, info)
    }

    private fun fakeClient(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain) })
            .build()

    private fun setAppHttpClient(client: OkHttpClient) {
        AppServicesContainer::class.java.getDeclaredField("httpClient").apply {
            isAccessible = true
            set(AppServicesContainer, client)
        }
    }

    private fun resetAppServices(context: Context) {
        if (AppServicesContainer.isInitialized) {
            runCatching { AppServicesContainer.networkMonitor.stop() }
            runCatching { AppServicesContainer.locationSessionManager.resetForTests() }
        }
        SharedOkHttpFactory.resetForTests(context)
        AppServicesContainer::class.java.getDeclaredField("initialized").apply {
            isAccessible = true
            setBoolean(AppServicesContainer, false)
        }
    }

    private fun createPngBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        return try {
            Canvas(bmp).drawColor(color)
            ByteArrayOutputStream().use { baos ->
                check(bmp.compress(Bitmap.CompressFormat.PNG, 100, baos))
                baos.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun pngResponse(request: Request, bytes: ByteArray): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("Content-Type", "image/png")
        .body(bytes.toResponseBody("image/png".toMediaType()))
        .build()

    private fun errorResponse(request: Request, code: Int): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("HTTP $code")
        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
        .build()
}
