package com.geoauto.app.offline

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files

class OfflineStyleEdgeCasesTest {

    @After
    fun tearDown() {
        OfflineStyleFileServer.stop()
    }

    @Test
    fun composerRejectsBlankBaseUrlAndMissingVersionAndCreatesMissingSections() {
        assertThrows(IllegalArgumentException::class.java) {
            OfflineStyleComposer.compose(
                baseStyleJson = """{"version":8}""",
                baseStyleUrl = "   ",
                cacheableLayers = emptyList(),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineStyleComposer.compose(
                baseStyleJson = """{"sources":{},"layers":[]}""",
                baseStyleUrl = "https://maps.example/style.json",
                cacheableLayers = emptyList(),
            )
        }

        // Minimal v8 style without "sources" or "layers" gets both sections populated cleanly.
        val composed = JSONObject(
            OfflineStyleComposer.compose(
                baseStyleJson = """{"version":8}""",
                baseStyleUrl = "https://maps.example/styles/style.json",
                cacheableLayers = listOf(
                    vectorLayer("zones", VectorStyleLayerType.FILL, opacity = 0.4f),
                    vectorLayer("stations", VectorStyleLayerType.CIRCLE, opacity = 0.9f),
                ),
            ),
        )
        val sources = composed.getJSONObject("sources")
        val layers = composed.getJSONArray("layers")
        assertEquals(2, layers.length())
        assertTrue(sources.has("zones-source"))
        assertTrue(sources.has("stations-source"))

        val fillLayer = layers.getJSONObject(0)
        assertEquals("fill", fillLayer.getString("type"))
        assertEquals("zones-src", fillLayer.getString("source-layer"))
        assertEquals(0.4, fillLayer.getJSONObject("paint").getDouble("fill-opacity"), 1e-4)
        assertEquals("#ff6d00", fillLayer.getJSONObject("paint").getString("fill-color"))

        val circleLayer = layers.getJSONObject(1)
        assertEquals("circle", circleLayer.getString("type"))
        assertEquals("stations-src", circleLayer.getString("source-layer"))
        assertEquals(0.9, circleLayer.getJSONObject("paint").getDouble("circle-opacity"), 1e-4)
        assertEquals("#ff6d00", circleLayer.getJSONObject("paint").getString("circle-color"))
        assertEquals(4, circleLayer.getJSONObject("paint").getInt("circle-radius"))
    }

    @Test
    fun composerPreservesAbsoluteAndAssetUrlsAndHandlesNonObjectOrBlankSourceFields() {
        val baseStyle = """
            {
              "version": 8,
              "glyphs": "asset://fonts/{fontstack}/{range}.pbf",
              "sprite": "https://cdn.example/sprites/hud",
              "sources": {
                "ignored_scalar": "not-an-object",
                "remote": {
                  "type": "vector",
                  "url": "https://cdn.example/tiles.json",
                  "tiles": ["", "asset://tiles/{z}/{y}/{x}.pbf", "tiles/{z}/{y}/{x}.pbf"]
                }
              },
              "layers": []
            }
        """.trimIndent()

        val style = JSONObject(
            OfflineStyleComposer.compose(
                baseStyleJson = baseStyle,
                baseStyleUrl = "https://maps.example/v1/style.json",
                cacheableLayers = emptyList(),
            ),
        )
        assertEquals("asset://fonts/{fontstack}/{range}.pbf", style.getString("glyphs"))
        assertEquals("https://cdn.example/sprites/hud", style.getString("sprite"))

        val remote = style.getJSONObject("sources").getJSONObject("remote")
        assertEquals("https://cdn.example/tiles.json", remote.getString("url"))
        val tiles = remote.getJSONArray("tiles")
        assertEquals("", tiles.getString(0))
        assertEquals("asset://tiles/{z}/{y}/{x}.pbf", tiles.getString(1))
        assertEquals("https://maps.example/v1/tiles/{z}/{y}/{x}.pbf", tiles.getString(2))
    }

    @Test
    fun composerRejectsDuplicateLayerIdsWithinCacheableList() {
        val duplicate = vectorLayer("dup-layer", VectorStyleLayerType.LINE)
        assertThrows(IllegalArgumentException::class.java) {
            OfflineStyleComposer.compose(
                baseStyleJson = """{"version":8,"sources":{},"layers":[]}""",
                baseStyleUrl = "https://maps.example/style.json",
                cacheableLayers = listOf(duplicate, duplicate),
            )
        }
    }

    @Test
    fun fileServerServesPrimaryLegacyAndQueryStringsAndRejectsTraversalOversizedAndNonGet() {
        val root = Files.createTempDirectory("offline_style_server_edge").toFile()
        val primaryDir = File(root, "primary").apply { mkdirs() }
        val legacyDir = File(root, "legacy").apply { mkdirs() }
        val secretFile = File(root, "secret.json").apply { writeText("""{"secret":true}""") }

        val primaryName = "11111111-1111-1111-1111-111111111111.json"
        val legacyName = "22222222-2222-2222-2222-222222222222.json"
        val oversizedName = "33333333-3333-3333-3333-333333333333.json"
        File(primaryDir, primaryName).writeText("""{"version":8,"from":"primary"}""")
        File(legacyDir, legacyName).writeText("""{"version":8,"from":"legacy"}""")
        File(primaryDir, oversizedName).writeBytes(
            ByteArray((OfflineStyleFileServer.MAX_STYLE_FILE_BYTES + 1L).toInt()) { 'a'.code.toByte() },
        )

        try {
            assertFalse(OfflineStyleFileServer.isRunning)
            assertEquals(-1, OfflineStyleFileServer.localPort)
            assertEquals(OfflineStyleFileServer.PORT, OfflineStyleFileServer.activePort)

            assertTrue(OfflineStyleFileServer.start(primaryDir, legacyDir, port = 0))
            val port = OfflineStyleFileServer.localPort
            assertTrue(port > 0)
            assertEquals(port, OfflineStyleFileServer.activePort)

            // Idempotent start keeps existing server and port.
            assertTrue(OfflineStyleFileServer.start(primaryDir, legacyDir, port = 0))
            assertEquals(port, OfflineStyleFileServer.localPort)

            // Primary style with query string -> 200 OK.
            val primaryRes = rawHttp(port, "GET /offline_styles/$primaryName?cachebust=1 HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(primaryRes.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(primaryRes.contains("Content-Type: application/json\r\n"))
            assertTrue(primaryRes.endsWith("""{"version":8,"from":"primary"}"""))

            // Legacy directory fallback -> 200 OK.
            val legacyRes = rawHttp(port, "GET /offline_styles/$legacyName HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(legacyRes.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(legacyRes.endsWith("""{"version":8,"from":"legacy"}"""))

            // Raw & URL-encoded path traversal -> 404 Not Found.
            val rawTraversal = rawHttp(port, "GET /offline_styles/../${secretFile.name} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(rawTraversal.startsWith("HTTP/1.1 404 Not Found\r\n"))
            assertFalse(rawTraversal.contains("secret"))

            val encodedTraversal = rawHttp(port, "GET /offline_styles/%2e%2e%2f${secretFile.name} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(encodedTraversal.startsWith("HTTP/1.1 404 Not Found\r\n"))
            assertFalse(encodedTraversal.contains("secret"))

            // Invalid filename characters and missing file -> 404 Not Found.
            val badChars = rawHttp(port, "GET /offline_styles/bad_name!.json HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(badChars.startsWith("HTTP/1.1 404 Not Found\r\n"))

            val missing = rawHttp(port, "GET /offline_styles/99999999-9999-9999-9999-999999999999.json HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(missing.startsWith("HTTP/1.1 404 Not Found\r\n"))

            // Oversized file (> 5 MiB) -> 404 Not Found.
            val oversized = rawHttp(port, "GET /offline_styles/$oversizedName HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(oversized.startsWith("HTTP/1.1 404 Not Found\r\n"))

            // Non-GET methods -> 405 Method Not Allowed with empty body.
            val postRes = rawHttp(port, "POST /offline_styles/$primaryName HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(postRes.startsWith("HTTP/1.1 405 Method Not Allowed\r\n"))
            assertTrue(postRes.contains("Content-Length: 0\r\n"))

            val headRes = rawHttp(port, "HEAD /offline_styles/$primaryName HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue(headRes.startsWith("HTTP/1.1 405 Method Not Allowed\r\n"))

            // Malformed request -> 400 Bad Request.
            val malformed = rawHttp(port, "BADREQUEST\r\n\r\n")
            assertTrue(malformed.startsWith("HTTP/1.1 400 Bad Request\r\n"))
            val emptyLine = rawHttp(port, "\r\n")
            assertTrue(emptyLine.startsWith("HTTP/1.1 400 Bad Request\r\n"))
        } finally {
            OfflineStyleFileServer.stop()
            root.deleteRecursively()
        }
    }

    @Test
    fun fileServerFallsBackToEphemeralPortWhenDefaultPortIsBusy() {
        val dir = Files.createTempDirectory("offline_style_default_fallback").toFile()
        val blocker = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), OfflineStyleFileServer.PORT), 1)
            }
        }.getOrNull()
        try {
            assertTrue(OfflineStyleFileServer.start(dir))
            assertTrue(OfflineStyleFileServer.isRunning)
            assertTrue(OfflineStyleFileServer.localPort > 0)
            assertTrue(OfflineStyleFileServer.localPort != OfflineStyleFileServer.PORT)
            assertEquals(OfflineStyleFileServer.localPort, OfflineStyleFileServer.activePort)
            assertNull(OfflineStyleFileServer.lastStartError)
        } finally {
            OfflineStyleFileServer.stop()
            runCatching { blocker?.close() }
            dir.deleteRecursively()
        }
    }

    @Test
    fun readBoundedHttpRequestHandlesMalformedHeadersLfEndingsAndExactHeaderLimit() {
        // Empty stream & empty request line -> null
        assertNull(OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream(ByteArray(0))))
        assertNull(OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream("\r\n".toByteArray())))

        // Single token without target -> null
        assertNull(OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream("GET\r\n\r\n".toByteArray())))

        // EOF without blank header terminator -> null
        assertNull(
            OfflineStyleFileServer.readBoundedHttpRequest(
                ByteArrayInputStream("GET /offline_styles/a.json HTTP/1.1\r\nHost: 127.0.0.1".toByteArray()),
            ),
        )

        // Oversized header line -> null
        val hugeHeader = "GET /a.json HTTP/1.1\r\nX-Big: " +
            "v".repeat(OfflineStyleFileServer.MAX_HEADER_LINE_BYTES + 1) + "\r\n\r\n"
        assertNull(OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream(hugeHeader.toByteArray())))

        // LF-only line endings -> accepted
        val lfOnly = "GET /offline_styles/a.json HTTP/1.1\nHost: 127.0.0.1\n\n"
        assertEquals(
            "GET" to "/offline_styles/a.json",
            OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream(lfOnly.toByteArray())),
        )

        // Exactly MAX_HEADER_LINES headers -> accepted
        val maxHeaders = buildString {
            append("GET /offline_styles/a.json HTTP/1.1\r\n")
            repeat(OfflineStyleFileServer.MAX_HEADER_LINES) { idx ->
                append("X-H-$idx: ok\r\n")
            }
            append("\r\n")
        }
        assertEquals(
            "GET" to "/offline_styles/a.json",
            OfflineStyleFileServer.readBoundedHttpRequest(ByteArrayInputStream(maxHeaders.toByteArray())),
        )
    }

    @Test
    fun atomicWriteCreatesParentDirsAndCanonicalDeleteEnforcesDirectContainment() {
        val root = Files.createTempDirectory("offline_style_containment").toFile()
        try {
            val nestedTarget = File(File(root, "a/b/c"), "style.json")
            OfflineCacheManager.writeTextAtomically(nestedTarget, """{"version":8,"name":"café"}""")
            assertEquals("""{"version":8,"name":"café"}""", nestedTarget.readText(Charsets.UTF_8))

            // Overwrite atomically and confirm no .tmp files remain.
            OfflineCacheManager.writeTextAtomically(nestedTarget, """{"version":8,"name":"updated"}""")
            assertEquals("""{"version":8,"name":"updated"}""", nestedTarget.readText(Charsets.UTF_8))
            assertTrue(nestedTarget.parentFile!!.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

            val primaryDir = File(root, "primary").apply { mkdirs() }
            val legacyDir = File(root, "legacy").apply { mkdirs() }
            val subDir = File(primaryDir, "nested").apply { mkdirs() }
            val nestedFile = File(subDir, "inside.json").apply { writeText("{}") }
            val legacyFile = File(legacyDir, "old.json").apply { writeText("{}") }

            // Blank path, directory itself, missing file, and nested subdirectory file are rejected.
            assertFalse(OfflineCacheManager.deleteOfflineStyleFileIfContained("  ", listOf(primaryDir, legacyDir)))
            assertFalse(OfflineCacheManager.deleteOfflineStyleFileIfContained(primaryDir.absolutePath, listOf(primaryDir)))
            assertFalse(OfflineCacheManager.deleteOfflineStyleFileIfContained(File(primaryDir, "missing.json").absolutePath, listOf(primaryDir)))
            assertFalse(OfflineCacheManager.deleteOfflineStyleFileIfContained(nestedFile.absolutePath, listOf(primaryDir, legacyDir)))
            assertTrue(nestedFile.exists())

            // Direct child in legacy allowed directory is deleted.
            assertTrue(OfflineCacheManager.deleteOfflineStyleFileIfContained(legacyFile.absolutePath, listOf(primaryDir, legacyDir)))
            assertFalse(legacyFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun rawHttp(port: Int, request: String): String {
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        Socket(loopback, port).use { socket ->
            socket.soTimeout = 5_000
            socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()
            return socket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
        }
    }

    private fun vectorLayer(
        id: String,
        styleType: VectorStyleLayerType,
        opacity: Float = 1f,
    ) = MapLayerConfig(
        id = id,
        name = id,
        urlTemplate = "https://tiles.example/$id/{z}/{y}/{x}.pbf",
        type = MapLayerType.VECTOR,
        sourceLayer = "$id-src",
        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
        vectorStyleLayerType = styleType,
        opacity = opacity,
    )
}
