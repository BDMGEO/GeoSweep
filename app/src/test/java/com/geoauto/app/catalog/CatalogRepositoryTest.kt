package com.geoauto.app.catalog

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class CatalogRepositoryTest {

    private val validJson = """
        {
          "schemaVersion": 2,
          "catalogVersion": "2026.01.01",
          "generatedAtUtc": "2026-01-01T00:00:00Z",
          "defaultViewport": {"lat": 39.0, "lon": -98.0, "zoom": 4.0},
          "basemaps": [
            {"id": "dark", "title": "Night", "theme": "NIGHT",
             "styleUrl": "https://tiles.openfreemap.org/styles/dark", "attribution": "OpenFreeMap"}
          ],
          "layers": [
            {"id": "tiles", "title": "Demo tiles", "protocol": "OGC_API_TILES",
             "tileUrlTemplate": "https://demo.pygeoapi.io/master/collections/obs/tiles/WebMercatorQuad/{z}/{y}/{x}",
             "attribution": "NOAA / IEM"}
          ],
          "edrEndpoints": [
            {"id": "edr", "title": "Demo EDR", "baseCollectionUrl": "https://demo.pygeoapi.io/master/collections/icoads-sst",
             "attribution": "pygeoapi demo"}
          ]
        }
    """.trimIndent()

    /** Test-only JDK Ed25519 verifier (JDK 17); not a production implementation. */
    private class JvmVerifier(private val pair: KeyPair) : CatalogSignatureVerifier {
        override fun verify(payloadBytes: ByteArray, signatureBase64: String): Boolean = runCatching {
            Signature.getInstance("Ed25519").run {
                initVerify(pair.public)
                update(payloadBytes)
                verify(Base64.getDecoder().decode(signatureBase64.trim()))
            }
        }.getOrDefault(false)
    }

    private fun sign(pair: KeyPair, bytes: ByteArray): String {
        val s = Signature.getInstance("Ed25519")
        s.initSign(pair.private)
        s.update(bytes)
        return Base64.getEncoder().encodeToString(s.sign())
    }

    private fun client(
        catalogBody: String?,
        sigBody: String?,
        etag: String? = null,
        status: Int = 200,
        seen: MutableList<okhttp3.Request>? = null,
    ) = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val req = chain.request()
        seen?.add(req)
        val isSig = req.url.encodedPath.endsWith(".sig")
        val body = (if (isSig) sigBody else catalogBody)
        val b = Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
        if (body == null && !isSig && status != 304) {
            b.code(404).message("nf").body("".toResponseBody())
        } else if (status == 304 && !isSig) {
            b.code(304).message("nm").body("".toResponseBody())
        } else {
            b.code(200).message("ok")
                .body((body ?: "").toResponseBody("application/json".toMediaType()))
            if (etag != null && !isSig) b.header("ETag", etag)
        }
        b.build()
    }).build()

    private fun repo(
        pair: KeyPair,
        http: OkHttpClient,
        cache: File,
        catalogUrl: String = "https://example.test/catalog/v1.json",
    ) = CatalogRepository(
        httpClient = http,
        cacheDir = cache,
        signatureVerifier = JvmVerifier(pair),
        readBundledAssetJson = { validJson },
        remoteCatalogUrl = catalogUrl,
        remoteSignatureUrl = "$catalogUrl.sig",
    )

    private fun pair() = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    @Test
    fun parserReadsModelAndAppliesDefaults() {
        val doc = OgcCatalogParser.parseAndValidate(validJson)
        assertEquals(2, doc.schemaVersion)
        assertEquals(4.0, doc.defaultViewport.zoom, 0.0)
        val layer = doc.layers.single()
        assertEquals("ZYX", layer.tileIndexOrder)
        assertTrue(layer.tileUrlTemplate!!.contains("{z}/{y}/{x}"))
        assertEquals("json", doc.edrEndpoints.single().format)
        assertEquals("CRS84", doc.edrEndpoints.single().crs)
    }

    @Test
    fun parserRejectsWrongSchemaAndMissingAttribution() {
        try {
            OgcCatalogParser.parseAndValidate(validJson.replace("\"schemaVersion\": 2", "\"schemaVersion\": 1"))
            fail("expected schema rejection")
        } catch (_: IllegalArgumentException) {
        }
        try {
            OgcCatalogParser.parseAndValidate(validJson.replace("\"attribution\": \"NOAA / IEM\"", "\"attribution\": \" \""))
            fail("expected attribution rejection")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun validRemoteCatalogIsVerifiedAndCached() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_ok").toFile()
        try {
            val sig = sign(p, validJson.toByteArray())
            val result = repo(p, client(validJson, sig, etag = "\"v1\""), cache).resolveCatalog()
            assertEquals(CatalogSource.REMOTE_VERIFIED, result.source)
            assertTrue(File(cache, "cached_catalog_v1.json").exists())
            assertEquals("\"v1\"", File(cache, "cached_catalog_v1.etag").readText())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun tamperedPayloadFallsBackToBundled() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_tamper").toFile()
        try {
            val sig = sign(p, validJson.toByteArray())
            val tampered = validJson.replace("NOAA / IEM", "TAMPERED")
            val result = repo(p, client(tampered, sig), cache).resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, result.source)
            assertEquals("NOAA / IEM", result.catalog.layers.first().attribution)
            assertFalse(File(cache, "cached_catalog_v1.json").exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun notModifiedUsesVerifiedCacheAndSendsEtag() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_304").toFile()
        try {
            val sig = sign(p, validJson.toByteArray())
            repo(p, client(validJson, sig, etag = "\"e1\""), cache).resolveCatalog()
            val seen = mutableListOf<okhttp3.Request>()
            val result = repo(p, client(null, null, status = 304, seen = seen), cache).resolveCatalog()
            assertEquals(CatalogSource.LOCAL_CACHE_NOT_MODIFIED, result.source)
            assertEquals("\"e1\"", seen.first().header("If-None-Match"))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun remoteFailureUsesCacheThenBundled() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_fail").toFile()
        try {
            val failing = client(null, null)
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, repo(p, failing, cache).resolveCatalog().source)
            val sig = sign(p, validJson.toByteArray())
            repo(p, client(validJson, sig), cache).resolveCatalog()
            assertEquals(CatalogSource.LOCAL_CACHE_FALLBACK, repo(p, failing, cache).resolveCatalog().source)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun cleartextRemoteUrlIsRejectedAndFallsBack() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_http").toFile()
        try {
            val sig = sign(p, validJson.toByteArray())
            val seen = mutableListOf<okhttp3.Request>()
            val result = repo(p, client(validJson, sig, seen = seen), cache, "http://example.test/catalog/v1.json")
                .resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, result.source)
            assertTrue(seen.isEmpty())
        } finally {
            cache.deleteRecursively()
        }
    }
}
