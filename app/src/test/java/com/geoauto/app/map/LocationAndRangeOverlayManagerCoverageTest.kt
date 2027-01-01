package com.geoauto.app.map

import android.graphics.Bitmap
import android.os.Looper
import com.geoauto.app.config.MeasurementSystem
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.LibraryLoader
import org.maplibre.android.maps.Image
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.Source
import org.maplibre.android.utils.ThreadUtils
import org.maplibre.geojson.FeatureCollection
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@Implements(value = Source::class, isInAndroidSdk = false)
open class OverlayShadowSource {
    var sourceId: String = ""
        protected set

    @Implementation
    protected fun nativeGetId(): String = sourceId
}

@Implements(value = GeoJsonSource::class, isInAndroidSdk = false)
class OverlayShadowGeoJsonSource : OverlayShadowSource() {
    var options: Any? = null
        private set
    val geoJsonStrings: MutableList<String> = mutableListOf()
    var lastFeatureCollection: FeatureCollection? = null
        private set

    @Implementation
    protected fun initialize(layerId: String, options: Any?) {
        this.sourceId = layerId
        this.options = options
    }

    @Implementation
    protected fun nativeSetGeoJsonString(json: String) {
        geoJsonStrings += json
    }

    @Implementation
    protected fun nativeSetFeatureCollection(featureCollection: FeatureCollection?) {
        lastFeatureCollection = featureCollection
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    protected fun shadowFinalize() = Unit
}

@Implements(value = Layer::class, isInAndroidSdk = false)
open class OverlayShadowLayer {
    var layerId: String = ""
        protected set
    var sourceId: String = ""
        protected set
    var filterArgs: List<Any?>? = null
        protected set
    val paintProperties: MutableMap<String, Any?> = linkedMapOf()
    val layoutProperties: MutableMap<String, Any?> = linkedMapOf()

    @Implementation
    protected fun nativeGetId(): String = layerId

    @Implementation
    protected fun nativeGetSourceId(): String = sourceId

    @Implementation
    protected fun nativeSetPaintProperty(name: String, value: Any?) {
        paintProperties[name] = value
    }

    @Implementation
    protected fun nativeSetLayoutProperty(name: String, value: Any?) {
        layoutProperties[name] = value
    }

    @Implementation
    protected fun nativeSetFilter(filter: Array<Any?>?) {
        filterArgs = filter?.toList()
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    open fun shadowFinalize() = Unit
}

@Implements(value = LineLayer::class, isInAndroidSdk = false)
class OverlayShadowLineLayer : OverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = SymbolLayer::class, isInAndroidSdk = false)
class OverlayShadowSymbolLayer : OverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = CircleLayer::class, isInAndroidSdk = false)
class OverlayShadowCircleLayer : OverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = FillLayer::class, isInAndroidSdk = false)
class OverlayShadowFillLayer : OverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = android.app.Application::class,
    shadows = [
        OverlayShadowSource::class,
        OverlayShadowGeoJsonSource::class,
        OverlayShadowLayer::class,
        OverlayShadowLineLayer::class,
        OverlayShadowSymbolLayer::class,
        OverlayShadowCircleLayer::class,
        OverlayShadowFillLayer::class,
    ],
)
class LocationAndRangeOverlayManagerCoverageTest {

    private lateinit var testScope: CoroutineScope

    private class FakeStyleHarness {
        val layers = linkedMapOf<String, Layer>()
        val sources = linkedMapOf<String, Source>()
        val images = linkedMapOf<String, Bitmap>()
        val operations = mutableListOf<String>()

        val style: Style

