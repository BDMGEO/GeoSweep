package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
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
    val lastRenderedEpochMs: Long = 0L,
    val offlineCached: Boolean = false,
    val lastUpdatedMs: Long = 0L
)

object WidgetViewportStore {
    const val DEFAULT_APP_WIDGET_ID = AppWidgetManager.INVALID_APPWIDGET_ID
    const val DEFAULT_BASEMAP_TILE_TEMPLATE_URL =
        "https://basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png"
    const val DEFAULT_USER_AGENT = "GeoSweep/1.0.0 (Android; app.geosweep home-screen widget)"

    fun frameFile(
        context: Context,
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID,
        createDir: Boolean = true
    ): File {
        val dir = File(context.filesDir, "widget_frames")
        if (createDir) dir.mkdirs()
        return File(dir, "frame_${appWidgetId}.png")
    }

    fun basemapAttributionForTemplate(templateUrl: String): String {
        val trimmed = templateUrl.trim()
        if (trimmed.isEmpty()) return "© Basemap"
        val parsedHost = trimmed.toHttpUrlOrNull()?.host
            ?: runCatching {
                URI(trimmed.replace("{", "%7B").replace("}", "%7D")).host
            }.getOrNull()
        val host = parsedHost?.trim()?.lowercase(Locale.US).orEmpty()
        fun matchesDomain(domain: String) = host == domain || host.endsWith(".$domain")
        return when {
            matchesDomain("cartocdn.com") -> "© CARTO · © OpenStreetMap"
            matchesDomain("versatiles.org") -> "© VersaTiles · © OpenStreetMap"
            matchesDomain("openstreetmap.org") -> "© OpenStreetMap"
            matchesDomain("openfreemap.org") -> "© OpenFreeMap · © OpenStreetMap"
            matchesDomain("maplibre.org") -> "© MapLibre"
            host.isNotBlank() -> "© $host"
            else -> "© Basemap"
        }
    }

    private fun latKey(appWidgetId: Int) = doublePreferencesKey("widget_${appWidgetId}_lat")
    private fun lonKey(appWidgetId: Int) = doublePreferencesKey("widget_${appWidgetId}_lon")
    private fun zoomKey(appWidgetId: Int) = intPreferencesKey("widget_${appWidgetId}_zoom")
    private fun followGpsKey(appWidgetId: Int) = booleanPreferencesKey("widget_${appWidgetId}_follow_gps")
    private fun widthPxKey(appWidgetId: Int) = intPreferencesKey("widget_${appWidgetId}_width_px")
    private fun heightPxKey(appWidgetId: Int) = intPreferencesKey("widget_${appWidgetId}_height_px")
    private fun basemapTemplateKey(appWidgetId: Int) =
        stringPreferencesKey("widget_${appWidgetId}_basemap_tile_template_url")
    private fun userAgentKey(appWidgetId: Int) =
        stringPreferencesKey("widget_${appWidgetId}_user_agent")
    private fun lastRenderedKey(appWidgetId: Int) =
        longPreferencesKey("widget_${appWidgetId}_last_rendered_ms")
    private fun offlineCachedKey(appWidgetId: Int) =
        booleanPreferencesKey("widget_${appWidgetId}_offline_cached")
    private fun lastUpdatedMsKey(appWidgetId: Int) =
        longPreferencesKey("widget_${appWidgetId}_last_updated_ms")

    suspend fun get(context: Context, appWidgetId: Int = DEFAULT_APP_WIDGET_ID): WidgetViewport =
        getFromDataStore(context.widgetDataStore, appWidgetId)

