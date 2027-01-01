package com.geoauto.app.offline

import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** Read just the v3 header and bounded metadata. MapLibre owns directory and tile decoding. */
internal data class PmTiles(
    val raster: Boolean,
    val layers: List<String>,
    val attribution: String,
) {
    fun style(url: String, dark: Boolean): String {
        val style = background(dark)
        val source = JSONObject().put("type", if (raster) "raster" else "vector")
            .put("url", "pmtiles://$url")
        if (raster) source.put("tileSize", RASTER_TILE_SIZE)
        style.getJSONObject("sources").put("archive", source)
        val output = style.getJSONArray("layers")
        if (raster) {
            output.put(JSONObject().put("id", "archive-raster").put("type", "raster").put("source", "archive"))
        } else {
            appendVectorLayers(output, dark)
        }
        return style.toString()
    }

    private fun appendVectorLayers(output: JSONArray, dark: Boolean) {
        // Works with OpenMapTiles, Protomaps, and custom source-layer names.
        // No remote glyphs, sprite dependencies or executable metadata.
        for ((i, name) in layers.withIndex()) {
            fun layer(type: String, geometry: String, paint: JSONObject) {
                output.put(
                    JSONObject().put("id", "archive-$i-$type").put("type", type)
                        .put("source", "archive").put("source-layer", name)
                        .put("filter", JSONArray().put("==").put("$" + "type").put(geometry))
                        .put("paint", paint),
                )
            }
            val color = if (dark) "#94A3B8" else "#334155"
            if (name != "boundaries") {
                val fill = if (name.contains("water", true)) "#0284C7" else color
                layer("fill", "Polygon", JSONObject().put("fill-color", fill).put("fill-opacity", VECTOR_FILL_OPACITY))
                layer("circle", "Point", JSONObject().put("circle-color", color).put("circle-radius", 2))
            }
            layer("line", "LineString", JSONObject().put("line-color", color).put("line-width", VECTOR_LINE_WIDTH))
        }
    }

    companion object {
        val bundled = PmTiles(false, listOf("boundaries"), "Natural Earth")
        private const val LIMIT = 512 * 1024
        private const val STYLE_VERSION = 8
        private const val RASTER_TILE_SIZE = 256
        private const val VECTOR_FILL_OPACITY = 0.24
        private const val VECTOR_LINE_WIDTH = 1.2
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val HEADER_BYTES = 127
        private const val MAGIC_BYTES = 8
        private const val ROOT_DIR_LIMIT = 16_384L - HEADER_BYTES
        private const val ROOT_DIR_OFFSET = 8
        private const val METADATA_OFFSET = 24
        private const val METADATA_LENGTH_OFFSET = 32
        private const val LEAF_DIRS_OFFSET = 56
        private const val INTERNAL_COMPRESSION_OFFSET = 97
        private const val TILE_COMPRESSION_OFFSET = 98
        private const val TILE_TYPE_OFFSET = 99
        private const val MIN_ZOOM_OFFSET = 100
        private const val MAX_ZOOM_OFFSET = 101
        private const val MAX_ZOOM_LIMIT = 30
        private const val MAX_TILE_TYPE = 4
        private const val VECTOR_TILE_TYPE = 1
        private const val GZIP_COMPRESSION = 2
        private const val MAX_VECTOR_LAYERS = 64
        private const val MAX_LAYER_ID_LENGTH = 128
        private const val MAX_ATTRIBUTION_LENGTH = 512
        private const val LONG_SIZE_BYTES = 8

        fun background(dark: Boolean) = JSONObject().put("version", STYLE_VERSION).put("sources", JSONObject())
            .put("layers", JSONArray().put(JSONObject().put("id", "canvas").put("type", "background")
                .put("paint", JSONObject().put("background-color", if (dark) "#090F1A" else "#F1F5F9"))))

        fun inspect(file: File): PmTiles = RandomAccessFile(file, "r").use { input ->
            inspect(input.length()) { offset, size ->
                input.seek(offset)
                ByteArray(size).also(input::readFully)
            }
        }

        fun inspect(client: OkHttpClient, url: HttpUrl): PmTiles {
            val strict = client.newBuilder().followRedirects(false).build()
            var length: Long? = null
            fun range(offset: Long, size: Int): ByteArray {
                val end = offset + size - 1
                val request = Request.Builder().url(url).header("Range", "bytes=$offset-$end")
                    .header("Accept-Encoding", "identity").build()
                return strict.newCall(request).execute().use { response ->
                    require(response.code == HTTP_PARTIAL_CONTENT)
                    val contentRange = response.header("Content-Range").orEmpty()
                    val total = contentRange.substringAfterLast('/').toLong()
                    require(contentRange == "bytes $offset-$end/$total" && total > end)
                    require(length == null || length == total)
                    length = total
                    val source = response.body.source()
                    source.readByteArray(size.toLong()).also { require(source.exhausted()) }
                }
            }
            val header = range(0, HEADER_BYTES)
            return inspect(requireNotNull(length)) { offset, size ->
                if (offset == 0L) header else range(offset, size)
            }
        }

        internal fun inspect(length: Long, read: (Long, Int) -> ByteArray): PmTiles {
            require(length >= HEADER_BYTES)
            val bytes = read(0L, HEADER_BYTES)
            require(bytes.take(MAGIC_BYTES).toByteArray().contentEquals("PMTiles\u0003".toByteArray()))
            val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            validateSection(h, length, ROOT_DIR_OFFSET, ROOT_DIR_LIMIT)
            validateSection(h, length, LEAF_DIRS_OFFSET, length)
            val minZoom = bytes[MIN_ZOOM_OFFSET].toInt()
            val maxZoom = bytes[MAX_ZOOM_OFFSET].toInt()
            require(minZoom in 0..maxZoom && maxZoom <= MAX_ZOOM_LIMIT)
            val tileType = bytes[TILE_TYPE_OFFSET].toInt()
            val internalCompression = bytes[INTERNAL_COMPRESSION_OFFSET].toInt()
            val tileCompression = bytes[TILE_COMPRESSION_OFFSET].toInt()
            require(
                tileType in VECTOR_TILE_TYPE..MAX_TILE_TYPE &&
                    internalCompression in 1..GZIP_COMPRESSION &&
                    tileCompression in 1..GZIP_COMPRESSION,
            )
            if (tileType != VECTOR_TILE_TYPE && h.getLong(METADATA_LENGTH_OFFSET) == 0L) {
                return PmTiles(true, emptyList(), "")
            }
            validateSection(h, length, METADATA_OFFSET, LIMIT.toLong())
            val data = read(h.getLong(METADATA_OFFSET), h.getLong(METADATA_LENGTH_OFFSET).toInt())
            val decoded = if (internalCompression == GZIP_COMPRESSION) inflateGzipBounded(data) else data
            val metadata = JSONObject(decoded.decodeToString())
            val layers = metadata.optJSONArray("vector_layers") ?: JSONArray()
            require(tileType != VECTOR_TILE_TYPE || layers.length() in 1..MAX_VECTOR_LAYERS)
            val names = if (tileType != VECTOR_TILE_TYPE) {
                emptyList()
            } else {
                List(layers.length()) {
                    layers.getJSONObject(it).getString("id").also { id ->
                        require(id.length in 1..MAX_LAYER_ID_LENGTH)
                    }
                }
            }
            val credit = metadata.optString("attribution")
                .take(MAX_ATTRIBUTION_LENGTH)
                .replace(Regex("<[^>]*>"), "")
            return PmTiles(tileType != VECTOR_TILE_TYPE, names, credit)
        }

        private fun validateSection(header: ByteBuffer, totalLength: Long, index: Int, limit: Long) {
            val start = header.getLong(index)
            val size = header.getLong(index + LONG_SIZE_BYTES)
            require(start >= HEADER_BYTES && size in 1L..limit && start <= totalLength - size)
        }

        private fun inflateGzipBounded(data: ByteArray): ByteArray =
            GZIPInputStream(ByteArrayInputStream(data)).use { gzip ->
                val buffer = ByteArray(LIMIT + 1)
                var count = 0
                while (count < buffer.size) {
                    val n = gzip.read(buffer, count, buffer.size - count)
                    if (n < 0) break
                    count += n
                }
                require(count <= LIMIT)
                buffer.copyOf(count)
            }
    }
}
