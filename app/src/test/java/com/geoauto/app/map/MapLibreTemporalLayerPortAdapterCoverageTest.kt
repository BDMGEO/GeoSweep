package com.geoauto.app.map

import android.content.Context
import com.geoauto.app.temporal.SlidingRasterFramePool
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.LibraryLoader
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.Source
import org.maplibre.android.utils.ThreadUtils
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = android.app.Application::class,
    shadows = [
        MapLibreTemporalLayerPortAdapterCoverageTest.ShadowSource::class,
        MapLibreTemporalLayerPortAdapterCoverageTest.ShadowRasterSource::class,
        MapLibreTemporalLayerPortAdapterCoverageTest.ShadowLayer::class,
        MapLibreTemporalLayerPortAdapterCoverageTest.ShadowRasterLayer::class,
        MapLibreTemporalLayerPortAdapterCoverageTest.ShadowSymbolLayer::class,
    ],
)
class MapLibreTemporalLayerPortAdapterCoverageTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        LibraryLoader.setLibraryLoader(object : LibraryLoader() {
            override fun load(name: String) = Unit
        })
        ThreadUtils.init(context)
    }

    @Implements(Source::class)
    open class ShadowSource {
        var sourceId: String = ""

        @Implementation
        protected fun nativeGetId(): String = sourceId
    }

    @Implements(RasterSource::class)
    class ShadowRasterSource : ShadowSource() {
        var lastPayload: Map<*, *>? = null
        var lastTileSize: Int = 0

        @Implementation
        protected fun initialize(sourceId: String, payload: Any, tileSize: Int) {
            this.sourceId = sourceId
            this.lastPayload = payload as? Map<*, *>
            this.lastTileSize = tileSize
        }

        @Implementation(methodName = "finalize")
        protected fun shadowFinalize() = Unit
    }

    @Implements(Layer::class)
    open class ShadowLayer {
        var layerId: String = ""
        val paintProperties = linkedMapOf<String, Any?>()
        val layoutProperties = linkedMapOf<String, Any?>()

        @Implementation
        protected fun nativeGetId(): String = layerId

        @Implementation
        protected fun nativeSetPaintProperty(name: String, value: Any?) {
            paintProperties[name] = value
        }

        @Implementation
        protected fun nativeSetLayoutProperty(name: String, value: Any?) {
            layoutProperties[name] = value
        }

        @Implementation(methodName = "finalize")
        protected fun shadowFinalize() = Unit
    }

    @Implements(RasterLayer::class)
    class ShadowRasterLayer : ShadowLayer() {
        var sourceId: String = ""
        var opacityTransitionDurationMs: Long = -1L
        var opacityTransitionDelayMs: Long = -1L

        @Implementation
        protected fun initialize(layerId: String, sourceId: String) {
            this.layerId = layerId
            this.sourceId = sourceId
        }

        @Implementation
        protected fun nativeSetRasterOpacityTransition(duration: Long, delay: Long) {
            opacityTransitionDurationMs = duration
            opacityTransitionDelayMs = delay
        }

        @Implementation(methodName = "finalize")
        protected fun shadowFinalizeRaster() = Unit
    }

    @Implements(SymbolLayer::class)
    class ShadowSymbolLayer : ShadowLayer() {
        var sourceId: String = ""

        @Implementation
        protected fun initialize(layerId: String, sourceId: String) {
            this.layerId = layerId
            this.sourceId = sourceId
        }

        @Implementation(methodName = "finalize")
        protected fun shadowFinalizeSymbol() = Unit
    }

    private class FakeStyleHarness(
        initialLayers: List<Layer> = emptyList(),
        initialSources: List<Source> = emptyList(),
    ) {
        val layers = initialLayers.toMutableList()
        val sources = initialSources.associateBy { it.id }.toMutableMap()
        val operations = mutableListOf<String>()
        var throwOnAddSource: Boolean = false
        var throwOnAddLayer: Boolean = false
        var throwOnAddLayerBelow: Boolean = false
        var throwOnRemoveSource: Boolean = false

        val style: Style

        init {
            val nativeMapClass = Class.forName("org.maplibre.android.maps.NativeMap")
            val proxy = Proxy.newProxyInstance(
                nativeMapClass.classLoader,
                arrayOf(nativeMapClass),
            ) { _, method, args ->
                when (method.name) {
                    "getLayers" -> layers.toList()
                    "getLayer" -> {
                        val id = args?.get(0) as? String
                        layers.firstOrNull { it.id == id }
                    }
                    "addLayer" -> {
                        val layer = args?.get(0) as Layer
                        operations += "addLayer:${layer.id}"
                        if (throwOnAddLayer) {
                            throw IllegalStateException("Simulated addLayer failure for ${layer.id}")
                        }
                        layers += layer
                        null
                    }
                    "addLayerBelow" -> {
                        val layer = args?.get(0) as Layer
                        val belowId = args[1] as String
                        operations += "addLayerBelow:${layer.id}:$belowId"
                        if (throwOnAddLayerBelow) {
                            throw IllegalStateException("Simulated addLayerBelow failure for ${layer.id}")
                        }
                        val idx = layers.indexOfFirst { it.id == belowId }
                        if (idx >= 0) layers.add(idx, layer) else layers += layer
                        null
                    }
                    "removeLayer" -> {
                        val id = args?.get(0) as? String
                        operations += "removeLayer:$id"
                        layers.removeAll { it.id == id }
                    }
                    "getSources" -> sources.values.toList()
                    "getSource" -> sources[args?.get(0) as? String]
                    "addSource" -> {
                        val source = args?.get(0) as Source
                        operations += "addSource:${source.id}"
                        if (throwOnAddSource) {
                            throw IllegalStateException("Simulated addSource failure for ${source.id}")
                        }
                        sources[source.id] = source
                        null
                    }
                    "removeSource" -> {
                        val id = args?.get(0) as? String
                        operations += "removeSource:$id"
                        if (throwOnRemoveSource) {
                            throw IllegalStateException("Simulated removeSource failure for $id")
                        }
                        sources.remove(id) != null
                    }
                    "isDestroyed" -> false
                    else -> when (method.returnType) {
                        java.lang.Boolean.TYPE -> false
                        java.lang.Integer.TYPE -> 0
                        java.lang.Long.TYPE -> 0L
                        java.lang.Float.TYPE -> 0f
                        java.lang.Double.TYPE -> 0.0
                        else -> null
                    }
                }
            }
            val styleCtor = Style::class.java.getDeclaredConstructor(Style.Builder::class.java, nativeMapClass)
            styleCtor.isAccessible = true
            style = styleCtor.newInstance(Style.Builder(), proxy)
            val finishMethod = Style::class.java.getDeclaredMethod("onDidFinishLoadingStyle")
            finishMethod.isAccessible = true
            finishMethod.invoke(style)
        }
    }

    private class FakeMapView(context: Context) : MapView(context, MapLibreMapOptions()) {
        val startListeners = mutableListOf<OnWillStartRenderingFrameListener>()
        val finishListeners = mutableListOf<OnDidFinishRenderingFrameListener>()
        val idleListeners = mutableListOf<OnDidBecomeIdleListener>()

        override fun initialize(context: Context, options: MapLibreMapOptions) = Unit

        override fun addOnWillStartRenderingFrameListener(listener: OnWillStartRenderingFrameListener) {
            startListeners += listener
        }

        override fun removeOnWillStartRenderingFrameListener(listener: OnWillStartRenderingFrameListener) {
            startListeners -= listener
        }

        override fun addOnDidFinishRenderingFrameListener(listener: OnDidFinishRenderingFrameListener) {
            finishListeners += listener
        }

        override fun removeOnDidFinishRenderingFrameListener(listener: OnDidFinishRenderingFrameListener) {
            finishListeners -= listener
        }

        override fun addOnDidBecomeIdleListener(listener: OnDidBecomeIdleListener) {
            idleListeners += listener
        }

        override fun removeOnDidBecomeIdleListener(listener: OnDidBecomeIdleListener) {
            idleListeners -= listener
        }

        fun fireStartFrame() {
            startListeners.toList().forEach { it.onWillStartRenderingFrame() }
        }

        fun fireFinishFrame(fully: Boolean) {
            finishListeners.toList().forEach { it.onDidFinishRenderingFrame(fully, 0.0, 0.0) }
        }
    }

    @Test
    fun addRasterFrameMountsSourceLayerWithoutAnchorClampsZoomAndTracksListeners() {
        val harness = FakeStyleHarness()
        val mapView = FakeMapView(context)
        val adapter = MapLibreTemporalLayerPortAdapter(
            style = harness.style,
            mapView = mapView,
            radarColorMode = null,
            sourceMinZoom = 2f,
            sourceMaxZoom = 6f,
        )

        val spec1 = TemporalRasterFrameSpec(
            sourceId = "iem-nexrad-n0q-src-0",
            rasterLayerId = "iem-nexrad-n0q-layer-0",
            tileUrlTemplate = "https://example.com/0/{z}/{x}/{y}.png",
            tileSize = 256,
            maxZoom = 10f,
            rasterFadeDurationMs = 250L,
        )
        adapter.addRasterFrame(spec1)

        assertEquals(
            listOf(
                "addSource:iem-nexrad-n0q-src-0",
                "addLayer:iem-nexrad-n0q-layer-0",
            ),
            harness.operations,
        )

        val source1 = harness.sources["iem-nexrad-n0q-src-0"] as RasterSource
        val shadowSource1 = Shadow.extract<ShadowRasterSource>(source1)
        assertEquals(256, shadowSource1.lastTileSize)
        assertEquals(2f, shadowSource1.lastPayload?.get("minzoom") as Float, 0f)
        assertEquals(6f, shadowSource1.lastPayload?.get("maxzoom") as Float, 0f)
        assertEquals(
            listOf("https://example.com/0/{z}/{x}/{y}.png"),
            (shadowSource1.lastPayload?.get("tiles") as Array<*>).toList(),
        )

        val layer1 = harness.layers.single { it.id == "iem-nexrad-n0q-layer-0" } as RasterLayer
        val shadowLayer1 = Shadow.extract<ShadowRasterLayer>(layer1)
        assertEquals(0L, shadowLayer1.opacityTransitionDurationMs)
        assertEquals(0L, shadowLayer1.opacityTransitionDelayMs)
        assertEquals(
            SlidingRasterFramePool.PRELOAD_OPACITY,
            shadowLayer1.paintProperties["raster-opacity"] as Float,
            0f,
        )
        assertEquals(250f, shadowLayer1.paintProperties["raster-fade-duration"] as Float, 0f)
        assertNull(shadowLayer1.paintProperties["raster-hue-rotate"])

        assertEquals(1, mapView.startListeners.size)
        assertEquals(1, mapView.finishListeners.size)
        assertEquals(1, mapView.idleListeners.size)
        assertFalse(adapter.isRasterFrameReady("iem-nexrad-n0q-src-0"))

        mapView.fireStartFrame()
        mapView.fireFinishFrame(fully = true)
        assertTrue(adapter.isRasterFrameReady("iem-nexrad-n0q-src-0"))

        // Second mount skips duplicate listener attachment and resets render readiness state
        val spec2 = TemporalRasterFrameSpec(
            sourceId = "iem-nexrad-n0q-src-1",
            rasterLayerId = "iem-nexrad-n0q-layer-1",
            tileUrlTemplate = "https://example.com/1/{z}/{x}/{y}.png",
            tileSize = 512,
            maxZoom = 8f,
            rasterFadeDurationMs = 0L,
        )
        adapter.addRasterFrame(spec2)

        assertEquals(1, mapView.startListeners.size)
        assertEquals(1, mapView.finishListeners.size)
        assertEquals(1, mapView.idleListeners.size)
        assertFalse(adapter.isRasterFrameReady("iem-nexrad-n0q-src-0"))
        assertFalse(adapter.isRasterFrameReady("iem-nexrad-n0q-src-1"))
    }

    @Test
    fun addRasterFrameRespectsNullAndCoercedMaxZoomAppliesCudPaletteAndInsertsBelowSymbolAnchor() {
        val ignoredSymbol = SymbolLayer("ignored-symbol", "base-src")
        val targetSymbol = SymbolLayer("road-labels", "base-src")
        val harness = FakeStyleHarness(initialLayers = listOf(ignoredSymbol, targetSymbol))
        val mapView = FakeMapView(context)

        val cudAdapter = MapLibreTemporalLayerPortAdapter(
            style = harness.style,
            mapView = mapView,
            radarColorMode = RadarColorMode.CUD_COLORBLIND_SAFE,
            symbolAnchorFilter = { it.id == "road-labels" },
            sourceMinZoom = 1f,
            sourceMaxZoom = null,
        )

        cudAdapter.addRasterFrame(
            TemporalRasterFrameSpec(
                sourceId = "nexrad-src",
                rasterLayerId = "iem-nexrad-n0q-frame-0",
                tileUrlTemplate = "https://example.com/nexrad/{z}/{x}/{y}.png",
                tileSize = 256,
                maxZoom = 9f,
            ),
        )

        assertEquals(
            listOf(
                "addSource:nexrad-src",
                "addLayerBelow:iem-nexrad-n0q-frame-0:road-labels",
            ),
            harness.operations,
        )
        assertEquals(
            listOf("ignored-symbol", "iem-nexrad-n0q-frame-0", "road-labels"),
            harness.layers.map { it.id },
        )

        val nexradSource = Shadow.extract<ShadowRasterSource>(harness.sources["nexrad-src"] as RasterSource)
        assertEquals(1f, nexradSource.lastPayload?.get("minzoom") as Float, 0f)
        assertEquals(9f, nexradSource.lastPayload?.get("maxzoom") as Float, 0f)

        val nexradLayer = Shadow.extract<ShadowRasterLayer>(
            harness.layers.first { it.id == "iem-nexrad-n0q-frame-0" } as RasterLayer,
        )
        assertEquals(195f, nexradLayer.paintProperties["raster-hue-rotate"] as Float, 0f)
        assertEquals(0.25f, nexradLayer.paintProperties["raster-saturation"] as Float, 0f)
        assertEquals(0.22f, nexradLayer.paintProperties["raster-contrast"] as Float, 0f)
        assertEquals(0.04f, nexradLayer.paintProperties["raster-brightness-min"] as Float, 0f)
        assertEquals(1f, nexradLayer.paintProperties["raster-brightness-max"] as Float, 0f)

        // Non-NEXRAD layer with radarColorMode set skips RadarColorPalette.applyTo
        cudAdapter.addRasterFrame(
            TemporalRasterFrameSpec(
                sourceId = "goes-src",
                rasterLayerId = "goes-ir-frame-0",
                tileUrlTemplate = "https://example.com/goes/{z}/{x}/{y}.png",
                tileSize = 256,
                maxZoom = 7f,
            ),
        )
        val goesLayer = Shadow.extract<ShadowRasterLayer>(
            harness.layers.first { it.id == "goes-ir-frame-0" } as RasterLayer,
        )
        assertNull(goesLayer.paintProperties["raster-hue-rotate"])

        // When sourceMinZoom > spec.maxZoom, maxZoom coerces up to sourceMinZoom
        val clampedHarness = FakeStyleHarness()
        val clampedAdapter = MapLibreTemporalLayerPortAdapter(
            style = clampedHarness.style,
            mapView = FakeMapView(context),
            sourceMinZoom = 8f,
            sourceMaxZoom = 12f,
        )
        clampedAdapter.addRasterFrame(
            TemporalRasterFrameSpec(
                sourceId = "clamped-src",
                rasterLayerId = "clamped-layer",
                tileUrlTemplate = "https://example.com/c/{z}/{x}/{y}.png",
                tileSize = 256,
                maxZoom = 5f,
            ),
        )
        val clampedSource = Shadow.extract<ShadowRasterSource>(clampedHarness.sources["clamped-src"] as RasterSource)
        assertEquals(8f, clampedSource.lastPayload?.get("minzoom") as Float, 0f)
        assertEquals(8f, clampedSource.lastPayload?.get("maxzoom") as Float, 0f)
    }

    @Test
    fun addRasterFrameHandlesLayerFailureWithAndWithoutSourceCleanup() {
        val keepHarness = FakeStyleHarness().apply { throwOnAddLayer = true }
        val keepMapView = FakeMapView(context)
        val keepAdapter = MapLibreTemporalLayerPortAdapter(
            style = keepHarness.style,
            mapView = keepMapView,
            removeSourceOnLayerFailure = false,
        )

        assertThrows(IllegalStateException::class.java) {
            keepAdapter.addRasterFrame(
                TemporalRasterFrameSpec(
                    sourceId = "keep-src",
                    rasterLayerId = "keep-layer",
                    tileUrlTemplate = "https://example.com/k/{z}/{x}/{y}.png",
                    tileSize = 256,
                ),
            )
        }
        assertNotNull(keepHarness.style.getSource("keep-src"))
        assertEquals(listOf("addSource:keep-src", "addLayer:keep-layer"), keepHarness.operations)
        assertTrue(keepMapView.startListeners.isEmpty())
        assertFalse(keepAdapter.isRasterFrameReady("keep-src"))

        val cleanupHarness = FakeStyleHarness().apply { throwOnAddLayer = true }
        val cleanupMapView = FakeMapView(context)
        val cleanupAdapter = MapLibreTemporalLayerPortAdapter(
            style = cleanupHarness.style,
            mapView = cleanupMapView,
            removeSourceOnLayerFailure = true,
        )

        assertThrows(IllegalStateException::class.java) {
            cleanupAdapter.addRasterFrame(
                TemporalRasterFrameSpec(
                    sourceId = "cleanup-src",
                    rasterLayerId = "cleanup-layer",
                    tileUrlTemplate = "https://example.com/r/{z}/{x}/{y}.png",
                    tileSize = 256,
                ),
            )
        }
        assertNull(cleanupHarness.style.getSource("cleanup-src"))
        assertEquals(
            listOf("addSource:cleanup-src", "addLayer:cleanup-layer", "removeSource:cleanup-src"),
            cleanupHarness.operations,
        )
        assertTrue(cleanupMapView.startListeners.isEmpty())

        // Swallows removeSource failure in runCatching and rethrows the original layer exception
        val anchorHarness = FakeStyleHarness(
            initialLayers = listOf(RasterLayer("geoauto-range-rings-casing", "rings-src")),
        ).apply {
            throwOnAddLayerBelow = true
            throwOnRemoveSource = true
        }
        val anchorAdapter = MapLibreTemporalLayerPortAdapter(
            style = anchorHarness.style,
            mapView = FakeMapView(context),
            removeSourceOnLayerFailure = true,
        )

        val thrown = assertThrows(IllegalStateException::class.java) {
            anchorAdapter.addRasterFrame(
                TemporalRasterFrameSpec(
                    sourceId = "fail-src",
                    rasterLayerId = "fail-layer",
                    tileUrlTemplate = "https://example.com/f/{z}/{x}/{y}.png",
                    tileSize = 256,
                ),
            )
        }
        assertTrue(thrown.message?.contains("addLayerBelow") == true)
        assertEquals(
            listOf(
                "addSource:fail-src",
                "addLayerBelow:fail-layer:geoauto-range-rings-casing",
                "removeSource:fail-src",
            ),
            anchorHarness.operations,
        )
    }
}
