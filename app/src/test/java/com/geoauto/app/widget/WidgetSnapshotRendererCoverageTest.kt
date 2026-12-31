package com.geoauto.app.widget

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.work.Configuration
import androidx.work.ExperimentalConfigurationApi
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.diagnostics.SharedPreferencesBootHealthStore
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetSnapshotRendererCoverageTest {

    private lateinit var appContext: Context
    private var testWorkManager: WorkManagerImpl? = null

    @Before
    @OptIn(ExperimentalConfigurationApi::class)
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        resetAppServices(appContext)
        WidgetSingleFrameTokens.clearAllForTest()
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())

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
        for (id in listOf(100, 101, 102, 103, 104, 105)) {
            WidgetDecodedBitmapCache.invalidate(id)
        }
        SharedPreferencesBootHealthStore(appContext).saveFailureTimestamps(emptyList())
        WidgetSingleFrameTokens.clearAllForTest()
        resetAppServices(appContext)
        testWorkManager?.let {
            runCatching {
                val closeMethod = it.javaClass.methods.firstOrNull { m -> m.name == "close" && m.parameterCount == 0 }
                closeMethod?.invoke(it)
            }
        }
        testWorkManager = null
        WorkManagerImpl.setDelegate(null)
    }

    @Test
    fun decodeBoundedTileResponse_coversMissedValidationBranches() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("not-success") -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body("missing".toResponseBody("text/plain".toMediaType()))
                            .build()
                    }
                    url.contains("bad-content-type") -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("not an image".toResponseBody("text/plain".toMediaType()))
                            .build()
                    }
                    url.contains("huge-dimensions") -> {
                        val bmp = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
                        val stream = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, stream)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(stream.toByteArray().toResponseBody("image/png".toMediaType()))
                            .build()
                    }
                    else -> {
                        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
                        val stream = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, stream)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Last-Modified", "Wed, 21 Oct 2015 07:28:00 GMT")
                            .body(stream.toByteArray().toResponseBody("image/png".toMediaType()))
                            .build()
                    }
                }
            }
            .build()
        AppServicesContainer.initialize(appContext)
        setAppHttpClient(client)

        val resp404 = client.newCall(Request.Builder().url("https://example.com/not-success").build()).execute()
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(resp404))

        val respBadType = client.newCall(Request.Builder().url("https://example.com/bad-content-type").build()).execute()
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(respBadType))

        val respHuge = client.newCall(Request.Builder().url("https://example.com/huge-dimensions").build()).execute()
        assertNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(respHuge))

        val respOk = client.newCall(Request.Builder().url("https://example.com/ok").build()).execute()
        assertNotNull(WidgetSnapshotRenderer.decodeBoundedTileResponse(respOk))
        assertNotNull(WidgetSnapshotRenderer.parseHttpTimestamp(respOk))
    }
}