        init {
            val nativeMapClass = Class.forName("org.maplibre.android.maps.NativeMap")
            val nameField = Image::class.java.getDeclaredField("name").apply { isAccessible = true }
            val widthField = Image::class.java.getDeclaredField("width").apply { isAccessible = true }
            val heightField = Image::class.java.getDeclaredField("height").apply { isAccessible = true }

            val proxy = Proxy.newProxyInstance(
                nativeMapClass.classLoader,
                arrayOf(nativeMapClass),
            ) { _, method, args ->
                when (method.name) {
                    "getLayers" -> layers.values.toList()
                    "getLayer" -> layers[args?.get(0) as? String]
                    "addLayer" -> {
                        val layer = args?.get(0) as Layer
                        operations += "addLayer:${layer.id}"
                        layers[layer.id] = layer
                        null
                    }
                    "getSources" -> sources.values.toList()
                    "getSource" -> sources[args?.get(0) as? String]
                    "addSource" -> {
                        val source = args?.get(0) as Source
                        operations += "addSource:${source.id}"
                        sources[source.id] = source
                        null
                    }
                    "addImages" -> {
                        val imgs = args?.get(0) as? Array<*>
                        imgs?.forEach { item ->
                            val img = item as Image
                            val name = nameField.get(img) as String
                            val width = widthField.getInt(img)
                            val height = heightField.getInt(img)
                            operations += "addImage:$name"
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

    @Test
    fun installLayersCreatesAllOverlaySourcesLayersAndIdentifyCrosshairWhenMissing() {
        val harness = FakeStyleHarness()
        val manager = LocationAndRangeOverlayManager(testScope)

        manager.installLayers(harness.style)

        // All 5 GeoJsonSources installed with expected GeoJsonOptions / initial payloads
        assertEquals(
            setOf(
                "geoauto-range-rings-src",
                "geoauto-range-labels-src",
                "geoauto-user-loc-src",
                "geoauto-user-arrow-src",
                "map_identify_crosshair",
            ),
            harness.sources.keys,
        )

        val ringsSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-range-rings-src"))
        val ringsOpts = ringsSrcShadow.options as GeoJsonOptions
        assertEquals(0f, ringsOpts["tolerance"])
        assertEquals(256, ringsOpts["buffer"])

        val labelsSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-range-labels-src"))
        val labelsOpts = labelsSrcShadow.options as GeoJsonOptions
        assertEquals(0f, labelsOpts["tolerance"])
        assertEquals(256, labelsOpts["buffer"])

        val userLocSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-user-loc-src"))
        assertNull(userLocSrcShadow.options)

        val arrowSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-user-arrow-src"))
        val arrowOpts = arrowSrcShadow.options as GeoJsonOptions
        assertEquals(0f, arrowOpts["tolerance"])
        assertEquals(128, arrowOpts["buffer"])

        val identifySrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("map_identify_crosshair"))
        assertEquals(
            listOf("{\"type\":\"FeatureCollection\",\"features\":[]}"),
            identifySrcShadow.geoJsonStrings,
        )

        // All 10 layers installed with expected subclasses, filters, and properties
        assertEquals(
            setOf(
                "geoauto-range-rings-line",
                "geoauto-range-rings-line-mid",
                "geoauto-range-rings-line-outer",
                "geoauto-range-labels-symbol",
                "geoauto-user-halo-circle",
                "geoauto-user-arrow-stroke",
                "geoauto-user-arrow-fill",
                "geoauto-user-dot-circle",
                "map_identify_crosshair_ring",
                "map_identify_crosshair_symbol",
            ),
            harness.layers.keys,
        )

        val ring0 = harness.layers.getValue("geoauto-range-rings-line") as LineLayer
        val ring0Shadow = Shadow.extract<OverlayShadowLayer>(ring0)
        assertNotNull(ring0Shadow.filterArgs)
        assertEquals("#0284C7", ring0Shadow.paintProperties["line-color"])
        assertEquals(2.6f, ring0Shadow.paintProperties["line-width"])
        assertEquals(0.95f, ring0Shadow.paintProperties["line-opacity"])

        val ring1 = harness.layers.getValue("geoauto-range-rings-line-mid") as LineLayer
        val ring1Shadow = Shadow.extract<OverlayShadowLayer>(ring1)
        assertNotNull(ring1Shadow.filterArgs)
        assertEquals(2.4f, ring1Shadow.paintProperties["line-width"])
        assertEquals(0.85f, ring1Shadow.paintProperties["line-opacity"])
        assertEquals(Property.LINE_CAP_ROUND, ring1Shadow.layoutProperties["line-cap"])

        val ring2 = harness.layers.getValue("geoauto-range-rings-line-outer") as LineLayer
        val ring2Shadow = Shadow.extract<OverlayShadowLayer>(ring2)
        assertNotNull(ring2Shadow.filterArgs)
        assertEquals(2.2f, ring2Shadow.paintProperties["line-width"])
        assertEquals(0.75f, ring2Shadow.paintProperties["line-opacity"])
        assertEquals(Property.LINE_CAP_ROUND, ring2Shadow.layoutProperties["line-cap"])

        val ringLabels = harness.layers.getValue("geoauto-range-labels-symbol") as SymbolLayer
        val ringLabelsShadow = Shadow.extract<OverlayShadowLayer>(ringLabels)
        assertEquals(1.0f, ringLabelsShadow.layoutProperties["icon-size"])
        assertEquals(Property.ICON_ANCHOR_CENTER, ringLabelsShadow.layoutProperties["icon-anchor"])
        assertEquals(true, ringLabelsShadow.layoutProperties["icon-allow-overlap"])
        assertEquals(true, ringLabelsShadow.layoutProperties["icon-ignore-placement"])
        assertEquals(false, ringLabelsShadow.layoutProperties["symbol-avoid-edges"])
        assertEquals(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT, ringLabelsShadow.layoutProperties["icon-rotation-alignment"])
        assertEquals(Property.ICON_PITCH_ALIGNMENT_VIEWPORT, ringLabelsShadow.layoutProperties["icon-pitch-alignment"])

        val halo = harness.layers.getValue("geoauto-user-halo-circle") as CircleLayer
        val haloShadow = Shadow.extract<OverlayShadowLayer>(halo)
        assertEquals(16.0f, haloShadow.paintProperties["circle-radius"])
        assertEquals("#38BDF8", haloShadow.paintProperties["circle-color"])
        assertEquals(0.28f, haloShadow.paintProperties["circle-opacity"])
        assertEquals(Property.CIRCLE_PITCH_ALIGNMENT_MAP, haloShadow.paintProperties["circle-pitch-alignment"])

        val arrowStroke = harness.layers.getValue("geoauto-user-arrow-stroke") as LineLayer
        val arrowStrokeShadow = Shadow.extract<OverlayShadowLayer>(arrowStroke)
        assertEquals("#FFFFFF", arrowStrokeShadow.paintProperties["line-color"])
        assertEquals(3.6f, arrowStrokeShadow.paintProperties["line-width"])
        assertEquals(Property.LINE_JOIN_ROUND, arrowStrokeShadow.layoutProperties["line-join"])
        assertEquals(Property.LINE_CAP_ROUND, arrowStrokeShadow.layoutProperties["line-cap"])

        val arrowFill = harness.layers.getValue("geoauto-user-arrow-fill") as FillLayer
        val arrowFillShadow = Shadow.extract<OverlayShadowLayer>(arrowFill)
        assertEquals("#0284C7", arrowFillShadow.paintProperties["fill-color"])
        assertEquals(1.0f, arrowFillShadow.paintProperties["fill-opacity"])

        val userDot = harness.layers.getValue("geoauto-user-dot-circle") as CircleLayer
        val userDotShadow = Shadow.extract<OverlayShadowLayer>(userDot)
        assertEquals(8.0f, userDotShadow.paintProperties["circle-radius"])
        assertEquals("#0284C7", userDotShadow.paintProperties["circle-color"])
        assertEquals("#FFFFFF", userDotShadow.paintProperties["circle-stroke-color"])
        assertEquals(2.8f, userDotShadow.paintProperties["circle-stroke-width"])
        assertEquals(Property.CIRCLE_PITCH_ALIGNMENT_MAP, userDotShadow.paintProperties["circle-pitch-alignment"])

        val identifyRing = harness.layers.getValue("map_identify_crosshair_ring") as CircleLayer
        val identifyRingShadow = Shadow.extract<OverlayShadowLayer>(identifyRing)
        assertEquals(13f, identifyRingShadow.paintProperties["circle-radius"])
        assertEquals("#38BDF8", identifyRingShadow.paintProperties["circle-color"])
        assertEquals(0.16f, identifyRingShadow.paintProperties["circle-opacity"])
        assertEquals(2.0f, identifyRingShadow.paintProperties["circle-stroke-width"])
        assertEquals("#38BDF8", identifyRingShadow.paintProperties["circle-stroke-color"])
        assertEquals(Property.NONE, identifyRingShadow.layoutProperties["visibility"])

        val identifySymbol = harness.layers.getValue("map_identify_crosshair_symbol") as SymbolLayer
        val identifySymbolShadow = Shadow.extract<OverlayShadowLayer>(identifySymbol)
        assertEquals("geoauto-identify-crosshair-icon", identifySymbolShadow.layoutProperties["icon-image"])
        assertEquals(0.75f, identifySymbolShadow.layoutProperties["icon-size"])
        assertEquals(true, identifySymbolShadow.layoutProperties["icon-allow-overlap"])
        assertEquals(true, identifySymbolShadow.layoutProperties["icon-ignore-placement"])
        assertEquals(Property.NONE, identifySymbolShadow.layoutProperties["visibility"])

        // Re-running installLayers when everything exists adds no duplicate sources, layers, or icons
        val operationsAfterFirstInstall = harness.operations.size
        manager.installLayers(harness.style)
        assertEquals(operationsAfterFirstInstall, harness.operations.size)
        manager.cancelRingBuild()
    }

    @Test
    fun updateLocationAndRingsAndUpdateArrowZoomWriteGeoJsonToInstalledSources() {
        val harness = FakeStyleHarness()
        val geometryScheduler = TestCoroutineScheduler()
        val manager = LocationAndRangeOverlayManager(testScope, StandardTestDispatcher(geometryScheduler))

        manager.installLayers(harness.style)

        manager.updateLocationAndRings(
            style = harness.style,
            latitude = 39.7392,
            longitude = -104.9903,
            headingDegrees = 45f,
            showRings = true,
            unitSystem = MeasurementSystem.IMPERIAL,
            zoom = 11.5,
        )
        geometryScheduler.runCurrent()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val locSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-user-loc-src"))
        assertEquals(1, locSrcShadow.geoJsonStrings.size)
        val locFeature = JSONObject(locSrcShadow.geoJsonStrings.single()).getJSONArray("features").getJSONObject(0)
        assertEquals(45.0, locFeature.getJSONObject("properties").getDouble("heading"), 0.001)

        val arrowSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-user-arrow-src"))
        assertEquals(1, arrowSrcShadow.geoJsonStrings.size)
        assertEquals("FeatureCollection", JSONObject(arrowSrcShadow.geoJsonStrings.single()).getString("type"))

        val ringsSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-range-rings-src"))
        assertEquals(1, ringsSrcShadow.geoJsonStrings.size)

        val labelsSrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("geoauto-range-labels-src"))
        assertEquals(1, labelsSrcShadow.geoJsonStrings.size)

        // Zoom delta >= ARROW_ZOOM_EPSILON updates the arrow source via updateArrowZoom
        manager.updateArrowZoom(
            style = harness.style,
            latitude = 39.7392,
            longitude = -104.9903,
            headingDegrees = 45f,
            zoom = 12.5,
        )
        assertEquals(2, arrowSrcShadow.geoJsonStrings.size)
        manager.cancelRingBuild()
    }

    @Test
    fun updateIdentifyCrosshairInstallsMissingIdentifyLayersAndWritesPointFeature() {
        val harness = FakeStyleHarness()
        val manager = LocationAndRangeOverlayManager(testScope)

        manager.updateIdentifyCrosshair(harness.style, latitude = 40.015, longitude = -105.2705)

        assertNotNull(harness.images["geoauto-identify-crosshair-icon"])
        val identifySrcShadow = Shadow.extract<OverlayShadowGeoJsonSource>(harness.sources.getValue("map_identify_crosshair"))
        assertEquals(2, identifySrcShadow.geoJsonStrings.size)
        val pointJson = JSONObject(identifySrcShadow.geoJsonStrings.last())
        val coords = pointJson.getJSONArray("features").getJSONObject(0)
            .getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(-105.2705, coords.getDouble(0), 1e-6)
        assertEquals(40.015, coords.getDouble(1), 1e-6)

        val ringShadow = Shadow.extract<OverlayShadowLayer>(harness.layers.getValue("map_identify_crosshair_ring"))
        val symbolShadow = Shadow.extract<OverlayShadowLayer>(harness.layers.getValue("map_identify_crosshair_symbol"))
        assertEquals(Property.VISIBLE, ringShadow.layoutProperties["visibility"])
        assertEquals(Property.VISIBLE, symbolShadow.layoutProperties["visibility"])

        manager.clearIdentifyCrosshair(harness.style)
        assertEquals("{\"type\":\"FeatureCollection\",\"features\":[]}", identifySrcShadow.geoJsonStrings.last())
        assertEquals(Property.NONE, ringShadow.layoutProperties["visibility"])
        assertEquals(Property.NONE, symbolShadow.layoutProperties["visibility"])
    }
}
