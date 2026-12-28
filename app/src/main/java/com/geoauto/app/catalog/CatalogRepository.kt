package com.geoauto.app.catalog

import com.geoauto.app.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

enum class CatalogSource {
    REMOTE_VERIFIED,
    LOCAL_CACHE_NOT_MODIFIED,
    LOCAL_CACHE_FALLBACK,
    BUNDLED_ASSET_FALLBACK,
}

data class CatalogLoadResult(
    val catalog: OgcCatalogDocument,
    val source: CatalogSource,
    val diagnosticCode: String,
    val updateRequired: Boolean = false,
)

/** Strict org.json parser/validator for schemaVersion 2 catalogs. */
object OgcCatalogParser {
    const val SUPPORTED_SCHEMA_VERSION = 2

    fun parseAndValidate(rawJson: String): OgcCatalogDocument {
        val root = JSONObject(rawJson)
        val schemaVersion = root.getInt("schemaVersion")
        require(schemaVersion == SUPPORTED_SCHEMA_VERSION) {
            "Unsupported catalog schemaVersion: $schemaVersion"
        }
        val vp = root.getJSONObject("defaultViewport")
        val basemaps = root.getJSONArray("basemaps").objects().map { it.toBasemap() }
        val layers = root.getJSONArray("layers").objects().map { it.toLayer() }
        val edr = root.optJSONArray("edrEndpoints")?.objects()?.map { it.toEdr() }.orEmpty()
        require(basemaps.isNotEmpty()) { "Catalog must declare at least one basemap" }
        require(layers.isNotEmpty()) { "Catalog must declare at least one layer" }
        require(basemaps.all { it.attribution.isNotBlank() }) { "Basemap missing attribution" }
        require(layers.all { it.attribution.isNotBlank() }) { "Layer missing attribution" }
        require(edr.all { it.attribution.isNotBlank() }) { "EDR endpoint missing attribution" }
        return OgcCatalogDocument(
            schemaVersion = schemaVersion,
            catalogVersion = root.getString("catalogVersion"),
            generatedAtUtc = root.getString("generatedAtUtc"),
            minSupportedAppVersion = root.str("minSupportedAppVersion")?.trim()?.takeIf { it.isNotEmpty() },
            defaultViewport = CatalogViewport(
                vp.getDouble("lat"), vp.getDouble("lon"), vp.getDouble("zoom"),
            ),
            basemaps = basemaps,
            layers = layers,
            edrEndpoints = edr,
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.str(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.toBasemap() = CatalogBasemap(
        id = getString("id"),
        title = getString("title"),
        theme = getString("theme"),
        styleUrl = getString("styleUrl"),
        attribution = str("attribution").orEmpty(),
        offlineCacheable = optBoolean("offlineCacheable", true),
    )

    private fun JSONObject.toLayer(): CatalogLayer {
        val legendObj = optJSONObject("legend")
        val rate = optJSONObject("rateLimitPolicy")
        return CatalogLayer(
            id = getString("id"),
            title = getString("title"),
            protocol = getString("protocol"),
            tileUrlTemplate = str("tileUrlTemplate"),
            baseCollectionUrl = str("baseCollectionUrl"),
            tileMatrixSet = optString("tileMatrixSet", "WebMercatorQuad"),
            tileIndexOrder = optString("tileIndexOrder", "ZYX"),
            temporalCadenceMinutes = if (has("temporalCadenceMinutes") && !isNull("temporalCadenceMinutes")) {
                getInt("temporalCadenceMinutes")
            } else {
                null
            },
            maxPlaybackHours = optInt("maxPlaybackHours", 6),
            defaultOpacity = optDouble("defaultOpacity", 0.75).toFloat(),
            enabledByDefault = optBoolean("enabledByDefault", false),
            offlineCacheable = optBoolean("offlineCacheable", false),
            attribution = str("attribution").orEmpty(),
            legend = legendObj?.let { l ->
                CatalogLegend(
                    unit = l.getString("unit"),
                    stops = l.getJSONArray("stops").objects().map {
                        CatalogColorStop(it.getDouble("value"), it.getString("color"))
                    },
                )
            },
            rateLimitPolicy = rate?.let {
                CatalogRateLimitPolicy(
                    maxRequestsPerSecond = it.optInt("maxRequestsPerSecond", 4),
                    concurrencyCap = it.optInt("concurrencyCap", 4),
                )
            } ?: CatalogRateLimitPolicy(),
        )
    }

    private fun JSONObject.toEdr() = CatalogEdrEndpoint(
        id = getString("id"),
        title = getString("title"),
        baseCollectionUrl = getString("baseCollectionUrl"),
        crs = optString("crs", "CRS84"),
        format = optString("format", "json"),
        attribution = str("attribution").orEmpty(),
    )
}

/**
 * Offline-first remote catalog resolver.
 *
 * Remote fetch with conditional GET, detached-signature verification, strict validation,
 * then fallback to verified disk cache, then the bundled JSON supplied by the caller.
 * Remote URLs must be https. When signature verification is unsupported on the current
 * device/build (e.g. API < 33 or no public key configured), remote and cached catalogs are
 * skipped and the bundled asset fallback is returned directly.
 */
class CatalogRepository(
    private val httpClient: OkHttpClient,
    private val cacheDir: File,
    private val signatureVerifier: CatalogSignatureVerifier,
    private val readBundledAssetJson: () -> String,
    private val remoteCatalogUrl: String = DEFAULT_REMOTE_CATALOG_URL,
    private val remoteSignatureUrl: String = DEFAULT_REMOTE_SIGNATURE_URL,
    private val currentAppVersion: String = BuildConfig.VERSION_NAME,
) {
    private val cacheLock = Any()
    private val cachedCatalogFile = File(cacheDir, "cached_catalog_v1.json")
    private val cachedSigFile = File(cacheDir, "cached_catalog_v1.json.sig")
    private val cachedEtagFile = File(cacheDir, "cached_catalog_v1.etag")

    fun resolveCatalog(): CatalogLoadResult {
        if (!signatureVerifier.isSupported) {
            val bundled = OgcCatalogParser.parseAndValidate(readBundledAssetJson())
            return CatalogLoadResult(
                catalog = bundled,
                source = CatalogSource.BUNDLED_ASSET_FALLBACK,
                diagnosticCode = "CATALOG_VERIFIER_UNAVAILABLE_USED_BUNDLED",
                updateRequired = isAppUpdateRequired(currentAppVersion, bundled.minSupportedAppVersion),
            )
        }

        runCatching { fetchAndVerifyRemote() }.getOrNull()?.let { return it }

        loadCachedCatalog()?.let { cached ->
            return CatalogLoadResult(
                catalog = cached,
                source = CatalogSource.LOCAL_CACHE_FALLBACK,
                diagnosticCode = "CATALOG_REMOTE_FAILED_USED_CACHE",
                updateRequired = isAppUpdateRequired(currentAppVersion, cached.minSupportedAppVersion),
            )
        }
        val bundled = OgcCatalogParser.parseAndValidate(readBundledAssetJson())
        return CatalogLoadResult(
            catalog = bundled,
            source = CatalogSource.BUNDLED_ASSET_FALLBACK,
            diagnosticCode = "CATALOG_USED_BUNDLED_ASSET",
            updateRequired = isAppUpdateRequired(currentAppVersion, bundled.minSupportedAppVersion),
        )
    }

    private fun requireHttps(url: String) = url.toHttpUrl().also {
        require(it.isHttps) { "Catalog URLs must use https: $url" }
    }

    private fun fetchAndVerifyRemote(allowNotModifiedRetry: Boolean = true): CatalogLoadResult? {
        val catalogUrl = requireHttps(remoteCatalogUrl)
        val sigUrl = requireHttps(remoteSignatureUrl)

        val request = Request.Builder().url(catalogUrl).header("Accept", "application/json")
        if (allowNotModifiedRetry) {
            val etag = synchronized(cacheLock) {
                if (cachedEtagFile.exists() && cachedCatalogFile.exists() && cachedSigFile.exists()) {
                    runCatching { cachedEtagFile.readText().trim() }.getOrDefault("")
                } else {
                    ""
                }
            }
            if (etag.isNotEmpty()) {
                request.header("If-None-Match", etag)
            }
        }

        val retryWithoutEtag = httpClient.newCall(request.build()).execute().use { response ->
            if (response.code == 304) {
                val cached = loadCachedCatalog()
                if (cached != null) {
                    return CatalogLoadResult(
                        catalog = cached,
                        source = CatalogSource.LOCAL_CACHE_NOT_MODIFIED,
                        diagnosticCode = "CATALOG_HTTP_304_NOT_MODIFIED",
                        updateRequired = isAppUpdateRequired(currentAppVersion, cached.minSupportedAppVersion),
                    )
                }
                synchronized(cacheLock) {
                    if (cachedEtagFile.exists()) {
                        cachedEtagFile.delete()
                    }
                }
                return@use allowNotModifiedRetry
            }
            if (!response.isSuccessful) return null
            val contentType = response.header("Content-Type")?.lowercase().orEmpty()
            if (contentType.contains("text/html")) return null
            val responseBody = response.body ?: return null
            val payload = readBoundedBytes(responseBody, MAX_CATALOG_BYTES) ?: return null

            val sig = httpClient.newCall(Request.Builder().url(sigUrl).build()).execute().use { sigResponse ->
                if (!sigResponse.isSuccessful) return null
                val sigBody = sigResponse.body ?: return null
                readBoundedBytes(sigBody, MAX_SIGNATURE_BYTES)?.decodeToString()?.trim().orEmpty()
            }
            if (sig.isEmpty() || !signatureVerifier.verify(payload, sig)) return null

            val parsed = OgcCatalogParser.parseAndValidate(payload.decodeToString())
            val responseEtag = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
            synchronized(cacheLock) {
                cacheDir.mkdirs()
                val previousSigBytes = if (cachedSigFile.isFile && cachedSigFile.length() <= MAX_SIGNATURE_BYTES) {
                    runCatching { cachedSigFile.readBytes() }.getOrNull()
                } else {
                    null
                }
                writeFileAtomically(cachedSigFile, sig.toByteArray(Charsets.UTF_8))
                try {
                    writeFileAtomically(cachedCatalogFile, payload)
                } catch (t: Throwable) {
                    val restored = if (previousSigBytes != null) {
                        runCatching { writeFileAtomically(cachedSigFile, previousSigBytes) }.isSuccess
                    } else {
                        runCatching { !cachedSigFile.exists() || cachedSigFile.delete() }.isSuccess
                    }
                    if (!restored && cachedEtagFile.exists()) {
                        cachedEtagFile.delete()
                    }
                    throw t
                }
                if (responseEtag != null) {
                    writeFileAtomically(cachedEtagFile, responseEtag.toByteArray(Charsets.UTF_8))
                } else if (cachedEtagFile.exists()) {
                    cachedEtagFile.delete()
                }
            }
            return CatalogLoadResult(
                catalog = parsed,
                source = CatalogSource.REMOTE_VERIFIED,
                diagnosticCode = "CATALOG_REMOTE_VERIFIED_OK",
                updateRequired = isAppUpdateRequired(currentAppVersion, parsed.minSupportedAppVersion),
            )
        }
        return if (retryWithoutEtag) {
            fetchAndVerifyRemote(allowNotModifiedRetry = false)
        } else {
            null
        }
    }

    private fun loadCachedCatalog(): OgcCatalogDocument? {
        val (cachedBytes, cachedSig) = synchronized(cacheLock) {
            if (!cachedCatalogFile.exists() || !cachedSigFile.exists()) return null
            runCatching {
                if (cachedCatalogFile.length() > MAX_CATALOG_BYTES || cachedSigFile.length() > MAX_SIGNATURE_BYTES) {
                    return null
                }
                cachedCatalogFile.readBytes() to cachedSigFile.readText().trim()
            }.getOrNull() ?: return null
        }
        return runCatching {
            if (cachedSig.isEmpty() || !signatureVerifier.verify(cachedBytes, cachedSig)) {
                return null
            }
            OgcCatalogParser.parseAndValidate(cachedBytes.decodeToString())
        }.getOrNull()
    }

    private fun writeFileAtomically(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: cacheDir
        parent.mkdirs()
        val tempFile = File(parent, "${target.name}.tmp")
        try {
            tempFile.writeBytes(bytes)
            if (!tempFile.renameTo(target)) {
                if (target.exists() && !target.delete()) {
                    throw IOException("Failed to delete existing file before replace: ${target.name}")
                }
                if (!tempFile.renameTo(target)) {
                    throw IOException("Failed to move temp file into place: ${target.name}")
                }
            }
        } catch (t: Throwable) {
            if (tempFile.exists()) {
                tempFile.delete()
            }
            throw t
        }
    }

    private fun readBoundedBytes(body: ResponseBody, maxBytes: Int): ByteArray? {
        val declared = body.contentLength()
        if (declared > maxBytes) return null
        val initialCapacity = if (declared in 1L..maxBytes.toLong()) {
            declared.toInt()
        } else {
            4096
        }
        val stream = body.byteStream()
        val out = ByteArrayOutputStream(initialCapacity)
        val buffer = ByteArray(4096)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        const val MAX_CATALOG_BYTES = 512 * 1024
        const val MAX_SIGNATURE_BYTES = 4 * 1024
        const val DEFAULT_REMOTE_CATALOG_URL = "https://geosweep.app/catalog/v1.json"
        const val DEFAULT_REMOTE_SIGNATURE_URL = "https://geosweep.app/catalog/v1.json.sig"

        fun isAppUpdateRequired(currentVersion: String, minSupportedVersion: String?): Boolean {
            val minVer = parseVersionTuple(minSupportedVersion) ?: return false
            val curVer = parseVersionTuple(currentVersion) ?: return false
            val maxLen = maxOf(curVer.size, minVer.size)
            for (i in 0 until maxLen) {
                val curPart = curVer.getOrElse(i) { 0 }
                val minPart = minVer.getOrElse(i) { 0 }
                if (curPart < minPart) return true
                if (curPart > minPart) return false
            }
            return false
        }

        private fun parseVersionTuple(raw: String?): List<Int>? {
            val clean = raw?.trim()?.substringBefore('-')?.substringBefore('+')
                ?.takeIf { it.isNotEmpty() } ?: return null
            val parts = clean.split('.')
            if (parts.isEmpty()) return null
            return parts.map { part -> part.toIntOrNull()?.takeIf { it >= 0 } ?: return null }
        }
    }
}
