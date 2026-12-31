package com.geoauto.app.catalog

import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerType
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    ) = baseClient.newBuilder().addInterceptor(Interceptor { chain ->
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

    private fun pair(): KeyPair = primaryKeyPair

    companion object {
        private val primaryKeyPair: KeyPair by lazy {
            KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        }
        private val secondaryKeyPair: KeyPair by lazy {
            KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        }
        private val baseClient: OkHttpClient by lazy {
            OkHttpClient()
        }
    }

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
    fun parserReadsOptionalCrs84ExtentIncludingAntimeridianOrder() {
        val raw = validJson.replace(
            "\"attribution\": \"pygeoapi demo\"",
            "\"attribution\": \"pygeoapi demo\", \"spatialExtent\": [170, -20, -170, 20]",
        )
        assertEquals(listOf(170.0, -20.0, -170.0, 20.0), OgcCatalogParser.parseAndValidate(raw).edrEndpoints.single().spatialExtent)
        assertNull(OgcCatalogParser.parseAndValidate(validJson).edrEndpoints.single().spatialExtent)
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
            assertTrue(File(cache, "cached_catalog_v1.json.sig").exists())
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

    @Test
    fun ed25519VerifierVerifiesValidSignatureAndRejectsTamperedWrongKeyOrLowApi() {
        val pair = primaryKeyPair
        val wrongPair = secondaryKeyPair
        // X.509 SPKI DER for Ed25519 is 12-byte header + 32-byte raw public key.
        val spki = pair.public.encoded
        assertEquals(44, spki.size)
        val pubHex = spki.toHexString(12, 44)
        val wrongHex = wrongPair.public.encoded.toHexString(12, 44)

        val payload = validJson.toByteArray()
        val sig = sign(pair, payload)

        val api33Verifier = Ed25519CatalogSignatureVerifier(pubHex) { 33 }
        assertTrue(api33Verifier.isSupported)
        assertNull(api33Verifier.unavailableReason)
        assertTrue(api33Verifier.verify(payload, sig))
        assertFalse(api33Verifier.verify(validJson.replace("NOAA", "TAMPERED").toByteArray(), sig))
        assertFalse(api33Verifier.verify(payload, "not-valid-base64!!!"))
        assertFalse(api33Verifier.verify(payload, ""))

        val wrongKeyVerifier = Ed25519CatalogSignatureVerifier(wrongHex) { 33 }
        assertFalse(wrongKeyVerifier.verify(payload, sig))

        val blankKeyVerifier = Ed25519CatalogSignatureVerifier("") { 35 }
        assertFalse(blankKeyVerifier.isSupported)
        assertFalse(blankKeyVerifier.verify(payload, sig))

        val api32Verifier = Ed25519CatalogSignatureVerifier(pubHex) { 32 }
        assertFalse(api32Verifier.isSupported)
        assertTrue(api32Verifier.unavailableReason!!.contains("33"))
        assertFalse(api32Verifier.verify(payload, sig))
    }

    @Test
    fun unsupportedVerifierSkipsRemoteFetchAndUsesBundledAsset() {
        val cache = Files.createTempDirectory("catalog_api32").toFile()
        try {
            val seen = mutableListOf<okhttp3.Request>()
            val repository = CatalogRepository(
                httpClient = client(validJson, "sig", seen = seen),
                cacheDir = cache,
                signatureVerifier = Ed25519CatalogSignatureVerifier("") { 35 },
                readBundledAssetJson = { validJson },
                remoteCatalogUrl = "https://example.test/catalog/v1.json",
                remoteSignatureUrl = "https://example.test/catalog/v1.json.sig",
            )
            val result = repository.resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, result.source)
            assertEquals("CATALOG_VERIFIER_UNAVAILABLE_USED_BUNDLED", result.diagnosticCode)
            assertTrue(seen.isEmpty())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun bundledAssetParsesWithJsonEdrFormatAndMapsOgcTileLayerOnly() {
        val assetFile = File("src/main/assets/default_ogc_catalog.json").takeIf(File::exists)
            ?: File("app/src/main/assets/default_ogc_catalog.json")
        assertTrue("Expected bundled asset at ${assetFile.path}", assetFile.exists())

        val doc = OgcCatalogParser.parseAndValidate(assetFile.readText())
        assertEquals(2, doc.schemaVersion)
        assertEquals("1.0.0", doc.minSupportedAppVersion)
        assertEquals(2, doc.basemaps.size)
        assertTrue(doc.basemaps.none { it.id.startsWith("versatiles-") })
        assertEquals(1, doc.edrEndpoints.size)
        assertTrue(doc.edrEndpoints.all { it.format == "json" })
        assertEquals(
            "https://api.weather.gov",
            doc.edrEndpoints.first().baseCollectionUrl
        )
        assertTrue(doc.edrEndpoints.none { it.baseCollectionUrl.contains("open-meteo", true) })
        assertTrue(doc.edrEndpoints.none { it.baseCollectionUrl.contains("edr.geosweep.app") })
        assertTrue(doc.edrEndpoints.none { it.baseCollectionUrl.contains("demo.pygeoapi.io") })
        assertTrue(doc.edrEndpoints.none { it.baseCollectionUrl.contains("api.weather.gc.ca") })

        assertTrue(doc.layers.none { it.id.contains("satcorps", ignoreCase = true) })

        val ogcLayer = OgcCatalogParser.parseAndValidate(validJson).layers.single()
        val mapped = CatalogLayerMapper.toMapLayerConfig(ogcLayer, emptyList())!!
        assertEquals("tiles", mapped.id)
        assertTrue(mapped.urlTemplate.contains("WebMercatorQuad/{z}/{y}/{x}"))
        assertEquals(MapLayerType.RASTER, mapped.type)
        assertEquals(CachePolicy.REALTIME_NETWORK_ONLY, mapped.cachePolicy)
        assertEquals("NOAA / IEM", mapped.attributionText)

        val duplicate = CatalogLayerMapper.toMapLayerConfig(ogcLayer, listOf(mapped))!!
        assertEquals("${mapped.id}-2", duplicate.id)

        val goesLayer = doc.layers.first { it.id == "iem-goes-east-ir" }
        assertTrue(goesLayer.tileUrlTemplate.orEmpty().contains("goes_east_conus_ch13"))

        val zxyLayer = doc.layers.first { it.id == "iem-nexrad-n0q" }
        assertNull(CatalogLayerMapper.toMapLayerConfig(zxyLayer, emptyList()))
    }

    @Test
    fun minSupportedAppVersionFlagsOutdatedClients() {
        val cache = Files.createTempDirectory("catalog_min_ver").toFile()
        try {
            val minVersionJson = validJson.replace(
                "\"generatedAtUtc\": \"2026-01-01T00:00:00Z\",",
                "\"generatedAtUtc\": \"2026-01-01T00:00:00Z\",\n          \"minSupportedAppVersion\": \"1.2.0\","
            )
            val outdatedRepo = CatalogRepository(
                httpClient = client(null, null),
                cacheDir = cache,
                signatureVerifier = Ed25519CatalogSignatureVerifier("") { 35 },
                readBundledAssetJson = { minVersionJson },
                currentAppVersion = "1.0.0-debug"
            )
            assertTrue(outdatedRepo.resolveCatalog().updateRequired)

            val supportedRepo = CatalogRepository(
                httpClient = client(null, null),
                cacheDir = cache,
                signatureVerifier = Ed25519CatalogSignatureVerifier("") { 35 },
                readBundledAssetJson = { minVersionJson },
                currentAppVersion = "1.2.0"
            )
            assertFalse(supportedRepo.resolveCatalog().updateRequired)
            assertFalse(CatalogRepository.isAppUpdateRequired("2.0.0", "1.9.9"))
            assertFalse(CatalogRepository.isAppUpdateRequired("1.0.0", null))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun oneByteTamperedEd25519SignatureFailsClosedToBundled() {
        val pair = pair()
        val pubHex = pair.public.encoded.toHexString(12, 44)
        val payloadBytes = validJson.toByteArray()
        val validSigBytes = Base64.getDecoder().decode(sign(pair, payloadBytes))
        assertEquals(64, validSigBytes.size)

        // Flip 1 bit in a single byte of the Ed25519 signature.
        val tamperedSigBytes = validSigBytes.copyOf()
        tamperedSigBytes[0] = (tamperedSigBytes[0].toInt() xor 0x01).toByte()
        val tamperedSigBase64 = Base64.getEncoder().encodeToString(tamperedSigBytes)

        val verifier = Ed25519CatalogSignatureVerifier(pubHex) { 33 }
        assertTrue(verifier.isSupported)
        assertFalse(verifier.verify(payloadBytes, tamperedSigBase64))

        val cache = Files.createTempDirectory("catalog_tamper_sig_1byte").toFile()
        try {
            val repository = CatalogRepository(
                httpClient = client(validJson, tamperedSigBase64),
                cacheDir = cache,
                signatureVerifier = verifier,
                readBundledAssetJson = { validJson },
                remoteCatalogUrl = "https://example.test/catalog/v1.json",
                remoteSignatureUrl = "https://example.test/catalog/v1.json.sig",
            )
            val result = repository.resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, result.source)
            assertEquals("CATALOG_USED_BUNDLED_ASSET", result.diagnosticCode)
            assertFalse(File(cache, "cached_catalog_v1.json").exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun tamperedOrUnsignedCachedCatalogOnDiskIsRejectedAndFallsBackToBundled() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_cache_tamper").toFile()
        try {
            val sig = sign(p, validJson.toByteArray())
            val initial = repo(p, client(validJson, sig), cache).resolveCatalog()
            assertEquals(CatalogSource.REMOTE_VERIFIED, initial.source)

            // 1. Tamper cached JSON on disk -> signature re-verification fails -> bundled fallback
            val cachedJsonFile = File(cache, "cached_catalog_v1.json")
            cachedJsonFile.writeText(validJson.replace("NOAA / IEM", "DISK_TAMPERED"))
            val afterTamper = repo(p, client(null, null), cache).resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, afterTamper.source)
            assertEquals("NOAA / IEM", afterTamper.catalog.layers.first().attribution)

            // 2. Restore JSON but delete .sig sidecar -> unverified cache rejected -> bundled fallback
            cachedJsonFile.writeText(validJson)
            assertTrue(File(cache, "cached_catalog_v1.json.sig").delete())
            val afterSigDelete = repo(p, client(null, null), cache).resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, afterSigDelete.source)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun oversizedSignatureResponseIsRejectedAndFallsBackToBundled() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_oversized_sig").toFile()
        try {
            val hugeSig = "A".repeat(CatalogRepository.MAX_SIGNATURE_BYTES + 256)
            val result = repo(p, client(validJson, hugeSig), cache).resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, result.source)
            assertFalse(File(cache, "cached_catalog_v1.json").exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun http200WithoutEtagDeletesPreviouslyCachedEtag() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_etag_clear").toFile()
        try {
            val sig = sign(p, validJson.toByteArray())
            val etagFile = File(cache, "cached_catalog_v1.etag")
            val first = repo(p, client(validJson, sig, etag = "\"v1\""), cache).resolveCatalog()
            assertEquals(CatalogSource.REMOTE_VERIFIED, first.source)
            assertEquals("\"v1\"", etagFile.readText())

            val seen = mutableListOf<okhttp3.Request>()
            val second = repo(p, client(validJson, sig, etag = null, seen = seen), cache).resolveCatalog()
            assertEquals(CatalogSource.REMOTE_VERIFIED, second.source)
            assertEquals("\"v1\"", seen.first().header("If-None-Match"))
            assertFalse(etagFile.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun http304WithCorruptedCacheClearsEtagAndRetriesOnceWithoutIfNoneMatch() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_304_retry").toFile()
        try {
            val sig = sign(p, validJson.toByteArray())
            val etagFile = File(cache, "cached_catalog_v1.etag")
            val cachedJsonFile = File(cache, "cached_catalog_v1.json")
            assertEquals(
                CatalogSource.REMOTE_VERIFIED,
                repo(p, client(validJson, sig, etag = "\"v1\""), cache).resolveCatalog().source,
            )
            // Corrupt local cached payload so 304 cache verification fails.
            cachedJsonFile.writeText(validJson.replace("NOAA / IEM", "CORRUPTED"))

            val catalogRequests = mutableListOf<okhttp3.Request>()
            val retryClient = baseClient.newBuilder().addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val isSig = req.url.encodedPath.endsWith(".sig")
                val b = Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                if (isSig) {
                    b.code(200).message("ok")
                        .body(sig.toResponseBody("text/plain".toMediaType()))
                } else {
                    catalogRequests.add(req)
                    if (catalogRequests.size == 1) {
                        b.code(304).message("nm").body("".toResponseBody())
                    } else {
                        b.code(200).message("ok")
                            .header("ETag", "\"v2\"")
                            .body(validJson.toResponseBody("application/json".toMediaType()))
                    }
                }
                b.build()
            }).build()

            val result = repo(p, retryClient, cache).resolveCatalog()
            assertEquals(CatalogSource.REMOTE_VERIFIED, result.source)
            assertEquals(2, catalogRequests.size)
            assertEquals("\"v1\"", catalogRequests[0].header("If-None-Match"))
            assertNull(catalogRequests[1].header("If-None-Match"))
            assertEquals("\"v2\"", etagFile.readText())
            assertEquals(validJson, cachedJsonFile.readText())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun catalogLayerMapperRejectsUnsafeTileMatrixSetWhenDerivingTemplate() {
        val unsafeMatrixSets = listOf(
            "",
            "   ",
            ".",
            "..",
            "../WebMercatorQuad",
            "WebMercatorQuad/extra",
            "WebMercatorQuad\\extra",
            "{z}",
            "WebMercatorQuad?key=1",
            "WebMercatorQuad#frag",
            "bad set",
        )
        for (tms in unsafeMatrixSets) {
            val layer = CatalogLayer(
                id = "test-layer",
                title = "Test Layer",
                protocol = "OGC_API_TILES",
                baseCollectionUrl = "https://example.test/collections/obs",
                tileMatrixSet = tms,
                attribution = "NOAA",
            )
            assertNull("Expected null for unsafe tileMatrixSet='$tms'", CatalogLayerMapper.toMapLayerConfig(layer, emptyList()))
        }

        val validLayer = CatalogLayer(
            id = "test-layer",
            title = "Test Layer",
            protocol = "OGC_API_TILES",
            baseCollectionUrl = "https://example.test/collections/obs/",
            tileMatrixSet = "WebMercatorQuad",
            attribution = "NOAA",
        )
        val mapped = CatalogLayerMapper.toMapLayerConfig(validLayer, emptyList())
        assertEquals(
            "https://example.test/collections/obs/tiles/WebMercatorQuad/{z}/{y}/{x}",
            mapped?.urlTemplate,
        )
    }

    @Test
    fun isAppUpdateRequiredIgnoresNegativeVersionComponents() {
        assertFalse(CatalogRepository.isAppUpdateRequired("1.-2.0", "1.0.0"))
        assertFalse(CatalogRepository.isAppUpdateRequired("1.0.0", "1.-2.0"))
        assertFalse(CatalogRepository.isAppUpdateRequired("-1.0.0", "1.0.0"))
        assertTrue(CatalogRepository.isAppUpdateRequired("1.0.0", "1.0.1"))
    }

    @Test
    fun catalogWriteFailureRollsBackSignatureAndPreservesPreviousEtag() {
        val p = pair()
        val cache = Files.createTempDirectory("catalog_rollback").toFile()
        try {
            val sig1 = sign(p, validJson.toByteArray())
            val cachedJsonFile = File(cache, "cached_catalog_v1.json")
            val cachedSigFile = File(cache, "cached_catalog_v1.json.sig")
            val cachedEtagFile = File(cache, "cached_catalog_v1.etag")

            val first = repo(p, client(validJson, sig1, etag = "\"v1\""), cache).resolveCatalog()
            assertEquals(CatalogSource.REMOTE_VERIFIED, first.source)
            assertEquals(sig1, cachedSigFile.readText())
            assertEquals("\"v1\"", cachedEtagFile.readText())

            // Replace cached_catalog_v1.json with a non-empty directory so writing the new payload
            // fails after cached_catalog_v1.json.sig has already been replaced.
            assertTrue(cachedJsonFile.delete())
            assertTrue(cachedJsonFile.mkdir())
            File(cachedJsonFile, "blocker").writeText("x")

            val v2Json = validJson.replace("2026.01.01", "2026.02.02")
            val sig2 = sign(p, v2Json.toByteArray())
            val result = repo(p, client(v2Json, sig2, etag = "\"v2\""), cache).resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, result.source)
            assertEquals(sig1, cachedSigFile.readText())
            assertEquals("\"v1\"", cachedEtagFile.readText())

            // Without a previous signature, a failed catalog write removes the newly written .sig.
            assertTrue(cachedSigFile.delete())
            assertTrue(cachedEtagFile.delete())
            val freshResult = repo(p, client(v2Json, sig2, etag = "\"v2\""), cache).resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, freshResult.source)
            assertFalse(cachedSigFile.exists())
            assertFalse(cachedEtagFile.exists())
        } finally {
            cache.deleteRecursively()
        }
    }
}
