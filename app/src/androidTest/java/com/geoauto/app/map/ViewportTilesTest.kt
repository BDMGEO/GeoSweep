package com.geoauto.app.map

import android.graphics.Bitmap
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Exercise the real native tile cover with an isolated in-memory PNG fixture. No live service. */
@RunWith(AndroidJUnit4::class)
class ViewportTilesTest {
    @Test
    fun freshAndRestoredMapsRequestOnlyTheFourIntersectingRasterTiles() {
        val paths = CopyOnWriteArrayList<String>()
        val requested = Array(2) { CountDownLatch(1) }
        val release = Array(2) { CountDownLatch(1) }
        val png = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            paths += chain.request().url.encodedPath
            val pass = chain.request().url.pathSegments.first().toInt()
            requested[pass].countDown()
            release[pass].await(30, TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Cache-Control", "no-store")
                .body(png.toResponseBody("image/png".toMediaType())).build()
        }.build()
        val saved = Bundle()
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                HttpRequestUtil.setOkHttpClient(client)
                MapLibre.setConnected(true)
                repeat(2) { pass ->
                    paths.clear()
                    val idle = CountDownLatch(1)
                    lateinit var view: MapView
                    lateinit var adapter: MapLibreTemporalLayerPortAdapter
                    scenario.onActivity { activity ->
                        val options = MapLibreMapOptions.createFromAttributes(activity)
                            .pixelRatio(1f).setPrefetchZoomDelta(0)
                            .camera(CameraPosition.Builder().target(LatLng(0.0, 0.0)).zoom(5.0).build())
                        view = MapView(activity, options)
                        view.onCreate(if (pass == 0) null else saved)
                        activity.setContentView(view, FrameLayout.LayoutParams(384, 384))
                        view.onStart()
                        view.onResume()
                        view.addOnDidBecomeIdleListener { if (release[pass].count == 0L) idle.countDown() }
                        view.getViewportMapAsync { map ->
                            map.setStyle(Style.Builder().fromJson("""{"version":8,"sources":{},"layers":[]}""")) { style ->
                                adapter = MapLibreTemporalLayerPortAdapter(style, mapView = view)
                                adapter.addRasterFrame(TemporalRasterFrameSpec(
                                    "source", "layer", "https://tiles.invalid/$pass/{z}/{x}/{y}.png", 256,
                                ))
                                // Second pass exercises the low-opacity playback lookahead.
                                if (pass == 0) adapter.setRasterOpacity("layer", 1f)
                            }
                        }
                    }
                    try {
                        assertTrue("Expected viewport requests", requested[pass].await(30, TimeUnit.SECONDS))
                        scenario.onActivity { assertFalse(adapter.isRasterFrameReady("source")) }
                        release[pass].countDown()
                        val finished = idle.await(30, TimeUnit.SECONDS)
                        assertTrue("Map did not finish rendering pass $pass, paths $paths", finished)
                        scenario.onActivity {
                            assertTrue("Expected native tile completion", adapter.isRasterFrameReady("source"))
                            adapter.removeRasterFrame("source", "layer")
                            assertFalse(adapter.isRasterFrameReady("source"))
                        }
                        // Map zoom 5 with 256px raster tiles uses source zoom 6.
                        assertEquals(listOf("/$pass/6/31/31.png", "/$pass/6/31/32.png",
                            "/$pass/6/32/31.png", "/$pass/6/32/32.png"), paths.sorted())
                    } finally {
                        release[pass].countDown()
                        scenario.onActivity {
                            if (pass == 0) view.onSaveInstanceState(saved)
                            view.onPause()
                            view.onStop()
                            view.onDestroy()
                        }
                    }
                }
            }
        } finally {
            MapLibre.setConnected(null)
            HttpRequestUtil.setOkHttpClient(AppServicesContainer.httpClient)
        }
    }
}
