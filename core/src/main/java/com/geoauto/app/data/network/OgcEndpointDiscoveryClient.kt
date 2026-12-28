package com.geoauto.app.data.network

import com.geoauto.app.data.OgcEdrClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class OgcCollection(
    val id: String,
    val title: String?,
    val description: String?,
    val links: List<OgcCollectionLink>
)

data class OgcCollectionLink(
    val href: String,
    val rel: String?,
    val type: String?
)

class OgcEndpointDiscoveryClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String,
    private val credentialProvider: OgcCredentialProvider = NoOgcCredentialProvider
) {
    suspend fun discoverCollections(): Result<List<OgcCollection>> = withContext(Dispatchers.IO) {
        try {
            val url = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
                .addPathSegment("collections")
                .addQueryParameter("f", "json")
                .build()
            val requestBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
            applyCredentials(requestBuilder, url)

            OgcEdrClient.executeCancellable(httpClient.newCall(requestBuilder.build())).use { response ->
                if (!response.isSuccessful) {
                    error("OGC collections HTTP ${response.code}: ${response.message}")
                }
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/html")) {
                    error("Unexpected HTML response (possible captive portal)")
                }
                if (contentType.isNotBlank() && !contentType.contains("json")) {
                    error("Unexpected content type: $contentType")
                }
                val responseBody = response.body ?: error("Empty OGC collections response")
                if (responseBody.contentLength() > MAX_DISCOVERY_BYTES) {
                    error("OGC collections response exceeded ${MAX_DISCOVERY_BYTES / 1024L} KiB limit")
                }
                val body = OgcEdrClient.readBoundedUtf8(responseBody, MAX_DISCOVERY_BYTES)
                    ?: error("OGC collections response exceeded ${MAX_DISCOVERY_BYTES / 1024L} KiB limit")
                if (body.isBlank()) {
                    error("Empty OGC collections response")
                }
                Result.success(parseCollections(body))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private fun applyCredentials(builder: Request.Builder, url: HttpUrl) {
        try {
            credentialProvider.apply(builder, url)
        } catch (_: Exception) {
            throw IllegalStateException("Could not provide OGC credentials")
        }
    }

    companion object {
        const val MAX_DISCOVERY_BYTES = 512L * 1024L
        const val MAX_COLLECTIONS = 256
        const val MAX_LINKS_PER_COLLECTION = 64
    }
}

fun parseCollections(raw: String): List<OgcCollection> {
    val collectionArray = JSONObject(raw).optJSONArray("collections")
        ?: return emptyList()
    val limit = minOf(collectionArray.length(), OgcEndpointDiscoveryClient.MAX_COLLECTIONS)
    return (0 until limit).mapNotNull { index ->
        val collection = collectionArray.optJSONObject(index) ?: return@mapNotNull null
        val id = collection.optNullableString("id") ?: return@mapNotNull null
        OgcCollection(
            id = id,
            title = collection.optNullableString("title"),
            description = collection.optNullableString("description"),
            links = collection.optJSONArray("links").asCollectionLinks()
        )
    }
}

private fun JSONArray?.asCollectionLinks(): List<OgcCollectionLink> {
    if (this == null) return emptyList()
    val limit = minOf(length(), OgcEndpointDiscoveryClient.MAX_LINKS_PER_COLLECTION)
    return (0 until limit).mapNotNull { index ->
        val link = optJSONObject(index) ?: return@mapNotNull null
        val href = link.optNullableString("href") ?: return@mapNotNull null
        OgcCollectionLink(
            href = href,
            rel = link.optNullableString("rel"),
            type = link.optNullableString("type")
        )
    }
}

private fun JSONObject.optNullableString(key: String): String? =
    opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.takeIf { it.isNotBlank() }
