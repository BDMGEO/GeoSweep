package com.geoauto.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class SatcorpsDataFreshnessClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val datastoreId: String = DEFAULT_DATASTORE_ID
) {
    suspend fun fetchLatestDataTime(): Result<Instant> = withContext(Dispatchers.IO) {
        runCatching {
            val url = buildFreshnessUrl(baseUrl, datastoreId)
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("SatCORPS freshness HTTP ${response.code}: ${response.message}")
                }
                val body = response.body?.string() ?: error("Empty SatCORPS freshness response")
                parseSatcorpsLatestDataTime(body)
            }
        }
    }

    companion object {
        private const val DEFAULT_BASE_URL = "https://satcorps.larc.nasa.gov/api/zarr"
        private const val DEFAULT_DATASTORE_ID = "gcc_geo_leo"
    }
}

internal fun buildFreshnessUrl(baseUrl: String, datastoreId: String): HttpUrl {
    require(datastoreId.isNotBlank()) { "SatCORPS datastore ID cannot be blank." }
    return baseUrl.trimEnd('/').toHttpUrl().newBuilder()
        .addPathSegment("api")
        .addPathSegment("datastores")
        .addPathSegment(datastoreId)
        .addPathSegment("freshness")
        .build()
}

internal fun parseSatcorpsLatestDataTime(raw: String): Instant {
    val response = JSONObject(raw)
    require(response.optString("status") == "ready") {
        "SatCORPS datastore is not ready."
    }
    val timestamp = response.optString("latest_data_time")
    require(timestamp.isNotBlank() && timestamp != JSONObject.NULL.toString()) {
        "SatCORPS did not report a latest data time."
    }
    return runCatching { Instant.parse(timestamp) }.getOrElse {
        throw IllegalArgumentException("SatCORPS returned an invalid latest data time.", it)
    }
}

internal fun formatSatcorpsTileTime(timestamp: Instant): String =
    DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm")
        .withZone(ZoneOffset.UTC)
        .format(timestamp)