    internal suspend fun getFromDataStore(
        dataStore: DataStore<Preferences>,
        appWidgetId: Int
    ): WidgetViewport {
        return dataStore.data.map { prefs ->
            WidgetViewport(
                latitude = prefs[latKey(appWidgetId)] ?: 39.0707,
                longitude = prefs[lonKey(appWidgetId)] ?: -75.5602,
                zoom = prefs[zoomKey(appWidgetId)] ?: 10,
                followGps = prefs[followGpsKey(appWidgetId)] ?: true,
                widthPx = prefs[widthPxKey(appWidgetId)] ?: 720,
                heightPx = prefs[heightPxKey(appWidgetId)] ?: 420,
                basemapTileTemplateUrl = prefs[basemapTemplateKey(appWidgetId)]
                    ?: DEFAULT_BASEMAP_TILE_TEMPLATE_URL,
                userAgent = prefs[userAgentKey(appWidgetId)] ?: DEFAULT_USER_AGENT,
                lastRenderedEpochMs = prefs[lastRenderedKey(appWidgetId)] ?: 0L,
                offlineCached = prefs[offlineCachedKey(appWidgetId)] ?: false,
                lastUpdatedMs = prefs[lastUpdatedMsKey(appWidgetId)] ?: 0L
            )
        }.first()
    }

    suspend fun updateCenter(
        context: Context,
        lat: Double,
        lon: Double,
        followGps: Boolean? = null,
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID
    ) {
        updateCenterInDataStore(context.widgetDataStore, appWidgetId, lat, lon, followGps)
    }

    internal suspend fun updateCenterInDataStore(
        dataStore: DataStore<Preferences>,
        appWidgetId: Int,
        lat: Double,
        lon: Double,
        followGps: Boolean? = null
    ) {
        dataStore.edit { prefs ->
            val (boundedLat, boundedLon) = normalizeCenter(lat, lon)
            prefs[latKey(appWidgetId)] = boundedLat
            prefs[lonKey(appWidgetId)] = boundedLon
            if (followGps != null) {
                prefs[followGpsKey(appWidgetId)] = followGps
            }
        }
    }

    suspend fun panByFraction(
        context: Context,
        dLatFactor: Double,
        dLonFactor: Double,
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID
    ) {
        val current = get(context, appWidgetId)
        // Scale pan step inversely with Web Mercator zoom level
        val spanDeg = 180.0 / (1 shl current.zoom.coerceIn(2, 17))
        updateCenter(
            context = context,
            lat = current.latitude + (spanDeg * dLatFactor),
            lon = current.longitude + (spanDeg * dLonFactor),
            followGps = false,
            appWidgetId = appWidgetId
        )
    }

    suspend fun adjustZoom(
        context: Context,
        delta: Int,
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID
    ) {
        adjustZoomInDataStore(context.widgetDataStore, appWidgetId, delta)
    }

    internal suspend fun adjustZoomInDataStore(
        dataStore: DataStore<Preferences>,
        appWidgetId: Int,
        delta: Int
    ) {
        val current = getFromDataStore(dataStore, appWidgetId)
        dataStore.edit { prefs ->
            prefs[zoomKey(appWidgetId)] = normalizeZoom(current.zoom + delta)
        }
    }

    suspend fun setFollowGps(
        context: Context,
        enabled: Boolean,
        currentLat: Double,
        currentLon: Double,
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID
    ) {
        context.widgetDataStore.edit { prefs ->
            prefs[followGpsKey(appWidgetId)] = enabled
            if (enabled) {
                val (boundedLat, boundedLon) = normalizeCenter(currentLat, currentLon)
                prefs[latKey(appWidgetId)] = boundedLat
                prefs[lonKey(appWidgetId)] = boundedLon
            }
        }
    }

    suspend fun updateDimensions(
        context: Context,
        widthPx: Int,
        heightPx: Int,
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID
    ): Boolean {
        var changed = false
        context.widgetDataStore.edit { prefs ->
            val (boundedWidth, boundedHeight) = normalizeDimensions(widthPx, heightPx)
            changed = prefs[widthPxKey(appWidgetId)] != boundedWidth ||
                prefs[heightPxKey(appWidgetId)] != boundedHeight
            prefs[widthPxKey(appWidgetId)] = boundedWidth
            prefs[heightPxKey(appWidgetId)] = boundedHeight
        }
        return changed
    }

