package com.geoauto.app.map

import android.graphics.Bitmap
import android.os.Looper
import com.geoauto.app.config.MeasurementSystem
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.LibraryLoader
import org.maplibre.android.maps.Image
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.utils.ThreadUtils
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LocationAndRangeOverlayBehaviorTest {

    private lateinit var testScope: CoroutineScope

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

    private data class CapturedImage(
        val name: String,
        val width: Int,
        val height: Int,
        val pixelRatio: Float,
    )

    private class FakeStyleHarness(
        layerIds: List<String>,
        fullyLoaded: Boolean = true,
        sourceIds: List<String> = emptyList(),
    ) {
        val layers: Map<String, RecordingLayer> = layerIds.associateWith { RecordingLayer(it) }
        // Detached zero-pointer GeoJsonSource satisfies getSourceAs<GeoJsonSource> without native calls.
        val sources: Map<String, GeoJsonSource> =
            sourceIds.associateWith {
                GeoJsonSource::class.java
                    .getDeclaredConstructor(Long::class.javaPrimitiveType)
                    .apply { isAccessible = true }
                    .newInstance(0L)
                    .apply { setDetached() }
            }
        var returnSourcesInGetSource: Boolean = sourceIds.isNotEmpty()
        val images = linkedMapOf<String, Bitmap>()
        val capturedImages = mutableListOf<CapturedImage>()
        val sourceLookups = mutableListOf<String>()
        @Volatile
        var onSourceLookup: ((String) -> Unit)? = null

        val style: Style

        init {
            val nativeMapClass = Class.forName("org.maplibre.android.maps.NativeMap")
            val nameField = Image::class.java.getDeclaredField("name").apply { isAccessible = true }
            val widthField = Image::class.java.getDeclaredField("width").apply { isAccessible = true }
            val heightField = Image::class.java.getDeclaredField("height").apply { isAccessible = true }
            val ratioField = Image::class.java.getDeclaredField("pixelRatio").apply { isAccessible = true }

            val proxy = Proxy.newProxyInstance(
                nativeMapClass.classLoader,
                arrayOf(nativeMapClass),
            ) { _, method, args ->
                when (method.name) {
                    "getLayers" -> layers.values.toList()
                    "getLayer" -> layers[args?.get(0) as? String]
                    "getSource" -> {
                        val id = args?.get(0) as? String
                        if (id != null) {
                            synchronized(sourceLookups) { sourceLookups += id }
                            onSourceLookup?.invoke(id)
                        }
                        if (returnSourcesInGetSource) sources[id] else null
                    }
                    "getSources" -> if (returnSourcesInGetSource) sources.values.toList() else emptyList<Any>()
                    "addImages" -> {
                        val imgs = args?.get(0) as? Array<*>
                        imgs?.forEach { item ->
                            val img = item as Image
                            val name = nameField.get(img) as String
                            val width = widthField.getInt(img)
                            val height = heightField.getInt(img)
                            val ratio = ratioField.getFloat(img)
                            capturedImages += CapturedImage(name, width, height, ratio)
                            images[name] = Bitmap.createBitmap(
                                width.coerceAtLeast(1),
                                height.coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888,
                            )
                        }
                        null
                    }
                    "getImage" -> images[args?.get(0) as? String]
                    "removeImage" -> {
                        images.remove(args?.get(0) as? String)
                        null
                    }
                    "isDestroyed" -> false
                    else -> defaultReturn(method.returnType)
                }
            }
            val styleCtor = Style::class.java.getDeclaredConstructor(Style.Builder::class.java, nativeMapClass)
            styleCtor.isAccessible = true
            style = styleCtor.newInstance(Style.Builder(), proxy)
            if (fullyLoaded) {
                setFullyLoaded(true)
            }
        }

        fun setFullyLoaded(loaded: Boolean) {
            if (loaded) {
                val finishMethod = Style::class.java.getDeclaredMethod("onDidFinishLoadingStyle")
                finishMethod.isAccessible = true
                finishMethod.invoke(style)
            } else {
                val loadedField = Style::class.java.getDeclaredField("fullyLoaded")
                loadedField.isAccessible = true
                loadedField.setBoolean(style, false)
            }
        }

        private fun defaultReturn(type: Class<*>): Any? = when (type) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            else -> null
        }
    }

    private val allOverlaySourceIds = listOf(
        "geoauto-range-rings-src",
        "geoauto-range-labels-src",
        "geoauto-user-loc-src",
        "geoauto-user-arrow-src",
        "map_identify_crosshair",
    )

    private val allOverlayLayerIds = listOf(
        "geoauto-range-rings-line",
        "geoauto-range-rings-line-mid",
        "geoauto-range-rings-line-outer",
        "geoauto-range-labels-symbol",
        "geoauto-user-halo-circle",
        "geoauto-user-dot-circle",
        "geoauto-user-arrow-stroke",
        "geoauto-user-arrow-fill",
        "map_identify_crosshair_ring",
        "map_identify_crosshair_symbol",
    )

    @Before
    fun setUp() {
        LibraryLoader.setLibraryLoader(object : LibraryLoader() {
            override fun load(name: String) = Unit
        })
        ThreadUtils.init(RuntimeEnvironment.getApplication())
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    private fun awaitSourceLookup(harness: FakeStyleHarness, targetSourceId: String, action: () -> Unit): Boolean {
        val latch = CountDownLatch(1)
        harness.onSourceLookup = { id ->
            if (id == targetSourceId) latch.countDown()
        }
        action()
        val deadline = System.currentTimeMillis() + 5_000L
        while (latch.count > 0 && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            latch.await(10, TimeUnit.MILLISECONDS)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        harness.onSourceLookup = null
        return latch.count == 0L
    }

    // --- LocationAndRangeOverlayManager ---

    @Test
    fun unloadedStyleReturnsEarlyAcrossAllUpdateMethodsAndCancelIsIdempotent() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = false)
        val manager = LocationAndRangeOverlayManager(testScope)

        manager.cancelRingBuild()
        manager.cancelRingBuild()

        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 39.7392,
            longitude = -104.9903,
            headingDegrees = 45f,
        )
        manager.updateArrowZoom(harness.style, 39.7392, -104.9903, 45f, 12.0)
        manager.updateIdentifyCrosshair(harness.style, 39.7392, -104.9903)
        manager.clearIdentifyCrosshair(harness.style)

        assertTrue(harness.capturedImages.isEmpty())
        assertTrue(harness.layers.values.all { it.setPropertiesCalls == 0 })
    }

    @Test
    fun updateLocationAndRingsValidatesBoundsAndFiniteHeading() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = true)
        val manager = LocationAndRangeOverlayManager(testScope)

        assertThrowsIllegalArgument {
            manager.updateLocationAndRings(harness.style, 95.0, -105.0, 0f)
        }
        assertThrowsIllegalArgument {
            manager.updateLocationAndRings(harness.style, 40.0, 185.0, 0f)
        }
        assertThrowsIllegalArgument {
            manager.updateLocationAndRings(harness.style, 40.0, -105.0, Float.NaN)
        }
        assertThrowsIllegalArgument {
            manager.updateIdentifyCrosshair(harness.style, -91.0, 0.0)
        }
    }

    @Test
    fun signalLostTogglesMarkerAndHaloOpacitiesAndSkipsRedundantWrites() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = true)
        val manager = LocationAndRangeOverlayManager(testScope)

        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 0f,
            showRings = false,
            isSignalLost = true,
        )
        assertEquals(0.12f, harness.layers.getValue("geoauto-user-halo-circle").properties["circle-opacity"])
        assertEquals(0.35f, harness.layers.getValue("geoauto-user-dot-circle").properties["circle-opacity"])
        assertEquals(0.35f, harness.layers.getValue("geoauto-user-dot-circle").properties["circle-stroke-opacity"])
        assertEquals(0.35f, harness.layers.getValue("geoauto-user-arrow-fill").properties["fill-opacity"])
        assertEquals(0.35f, harness.layers.getValue("geoauto-user-arrow-stroke").properties["line-opacity"])

        val callsAfterFirst = harness.layers.getValue("geoauto-user-halo-circle").setPropertiesCalls
        // Calling again with same isSignalLost = true does not rewrite opacity properties
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 0f,
            showRings = false,
            isSignalLost = true,
        )
        assertEquals(callsAfterFirst, harness.layers.getValue("geoauto-user-halo-circle").setPropertiesCalls)

        // Restoring signal restores full marker opacity
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 0f,
            showRings = false,
            isSignalLost = false,
        )
        assertEquals(0.28f, harness.layers.getValue("geoauto-user-halo-circle").properties["circle-opacity"])
        assertEquals(1.0f, harness.layers.getValue("geoauto-user-dot-circle").properties["circle-opacity"])
        assertEquals(1.0f, harness.layers.getValue("geoauto-user-arrow-fill").properties["fill-opacity"])
        assertEquals(1.0f, harness.layers.getValue("geoauto-user-arrow-stroke").properties["line-opacity"])
        manager.cancelRingBuild()
    }

    @Test
    fun ringThemeContrastVisibilityAndLabelBitmapsUpdateAcrossAllFourPalettes() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = true)
        val manager = LocationAndRangeOverlayManager(testScope)

        val cases = listOf(
            Triple(false, true, "#38BDF8"),
            Triple(false, false, "#0284C7"),
            Triple(true, true, "#F8FAFC"),
            Triple(true, false, "#0F172A"),
        )
        for ((highContrast, isDark, expectedHex) in cases) {
            harness.capturedImages.clear()
            manager.updateLocationAndRings(
                style = harness.style,
                latitude = 39.7392,
                longitude = -104.9903,
                headingDegrees = 90f,
                showRings = true,
                highContrastRings = highContrast,
                isDarkTheme = isDark,
                unitSystem = MeasurementSystem.IMPERIAL,
                showRingLabels = true,
            )
            assertEquals(expectedHex, harness.layers.getValue("geoauto-range-rings-line").properties["line-color"])
            assertEquals(Property.VISIBLE, harness.layers.getValue("geoauto-range-rings-line").properties["visibility"])
            assertEquals(Property.VISIBLE, harness.layers.getValue("geoauto-range-labels-symbol").properties["visibility"])
            val expectedOuterOpacity = if (highContrast) 0.95f else 0.75f
            assertEquals(expectedOuterOpacity, harness.layers.getValue("geoauto-range-rings-line-outer").properties["line-opacity"])
            // All 3 ring label bitmaps generated at 2x density (320 dpi -> pixelRatio 2.0f)
            assertEquals(
                listOf("geoauto-ring-label-0", "geoauto-ring-label-1", "geoauto-ring-label-2"),
                harness.capturedImages.map { it.name },
            )
            harness.capturedImages.forEach { img ->
                assertTrue(img.width >= 16)
                assertTrue(img.height >= 16)
                assertEquals(2.0f, img.pixelRatio, 0.01f)
            }
        }

        // Hiding rings sets visibility NONE on all three ring line layers and label layer
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 39.7392,
            longitude = -104.9903,
            headingDegrees = 90f,
            showRings = false,
        )
        for (id in listOf(
            "geoauto-range-rings-line",
            "geoauto-range-rings-line-mid",
            "geoauto-range-rings-line-outer",
            "geoauto-range-labels-symbol",
        )) {
            assertEquals(Property.NONE, harness.layers.getValue(id).properties["visibility"])
        }

        // Switching to METRIC regenerates ring label images and hides label symbol layer when showRingLabels=false
        harness.capturedImages.clear()
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 39.7392,
            longitude = -104.9903,
            headingDegrees = 90f,
            showRings = true,
            highContrastRings = false,
            isDarkTheme = true,
            unitSystem = MeasurementSystem.METRIC,
            showRingLabels = false,
        )
        assertEquals(3, harness.capturedImages.size)
        assertEquals(Property.NONE, harness.layers.getValue("geoauto-range-labels-symbol").properties["visibility"])
        manager.cancelRingBuild()
    }

    @Test
    fun asyncRingRebuildHonorsDistanceCacheThresholdAndUnitChanges() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = true)
        val manager = LocationAndRangeOverlayManager(testScope)

        // Initial visible update triggers async build of SRC_RINGS & SRC_RING_LABELS
        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.0,
                    longitude = -105.0,
                    headingDegrees = 10f,
                    showRings = true,
                    unitSystem = MeasurementSystem.IMPERIAL,
                )
            }
        )
        val initialRingLookups = synchronized(harness.sourceLookups) {
            harness.sourceLookups.count { it == "geoauto-range-rings-src" }
        }

        // Move < 25m (~5m): ringCache.shouldRebuild returns false -> no rebuild
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.00004,
            longitude = -105.0,
            headingDegrees = 10f,
            showRings = true,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            initialRingLookups,
            synchronized(harness.sourceLookups) { harness.sourceLookups.count { it == "geoauto-range-rings-src" } }
        )

        // Move > 25m (~111m): triggers async rebuild
        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.001,
                    longitude = -105.0,
                    headingDegrees = 10f,
                    showRings = true,
                    unitSystem = MeasurementSystem.IMPERIAL,
                )
            }
        )

        // Switching unit system invalidates cache even without moving
        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.001,
                    longitude = -105.0,
                    headingDegrees = 10f,
                    showRings = true,
                    unitSystem = MeasurementSystem.METRIC,
                )
            }
        )
        manager.cancelRingBuild()
    }

    @Test
    fun updateArrowZoomRespectsEpsilonAndFiniteGuardsAndClearIdentifyHidesLayers() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = true)
        val manager = LocationAndRangeOverlayManager(testScope)

        // Non-finite arguments ignored safely
        manager.updateArrowZoom(harness.style, Double.NaN, -105.0, 0f, 11.5)
        manager.updateArrowZoom(harness.style, 40.0, Double.POSITIVE_INFINITY, 0f, 11.5)
        manager.updateArrowZoom(harness.style, 40.0, -105.0, Float.NaN, 11.5)
        assertTrue(harness.sourceLookups.none { it == "geoauto-user-arrow-src" })

        // First finite call updates arrow source
        manager.updateArrowZoom(harness.style, 40.0, -105.0, 30f, 11.5)
        assertEquals(1, harness.sourceLookups.count { it == "geoauto-user-arrow-src" })

        // Delta < 0.02 (ARROW_ZOOM_EPSILON) skips rebuild
        manager.updateArrowZoom(harness.style, 40.0, -105.0, 30f, 11.51)
        assertEquals(1, harness.sourceLookups.count { it == "geoauto-user-arrow-src" })

        // Delta >= 0.02 triggers rebuild
        manager.updateArrowZoom(harness.style, 40.0, -105.0, 30f, 11.55)
        assertEquals(2, harness.sourceLookups.count { it == "geoauto-user-arrow-src" })

        // clearIdentifyCrosshair hides both identify layers
        manager.clearIdentifyCrosshair(harness.style)
        assertEquals(Property.NONE, harness.layers.getValue("map_identify_crosshair_ring").properties["visibility"])
        assertEquals(Property.NONE, harness.layers.getValue("map_identify_crosshair_symbol").properties["visibility"])
    }

    @Test
    fun installLayersInstallsIdentifyIconOnceAndResetsCachedState() {
        val harness = FakeStyleHarness(
            layerIds = allOverlayLayerIds,
            fullyLoaded = true,
            sourceIds = allOverlaySourceIds,
        )
        val manager = LocationAndRangeOverlayManager(testScope)

        manager.installLayers(harness.style)
        assertEquals(listOf("geoauto-identify-crosshair-icon"), harness.capturedImages.map { it.name })
        assertEquals(96, harness.capturedImages.single().width)
        assertEquals(96, harness.capturedImages.single().height)
        assertNotNull(harness.images["geoauto-identify-crosshair-icon"])

        // Second installLayers skips regenerating already-registered crosshair bitmap
        harness.capturedImages.clear()
        manager.installLayers(harness.style)
        assertTrue(harness.capturedImages.isEmpty())

        // Run updateLocationAndRings with sources null (for getSourceAs<GeoJsonSource> safety)
        harness.returnSourcesInGetSource = false
        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.0,
                    longitude = -105.0,
                    headingDegrees = 45f,
                    showRings = true,
                    isSignalLost = true,
                )
            }
        )
        val haloCallsBeforeReinstall = harness.layers.getValue("geoauto-user-halo-circle").setPropertiesCalls
        val ringCallsBeforeReinstall = harness.layers.getValue("geoauto-range-rings-line").setPropertiesCalls

        // Calling installLayers again resets cached last* flags and invalidates ringCache
        harness.returnSourcesInGetSource = true
        manager.installLayers(harness.style)
        harness.returnSourcesInGetSource = false

        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.0,
                    longitude = -105.0,
                    headingDegrees = 45f,
                    showRings = true,
                    isSignalLost = true,
                )
            }
        )
        assertTrue(harness.layers.getValue("geoauto-user-halo-circle").setPropertiesCalls > haloCallsBeforeReinstall)
        assertTrue(harness.layers.getValue("geoauto-range-rings-line").setPropertiesCalls > ringCallsBeforeReinstall)
        manager.cancelRingBuild()
    }

    @Test
    fun updateIdentifyCrosshairInstallsIconShowsLayersAndRejectsInvalidCoords() {
        val harness = FakeStyleHarness(
            layerIds = allOverlayLayerIds,
            fullyLoaded = true,
            sourceIds = allOverlaySourceIds,
        )
        val manager = LocationAndRangeOverlayManager(testScope)

        assertThrowsIllegalArgument { manager.updateIdentifyCrosshair(harness.style, 0.0, 181.0) }
        assertThrowsIllegalArgument { manager.updateIdentifyCrosshair(harness.style, 0.0, -181.0) }
        assertThrowsIllegalArgument { manager.updateIdentifyCrosshair(harness.style, Double.NaN, 0.0) }

        manager.updateIdentifyCrosshair(harness.style, 39.7392, -104.9903)
        assertEquals(listOf("geoauto-identify-crosshair-icon"), harness.capturedImages.map { it.name })
        assertEquals(Property.VISIBLE, harness.layers.getValue("map_identify_crosshair_ring").properties["visibility"])
        assertEquals(Property.VISIBLE, harness.layers.getValue("map_identify_crosshair_symbol").properties["visibility"])
        assertEquals(2, harness.sourceLookups.count { it == "map_identify_crosshair" })

        // Second identify reuses existing icon bitmap and updates source/visibility
        harness.capturedImages.clear()
        manager.updateIdentifyCrosshair(harness.style, 40.0, -105.0)
        assertTrue(harness.capturedImages.isEmpty())
        assertEquals(4, harness.sourceLookups.count { it == "map_identify_crosshair" })
        assertEquals(Property.VISIBLE, harness.layers.getValue("map_identify_crosshair_ring").properties["visibility"])

        // Clear hides both identify layers and resets source
        manager.clearIdentifyCrosshair(harness.style)
        assertEquals(5, harness.sourceLookups.count { it == "map_identify_crosshair" })
        assertEquals(Property.NONE, harness.layers.getValue("map_identify_crosshair_ring").properties["visibility"])
        assertEquals(Property.NONE, harness.layers.getValue("map_identify_crosshair_symbol").properties["visibility"])
    }

    @Test
    fun updateLocationDeduplicatesStationaryPositionCancelsPendingRingBuildAndRecoversMissingLabelImage() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = true)
        val geometryScheduler = TestCoroutineScheduler()
        val manager = LocationAndRangeOverlayManager(testScope, StandardTestDispatcher(geometryScheduler))

        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 45f,
            showRings = false,
            zoom = 11.5,
        )
        assertEquals(1, harness.sourceLookups.count { it == "geoauto-user-loc-src" })
        assertEquals(1, harness.sourceLookups.count { it == "geoauto-user-arrow-src" })
        val ringCallsAfterHide = harness.layers.getValue("geoauto-range-rings-line").setPropertiesCalls

        // Identical stationary arguments skip source writes and repeated hide calls
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 45f,
            showRings = false,
            zoom = 11.5,
        )
        assertEquals(1, harness.sourceLookups.count { it == "geoauto-user-loc-src" })
        assertEquals(1, harness.sourceLookups.count { it == "geoauto-user-arrow-src" })
        assertEquals(ringCallsAfterHide, harness.layers.getValue("geoauto-range-rings-line").setPropertiesCalls)

        // Changing zoom >= 0.02 rebuilds only arrow source, leaving loc source untouched
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 45f,
            showRings = false,
            zoom = 11.55,
        )
        assertEquals(1, harness.sourceLookups.count { it == "geoauto-user-loc-src" })
        assertEquals(2, harness.sourceLookups.count { it == "geoauto-user-arrow-src" })

        // Changing heading updates both loc and arrow sources
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 90f,
            showRings = false,
            zoom = 11.55,
        )
        assertEquals(2, harness.sourceLookups.count { it == "geoauto-user-loc-src" })
        assertEquals(3, harness.sourceLookups.count { it == "geoauto-user-arrow-src" })

        // Label bitmap caching + missing image recovery
        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.0,
                    longitude = -105.0,
                    headingDegrees = 90f,
                    showRings = true,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    isDarkTheme = true,
                    highContrastRings = false,
                )
                geometryScheduler.runCurrent()
            }
        )
        assertEquals(3, harness.capturedImages.size)
        harness.capturedImages.clear()

        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 90f,
            showRings = true,
            unitSystem = MeasurementSystem.IMPERIAL,
            isDarkTheme = true,
            highContrastRings = false,
        )
        assertTrue("Cached label bitmaps should not be regenerated", harness.capturedImages.isEmpty())

        // Removing one label image forces refresh on next update
        harness.style.removeImage("geoauto-ring-label-1")
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 90f,
            showRings = true,
            unitSystem = MeasurementSystem.IMPERIAL,
            isDarkTheme = true,
            highContrastRings = false,
        )
        assertEquals(3, harness.capturedImages.size)

        // Starting an async ring rebuild and immediately hiding rings cancels ringJob & invalidates cache
        val ringLookupsBeforeCancel = synchronized(harness.sourceLookups) {
            harness.sourceLookups.count { it == "geoauto-range-rings-src" }
        }
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.05,
            longitude = -105.0,
            headingDegrees = 90f,
            showRings = true,
        )
        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.05,
            longitude = -105.0,
            headingDegrees = 90f,
            showRings = false,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        geometryScheduler.runCurrent()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            ringLookupsBeforeCancel,
            synchronized(harness.sourceLookups) { harness.sourceLookups.count { it == "geoauto-range-rings-src" } },
        )

        // Re-enabling rings at same coordinates rebuilds because cache was invalidated
        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.05,
                    longitude = -105.0,
                    headingDegrees = 90f,
                    showRings = true,
                )
                geometryScheduler.runCurrent()
            }
        )
        manager.cancelRingBuild()
    }

    @Test
    fun asyncRingBuildSkipsSourceUpdateAndInvalidatesCacheWhenStyleUnloadsMidBuild() {
        val harness = FakeStyleHarness(allOverlayLayerIds, fullyLoaded = true)
        val geometryScheduler = TestCoroutineScheduler()
        val manager = LocationAndRangeOverlayManager(testScope, StandardTestDispatcher(geometryScheduler))

        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 40.0,
            longitude = -105.0,
            headingDegrees = 0f,
            showRings = true,
        )
        // Mark style unloaded before background ring build finishes
        harness.setFullyLoaded(false)
        geometryScheduler.runCurrent()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            0,
            synchronized(harness.sourceLookups) { harness.sourceLookups.count { it == "geoauto-range-rings-src" } },
        )

        // Restoring loaded style and calling at same coordinates rebuilds because ringCache was invalidated
        harness.setFullyLoaded(true)
        assertTrue(
            awaitSourceLookup(harness, "geoauto-range-rings-src") {
                manager.updateLocationAndRings(
                    style = harness.style,
                    latitude = 40.0,
                    longitude = -105.0,
                    headingDegrees = 0f,
                    showRings = true,
                )
                geometryScheduler.runCurrent()
            }
        )
        manager.cancelRingBuild()
    }

    // --- Pure Kotlin RangeRingOverlayCache & RangeRingGeometryBuilder ---

    @Test
    fun rangeRingOverlayCacheEnforcesTwentyFiveMeterRebuildThresholdAndInvalidation() {
        val cache = RangeRingOverlayCache()
        assertFalse(cache.hasCenter)
        assertTrue(cache.shouldRebuild(40.0, -105.0, 0f))
        assertTrue(cache.hasCenter)
        assertEquals(40.0, cache.centerLatitude, 0.0)
        assertEquals(-105.0, cache.centerLongitude, 0.0)

        assertFalse(cache.shouldRebuild(40.0001, -105.0, 24.9f))
        assertTrue(cache.shouldRebuild(40.0005, -105.0, 25.0f))
        assertEquals(40.0005, cache.centerLatitude, 0.0)

        cache.invalidate()
        assertFalse(cache.hasCenter)
        assertTrue(cache.shouldRebuild(40.0005, -105.0, 0f))
    }

    @Test
    fun rangeRingGeometryBuilderProducesValidGeoJsonForRingsLabelsLocationAndHeadingArrow() {
        // Dashed rings produce multiple MultiLineString arc segments for mid/outer rings
        val dashedJson = JSONObject(
            RangeRingGeometryBuilder.buildRingsGeoJson(
                centerLat = 40.0,
                centerLon = -105.0,
                rings = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.IMPERIAL),
                dashedSegments = true,
            )
        )
        assertEquals("FeatureCollection", dashedJson.getString("type"))
        val features = dashedJson.getJSONArray("features")
        assertEquals(3, features.length())
        val ring0Coords = features.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
        val ring1Coords = features.getJSONObject(1).getJSONObject("geometry").getJSONArray("coordinates")
        val ring2Coords = features.getJSONObject(2).getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(1, ring0Coords.length())
        assertTrue("Mid dashed ring should have >= 32 arc segments", ring1Coords.length() >= 32)
        assertTrue("Outer dashed ring should have >= 60 arc segments", ring2Coords.length() >= 60)

        // Ring labels GeoJSON contains expected iconId and coordinates
        val labelsJson = JSONObject(
            RangeRingGeometryBuilder.buildRingLabelsGeoJson(
                centerLat = 40.0,
                centerLon = -105.0,
                rings = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.METRIC),
            )
        )
        val labelFeatures = labelsJson.getJSONArray("features")
        assertEquals(3, labelFeatures.length())
        assertEquals("geoauto-ring-label-0", labelFeatures.getJSONObject(0).getJSONObject("properties").getString("iconId"))
        assertEquals("1.6 km", labelFeatures.getJSONObject(0).getJSONObject("properties").getString("label"))

        // Location point GeoJSON uses [lon, lat] order and stores heading
        val locJson = JSONObject(RangeRingGeometryBuilder.buildLocationPointGeoJson(40.0, -105.0, 123.5f))
        val locFeature = locJson.getJSONArray("features").getJSONObject(0)
        assertEquals(123.5, locFeature.getJSONObject("properties").getDouble("heading"), 0.001)
        val locCoords = locFeature.getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(-105.0, locCoords.getDouble(0), 0.0001)
        assertEquals(40.0, locCoords.getDouble(1), 0.0001)

        // Heading arrow polygon scales smaller at higher zoom and unwraps cleanly across antimeridian
        val arrowZ10 = JSONObject(RangeRingGeometryBuilder.buildHeadingArrowGeoJson(0.0, 179.999, 90f, zoom = 10.0))
        val arrowZ14 = JSONObject(RangeRingGeometryBuilder.buildHeadingArrowGeoJson(0.0, 179.999, 90f, zoom = 14.0))
        val ringZ10 = arrowZ10.getJSONArray("features").getJSONObject(0)
            .getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        val ringZ14 = arrowZ14.getJSONArray("features").getJSONObject(0)
            .getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(5, ringZ10.length())
        // First and last vertices close the polygon
        assertEquals(ringZ10.getJSONArray(0).getDouble(0), ringZ10.getJSONArray(4).getDouble(0), 1e-9)
        // No vertex jumps > 180 deg across antimeridian
        for (i in 0 until 4) {
            val lonA = ringZ10.getJSONArray(i).getDouble(0)
            val lonB = ringZ10.getJSONArray(i + 1).getDouble(0)
            assertTrue("Antimeridian polygon jump: $lonA -> $lonB", abs(lonB - lonA) < 10.0)
        }
        val tipDeltaZ10 = abs(ringZ10.getJSONArray(0).getDouble(0) - 179.999)
        val tipDeltaZ14 = abs(ringZ14.getJSONArray(0).getDouble(0) - 179.999)
        assertTrue("Arrow should shrink in geographic degrees at higher zoom", tipDeltaZ14 < tipDeltaZ10)

        // Polar destinationPoint handles both North and South poles cleanly
        val fromNorthPole = RangeRingGeometryBuilder.destinationPoint(90.0, 0.0, 10_000.0, 45.0)
        val fromSouthPole = RangeRingGeometryBuilder.destinationPoint(-90.0, 0.0, 10_000.0, 45.0)
        assertNotNull(fromNorthPole)
        assertTrue(fromNorthPole.first in 89.0..90.0)
        assertTrue(fromSouthPole.first in -90.0..-89.0)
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
