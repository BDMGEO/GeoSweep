package com.geoauto.app.map

import android.content.Context
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.LibraryLoader
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.Source
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.android.utils.ThreadUtils
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@Implements(value = Source::class, isInAndroidSdk = false)
open class OgcShadowSource {
    var sourceId: String = ""
        protected set

    @Implementation
    fun nativeGetId(): String = sourceId
}

@Implements(value = RasterSource::class, isInAndroidSdk = false)
class OgcShadowRasterSource : OgcShadowSource() {
    var options: Any? = null
        private set
    var tileSize: Int = 0
        private set

    @Implementation
    fun initialize(layerId: String, options: Any?, tileSize: Int) {
        this.sourceId = layerId
        this.options = options
        this.tileSize = tileSize
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    fun shadowFinalize() = Unit
}

@Implements(value = VectorSource::class, isInAndroidSdk = false)
class OgcShadowVectorSource : OgcShadowSource() {
    var options: Any? = null
        private set

    @Implementation
    fun initialize(layerId: String, options: Any?) {
        this.sourceId = layerId
        this.options = options
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    fun shadowFinalize() = Unit
}

@Implements(value = Layer::class, isInAndroidSdk = false)
open class OgcShadowLayer {
    var layerId: String = ""
        protected set
    var sourceId: String = ""
        protected set
    var sourceLayer: String? = null
        protected set
    val paintProperties: MutableMap<String, Any?> = linkedMapOf()
    val layoutProperties: MutableMap<String, Any?> = linkedMapOf()

    @Implementation
    fun nativeGetId(): String = layerId

    @Implementation
    fun nativeGetSourceId(): String = sourceId

    @Implementation
    fun nativeSetSourceLayer(sourceLayer: String) {
        this.sourceLayer = sourceLayer
    }

    @Implementation
    fun nativeGetSourceLayer(): String? = sourceLayer

    @Implementation
    fun nativeSetPaintProperty(name: String, value: Any?) {
        paintProperties[name] = value
    }

    @Implementation
    fun nativeSetLayoutProperty(name: String, value: Any?) {
        layoutProperties[name] = value
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    open fun shadowFinalize() = Unit
}

@Implements(value = RasterLayer::class, isInAndroidSdk = false)
class OgcShadowRasterLayer : OgcShadowLayer() {
    @Implementation
    fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = LineLayer::class, isInAndroidSdk = false)
class OgcShadowLineLayer : OgcShadowLayer() {
    @Implementation
    fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = FillLayer::class, isInAndroidSdk = false)
class OgcShadowFillLayer : OgcShadowLayer() {
    @Implementation
    fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = CircleLayer::class, isInAndroidSdk = false)
class OgcShadowCircleLayer : OgcShadowLayer() {
    @Implementation
    fun initialize(layerId: String, sourceId: String) {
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
        OgcShadowSource::class,
        OgcShadowRasterSource::class,
        OgcShadowVectorSource::class,
        OgcShadowLayer::class,
        OgcShadowRasterLayer::class,
        OgcShadowLineLayer::class,
        OgcShadowFillLayer::class,
        OgcShadowCircleLayer::class,
    ],
)
class OgcLayerStyleControllerCoverageTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        LibraryLoader.setLibraryLoader(object : LibraryLoader() {
            override fun load(name: String) = Unit
        })
        ThreadUtils.init(context)
        PerfTrace.reset()
    }

    private class AnchorLayer(private val layerId: String) : Layer() {
        override fun getId(): String = layerId

        override fun setProperties(vararg properties: PropertyValue<*>) = Unit

        @Suppress("unused")
        protected override fun finalize() = Unit
    }

