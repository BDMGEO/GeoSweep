package com.geoauto.app.offline

import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.annotation.SuppressLint
import androidx.core.content.edit
import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.maplibre.android.maps.Style

internal data class BasemapOptions(
    val fallback: String = "",
    val archive: String = "",
    val metadata: PmTiles? = null,
)

internal data class BasemapChoice(
    val title: String,
    val step: Int = 0,
    val uri: String? = null,
    val json: String? = null,
) {
    fun builder() = if (uri != null) Style.Builder().fromUri(uri) else Style.Builder().fromJson(requireNotNull(json))
}

internal class BasemapStore(context: Context, private val client: OkHttpClient) {
    private val prefs = context.applicationContext.getSharedPreferences("basemap_selection", Context.MODE_PRIVATE)
    private val folder = File(context.applicationContext.noBackupFilesDir, "pmtiles")
    private val contentResolver = context.applicationContext.contentResolver
    private val storageManager = context.applicationContext.getSystemService(StorageManager::class.java)
    private val mutex = Mutex()
    private val selected = MutableStateFlow(restore())
    val options = selected.asStateFlow()

    private fun restore(): BasemapOptions {
        val fallback = prefs.getString("fallback", null).orEmpty()
        return runCatching {
            val raw = prefs.getString("archive", null).orEmpty()
            val archive = when {
                raw.isEmpty() -> return BasemapOptions(fallback)
                raw.matches(Regex("[a-f0-9-]+\\.pmtiles")) -> Uri.fromFile(File(folder, raw)).toString()
                else -> checkedUrl(raw).toString()
            }
            val layers = org.json.JSONArray(prefs.getString("layers", "[]"))
            BasemapOptions(fallback, archive, PmTiles(prefs.getBoolean("raster", false),
                List(layers.length()) { layers.getString(it) }, prefs.getString("credit", null).orEmpty()))
        }.getOrDefault(BasemapOptions(fallback))
    }

    @SuppressLint("UseKtx")
    private fun save(next: BasemapOptions) {
        val local = next.archive.takeIf { it.startsWith("file:") }?.substringAfterLast('/')
        check(prefs.edit().putString("archive", local ?: next.archive)
            .putBoolean("raster", next.metadata?.raster == true)
            .putString("layers", org.json.JSONArray(next.metadata?.layers.orEmpty()).toString())
            .putString("credit", next.metadata?.attribution)
            .putString("fallback", next.fallback).commit())
        selected.value = next
        folder.listFiles()?.filter { it.name != local && it.extension == "pmtiles" }?.forEach { it.delete() }
    }

    suspend fun configure(fallback: String, remote: String, keepFile: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = selected.value
            val backup = fallback.trim().takeIf(String::isNotEmpty)?.let { checkedUrl(it).toString() }.orEmpty()
            val next = when {
                remote.isNotBlank() -> {
                    val url = checkedUrl(remote.trim())
                    BasemapOptions(backup, url.toString(), PmTiles.inspect(client, url))
                }
                keepFile && current.archive.startsWith("file:") -> current.copy(fallback = backup)
                else -> BasemapOptions(backup)
            }
            currentCoroutineContext().ensureActive()
            save(next)
        }
    }

    suspend fun importArchive(uri: Uri) = withContext(Dispatchers.IO) {
        mutex.withLock {
            require(uri.scheme == "content")
            check(folder.isDirectory || folder.mkdirs())
            val file = File(folder, java.util.UUID.randomUUID().toString() + ".pmtiles")
            try {
                val availableBytes = runCatching {
                    val manager = requireNotNull(storageManager)
                    manager.getAllocatableBytes(manager.getUuidForPath(folder))
                }.getOrElse { folder.usableSpace }
                val limit = minOf(MAX_ARCHIVE_BYTES, availableBytes - MIN_FREE_SPACE_BYTES)
                require(limit > 0)
                requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                    file.outputStream().buffered().use { out ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= limit)
                            out.write(buffer, 0, n)
                        }
                    }
                }
                val metadata = PmTiles.inspect(file)
                currentCoroutineContext().ensureActive()
                save(selected.value.copy(archive = Uri.fromFile(file).toString(), metadata = metadata))
            } finally {
                if (selected.value.archive != Uri.fromFile(file).toString()) file.delete()
            }
        }
    }

    suspend fun customStyle(url: String): String = withContext(Dispatchers.IO) {
        val origin = checkedUrl(url)
        val request = Request.Builder().url(origin).header("Accept", "application/json").build()
        client.newBuilder().followRedirects(false).build().newCall(request).execute().use { response ->
            require(response.isSuccessful)
            validateStyle(origin, response.body.string())
        }
    }

    companion object {
        private const val MAX_ARCHIVE_BYTES = 256L shl 20
        private const val MIN_FREE_SPACE_BYTES = 150L shl 20
        private const val COPY_BUFFER_BYTES = 65_536
        private const val MAX_URL_LENGTH = 2_048

        fun checkedUrl(value: String): HttpUrl = value.toHttpUrl().also {
            val isClean = it.isHttps &&
                it.username.isEmpty() &&
                it.password.isEmpty() &&
                it.query == null &&
                it.fragment == null &&
                it.host.isNotBlank() &&
                value.length <= MAX_URL_LENGTH
            require(isClean)
        }

        fun validateStyle(origin: HttpUrl, raw: String): String {
            val json = JSONObject(OfflineStyleComposer.compose(raw, origin.toString(), emptyList()))
            require(!json.has("imports") && json.has("layers"))
            fun resource(value: String) {
                val url = checkedUrl(value)
                require(url.host == origin.host && url.port == origin.port)
            }
            for (key in listOf("sprite", "glyphs")) if (json.has(key)) resource(json.getString(key))
            val sources = json.getJSONObject("sources")
            for (key in sources.keys()) {
                val source = sources.getJSONObject(key)
                require(source.getString("type") in setOf("raster", "raster-dem", "vector", "geojson"))
                if (source.has("url")) resource(source.getString("url"))
                if (source.opt("data") is String) resource(source.getString("data"))
                source.optJSONArray("tiles")?.let { tiles ->
                    for (i in 0 until tiles.length()) resource(tiles.getString(i))
                }
            }
            return json.toString()
        }
    }
}

