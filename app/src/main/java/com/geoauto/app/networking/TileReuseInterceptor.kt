package com.geoauto.app.networking

import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.temporal.IemRadarWmsUrlBuilder
import com.geoauto.app.temporal.StaleDataPolicy
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import okio.ByteString.Companion.encodeUtf8
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class TileTrafficSnapshot(
    val hits: Int = 0,
    val downloads: Int = 0,
    val repeats: Int = 0,
    val archiveHits: Int = 0,
    val revalidated: Int = 0,
    val waitedHits: Int = 0,
    val rateLimited: Int = 0,
    val blocked: Int = 0,
    val errors: Int = 0,
    val canceled: Int = 0,
) {
    fun summary(): String = """
        Tile requests this session
        Disk hits $hits · After waiting $waitedHits
        IEM archive hits $archiveHits
        Downloads $downloads · Repeats (last 4,096 URLs) $repeats
        Revalidated (304) $revalidated · HTTP 429 $rateLimited
        Blocked by cooldown $blocked · Errors $errors · Canceled $canceled
    """.trimIndent()
}

internal class TileTraffic {
    private val counters = MutableStateFlow(TileTrafficSnapshot())
    val state = counters.asStateFlow()
    // Bound memory and retain no service URLs, query parameters or credentials.
    private val recent = LinkedHashSet<okio.ByteString>()

    @Synchronized fun reset() {
        recent.clear()
        counters.value = TileTrafficSnapshot()
    }

    fun record(response: Response, waited: Boolean, archive: Boolean = false) {
        val localCooldown = response.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN) != null
        val isDownload = !localCooldown && response.isSuccessful &&
            response.networkResponse?.code != 304 && !response.isPureCacheHit() && response.code == 200
        // Compute SHA-256 outside the monitor so concurrent tile threads never stall on hashing.
        val urlDigest = if (isDownload) response.request.url.toString().encodeUtf8().sha256() else null
        synchronized(this) {
            val s = counters.value
            counters.value = when {
                localCooldown -> s.copy(blocked = s.blocked + 1)
                response.code == 429 -> s.copy(rateLimited = s.rateLimited + 1)
                !response.isSuccessful -> s.copy(errors = s.errors + 1)
                response.networkResponse?.code == 304 -> s.copy(revalidated = s.revalidated + 1)
                response.isPureCacheHit() ->
                    s.copy(
                        hits = s.hits + 1,
                        archiveHits = s.archiveHits + if (archive) 1 else 0,
                        waitedHits = s.waitedHits + if (waited) 1 else 0,
                    )
                urlDigest != null -> {
                    val repeat = recent.remove(urlDigest)
                    recent.add(urlDigest)
                    if (recent.size > 4096) recent.remove(recent.first())
                    s.copy(downloads = s.downloads + 1, repeats = s.repeats + if (repeat) 1 else 0)
                }
                else -> s.copy(errors = s.errors + 1)
            }
        }
    }

    @Synchronized fun failure(canceled: Boolean) {
        val s = counters.value
        counters.value = if (canceled) s.copy(canceled = s.canceled + 1) else s.copy(errors = s.errors + 1)
    }
}

/** Wait for a concurrent cache fill, then let OkHttp enforce freshness, Vary and credentials.
 * Install after authentication checks and before backoff and the decoded response size guard.
 */
