package com.geoauto.app.catalog

import com.geoauto.app.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.logging.Logger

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
            LOGGER.warning(
                signatureVerifier.unavailableReason
                    ?: "Catalog signature verifier unavailable; falling back to bundled asset."
            )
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
            val responseBody = response.body
            val payload = readBoundedBytes(responseBody, MAX_CATALOG_BYTES) ?: return null

            val sig = httpClient.newCall(Request.Builder().url(sigUrl).build()).execute().use { sigResponse ->
                if (!sigResponse.isSuccessful) return null
                val sigBody = sigResponse.body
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
        val tempFile = File.createTempFile("${target.name}.", ".tmp", parent)
        try {
            tempFile.writeBytes(bytes)
            try {
                Files.move(
                    tempFile.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } catch (t: Throwable) {
            if (tempFile.exists()) {
                tempFile.delete()
            }
            throw t
        }
    }

    private fun readBoundedBytes(body: ResponseBody, maxBytes: Int): ByteArray? {
        if (body.contentLength() > maxBytes) return null
        val source = body.source()
        if (source.request(maxBytes + 1L)) return null
        return source.readByteArray()
    }

    companion object {
        private val LOGGER: Logger = Logger.getLogger("CatalogRepository")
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
