package com.geoauto.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class EdrIdentifyResult(
    val lon: Double,
    val lat: Double,
    val valuesSummary: String,
    val rawJson: String
)

class OgcEdrClient(
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val baseUrl: String
) {
    /**
     * Queries an OGC API - EDR collection at POINT(lon lat) in CRS84.
     * Note: OGC WKT order is strictly longitude first, latitude second.
     */
    suspend fun queryPosition(
        collectionId: String,
        lon: Double,
        lat: Double,
        parameters: List<String> = emptyList(),
        datetime: String? = null
    ): Result<EdrIdentifyResult> = withContext(Dispatchers.IO) {
        runCatching {
            val httpUrl = "$baseUrl/collections/$collectionId/position".toHttpUrl().newBuilder()
                .addQueryParameter("coords", "POINT($lon $lat)")
                .apply {
                    if (parameters.isNotEmpty()) {
                        addQueryParameter("parameter-name", parameters.joinToString(","))
                    }
                    if (!datetime.isNullOrBlank()) {
                        addQueryParameter("datetime", datetime)
                    }
                    addQueryParameter("f", "CoverageJSON")
                }
                .build()

            val request = Request.Builder()
                .url(httpUrl)
                .header("Accept", "application/prs.coverage+json, application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("EDR HTTP ${response.code}: ${response.message}")
                }
                val body = response.body?.string() ?: error("Empty EDR response")
                EdrIdentifyResult(
                    lon = lon,
                    lat = lat,
                    valuesSummary = parseCoverageJsonSummary(body),
                    rawJson = body
                )
            }
        }
    }

    private fun parseCoverageJsonSummary(raw: String): String {
        return try {
            val root = JSONObject(raw)
            val ranges = root.optJSONObject("ranges") ?: return "CoverageJSON received"
            val parts = mutableListOf<String>()
            val keys = ranges.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val values = ranges.optJSONObject(key)?.optJSONArray("values")
                val firstVal = if (values != null && values.length() > 0) values.opt(0) else "N/A"
                parts.add("$key: $firstVal")
            }
            if (parts.isEmpty()) "No parameter values" else parts.joinToString(" | ")
        } catch (e: Exception) {
            "Parsed response (${raw.length} bytes)"
        }
    }
}
