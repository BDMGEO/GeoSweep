package com.geoauto.app.temporal

import android.content.Context
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.ForegroundUpdater
import androidx.work.WorkerParameters
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import androidx.work.WorkerFactory
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import java.util.UUID
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TemporalCachePruneWorkerCoverageTest {

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun buildWorker(inputData: Data = Data.EMPTY, runAttemptCount: Int = 0): TemporalCachePruneWorker {
        val directExecutor = Executor { it.run() }
        val params = WorkerParameters(
            UUID.randomUUID(),
            inputData,
            emptyList(),
            WorkerParameters.RuntimeExtras(),
            runAttemptCount,
            0,
            directExecutor,
            Dispatchers.Unconfined,
            WorkManagerTaskExecutor(directExecutor),
            DefaultWorkerFactory,
            ProgressUpdater { _, _, _ -> CompletedVoidFuture },
            ForegroundUpdater { _, _, _: ForegroundInfo -> CompletedVoidFuture },
        )
        return TemporalCachePruneWorker(appContext, params)
    }

    private object CompletedVoidFuture : ListenableFuture<Void> {
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
        override fun isCancelled(): Boolean = false
        override fun isDone(): Boolean = true
        override fun get(): Void? = null
        override fun get(timeout: Long, unit: java.util.concurrent.TimeUnit): Void? = null
        override fun addListener(listener: Runnable, executor: Executor) {
            executor.execute(listener)
        }
    }

    private object DefaultWorkerFactory : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters
        ): ListenableWorker? = null
    }

    @Test
    fun testPowerSaveModeRetries(): Unit = runBlocking {
        val shadowPowerManager = shadowOf(appContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
        shadowPowerManager.setIsPowerSaveMode(true)

        val worker = buildWorker()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.retry(), result)
    }

    @Test
    fun testAppServicesNotInitializedSuccess(): Unit = runBlocking {
        val shadowPowerManager = shadowOf(appContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
        shadowPowerManager.setIsPowerSaveMode(false)

        val worker = buildWorker()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun testCompanionMethods(): Unit = runBlocking {
        TemporalCachePruneWorker.pruneConstraints()
        TemporalCachePruneWorker.buildWorkRequest()
        TemporalCachePruneWorker.enqueue(appContext)
        TemporalCachePruneWorker.isPowerSaveMode(appContext)
    }
}
