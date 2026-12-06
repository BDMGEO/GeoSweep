package app.geosweep.ogc.catalog

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class CatalogLoaderUnitTest {

    private val validCatalogJson = """
        {
          "schemaVersion": 2,
          "catalogVersion": "2026.12.06-test",
          "generatedAtUtc": "2026-12-06T12:00:00Z",
          "defaultViewport": { "lat": 39.8283, "lon": -98.5795, "zoom": 4.5 },
          "basemaps": [
            {
              "id": "openfreemap-dark",
              "title": "OpenFreeMap Dark",
              "theme": "DARK",
              "styleUrl": "https://tiles.openfreemap.org/styles/dark",
              "attribution": "© OpenStreetMap contributors"
            }
          ],
          "layers": [
            {
              "id": "iem-nexrad",
              "title": "NEXRAD Reflectivity",
              "protocol": "XYZ_TEMPORAL",
              "tileUrlTemplate": "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png",
              "attribution": "NOAA / IEM"
            }
          ]
        }
    """.trimIndent()

    private fun generateEd25519KeyPairAndSign(payload: ByteArray): Pair<String, String> {
        val kpg = KeyPairGenerator.getInstance("Ed25519")
        val kp = kpg.generateKeyPair()
        val signer = Signature.getInstance("Ed25519")
        signer.initSign(kp.private)
        signer.update(payload)
        val sigB64 = Base64.getEncoder().encodeToString(signer.sign())
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        return pubB64 to sigB64
    }

    @Test
    fun acceptsValidSignedRemoteCatalogAndHonorsHttp304Etag() {
        val server = MockWebServer()
        val cacheDir = Files.createTempDirectory("geosweep_catalog_cache").toFile()
        server.start()
        try {
            val (pubB64, sigB64) = generateEd25519KeyPairAndSign(validCatalogJson.toByteArray())
            val repo = CatalogRepository(
                httpClient = OkHttpClient(),
                cacheDir = cacheDir,
                signatureVerifier = JvmEd25519SignatureVerifier(pubB64),
                readBundledAssetJson = { validCatalogJson },
                remoteCatalogUrl = server.url("/catalog/v1.json").toString(),
                remoteSignatureUrl = server.url("/catalog/v1.json.sig").toString(),
            )

            // 1. First fetch: HTTP 200 + valid Ed25519 signature
            server.enqueue(MockResponse().setResponseCode(200).addHeader("ETag", ""v1-abc"").setBody(validCatalogJson))
            server.enqueue(MockResponse().setResponseCode(200).setBody(sigB64))
            val first = repo.resolveCatalog()
            assertEquals(CatalogSource.REMOTE_VERIFIED, first.source)
            assertEquals("2026.12.06-test", first.catalog.catalogVersion)

            // 2. Second fetch: HTTP 304 Not Modified uses verified disk cache
            server.enqueue(MockResponse().setResponseCode(304))
            val second = repo.resolveCatalog()
            assertEquals(CatalogSource.LOCAL_CACHE_NOT_MODIFIED, second.source)
            assertEquals(""v1-abc"", server.takeRequest().getHeader("If-None-Match").let {
                // Skip first two requests (v1.json, v1.json.sig) to inspect 3rd request header
                server.takeRequest()
                server.takeRequest().getHeader("If-None-Match")
            })
        } finally {
            server.shutdown()
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun rejectsTamperedRemoteCatalogAndFallsBackToBundledAsset() {
        val server = MockWebServer()
        val cacheDir = Files.createTempDirectory("geosweep_catalog_tamper").toFile()
        server.start()
        try {
            val (pubB64, sigB64) = generateEd25519KeyPairAndSign(validCatalogJson.toByteArray())
            val tamperedJson = validCatalogJson.replace("NOAA / IEM", "TAMPERED HOST")

            val repo = CatalogRepository(
                httpClient = OkHttpClient(),
                cacheDir = cacheDir,
                signatureVerifier = JvmEd25519SignatureVerifier(pubB64),
                readBundledAssetJson = { validCatalogJson },
                remoteCatalogUrl = server.url("/catalog/v1.json").toString(),
                remoteSignatureUrl = server.url("/catalog/v1.json.sig").toString(),
            )

            server.enqueue(MockResponse().setResponseCode(200).setBody(tamperedJson))
            server.enqueue(MockResponse().setResponseCode(200).setBody(sigB64))

            val result = repo.resolveCatalog()
            assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, result.source)
            assertEquals("NOAA / IEM", result.catalog.layers.first().attribution)
        } finally {
            server.shutdown()
            cacheDir.deleteRecursively()
        }
    }
}
