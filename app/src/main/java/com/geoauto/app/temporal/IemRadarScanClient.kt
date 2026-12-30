package com.geoauto.app.temporal

import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.data.OgcEdrClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit

/** The USCOMP index reports acquisition time. HTTP Date is only a clock reference. */
internal class IemRadarScanClient(
    client: OkHttpClient,
    private val serverNow: () -> Instant,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    // OkHttp holds excess async calls outside the interceptor chain (and call timeout).
    // Let this single coalesced lookup reach the shared IEM pacer even when tiles fill
    // every per-host slot. newBuilder retains the cache, pool, backoff and interceptors.
    private val metadataClient = client.newBuilder()
        .dispatcher(Dispatcher(client.dispatcher.executorService))
        .build()
    private val mutex = Mutex()
    private var checkedAt: Long? = null
    private var confirmed: Instant? = null

    suspend fun latest(): Instant = mutex.withLock {
        val now = serverNow()
        val last = confirmed?.takeIf { it <= now }
        val recentCheck = checkedAt?.let { nanoTime() - it < TimeUnit.MINUTES.toNanos(1) } == true
        // Coalesce phone initialization, lifecycle refresh, and Auto. There cannot be a
        // newer five-minute mosaic until the next UTC boundary.
        if (recentCheck || last == IemRadarTimeline.floorToFiveMinutes(now)) {
            return@withLock last ?: IemRadarTimeline.liveEnd(now)
        }
        val published = withContext(Dispatchers.IO) { fetch() }
        checkedAt = nanoTime()
        val updatedNow = serverNow()
        confirmed = listOfNotNull(last, published).filter { it <= updatedNow }.maxOrNull()
        confirmed ?: IemRadarTimeline.liveEnd(updatedNow)
    }

    private suspend fun fetch(): Instant? {
        val request = Request.Builder()
            .url(DefaultEndpoints.IEM_RADAR_METADATA)
            .header("Accept", "application/json")
            .header("X-GeoAuto-Layer-Id", "temporal-metadata")
            .cacheControl(CacheControl.Builder().maxAge(60, TimeUnit.SECONDS).build())
            .build()
        val call = metadataClient.newCall(request)
        call.timeout().timeout(3, TimeUnit.SECONDS)
        return try {
            OgcEdrClient.executeCancellable(call).use { response ->
                if (!response.isSuccessful || response.request.url != request.url) return null
                val json = OgcEdrClient.readBoundedUtf8(response.body, 4096L) ?: return null
                val meta = JSONObject(json).optJSONObject("meta") ?: return null
                if (meta.optString("site") != "USCOMP" || meta.optString("product") != "N0Q") return null
                val scan = Instant.parse(meta.optString("valid"))
                scan.takeIf {
                    it >= IemRadarTimeline.ARCHIVE_START && it <= serverNow() &&
                        it == IemRadarTimeline.floorToFiveMinutes(it)
                }
            }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
