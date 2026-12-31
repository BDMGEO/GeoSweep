package com.geoauto.app.map

import android.content.Context
import android.graphics.Color
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.SlidingRasterFramePool
import com.geoauto.app.temporal.TemporalFrame
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.LibraryLoader
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.sources.Source
import org.maplibre.android.utils.ThreadUtils
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MapLayerControllersBehaviorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        LibraryLoader.setLibraryLoader(object : LibraryLoader() {
            override fun load(name: String) = Unit
        })
        ThreadUtils.init(context)
        PerfTrace.reset()
        context.getSharedPreferences("geosweep_radar_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private class RecordingLayer(private val layerId: String) : Layer() {
        val properties = linkedMapOf<String, Any?>()
        var setPropertiesCalls: Int = 0

        override fun getId(): String = layerId

        override fun setProperties(vararg properties: PropertyValue<*>) {
            setPropertiesCalls++
            for (prop in properties) {
                this.properties[prop.name] = prop.value
            }
        }

        @Suppress("unused")
        protected override fun finalize() {
            // Prevent GC from invoking native Layer.finalize() in JVM unit tests.
        }
    }

    private class FakeSource(private val sourceId: String) : Source() {
        override fun getId(): String = sourceId
    }

    private class FakeStyleHarness(
        initialLayers: List<RecordingLayer> = emptyList(),
        initialSources: List<FakeSource> = emptyList(),
    ) {
        val layers = initialLayers.toMutableList()
        val sources = initialSources.associateBy { it.id }.toMutableMap()
        val operations = mutableListOf<String>()
        var throwOnRemoveLayer: Boolean = false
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
                        if (layer is RecordingLayer) {
                            layers += layer
                        }
                        null
                    }
                    "addLayerBelow" -> {
                        val layer = args?.get(0) as Layer
                        val belowId = args[1] as String
                        operations += "addLayerBelow:${layer.id}:$belowId"
                        if (layer is RecordingLayer) {
                            val idx = layers.indexOfFirst { it.id == belowId }
                            if (idx >= 0) layers.add(idx, layer) else layers += layer
                        }
                        null
                    }
                    "removeLayer" -> {
                        val id = args?.get(0) as? String
                        operations += "removeLayer:$id"
                        if (throwOnRemoveLayer) {
                            throw IllegalStateException("Simulated removeLayer failure for $id")
                        }
                        layers.removeAll { it.id == id }
                    }
                    "getSources" -> sources.values.toList()
                    "getSource" -> sources[args?.get(0) as? String]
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

        fun fireIdle() {
            idleListeners.toList().forEach { it.onDidBecomeIdle() }
        }
    }

    private fun seedOgcControllerState(
        controller: OgcLayerStyleController,
        style: Style,
        applied: List<MapLayerConfig>,
    ) {
        OgcLayerStyleController::class.java.getDeclaredField("appliedLayers").apply {
            isAccessible = true
            set(controller, applied)
        }
        OgcLayerStyleController::class.java.getDeclaredField("appliedStyleRef").apply {
            isAccessible = true
            set(controller, WeakReference(style))
        }
    }

    private fun createEmptyLoadedStyle(): Style = FakeStyleHarness().style

    // --- RadarColorPalette & SharedPreferencesRadarPaletteStorage ---

    @Test
    fun sharedPreferencesRadarPaletteStorageAndContextRepositoryPersistAcrossInstances() {
        val storage = SharedPreferencesRadarPaletteStorage(context)
        assertNull(storage.getString("radar_color_mode"))

        val repo1 = RadarColorPaletteRepository(context)
        assertEquals(RadarColorMode.STANDARD_NEXRAD, repo1.loadMode())

        repo1.saveMode(RadarColorMode.CUD_COLORBLIND_SAFE)
        assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE.name, storage.getString("radar_color_mode"))

        val repo2 = RadarColorPaletteRepository(context)
        assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE, repo2.loadMode())

        repo2.saveMode(RadarColorMode.STANDARD_NEXRAD)
        assertEquals(RadarColorMode.STANDARD_NEXRAD, repo1.loadMode())
    }

    @Test
    fun radarColorStopsConvertToMatchingOpaqueComposeColors() {
        val allStops = RadarColorPalette.STANDARD_NEXRAD_STOPS + RadarColorPalette.CUD_SAFE_STOPS
        assertEquals(12, allStops.size)
        for (stop in allStops) {
            val expectedArgb = Color.parseColor(stop.hexColor)
            val composeColor = stop.toComposeColor()
            assertEquals(1.0f, composeColor.alpha, 0.001f)
            assertEquals(Color.red(expectedArgb) / 255f, composeColor.red, 0.01f)
            assertEquals(Color.green(expectedArgb) / 255f, composeColor.green, 0.01f)
            assertEquals(Color.blue(expectedArgb) / 255f, composeColor.blue, 0.01f)
        }
    }

    // --- PerfTrace ---

    @Test
    fun perfTracePublishesToActiveCollectorCoercesNegativesEnforcesCapAndRecordsOnException() = runTest {
        val emissions = mutableListOf<List<PerfSectionStats>>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            PerfTrace.stats.take(3).collect { emissions += it }
        }

        // Negative elapsedNanos coerces to 0.0 ms and publishes immediately to active collector
        PerfTrace.record("geosweep.test.neg", -5_000_000L)
        PerfTrace.record("geosweep.test.neg", 4_000_000L)
        collector.join()

        val lastEmission = emissions.last()
        val negStats = lastEmission.single { it.name == "geosweep.test.neg" }
        assertEquals(2L, negStats.count)
        assertEquals(4.0, negStats.lastMs, 0.001)
        assertEquals(2.0, negStats.avgMs, 0.001)
        assertEquals(4.0, negStats.maxMs, 0.001)

        // Section still records timing even when block throws
        PerfTrace.reset()
        var caught = false
        try {
            PerfTrace.section("geosweep.test.throws") {
                throw IllegalStateException("expected boom")
            }
        } catch (_: IllegalStateException) {
            caught = true
        }
        assertTrue(caught)
        assertEquals(1L, PerfTrace.snapshot().single { it.name == "geosweep.test.throws" }.count)

        // MAX_TRACKED_SECTIONS (32) cap drops distinct sections beyond 32 while updating existing ones
        PerfTrace.reset()
        for (i in 0 until 40) {
            PerfTrace.record("section-$i", 1_000_000L)
        }
        assertEquals(32, PerfTrace.snapshot().size)
        assertTrue(PerfTrace.snapshot().none { it.name == "section-32" })

        PerfTrace.record("section-0", 3_000_000L)
        assertEquals(2L, PerfTrace.snapshot().first { it.name == "section-0" }.count)
    }

    // --- OgcLayerStyleController (pure Kotlin / non-JNI paths + config contracts) ---

    @Test
    fun ogcLayerStyleControllerSkipsDisabledAndZeroOpacityLayersHandlesStyleSwitchAndReset() {
        val controller = OgcLayerStyleController()
        val style1 = createEmptyLoadedStyle()
        val style2 = createEmptyLoadedStyle()

        val disabledRaster = MapLayerConfig(
            id = "disabled-radar",
            name = "Disabled Radar",
            urlTemplate = "https://example.com/tiles/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            enabled = false,
            opacity = 0.8f,
        )
        val zeroOpacityVector = MapLayerConfig(
            id = "hidden-vector",
            name = "Zero Opacity Vector",
            urlTemplate = "https://example.com/vec/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "roads",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
            opacity = 0f,
            vectorStyleLayerType = VectorStyleLayerType.LINE,
        )

        controller.apply(style1, emptyList())
        controller.apply(style1, listOf(disabledRaster, zeroOpacityVector))
        // Style instance switch resets internal applied layer list cleanly
        controller.apply(style2, listOf(disabledRaster))
        controller.reset()
        controller.apply(style2, emptyList())

        val applyStats = PerfTrace.snapshot().single { it.name == "geosweep.ogcLayers.apply" }
        assertEquals(4L, applyStats.count)
    }

    @Test
    fun mapLayerConfigValidatesVectorSourceLayerZoomRangeOpacityAndIdentifiers() {
        // Valid vector configs across all three VectorStyleLayerType values
        for (styleType in VectorStyleLayerType.entries) {
            val cfg = MapLayerConfig(
                id = "vec_${styleType.styleValue}",
                name = "Vector ${styleType.styleValue}",
                urlTemplate = "https://example.com/v/{z}/{y}/{x}.pbf",
                type = MapLayerType.VECTOR,
                sourceLayer = "layer_name",
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                minZoom = 2.0,
                maxZoom = 14.0,
                opacity = 0.6f,
                vectorStyleLayerType = styleType,
            )
            assertEquals(styleType, cfg.vectorStyleLayerType)
        }

        // Vector layer missing sourceLayer rejected
        assertThrowsIllegalArgument {
            MapLayerConfig(
                id = "bad_vec",
                name = "Bad Vector",
                urlTemplate = "https://example.com/v/{z}/{y}/{x}.pbf",
                type = MapLayerType.VECTOR,
                sourceLayer = "   ",
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            )
        }
        // Invalid zoom range rejected
        assertThrowsIllegalArgument {
            MapLayerConfig(
                id = "bad_zoom",
                name = "Bad Zoom",
                urlTemplate = "https://example.com/r/{z}/{y}/{x}.png",
                type = MapLayerType.RASTER,
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                minZoom = 10.0,
                maxZoom = 5.0,
            )
        }
        // Out-of-range opacity rejected
        assertThrowsIllegalArgument {
            MapLayerConfig(
                id = "bad_opacity",
                name = "Bad Opacity",
                urlTemplate = "https://example.com/r/{z}/{y}/{x}.png",
                type = MapLayerType.RASTER,
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                opacity = 1.5f,
            )
        }
    }

    // --- Temporal layer port contract used by MapLibreTemporalLayerPortAdapter ---

    @Test
    fun slidingRasterFramePoolEffectiveOpacityAndWindowEvictionContract() {
        assertEquals(SlidingRasterFramePool.PRELOAD_OPACITY, SlidingRasterFramePool.mapLibreEffectiveOpacity(0f), 0f)
        assertEquals(SlidingRasterFramePool.PRELOAD_OPACITY, SlidingRasterFramePool.mapLibreEffectiveOpacity(-0.5f), 0f)
        assertEquals(0.65f, SlidingRasterFramePool.mapLibreEffectiveOpacity(0.65f), 0f)
        assertEquals(1.0f, SlidingRasterFramePool.mapLibreEffectiveOpacity(1.5f), 0f)
        assertEquals(0L, SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION.duration)
        assertEquals(0L, SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION.delay)
        assertFalse(SlidingRasterFramePool.INSTANT_OPACITY_TRANSITION.isEnablePlacementTransitions)

        val mountedSpecs = linkedMapOf<String, TemporalRasterFrameSpec>()
        val opacities = linkedMapOf<String, Float>()
        val fakePort = object : MapLibreTemporalLayerPort {
            override fun addRasterFrame(spec: TemporalRasterFrameSpec) {
                mountedSpecs[spec.rasterLayerId] = spec
            }

            override fun setRasterOpacity(rasterLayerId: String, opacity: Float) {
                opacities[rasterLayerId] = SlidingRasterFramePool.mapLibreEffectiveOpacity(opacity)
            }

            override fun removeRasterFrame(sourceId: String, rasterLayerId: String) {
                mountedSpecs.remove(rasterLayerId)
                opacities.remove(rasterLayerId)
            }

            override fun isRasterFrameReady(sourceId: String): Boolean =
                mountedSpecs.values.any { it.sourceId == sourceId }
        }

        val frames = List(6) { i ->
            TemporalFrame(
                timestamp = java.time.Instant.ofEpochMilli(1_700_000_000_000L + i * 300_000L),
                sourceId = "iem-nexrad-n0q-src-$i",
                rasterLayerId = "iem-nexrad-n0q-layer-$i",
                tileUrlTemplate = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-m${i * 5}m/{z}/{x}/{y}.png",
            )
        }

        val pool = SlidingRasterFramePool(fakePort, isCarMode = false)
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_PHONE, pool.capacity)
        pool.syncWindow(frames, activeIndex = 0, tileSize = 256, maxZoom = 10f)
        // Window wraps around activeIndex = 0 -> indices [5, 0, 1, 2]
        assertEquals(4, pool.mountedCount)
        assertTrue(pool.isMounted("iem-nexrad-n0q-layer-5"))
        assertTrue(pool.isMounted("iem-nexrad-n0q-layer-0"))
        assertEquals(SlidingRasterFramePool.PRELOAD_OPACITY, opacities["iem-nexrad-n0q-layer-0"])

        // Switching to car mode trims mounted count down to MAX_MOUNTED_CONSTRAINED (3)
        pool.isCarMode = true
        assertEquals(SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED, pool.capacity)
        assertEquals(3, pool.mountedCount)

        pool.clearAll()
        assertEquals(0, pool.mountedCount)
        assertTrue(mountedSpecs.isEmpty())
    }

    // --- OgcLayerStyleController (reordering, anchoring, removal, opacity, source change) ---

    @Test
    fun ogcLayerStyleControllerReordersOnlyMovedSuffixAndSelectsAnchorPriority() {
        val cfgA = MapLayerConfig(
            id = "alpha",
            name = "Alpha",
            urlTemplate = "https://example.com/a/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
            opacity = 0.8f,
        )
        val cfgB = cfgA.copy(id = "bravo", name = "Bravo", urlTemplate = "https://example.com/b/{z}/{y}/{x}.png")
        val cfgC = cfgA.copy(id = "charlie", name = "Charlie", urlTemplate = "https://example.com/c/{z}/{y}/{x}.png")

        val casingAnchor = RecordingLayer("geoauto-range-rings-casing")
        val lineAnchor = RecordingLayer("geoauto-range-rings-line")
        val harness = FakeStyleHarness(
            initialLayers = listOf(
                RecordingLayer("geoauto-user-alpha-layer"),
                RecordingLayer("geoauto-user-bravo-layer"),
                RecordingLayer("geoauto-user-charlie-layer"),
                casingAnchor,
                lineAnchor,
            ),
            initialSources = listOf(
                FakeSource("geoauto-user-alpha-source"),
                FakeSource("geoauto-user-bravo-source"),
                FakeSource("geoauto-user-charlie-source"),
            ),
        )
        val controller = OgcLayerStyleController()
        seedOgcControllerState(controller, harness.style, listOf(cfgA, cfgB, cfgC))

        // Reorder [A, B, C] -> [A, C, B]: A at index 0 is untouched, C & B re-inserted below casing anchor
        controller.apply(harness.style, listOf(cfgA, cfgC, cfgB))
        assertEquals(
            listOf(
                "removeLayer:geoauto-user-charlie-layer",
                "addLayerBelow:geoauto-user-charlie-layer:geoauto-range-rings-casing",
                "removeLayer:geoauto-user-bravo-layer",
                "addLayerBelow:geoauto-user-bravo-layer:geoauto-range-rings-casing",
            ),
            harness.operations,
        )
        assertEquals(
            listOf(
                "geoauto-user-alpha-layer",
                "geoauto-user-charlie-layer",
                "geoauto-user-bravo-layer",
                "geoauto-range-rings-casing",
                "geoauto-range-rings-line",
            ),
            harness.layers.map { it.id },
        )

        // Remove casing anchor -> falls back to geoauto-range-rings-line anchor
        harness.layers.remove(casingAnchor)
        harness.operations.clear()
        controller.apply(harness.style, listOf(cfgA, cfgB, cfgC))
        assertTrue(harness.operations.contains("addLayerBelow:geoauto-user-bravo-layer:geoauto-range-rings-line"))
        assertTrue(harness.operations.contains("addLayerBelow:geoauto-user-charlie-layer:geoauto-range-rings-line"))

        // Remove line anchor -> falls back to top-level addLayer
        harness.layers.remove(lineAnchor)
        harness.operations.clear()
        controller.apply(harness.style, listOf(cfgC, cfgB, cfgA))
        assertEquals(
            listOf(
                "removeLayer:geoauto-user-charlie-layer",
                "addLayer:geoauto-user-charlie-layer",
                "removeLayer:geoauto-user-bravo-layer",
                "addLayer:geoauto-user-bravo-layer",
                "removeLayer:geoauto-user-alpha-layer",
                "addLayer:geoauto-user-alpha-layer",
            ),
            harness.operations,
        )
    }

    @Test
    fun ogcLayerStyleControllerRemovesDisabledOrDeletedLayersAndClearsStateOnStyleSwitch() {
        val cfgA = MapLayerConfig(
            id = "alpha",
            name = "Alpha",
            urlTemplate = "https://example.com/a/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
            opacity = 0.7f,
        )
        val cfgB = cfgA.copy(id = "bravo", name = "Bravo", urlTemplate = "https://example.com/b/{z}/{y}/{x}.png")

        val harness1 = FakeStyleHarness(
            initialLayers = listOf(
                RecordingLayer("geoauto-user-alpha-layer"),
                RecordingLayer("geoauto-user-bravo-layer"),
            ),
            initialSources = listOf(
                FakeSource("geoauto-user-alpha-source"),
                FakeSource("geoauto-user-bravo-source"),
            ),
        )
        val controller = OgcLayerStyleController()
        seedOgcControllerState(controller, harness1.style, listOf(cfgA, cfgB))

        // Drop alpha and disable bravo -> both removed (layer before source)
        controller.apply(harness1.style, listOf(cfgB.copy(enabled = false)))
        assertEquals(
            listOf(
                "removeLayer:geoauto-user-alpha-layer",
                "removeSource:geoauto-user-alpha-source",
                "removeLayer:geoauto-user-bravo-layer",
                "removeSource:geoauto-user-bravo-source",
            ),
            harness1.operations,
        )
        assertTrue(harness1.layers.isEmpty())
        assertTrue(harness1.sources.isEmpty())

        // Re-seed for harness1, then apply on a brand new Style instance -> must NOT remove from style2
        seedOgcControllerState(controller, harness1.style, listOf(cfgA))
        val harness2 = FakeStyleHarness()
        controller.apply(harness2.style, emptyList())
        assertTrue(harness2.operations.isEmpty())
    }

    @Test
    fun ogcLayerStyleControllerTracksOpacitySectionAndRemovesOldSourceOnConfigChange() {
        val cfg = MapLayerConfig(
            id = "radar",
            name = "Radar",
            urlTemplate = "https://example.com/r/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            enabled = true,
            opacity = 0.5f,
        )
        val harness = FakeStyleHarness(
            initialLayers = listOf(RecordingLayer("geoauto-user-radar-layer")),
            initialSources = listOf(FakeSource("geoauto-user-radar-source")),
        )
        val controller = OgcLayerStyleController()
        seedOgcControllerState(controller, harness.style, listOf(cfg))

        // Opacity change invokes geosweep.ogcLayers.opacity without touching source
        controller.apply(harness.style, listOf(cfg.copy(opacity = 0.9f)))
        assertTrue(harness.operations.isEmpty())
        assertEquals(1L, PerfTrace.snapshot().single { it.name == "geosweep.ogcLayers.opacity" }.count)

        // Changing urlTemplate triggers !hasSameSource -> removes old layer+source before addLayer
        var hitNativeBoundary = false
        try {
            controller.apply(
                harness.style,
                listOf(cfg.copy(urlTemplate = "https://example.com/r2/{z}/{y}/{x}.png", opacity = 0.9f)),
            )
        } catch (_: UnsatisfiedLinkError) {
            hitNativeBoundary = true
        }
        assertTrue("Expected RasterSource native init boundary on addLayer", hitNativeBoundary)
        assertEquals(
            listOf(
                "removeLayer:geoauto-user-radar-layer",
                "removeSource:geoauto-user-radar-source",
            ),
            harness.operations,
        )
        assertEquals(1L, PerfTrace.snapshot().single { it.name == "geosweep.ogcLayers.add" }.count)
    }

    // --- MapLibreTemporalLayerPortAdapter ---

    @Test
    fun temporalLayerPortAdapterSkipsExistingSourceClampsOpacityAndSwallowsRemoveErrors() {
        val layer = RecordingLayer("radar-frame-layer-0")
        val harness = FakeStyleHarness(
            initialLayers = listOf(layer),
            initialSources = listOf(FakeSource("radar-frame-src-0")),
        )
        val mapView = FakeMapView(context)
        val adapter = MapLibreTemporalLayerPortAdapter(
            style = harness.style,
            mapView = mapView,
            radarColorMode = RadarColorMode.CUD_COLORBLIND_SAFE,
        )

        // Existing source in style returns early without attaching listeners or throwing
        adapter.addRasterFrame(
            TemporalRasterFrameSpec(
                sourceId = "radar-frame-src-0",
                rasterLayerId = "radar-frame-layer-0",
                tileUrlTemplate = "https://example.com/{z}/{x}/{y}.png",
                tileSize = 256,
            ),
        )
        assertTrue(mapView.startListeners.isEmpty())
        assertFalse(adapter.isRasterFrameReady("radar-frame-src-0"))

        // setRasterOpacity clamps 0f -> PRELOAD_OPACITY, 0.5f -> 0.5f, 1.8f -> 1.0f, ignores missing layer
        adapter.setRasterOpacity("radar-frame-layer-0", 0f)
        assertEquals(SlidingRasterFramePool.PRELOAD_OPACITY, layer.properties["raster-opacity"])
        adapter.setRasterOpacity("radar-frame-layer-0", 0.5f)
        assertEquals(0.5f, layer.properties["raster-opacity"])
        adapter.setRasterOpacity("radar-frame-layer-0", 1.8f)
        assertEquals(1.0f, layer.properties["raster-opacity"])
        adapter.setRasterOpacity("missing-layer", 0.4f)

        // removeRasterFrame removes layer before source
        adapter.removeRasterFrame("radar-frame-src-0", "radar-frame-layer-0")
        assertEquals(
            listOf(
                "removeLayer:radar-frame-layer-0",
                "removeSource:radar-frame-src-0",
            ),
            harness.operations,
        )

        // Removal errors are swallowed cleanly via runCatching
        harness.throwOnRemoveLayer = true
        harness.throwOnRemoveSource = true
        adapter.removeRasterFrame("radar-frame-src-0", "radar-frame-layer-0")
    }

    @Test
    fun temporalLayerPortAdapterTracksRenderLifecycleAndUnregistersListenersOnLastRemoval() {
        val harness = FakeStyleHarness(
            initialLayers = listOf(
                RecordingLayer("frame-layer-0"),
                RecordingLayer("frame-layer-1"),
            ),
            initialSources = listOf(
                FakeSource("frame-src-0"),
                FakeSource("frame-src-1"),
            ),
        )
        val mapView = FakeMapView(context)
        val adapter = MapLibreTemporalLayerPortAdapter(style = harness.style, mapView = mapView)

        // Wire mounted set and listener callbacks to exercise the non-JNI listener state machine
        @Suppress("UNCHECKED_CAST")
        val mounted = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("mounted").run {
            isAccessible = true
            get(adapter) as MutableSet<String>
        }
        val startListener = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("startListener").run {
            isAccessible = true
            get(adapter) as MapView.OnWillStartRenderingFrameListener
        }
        val finishListener = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("finishListener").run {
            isAccessible = true
            get(adapter) as MapView.OnDidFinishRenderingFrameListener
        }
        val idleListener = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("idleListener").run {
            isAccessible = true
            get(adapter) as MapView.OnDidBecomeIdleListener
        }
        mounted += listOf("frame-src-0", "frame-src-1")
        mapView.addOnWillStartRenderingFrameListener(startListener)
        mapView.addOnDidFinishRenderingFrameListener(finishListener)
        mapView.addOnDidBecomeIdleListener(idleListener)

        // Finish/idle BEFORE render start is ignored (render already in progress at mount)
        mapView.fireFinishFrame(fully = true)
        mapView.fireIdle()
        assertFalse(adapter.isRasterFrameReady("frame-src-0"))

        // Start followed by partial finish (fully = false) remains not ready
        mapView.fireStartFrame()
        mapView.fireFinishFrame(fully = false)
        assertFalse(adapter.isRasterFrameReady("frame-src-0"))

        // Start followed by full finish marks mounted sources ready and unmounted false
        mapView.fireStartFrame()
        mapView.fireFinishFrame(fully = true)
        assertTrue(adapter.isRasterFrameReady("frame-src-0"))
        assertTrue(adapter.isRasterFrameReady("frame-src-1"))
        assertFalse(adapter.isRasterFrameReady("unmounted-src"))

        // Reset rendered flag and verify onDidBecomeIdle after start also marks ready
        MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("rendered").apply {
            isAccessible = true
            setBoolean(adapter, false)
        }
        MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("renderStarted").apply {
            isAccessible = true
            setBoolean(adapter, false)
        }
        mapView.fireStartFrame()
        mapView.fireIdle()
        assertTrue(adapter.isRasterFrameReady("frame-src-0"))

        // Removing first of two sources keeps listeners attached
        adapter.removeRasterFrame("frame-src-0", "frame-layer-0")
        assertFalse(adapter.isRasterFrameReady("frame-src-0"))
        assertTrue(adapter.isRasterFrameReady("frame-src-1"))
        assertEquals(1, mapView.startListeners.size)
        assertEquals(1, mapView.finishListeners.size)
        assertEquals(1, mapView.idleListeners.size)

        // Removing last mounted source detaches all 3 listeners from MapView
        adapter.removeRasterFrame("frame-src-1", "frame-layer-1")
        assertFalse(adapter.isRasterFrameReady("frame-src-1"))
        assertTrue(mapView.startListeners.isEmpty())
        assertTrue(mapView.finishListeners.isEmpty())
        assertTrue(mapView.idleListeners.isEmpty())
    }

    @Test
    fun temporalLayerPortAdapterResolvesAnchorCacheAndRadarColorModeFallback() {
        val casingLayer = RecordingLayer("geoauto-range-rings-casing")
        val lineLayer = RecordingLayer("geoauto-range-rings-line")
        val harness = FakeStyleHarness(initialLayers = listOf(casingLayer, lineLayer))
        val adapter = MapLibreTemporalLayerPortAdapter(style = harness.style, mapView = FakeMapView(context))
        val resolveMethod = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredMethod("resolveAnchorLayerId").apply {
            isAccessible = true
        }

        // Prefers casing anchor over line anchor
        assertEquals("geoauto-range-rings-casing", resolveMethod.invoke(adapter))

        // Removing cached casing layer invalidates cache and resolves to line anchor
        harness.layers.remove(casingLayer)
        assertEquals("geoauto-range-rings-line", resolveMethod.invoke(adapter))

        // Removing line anchor resolves to null
        harness.layers.remove(lineLayer)
        assertNull(resolveMethod.invoke(adapter))

        // RadarColorMode fallback and paint config contract
        assertEquals(RadarColorMode.STANDARD_NEXRAD, RadarColorMode.fromStoredValue(null))
        assertEquals(RadarColorMode.STANDARD_NEXRAD, RadarColorMode.fromStoredValue("UNKNOWN"))
        assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE, RadarColorMode.fromStoredValue("CUD_COLORBLIND_SAFE"))
        assertEquals(RadarColorPalette.CUD_SAFE_STOPS, RadarColorPalette.stopsFor(RadarColorMode.CUD_COLORBLIND_SAFE))
        assertEquals(RadarColorPalette.STANDARD_NEXRAD_STOPS, RadarColorPalette.stopsFor(RadarColorMode.STANDARD_NEXRAD))
        assertEquals(0f, RadarColorPalette.paintConfigFor(RadarColorMode.STANDARD_NEXRAD).hueRotateDegrees, 0f)
        assertEquals(195f, RadarColorPalette.paintConfigFor(RadarColorMode.CUD_COLORBLIND_SAFE).hueRotateDegrees, 0f)
    }

    @Test
    fun ogcLayerStyleControllerHandlesAbsentStyleEntriesResetAndLeadingRemovalWithoutReorder() {
        val cfgA = MapLayerConfig(
            id = "alpha",
            name = "Alpha",
            urlTemplate = "https://example.com/a/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
            opacity = 0.8f,
        )
        val cfgB = cfgA.copy(id = "bravo", name = "Bravo", urlTemplate = "https://example.com/b/{z}/{y}/{x}.png")
        val cfgC = cfgA.copy(id = "charlie", name = "Charlie", urlTemplate = "https://example.com/c/{z}/{y}/{x}.png")

        // Removing a previously tracked layer whose layer/source are already absent from Style is a no-op
        val emptyHarness = FakeStyleHarness()
        val controller = OgcLayerStyleController()
        seedOgcControllerState(controller, emptyHarness.style, listOf(cfgA))
        controller.apply(emptyHarness.style, emptyList())
        assertTrue(emptyHarness.operations.isEmpty())

        // reset() with non-empty appliedLayers clears state so a later apply on the same Style removes nothing
        val resetHarness = FakeStyleHarness(
            initialLayers = listOf(RecordingLayer("geoauto-user-alpha-layer")),
            initialSources = listOf(FakeSource("geoauto-user-alpha-source")),
        )
        seedOgcControllerState(controller, resetHarness.style, listOf(cfgA))
        controller.reset()
        controller.apply(resetHarness.style, emptyList())
        assertTrue(resetHarness.operations.isEmpty())
        assertEquals(1, resetHarness.layers.size)
        assertEquals(1, resetHarness.sources.size)

        // Removing a leading layer while keeping [bravo, charlie] in order skips re-inserting kept suffix
        val orderHarness = FakeStyleHarness(
            initialLayers = listOf(
                RecordingLayer("geoauto-user-alpha-layer"),
                RecordingLayer("geoauto-user-bravo-layer"),
                RecordingLayer("geoauto-user-charlie-layer"),
                RecordingLayer("geoauto-range-rings-casing"),
            ),
            initialSources = listOf(
                FakeSource("geoauto-user-alpha-source"),
                FakeSource("geoauto-user-bravo-source"),
                FakeSource("geoauto-user-charlie-source"),
            ),
        )
        seedOgcControllerState(controller, orderHarness.style, listOf(cfgA, cfgB, cfgC))
        controller.apply(orderHarness.style, listOf(cfgB, cfgC))
        assertEquals(
            listOf(
                "removeLayer:geoauto-user-alpha-layer",
                "removeSource:geoauto-user-alpha-source",
            ),
            orderHarness.operations,
        )
        assertEquals(
            listOf(
                "geoauto-user-bravo-layer",
                "geoauto-user-charlie-layer",
                "geoauto-range-rings-casing",
            ),
            orderHarness.layers.map { it.id },
        )
    }

    @Test
    fun ogcLayerStyleControllerSkipsMissingLayersOnReorderAndIgnoresMetadataOnlyUpdates() {
        val cfgB = MapLayerConfig(
            id = "bravo",
            name = "Bravo",
            urlTemplate = "https://example.com/b/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
            opacity = 0.7f,
        )
        val cfgC = cfgB.copy(id = "charlie", name = "Charlie", urlTemplate = "https://example.com/c/{z}/{y}/{x}.png")

        // bravo is intentionally absent from style.layers while charlie is present
        val harness = FakeStyleHarness(
            initialLayers = listOf(
                RecordingLayer("geoauto-user-charlie-layer"),
                RecordingLayer("geoauto-range-rings-casing"),
            ),
            initialSources = listOf(
                FakeSource("geoauto-user-bravo-source"),
                FakeSource("geoauto-user-charlie-source"),
            ),
        )
        val controller = OgcLayerStyleController()
        seedOgcControllerState(controller, harness.style, listOf(cfgB, cfgC))

        // Reordering [bravo, charlie] -> [charlie, bravo] skips missing bravo without error
        controller.apply(harness.style, listOf(cfgC, cfgB))
        assertEquals(
            listOf(
                "removeLayer:geoauto-user-charlie-layer",
                "addLayerBelow:geoauto-user-charlie-layer:geoauto-range-rings-casing",
            ),
            harness.operations,
        )

        // Metadata-only changes (name, cachePolicy) keep hasSameSource == true and do no style work
        harness.operations.clear()
        PerfTrace.reset()
        controller.apply(
            harness.style,
            listOf(
                cfgC.copy(name = "Charlie Renamed", cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY),
                cfgB.copy(name = "Bravo Renamed"),
            ),
        )
        assertTrue(harness.operations.isEmpty())
        assertTrue(PerfTrace.snapshot().none { it.name == "geosweep.ogcLayers.add" })
        assertTrue(PerfTrace.snapshot().none { it.name == "geosweep.ogcLayers.opacity" })

        // Opacity change on missing style layer returns cleanly from setOpacity
        controller.apply(
            harness.style,
            listOf(
                cfgC.copy(name = "Charlie Renamed", cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY),
                cfgB.copy(name = "Bravo Renamed", opacity = 0.35f),
            ),
        )
        assertTrue(harness.operations.isEmpty())
        assertEquals(1L, PerfTrace.snapshot().single { it.name == "geosweep.ogcLayers.opacity" }.count)
    }

    @Test
    fun temporalLayerPortAdapterCachesAnchorsPreservesReadyOnDuplicateAddAndHandlesUnmountedRemoval() {
        val resolveMethod = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredMethod("resolveAnchorLayerId").apply {
            isAccessible = true
        }

        // Cached non-null anchor stays pinned even if a higher-priority anchor is added later
        val lineLayer = RecordingLayer("geoauto-range-rings-line")
        val lineHarness = FakeStyleHarness(initialLayers = listOf(lineLayer))
        val lineAdapter = MapLibreTemporalLayerPortAdapter(style = lineHarness.style, mapView = FakeMapView(context))
        assertEquals("geoauto-range-rings-line", resolveMethod.invoke(lineAdapter))
        lineHarness.layers.add(0, RecordingLayer("geoauto-range-rings-casing"))
        assertEquals("geoauto-range-rings-line", resolveMethod.invoke(lineAdapter))

        // Cached null anchor stays null even if anchor layers are added later
        val nullHarness = FakeStyleHarness()
        val nullAdapter = MapLibreTemporalLayerPortAdapter(style = nullHarness.style, mapView = FakeMapView(context))
        assertNull(resolveMethod.invoke(nullAdapter))
        nullHarness.layers += RecordingLayer("geoauto-range-rings-casing")
        nullHarness.layers += RecordingLayer("geoauto-range-rings-line")
        assertNull(resolveMethod.invoke(nullAdapter))

        // Duplicate addRasterFrame on existing source preserves rendered readiness and listener count
        val harness = FakeStyleHarness(
            initialLayers = listOf(RecordingLayer("frame-layer-0")),
            initialSources = listOf(FakeSource("frame-src-0")),
        )
        val mapView = FakeMapView(context)
        val adapter = MapLibreTemporalLayerPortAdapter(style = harness.style, mapView = mapView)
        @Suppress("UNCHECKED_CAST")
        val mounted = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("mounted").run {
            isAccessible = true
            get(adapter) as MutableSet<String>
        }
        val startListener = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("startListener").run {
            isAccessible = true
            get(adapter) as MapView.OnWillStartRenderingFrameListener
        }
        val finishListener = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("finishListener").run {
            isAccessible = true
            get(adapter) as MapView.OnDidFinishRenderingFrameListener
        }
        val idleListener = MapLibreTemporalLayerPortAdapter::class.java.getDeclaredField("idleListener").run {
            isAccessible = true
            get(adapter) as MapView.OnDidBecomeIdleListener
        }
        mounted += "frame-src-0"
        mapView.addOnWillStartRenderingFrameListener(startListener)
        mapView.addOnDidFinishRenderingFrameListener(finishListener)
        mapView.addOnDidBecomeIdleListener(idleListener)

        mapView.fireStartFrame()
        mapView.fireFinishFrame(fully = true)
        assertTrue(adapter.isRasterFrameReady("frame-src-0"))

        adapter.addRasterFrame(
            TemporalRasterFrameSpec(
                sourceId = "frame-src-0",
                rasterLayerId = "frame-layer-0",
                tileUrlTemplate = "https://example.com/{z}/{x}/{y}.png",
                tileSize = 256,
            ),
        )
        assertTrue(adapter.isRasterFrameReady("frame-src-0"))
        assertEquals(1, mapView.startListeners.size)

        // Partial frame completion transitions rendered back to false; full completion restores true
        mapView.fireFinishFrame(fully = false)
        assertFalse(adapter.isRasterFrameReady("frame-src-0"))
        mapView.fireFinishFrame(fully = true)
        assertTrue(adapter.isRasterFrameReady("frame-src-0"))

        // Removing an unmounted source keeps mounted readiness and MapView listeners intact
        adapter.removeRasterFrame("unmounted-src", "unmounted-layer")
        assertTrue(adapter.isRasterFrameReady("frame-src-0"))
        assertEquals(1, mapView.startListeners.size)
        assertEquals(1, mapView.finishListeners.size)
        assertEquals(1, mapView.idleListeners.size)
        assertEquals(
            listOf(
                "removeLayer:unmounted-layer",
                "removeSource:unmounted-src",
            ),
            harness.operations,
        )
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
