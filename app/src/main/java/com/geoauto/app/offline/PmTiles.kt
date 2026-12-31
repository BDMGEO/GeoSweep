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
        if (raster) source.put("tileSize", 256)
        style.getJSONObject("sources").put("archive", source)
        val output = style.getJSONArray("layers")
        if (raster) {
            output.put(JSONObject().put("id", "archive-raster").put("type", "raster").put("source", "archive"))
        } else {
            // Works with OpenMapTiles, Protomaps, and custom source-layer names.
            // No remote glyphs, sprite dependencies or executable metadata.
            for ((i, name) in layers.withIndex()) {
                fun layer(type: String, geometry: String, paint: JSONObject) {
                    output.put(JSONObject().put("id", "archive-$i-$type").put("type", type)
                        .put("source", "archive").put("source-layer", name)
                        .put("filter", JSONArray().put("==").put("$" + "type").put(geometry))
                        .put("paint", paint))
                }
                val color = if (dark) "#94A3B8" else "#334155"
                if (name != "boundaries") {
                    val fill = if (name.contains("water", true)) "#0284C7" else color
                    layer("fill", "Polygon", JSONObject().put("fill-color", fill).put("fill-opacity", 0.24))
                    layer("circle", "Point", JSONObject().put("circle-color", color).put("circle-radius", 2))
                }
                layer("line", "LineString", JSONObject().put("line-color", color).put("line-width", 1.2))
            }
        }
        return style.toString()
    }

    companion object {
        val bundled = PmTiles(false, listOf("boundaries"), "Natural Earth")
        private const val LIMIT = 512 * 1024
        fun background(dark: Boolean) = JSONObject().put("version", 8).put("sources", JSONObject())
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
                    require(response.code == 206)
                    val contentRange = response.header("Content-Range").orEmpty()
                    val total = contentRange.substringAfterLast('/').toLong()
                    require(contentRange == "bytes $offset-$end/$total" && total > end)
                    require(length == null || length == total)
                    length = total
                    val source = response.body.source()
                    source.readByteArray(size.toLong()).also { require(source.exhausted()) }
                }
            }
            val header = range(0, 127)
            return inspect(requireNotNull(length)) { offset, size ->
                if (offset == 0L) header else range(offset, size)
            }
        }

        internal fun inspect(length: Long, read: (Long, Int) -> ByteArray): PmTiles {
            require(length >= 127)
            val bytes = read(0L, 127)
            require(bytes.take(8).toByteArray().contentEquals("PMTiles\u0003".toByteArray()))
            val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun checkSection(index: Int, limit: Long = length) {
                val start = h.getLong(index)
                val size = h.getLong(index + 8)
                require(start >= 127 && size in 1L..limit && start <= length - size)
            }
            checkSection(8, 16384L - 127)
            checkSection(56)
            require(bytes[100].toInt() in 0..bytes[101].toInt() && bytes[101].toInt() <= 30)
            val tileType = bytes[99].toInt()
            require(tileType in 1..4 && bytes[97].toInt() in 1..2 && bytes[98].toInt() in 1..2)
            if (tileType != 1 && h.getLong(32) == 0L) return PmTiles(true, emptyList(), "")
            checkSection(24, LIMIT.toLong())
            val data = read(h.getLong(24), h.getLong(32).toInt())
            val decoded = if (bytes[97].toInt() == 2) {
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
            } else data
            val metadata = JSONObject(decoded.decodeToString())
            val layers = metadata.optJSONArray("vector_layers") ?: JSONArray()
            require(tileType != 1 || layers.length() in 1..64)
            val names = if (tileType != 1) emptyList() else List(layers.length()) {
                layers.getJSONObject(it).getString("id").also { id -> require(id.length in 1..128) }
            }
            val credit = metadata.optString("attribution").take(512).replace(Regex("<[^>]*>"), "")
            return PmTiles(tileType != 1, names, credit)
        }
    }
}