/** One ordered attempt per provider, followed by a label-free local map and finally a plain canvas. */
internal object BasemapRecovery {
    fun matchingRegion(regions: List<OfflineRegionSummary>, lat: Double, lon: Double, zoom: Double) =
        regions.firstOrNull { row ->
            val b = row.bounds
            row.isComplete && b != null && lat in b.south..b.north && lon in b.west..b.east &&
                zoom in row.minZoom..row.maxZoom && row.styleUrl?.startsWith("http://127.0.0.1:") == true
        }

    private const val STEP_OFFLINE_REGION = 2
    private const val STEP_NATURAL_EARTH = 3
    private const val STEP_OFFLINE_CANVAS = 4

    @Suppress("LongParameterList", "CyclomaticComplexMethod", "ReturnCount")
    suspend fun select(
        store: BasemapStore,
        options: BasemapOptions,
        dark: Boolean,
        transport: NetworkTransport,
        region: OfflineRegionSummary?,
        attempt: Int,
    ): BasemapChoice {
        val online = transport != NetworkTransport.OFFLINE
        val primary = if (dark) DefaultEndpoints.DARK_STYLE_URL else DefaultEndpoints.LIGHT_STYLE_URL
        val backoff = SharedOkHttpFactory.fairUseBackoffInterceptor
        val pinned = options.metadata != null
        val usePinned = pinned && (online || options.archive.startsWith("file:"))
        if (attempt == 0 && usePinned) {
            return BasemapChoice("PMTiles", json = requireNotNull(options.metadata).style(options.archive, dark))
        }
        val canUsePrimary = !pinned && online && attempt == 0
        if (canUsePrimary && !backoff.isCoolingDown(primary.toHttpUrl())) {
            return BasemapChoice("OpenFreeMap", uri = primary)
        }
        if (online && attempt <= 1 && options.fallback.isNotEmpty()) {
            try {
                val url = BasemapStore.checkedUrl(options.fallback)
                if (!backoff.isCoolingDown(url)) {
                    return BasemapChoice(
                        "Custom · " + url.host,
                        step = 1,
                        json = store.customStyle(options.fallback),
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An unreachable or invalid user style must not prevent local recovery.
            }
        }
        if (attempt <= STEP_OFFLINE_REGION && region?.styleUrl != null) {
            return BasemapChoice(region.name, step = STEP_OFFLINE_REGION, uri = region.styleUrl)
        }
        if (attempt <= STEP_NATURAL_EARTH) {
            return BasemapChoice(
                "Natural Earth",
                step = STEP_NATURAL_EARTH,
                json = PmTiles.bundled.style("asset://boundaries.pmtiles", dark),
            )
        }
        return BasemapChoice("Offline", step = STEP_OFFLINE_CANVAS, json = PmTiles.background(dark).toString())
    }
}