    /**
     * Persists the widget's HTTPS raster tile endpoint and identifying request User-Agent.
     * Supports XYZ `{z}/{x}/{y}` and OGC `{tileMatrix}/{tileRow}/{tileCol}` templates;
     * OGC placeholders are expanded in row-before-column order.
     */
    suspend fun setBasemapConfig(
        context: Context,
        tileTemplateUrl: String,
        userAgent: String,
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID
    ) {
        setBasemapConfigInDataStore(context.widgetDataStore, appWidgetId, tileTemplateUrl, userAgent)
    }

    internal suspend fun setBasemapConfigInDataStore(
        dataStore: DataStore<Preferences>,
        appWidgetId: Int,
        tileTemplateUrl: String,
        userAgent: String
    ) {
        val template = tileTemplateUrl.trim().ifBlank { DEFAULT_BASEMAP_TILE_TEMPLATE_URL }
        val agent = userAgent.trim().ifBlank { DEFAULT_USER_AGENT }
        validateBasemapTemplate(template)
        require(agent.length <= 256 && agent.all { it.code in 0x20..0x7e }) {
            "User-Agent must be printable ASCII and no longer than 256 characters"
        }

        dataStore.edit { prefs ->
            prefs[basemapTemplateKey(appWidgetId)] = template
            prefs[userAgentKey(appWidgetId)] = agent
        }
    }

    suspend fun markRendered(
        context: Context,
        epochMs: Long = System.currentTimeMillis(),
        appWidgetId: Int = DEFAULT_APP_WIDGET_ID
    ) {
        markRenderedInDataStore(context.widgetDataStore, appWidgetId, epochMs)
    }

    internal suspend fun markRenderedInDataStore(
        dataStore: DataStore<Preferences>,
        appWidgetId: Int,
        epochMs: Long
    ) {
        dataStore.edit { prefs ->
            prefs[lastRenderedKey(appWidgetId)] = epochMs
            prefs[lastUpdatedMsKey(appWidgetId)] = epochMs
            prefs[offlineCachedKey(appWidgetId)] = false
        }
    }

    suspend fun markOfflineCached(
        context: Context,
        appWidgetId: Int,
        offlineCached: Boolean
    ) {
        markOfflineCachedInDataStore(context.widgetDataStore, appWidgetId, offlineCached)
    }

    internal suspend fun markOfflineCachedInDataStore(
        dataStore: DataStore<Preferences>,
        appWidgetId: Int,
        offlineCached: Boolean
    ) {
        dataStore.edit { prefs ->
            prefs[offlineCachedKey(appWidgetId)] = offlineCached
        }
    }

    suspend fun deleteWidgetState(context: Context, appWidgetId: Int) {
        deleteWidgetStateFromDataStore(
            dataStore = context.widgetDataStore,
            frameFile = frameFile(context, appWidgetId),
            appWidgetId = appWidgetId
        )
    }

    internal suspend fun deleteWidgetStateFromDataStore(
        dataStore: DataStore<Preferences>,
        frameFile: File,
        appWidgetId: Int
    ) {
        dataStore.edit { prefs ->
            prefs.remove(latKey(appWidgetId))
            prefs.remove(lonKey(appWidgetId))
            prefs.remove(zoomKey(appWidgetId))
            prefs.remove(followGpsKey(appWidgetId))
            prefs.remove(widthPxKey(appWidgetId))
            prefs.remove(heightPxKey(appWidgetId))
            prefs.remove(basemapTemplateKey(appWidgetId))
            prefs.remove(userAgentKey(appWidgetId))
            prefs.remove(lastRenderedKey(appWidgetId))
            prefs.remove(offlineCachedKey(appWidgetId))
            prefs.remove(lastUpdatedMsKey(appWidgetId))
        }
        runCatching {
            if (frameFile.exists()) {
                frameFile.delete()
            }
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
        require(parsed.query == null && parsed.fragment == null) {
            "Basemap tile templates must not contain query parameters or fragments"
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