internal class TileReuseInterceptor(
    private val policy: SixHourImageryCachePolicy,
    private val traffic: TileTraffic,
    private val radarEndpoint: HttpUrl = IemRadarWmsUrlBuilder.ENDPOINT.toHttpUrl(),
    private val coolingDown: () -> Boolean,
) : Interceptor {
    private class CoalesceEntry {
        val done = CountDownLatch(1)
        val waiters = AtomicInteger(0)
    }

    private val active = ConcurrentHashMap<HttpUrl, CoalesceEntry>()

    // Only the built-in, time-pinned radar product is treated as a fixed archive.
    // Never send max-stale upstream or relax restrictions on a custom service.
    private fun isArchive(request: Request): Boolean {
        val url = request.url
        val layersParam = url.queryParameterNames.firstOrNull { it.equals("LAYERS", ignoreCase = true) }
        val timeParams = url.queryParameterNames.filter { it.equals("TIME", ignoreCase = true) }
        if (!url.hasSameOrigin(radarEndpoint) || url.encodedPath != radarEndpoint.encodedPath ||
            layersParam == null || url.queryParameter(layersParam) != IemRadarWmsUrlBuilder.LAYER ||
            !SixHourImageryCachePolicy.isWmsGetMap(url) ||
            timeParams.size != 1 || url.queryParameterValues(timeParams[0]).size != 1 ||
            request.header("Cache-Control") != null || request.header("Pragma") != null
        ) return false
        val timestamp = SixHourImageryCachePolicy.extractFrameTimestamp(url) ?: return false
        return StaleDataPolicy.isStale(timestamp, policy.currentNow())
    }

    private fun canReuseArchive(response: Response): Boolean {
        val rules = response.cacheControl
        return response.code == 200 && SixHourImageryCachePolicy.isImageContentType(response) &&
            !rules.noCache && !rules.noStore && !rules.isPrivate && !rules.mustRevalidate &&
            rules.maxAgeSeconds > 0 && response.header("Set-Cookie") == null &&
            System.currentTimeMillis() - response.receivedResponseAtMillis in
                0L until SixHourImageryCachePolicy.ARCHIVE_SECONDS * 1000L
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (policy.isExcludedRequest(request) || !SixHourImageryCachePolicy.isActiveImageryTileUrl(request.url)) {
            return chain.proceed(request)
        }
        val control = request.cacheControl
        val reusable = !control.noStore && !control.noCache && !control.onlyIfCached &&
            request.tag(CredentialRequestTag::class.java) == null &&
            !SensitiveRequestHeaders.hasSensitiveHeader(request)
        var waited = false
        var isLeader = false
        val entry = CoalesceEntry()
        try {
            if (reusable) {
                val waitDeadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_COALESCE_WAIT_MS)
                while (true) {
                    val pending = active.putIfAbsent(request.url, entry)
                    if (pending == null) {
                        isLeader = true
                        break
                    }
                    waited = true
                    pending.waiters.incrementAndGet()
                    try {
                        while (!pending.done.await(100, TimeUnit.MILLISECONDS)) {
                            if (chain.call().isCanceled()) throw IOException("Canceled")
                            if (System.nanoTime() >= waitDeadlineNanos) break
                        }
                    } finally {
                        pending.waiters.decrementAndGet()
                    }
                    if (System.nanoTime() >= waitDeadlineNanos) break
                }
                if (chain.call().isCanceled()) throw IOException("Canceled")
                val archive = isArchive(request)
                if (archive || coolingDown()) {
                    val lookup = request.newBuilder().addHeader("Cache-Control", "only-if-cached")
                    if (archive) {
                        lookup.addHeader("Cache-Control", "max-stale=" + SixHourImageryCachePolicy.ARCHIVE_SECONDS)
                    }
                    val cached = chain.proceed(lookup.build())
                    if (cached.cacheResponse != null && (!archive || canReuseArchive(cached))) {
                        traffic.record(cached, waited, archive)
                        return cached.newBuilder().request(request).build()
                    }
                    cached.close()
                }
            }
            val response = chain.proceed(request)
            try {
                if (reusable && isLeader && entry.waiters.get() > 0 &&
                    response.code == 200 && response.networkResponse != null &&
                    !response.cacheControl.noStore) {
                    // OkHttp commits only at EOF. Only pre-fill the bounded Okio buffer
                    // when concurrent waiters are actually blocked on this URL.
                    response.body.source().request(SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES + 1)
                }
                traffic.record(response, waited)
                return response
            } catch (error: IOException) {
                response.close()
                throw error
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            traffic.failure(true)
            throw IOException("Interrupted waiting for tile", error)
        } catch (error: IOException) {
            traffic.failure(chain.call().isCanceled())
            throw error
        } finally {
            if (isLeader) {
                active.remove(request.url, entry)
                entry.done.countDown()
            }
        }
    }

    private companion object {
        const val MAX_COALESCE_WAIT_MS = 10_000L
    }
}