    private class FakeStyleHarness(
        initialLayers: List<Layer> = emptyList(),
    ) {
        val layers = initialLayers.toMutableList()
        val sources = linkedMapOf<String, Source>()
        val operations = mutableListOf<String>()
        var throwOnAddLayer: Boolean = false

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
                        if (throwOnAddLayer) {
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
                    "addSource" -> {
                        val source = args?.get(0) as Source
                        operations += "addSource:${source.id}"
                        sources[source.id] = source
                        null
                    }
                    "getSources" -> sources.values.toList()
                    "getSource" -> sources[args?.get(0) as? String]
                    "removeSource" -> {
                        val id = args?.get(0) as? String
                        operations += "removeSource:$id"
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

    @Test
    fun applyAddsRasterLayerWithTileSetBoundsAndOpacityAndUpdatesOpacity() {
        val anchor = AnchorLayer("geoauto-range-rings-casing")
        val harness = FakeStyleHarness(initialLayers = listOf(anchor))
        val controller = OgcLayerStyleController()

        val rasterConfig = MapLayerConfig(
            id = "radar",
            name = "Radar",
            urlTemplate = "https://example.com/raster/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            minZoom = 3.0,
            maxZoom = 12.0,
            opacity = 0.65f,
            enabled = true,
        )

        controller.apply(harness.style, listOf(rasterConfig))

        val addedSource = harness.sources["geoauto-user-radar-source"] as RasterSource
        val shadowSource = Shadow.extract<OgcShadowRasterSource>(addedSource)
        assertEquals(256, shadowSource.tileSize)
        @Suppress("UNCHECKED_CAST")
        val sourceOptions = shadowSource.options as Map<String, Any?>
        assertEquals("2.2.0", sourceOptions["tilejson"])
        assertEquals(3.0f, sourceOptions["minzoom"])
        assertEquals(12.0f, sourceOptions["maxzoom"])
        assertEquals(listOf("https://example.com/raster/{z}/{y}/{x}.png"), (sourceOptions["tiles"] as Array<*>).toList())

        val addedLayer = harness.layers.first() as RasterLayer
        assertEquals("geoauto-user-radar-layer", addedLayer.id)
        assertSame(anchor, harness.layers[1])
        val shadowLayer = Shadow.extract<OgcShadowLayer>(addedLayer)
        assertEquals(0.65f, shadowLayer.paintProperties["raster-opacity"])
        assertEquals(
            listOf(
                "addSource:geoauto-user-radar-source",
                "addLayerBelow:geoauto-user-radar-layer:geoauto-range-rings-casing",
                "removeLayer:geoauto-user-radar-layer",
                "addLayerBelow:geoauto-user-radar-layer:geoauto-range-rings-casing",
            ),
            harness.operations,
        )
        assertEquals(1L, PerfTrace.snapshot().single { it.name == "geosweep.ogcLayers.add" }.count)

        // Subsequent opacity change updates the mounted RasterLayer in place
        controller.apply(harness.style, listOf(rasterConfig.copy(opacity = 0.35f)))
        assertEquals(0.35f, shadowLayer.paintProperties["raster-opacity"])
        assertEquals(1L, PerfTrace.snapshot().single { it.name == "geosweep.ogcLayers.opacity" }.count)
    }

    @Test
    fun applyAddsVectorLayersForLineFillAndCircleAndUpdatesOpacity() {
        val harness = FakeStyleHarness()
        val controller = OgcLayerStyleController()

        val lineCfg = MapLayerConfig(
            id = "roads",
            name = "Roads",
            urlTemplate = "https://example.com/vec/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "transportation",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            minZoom = 2.0,
            maxZoom = 14.0,
            opacity = 0.8f,
            enabled = true,
            vectorStyleLayerType = VectorStyleLayerType.LINE,
        )
        val fillCfg = lineCfg.copy(
            id = "zones",
            name = "Zones",
            sourceLayer = "landuse",
            opacity = 0.45f,
            vectorStyleLayerType = VectorStyleLayerType.FILL,
        )
        val circleCfg = lineCfg.copy(
            id = "stations",
            name = "Stations",
            sourceLayer = "poi",
            opacity = 0.9f,
            vectorStyleLayerType = VectorStyleLayerType.CIRCLE,
        )

        controller.apply(harness.style, listOf(lineCfg, fillCfg, circleCfg))

        assertTrue(harness.sources["geoauto-user-roads-source"] is VectorSource)
        assertTrue(harness.sources["geoauto-user-zones-source"] is VectorSource)
        assertTrue(harness.sources["geoauto-user-stations-source"] is VectorSource)

        val lineLayer = harness.layers[0] as LineLayer
        val fillLayer = harness.layers[1] as FillLayer
        val circleLayer = harness.layers[2] as CircleLayer

        val lineShadow = Shadow.extract<OgcShadowLayer>(lineLayer)
        assertEquals("transportation", lineShadow.sourceLayer)
        assertEquals("#38BDF8", lineShadow.paintProperties["line-color"])
        assertEquals(2.5f, lineShadow.paintProperties["line-width"])
        assertEquals(0.8f, lineShadow.paintProperties["line-opacity"])

        val fillShadow = Shadow.extract<OgcShadowLayer>(fillLayer)
        assertEquals("landuse", fillShadow.sourceLayer)
        assertEquals("#38BDF8", fillShadow.paintProperties["fill-color"])
        assertEquals(0.45f, fillShadow.paintProperties["fill-opacity"])

        val circleShadow = Shadow.extract<OgcShadowLayer>(circleLayer)
        assertEquals("poi", circleShadow.sourceLayer)
        assertEquals("#38BDF8", circleShadow.paintProperties["circle-color"])
        assertEquals(5f, circleShadow.paintProperties["circle-radius"])
        assertEquals(0.9f, circleShadow.paintProperties["circle-opacity"])

        // Opacity updates propagate to all three vector layer subclasses
        controller.apply(
            harness.style,
            listOf(
                lineCfg.copy(opacity = 0.5f),
                fillCfg.copy(opacity = 0.2f),
                circleCfg.copy(opacity = 0.7f),
            ),
        )
        assertEquals(0.5f, lineShadow.paintProperties["line-opacity"])
        assertEquals(0.2f, fillShadow.paintProperties["fill-opacity"])
        assertEquals(0.7f, circleShadow.paintProperties["circle-opacity"])
    }

    @Test
    fun applyRemovesRasterSourceAndRethrowsWhenAddStyleLayerFails() {
        val harness = FakeStyleHarness().apply { throwOnAddLayer = true }
        val controller = OgcLayerStyleController()

        val rasterCfg = MapLayerConfig(
            id = "radar",
            name = "Radar",
            urlTemplate = "https://example.com/raster/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            opacity = 0.75f,
            enabled = true,
        )

        var thrown: IllegalStateException? = null
        try {
            controller.apply(harness.style, listOf(rasterCfg))
        } catch (error: IllegalStateException) {
            thrown = error
        }

        assertEquals("Simulated addLayer failure for geoauto-user-radar-layer", thrown?.message)
        assertTrue(harness.sources.isEmpty())
        assertNull(harness.style.getSource("geoauto-user-radar-source"))
        assertEquals(
            listOf(
                "addSource:geoauto-user-radar-source",
                "addLayer:geoauto-user-radar-layer",
                "removeSource:geoauto-user-radar-source",
            ),
            harness.operations,
        )
    }

    @Test
    fun applyRemovesVectorSourceAndRethrowsWhenAddStyleLayerFails() {
        val harness = FakeStyleHarness().apply { throwOnAddLayer = true }
        val controller = OgcLayerStyleController()

        val vectorCfg = MapLayerConfig(
            id = "roads",
            name = "Roads",
            urlTemplate = "https://example.com/vec/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "transportation",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            opacity = 0.85f,
            enabled = true,
            vectorStyleLayerType = VectorStyleLayerType.LINE,
        )

        var thrown: IllegalStateException? = null
        try {
            controller.apply(harness.style, listOf(vectorCfg))
        } catch (error: IllegalStateException) {
            thrown = error
        }

        assertEquals("Simulated addLayer failure for geoauto-user-roads-layer", thrown?.message)
        assertTrue(harness.sources.isEmpty())
        assertNull(harness.style.getSource("geoauto-user-roads-source"))
        assertEquals(
            listOf(
                "addSource:geoauto-user-roads-source",
                "addLayer:geoauto-user-roads-layer",
                "removeSource:geoauto-user-roads-source",
            ),
            harness.operations,
        )
    }

    @Test
    fun applyRejectsVectorLayerWithBlankOrNullSourceLayer() {
        val harness = FakeStyleHarness()
        val controller = OgcLayerStyleController()
        val sourceLayerField = MapLayerConfig::class.java.getDeclaredField("sourceLayer").apply {
            isAccessible = true
        }

        val blankCfg = MapLayerConfig(
            id = "vec-blank",
            name = "Blank SourceLayer",
            urlTemplate = "https://example.com/vec/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "roads",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
        )
        sourceLayerField.set(blankCfg, "   ")

        var blankError: IllegalArgumentException? = null
        try {
            controller.apply(harness.style, listOf(blankCfg))
        } catch (error: IllegalArgumentException) {
            blankError = error
        }
        assertEquals("Vector layer 'vec-blank' requires a non-blank sourceLayer", blankError?.message)

        val nullCfg = MapLayerConfig(
            id = "vec-null",
            name = "Null SourceLayer",
            urlTemplate = "https://example.com/vec/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "roads",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            enabled = true,
        )
        sourceLayerField.set(nullCfg, null)

        var nullError: IllegalArgumentException? = null
        try {
            controller.apply(harness.style, listOf(nullCfg))
        } catch (error: IllegalArgumentException) {
            nullError = error
        }
        assertEquals("Vector layer 'vec-null' requires a non-blank sourceLayer", nullError?.message)
        assertTrue(harness.sources.isEmpty())
        assertTrue(harness.layers.isEmpty())
    }
}
