package com.geoauto.app.widget

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.Locale

private val Context.widgetDataStore by preferencesDataStore(name = "geoauto_widget_viewport")

data class WidgetViewport(
    val latitude: Double = 39.0707,
    val longitude: Double = -75.5602,
    val zoom: Int = 10,
    val followGps: Boolean = true,
    val widthPx: Int = 720,
    val heightPx: Int = 420,
    val basemapTileTemplateUrl: String = WidgetViewportStore.DEFAULT_BASEMAP_TILE_TEMPLATE_URL,
    val userAgent: String = WidgetViewportStore.DEFAULT_USER_AGENT,
    val lastRenderedEpochMs: Long = 0L
)

object WidgetViewportStore {
    const val DEFAULT_BASEMAP_TILE_TEMPLATE_URL =
        "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    const val DEFAULT_USER_AGENT = "GeoSweep/0.1.0 (Android; com.geoauto.app home-screen widget)"

    fun basemapAttributionForTemplate(templateUrl: String): String {
        val trimmed = templateUrl.trim()
        if (trimmed.isEmpty()) return "© Basemap"
        val parsedHost = trimmed.toHttpUrlOrNull()?.host
            ?: runCatching {
                URI(trimmed.replace("{", "%7B").replace("}", "%7D")).host
            }.getOrNull()
        val host = parsedHost?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            host.contains("openstreetmap.org") -> "© OpenStreetMap"
            host.contains("openfreemap.org") -> "© OpenFreeMap · © OSM"
            host.contains("maplibre.org") -> "© MapLibre"
            host.isNotBlank() -> "© $host"
            else -> "© Basemap"
        }
    }

    private val KEY_LAT = doublePreferencesKey("lat")
    private val KEY_LON = doublePreferencesKey("lon")
    private val KEY_ZOOM = intPreferencesKey("zoom")
    private val KEY_FOLLOW_GPS = booleanPreferencesKey("follow_gps")
    private val KEY_WIDTH_PX = intPreferencesKey("width_px")
    private val KEY_HEIGHT_PX = intPreferencesKey("height_px")
    private val KEY_BASEMAP_TEMPLATE = androidx.datastore.preferences.core.stringPreferencesKey("basemap_tile_template_url")
    private val KEY_USER_AGENT = androidx.datastore.preferences.core.stringPreferencesKey("user_agent")
    private val KEY_LAST_RENDERED = longPreferencesKey("last_rendered_ms")

    suspend fun get(context: Context): WidgetViewport {
        return context.widgetDataStore.data.map { prefs ->
            WidgetViewport(
                latitude = prefs[KEY_LAT] ?: 39.0707,
                longitude = prefs[KEY_LON] ?: -75.5602,
                zoom = prefs[KEY_ZOOM] ?: 10,
                followGps = prefs[KEY_FOLLOW_GPS] ?: true,
                widthPx = prefs[KEY_WIDTH_PX] ?: 720,
                heightPx = prefs[KEY_HEIGHT_PX] ?: 420,
                basemapTileTemplateUrl = prefs[KEY_BASEMAP_TEMPLATE] ?: DEFAULT_BASEMAP_TILE_TEMPLATE_URL,
                userAgent = prefs[KEY_USER_AGENT] ?: DEFAULT_USER_AGENT,
                lastRenderedEpochMs = prefs[KEY_LAST_RENDERED] ?: 0L
            )
        }.first()
    }

    suspend fun updateCenter(context: Context, lat: Double, lon: Double, followGps: Boolean? = null) {
        context.widgetDataStore.edit { prefs ->
            val (boundedLat, boundedLon) = normalizeCenter(lat, lon)
            prefs[KEY_LAT] = boundedLat
            prefs[KEY_LON] = boundedLon
            if (followGps != null) {
                prefs[KEY_FOLLOW_GPS] = followGps
            }
        }
    }

    suspend fun panByFraction(context: Context, dLatFactor: Double, dLonFactor: Double) {
        val current = get(context)
        // Scale pan step inversely with Web Mercator zoom level
        val spanDeg = 180.0 / (1 shl current.zoom.coerceIn(2, 17))
        updateCenter(
            context = context,
            lat = current.latitude + (spanDeg * dLatFactor),
            lon = current.longitude + (spanDeg * dLonFactor),
            followGps = false
        )
    }

    suspend fun adjustZoom(context: Context, delta: Int) {
        val current = get(context)
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_ZOOM] = normalizeZoom(current.zoom + delta)
        }
    }

    suspend fun setFollowGps(context: Context, enabled: Boolean, currentLat: Double, currentLon: Double) {
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_FOLLOW_GPS] = enabled
            if (enabled) {
                prefs[KEY_LAT] = currentLat
                prefs[KEY_LON] = currentLon
            }
        }
    }

    suspend fun updateDimensions(context: Context, widthPx: Int, heightPx: Int): Boolean {
        var changed = false
        context.widgetDataStore.edit { prefs ->
            val (boundedWidth, boundedHeight) = normalizeDimensions(widthPx, heightPx)
            changed = prefs[KEY_WIDTH_PX] != boundedWidth || prefs[KEY_HEIGHT_PX] != boundedHeight
            prefs[KEY_WIDTH_PX] = boundedWidth
            prefs[KEY_HEIGHT_PX] = boundedHeight
        }
        return changed
    }

    /**
     * Persists the widget's HTTPS raster tile endpoint and identifying request User-Agent.
     * Supports XYZ `{z}/{x}/{y}` and OGC `{tileMatrix}/{tileRow}/{tileCol}` templates;
     * OGC placeholders are expanded in row-before-column order.
     */
    suspend fun setBasemapConfig(context: Context, tileTemplateUrl: String, userAgent: String) {
        val template = tileTemplateUrl.trim().ifBlank { DEFAULT_BASEMAP_TILE_TEMPLATE_URL }
        val agent = userAgent.trim().ifBlank { DEFAULT_USER_AGENT }
        validateBasemapTemplate(template)
        require(agent.length <= 256 && agent.all { it.code in 0x20..0x7e }) {
            "User-Agent must be printable ASCII and no longer than 256 characters"
        }

        context.widgetDataStore.edit { prefs ->
            prefs[KEY_BASEMAP_TEMPLATE] = template
            prefs[KEY_USER_AGENT] = agent
        }
    }

    suspend fun markRendered(context: Context, epochMs: Long = System.currentTimeMillis()) {
        context.widgetDataStore.edit { prefs ->
            prefs[KEY_LAST_RENDERED] = epochMs
        }
    }

    private fun validateBasemapTemplate(template: String) {
        require(template.length <= 2_048) { "Basemap tile template is too long" }

        val usesOgcPlaceholders = listOf(
            "{tileMatrix}",
            "{tileRow}",
            "{tileCol}"
        ).any(template::contains)
        val expanded = if (usesOgcPlaceholders) {
            require(
                template.contains("{tileMatrix}") &&
                    template.contains("{tileRow}") &&
                    template.contains("{tileCol}")
            ) { "OGC tile templates must include tileMatrix, tileRow, and tileCol" }
            require(
                template.indexOf("{tileMatrix}") < template.indexOf("{tileRow}") &&
                    template.indexOf("{tileRow}") < template.indexOf("{tileCol}")
            ) { "OGC tile path order must be tileMatrix/tileRow/tileCol ({z}/{y}/{x})" }
            template
                .replace("{tileMatrixSetId}", "WebMercatorQuad")
                .replace("{tileMatrix}", "10")
                .replace("{tileRow}", "100")
                .replace("{tileCol}", "200")
        } else {
            require(
                template.contains("{z}") &&
                    template.contains("{x}") &&
                    template.contains("{y}")
            ) { "Basemap templates must include {z}, {x}, and {y} placeholders" }
            template
                .replace("{z}", "10")
                .replace("{x}", "200")
                .replace("{y}", "100")
        }

        require(!expanded.contains("{") && !expanded.contains("}")) {
            "Basemap template contains an unsupported placeholder"
        }
        val parsed = expanded.toHttpUrlOrNull()
        require(parsed != null && parsed.isHttps) { "Basemap tile templates must use HTTPS" }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "Credentials must not be embedded in the basemap URL"
        }
    }

    internal fun normalizeCenter(lat: Double, lon: Double): Pair<Double, Double> {
        require(lat.isFinite()) { "Latitude must be finite" }
        val boundedLon = if (lon.isFinite()) {
            ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        } else {
            0.0
        }
        return lat.coerceIn(-85.0, 85.0) to boundedLon
    }

    internal fun normalizeZoom(zoom: Int): Int = zoom.coerceIn(2, 17)

    internal fun normalizeDimensions(widthPx: Int, heightPx: Int): Pair<Int, Int> =
        widthPx.coerceIn(240, 720) to heightPx.coerceIn(180, 540)
}
