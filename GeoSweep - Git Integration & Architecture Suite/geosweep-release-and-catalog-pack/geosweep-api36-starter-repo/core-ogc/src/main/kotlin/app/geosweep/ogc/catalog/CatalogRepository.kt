package app.geosweep.ogc.catalog

import app.geosweep.ogc.OgcUrlBuilder
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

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
)

/**
 * Pillar 3 & ADR-004 (S-11):
 * Offline-first remote static catalog resolver with:
 *  - Conditional GET (If-None-Match ETag)
 *  - Ed25519 detached signature verification (v1.json.sig)
 *  - Strict schemaVersion & mandatory attribution validation (S-27)
 *  - Immediate fallback to cached catalog or bundled assets/default_ogc_catalog.json
 */
class CatalogRepository(
    private val httpClient: OkHttpClient,
    private val cacheDir: File,
    private val signatureVerifier: CatalogSignatureVerifier,
    private val readBundledAssetJson: () -> String,
    private val remoteCatalogUrl: String = DEFAULT_REMOTE_CATALOG_URL,
    private val remoteSignatureUrl: String = DEFAULT_REMOTE_SIGNATURE_URL,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    private val cachedCatalogFile = File(cacheDir, "cached_catalog_v1.json")
    private val cachedEtagFile = File(cacheDir, "cached_catalog_v1.etag")

    fun resolveCatalog(): CatalogLoadResult {
        val remoteResult = runCatching { fetchAndVerifyRemote() }.getOrNull()
        if (remoteResult != null) return remoteResult

        // Fallback 1: previously verified disk cache
        loadCachedCatalog()?.let { cached ->
            return CatalogLoadResult(
                catalog = cached,
                source = CatalogSource.LOCAL_CACHE_FALLBACK,
                diagnosticCode = "CATALOG_REMOTE_FAILED_USED_CACHE",
            )
        }

        // Fallback 2: bundled APK asset (always available offline / Airplane Mode)
        val bundled = parseAndValidate(readBundledAssetJson())
        return CatalogLoadResult(
            catalog = bundled,
            source = CatalogSource.BUNDLED_ASSET_FALLBACK,
            diagnosticCode = "CATALOG_USED_BUNDLED_ASSET",
        )
    }

    private fun fetchAndVerifyRemote(): CatalogLoadResult? {
        val safeCatalogUrl = OgcUrlBuilder.requireSafeUrl(remoteCatalogUrl, allowPrivateNetwork = true)
        val safeSigUrl = OgcUrlBuilder.requireSafeUrl(remoteSignatureUrl, allowPrivateNetwork = true)

        val requestBuilder = Request.Builder()
            .url(safeCatalogUrl)
            .header("Accept", "application/json")

        val existingEtag = if (cachedEtagFile.exists()) cachedEtagFile.readText().trim() else ""
        if (existingEtag.isNotEmpty() && cachedCatalogFile.exists()) {
            requestBuilder.header("If-None-Match", existingEtag)
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                val cached = loadCachedCatalog() ?: return null
                return CatalogLoadResult(
                    catalog = cached,
                    source = CatalogSource.LOCAL_CACHE_NOT_MODIFIED,
                    diagnosticCode = "CATALOG_HTTP_304_NOT_MODIFIED",
                )
            }
            if (!response.isSuccessful) return null

            val payloadBytes = response.body?.bytes() ?: return null
            if (payloadBytes.size > MAX_CATALOG_BYTES) return null

            val sigBase64 = httpClient.newCall(Request.Builder().url(safeSigUrl).build()).execute().use { sigResp ->
                if (!sigResp.isSuccessful) return null
                sigResp.body?.string()?.trim().orEmpty()
            }
            if (sigBase64.isEmpty() || !signatureVerifier.verify(payloadBytes, sigBase64)) {
                return null // CATALOG_SIG_INVALID -> caller falls back safely
            }

            val parsed = parseAndValidate(payloadBytes.decodeToString())
            cacheDir.mkdirs()
            cachedCatalogFile.writeBytes(payloadBytes)
            response.header("ETag")?.let { etag -> cachedEtagFile.writeText(etag) }

            return CatalogLoadResult(
                catalog = parsed,
                source = CatalogSource.REMOTE_VERIFIED,
                diagnosticCode = "CATALOG_REMOTE_VERIFIED_OK",
            )
        }
    }

    private fun loadCachedCatalog(): OgcCatalogDocument? {
        if (!cachedCatalogFile.exists()) return null
        return runCatching { parseAndValidate(cachedCatalogFile.readText()) }.getOrNull()
    }

    private fun parseAndValidate(rawJson: String): OgcCatalogDocument {
        val doc = json.decodeFromString(OgcCatalogDocument.serializer(), rawJson)
        require(doc.schemaVersion == SUPPORTED_SCHEMA_VERSION) {
            "Unsupported catalog schemaVersion: ${doc.schemaVersion}"
        }
        require(doc.basemaps.isNotEmpty()) { "Catalog must declare at least one basemap" }
        require(doc.layers.isNotEmpty()) { "Catalog must declare at least one layer" }
        // ADR-006 (S-27): Enforce non-blank attribution on every layer and basemap
        require(doc.basemaps.all { it.attribution.isNotBlank() }) { "Basemap missing attribution" }
        require(doc.layers.all { it.attribution.isNotBlank() }) { "Layer missing attribution" }
        return doc
    }

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 2
        const val MAX_CATALOG_BYTES = 512 * 1024
        const val DEFAULT_REMOTE_CATALOG_URL = "https://geosweep.app/catalog/v1.json"
        const val DEFAULT_REMOTE_SIGNATURE_URL = "https://geosweep.app/catalog/v1.json.sig"
    }
}
