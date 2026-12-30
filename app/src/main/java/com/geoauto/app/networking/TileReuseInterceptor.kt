package com.geoauto.app.networking

import com.geoauto.app.ogc.FairUseBackoffInterceptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class TileTrafficSnapshot(
    val requests: Int = 0,
    val repeatRequests: Int = 0,
    val hits: Int = 0,
    val downloads: Int = 0,
    val repeats: Int = 0,
    val revalidated: Int = 0,
    val waitedHits: Int = 0,
    val cooldownHits: Int = 0,
    val cacheOnlyMisses: Int = 0,
    val rateLimited: Int = 0,
    val blocked: Int = 0,
    val errors: Int = 0,
    val canceled: Int = 0,
) {
    fun summary(): String = """
        Tile requests this session $requests · Repeat requests $repeatRequests
        Disk hits $hits · After waiting $waitedHits
        Hits during cooldown $cooldownHits · Cache-only misses $cacheOnlyMisses
        Downloads $downloads · Repeat downloads $repeats
        Revalidated (304) $revalidated · HTTP 429 $rateLimited
        Blocked by cooldown $blocked · Errors $errors · Canceled $canceled
        Repeats use the last 4,096 distinct URLs per counter.
    """.trimIndent()
}

internal class TileTraffic {
    private val counters = MutableStateFlow(TileTrafficSnapshot())
    val state = counters.asStateFlow()
    private val recentRequests = LinkedHashSet<ByteString>()
    private val recentDownloads = LinkedHashSet<ByteString>()

    @Synchronized fun reset() {
        recentRequests.clear()
        recentDownloads.clear()
        counters.value = TileTrafficSnapshot()
    }

    private fun LinkedHashSet<ByteString>.seen(digest: ByteString): Boolean {
        val repeat = remove(digest)
        add(digest)
        if (size > 4096) remove(first())
        return repeat
    }

    // Count each caller once, including failures. Internal cache probes never enter this method.
    fun record(
        request: Request,
        response: Response?,
        waited: Boolean = false,
        cooldownHit: Boolean = false,
        canceled: Boolean = false,
    ) {
        val digest = request.url.toString().encodeUtf8().sha256()
        synchronized(this) {
            val old = counters.value
            val s = old.copy(
                requests = old.requests + 1,
                repeatRequests = old.repeatRequests + if (recentRequests.seen(digest)) 1 else 0,
            )
            counters.value = when {
                canceled -> s.copy(canceled = s.canceled + 1)
                response == null -> s.copy(errors = s.errors + 1)
                response.networkResponse == null && response.code == 429 &&
                    response.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN) != null ->
                    s.copy(blocked = s.blocked + 1)
                response.code == 429 -> s.copy(rateLimited = s.rateLimited + 1)
                request.cacheControl.onlyIfCached && response.code == 504 && response.networkResponse == null ->
                    s.copy(cacheOnlyMisses = s.cacheOnlyMisses + 1)
                // A MapLibre validator can yield a raw 304. OkHttp's own revalidation returns a merged 200.
                response.isRevalidated() -> s.copy(revalidated = s.revalidated + 1)
                response.code != 200 -> s.copy(errors = s.errors + 1)
                response.isPureCacheHit() -> s.copy(
                    hits = s.hits + 1,
                    waitedHits = s.waitedHits + if (waited) 1 else 0,
                    cooldownHits = s.cooldownHits + if (cooldownHit) 1 else 0,
                )
                else -> s.copy(
                    downloads = s.downloads + 1,
                    repeats = s.repeats + if (recentDownloads.seen(digest)) 1 else 0,
                )
            }
        }
    }
}

/** Install after authentication checks and before backoff and the decoded response size guard. */
internal class TileReuseInterceptor(
    private val policy: SixHourImageryCachePolicy,
    private val traffic: TileTraffic,
    private val backoff: FairUseBackoffInterceptor,
    private val pacer: IemRequestPacer = IemRequestPacer(),
) : Interceptor {
    private val active = ConcurrentHashMap<HttpUrl, CountDownLatch>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!policy.isActiveImageryTileRequest(request)) {
            return pacer.runPaced(request, chain.call()::isCanceled) { chain.proceed(request) }
        }

        val control = request.cacheControl
        val reusable = !control.noStore && !control.noCache && !control.onlyIfCached &&
            control.maxAgeSeconds != 0 && request.header("Range") == null &&
            request.tag(CredentialRequestTag::class.java) == null &&
            !SensitiveRequestHeaders.hasSensitiveHeader(request)
        val done = CountDownLatch(1)
        var leader = false
        var waited = false
        try {
            if (reusable) {
                val start = System.nanoTime()
                while (true) {
                    val pending = active.putIfAbsent(request.url, done) ?: break
                    waited = true
                    while (!pending.await(100, TimeUnit.MILLISECONDS)) {
                        if (chain.call().isCanceled()) throw IOException("Canceled")
                        if (System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(30)) {
                            throw InterruptedIOException("Timed out waiting for tile")
                        }
                    }
                }
                leader = true
                if (chain.call().isCanceled()) throw IOException("Canceled")
                val coolingDown = backoff.isCoolingDown(request.url)
                if (coolingDown || pacer.applies(request)) {
                    // Preserve caller restrictions, validators and Vary. Never opt into stale data.
                    val lookup = request.newBuilder().addHeader("Cache-Control", "only-if-cached").build()
                    val cached = chain.proceed(lookup)
                    if (cached.isPureCacheHit()) {
                        traffic.record(request, cached, waited, cooldownHit = coolingDown)
                        return cached.newBuilder().request(request).build()
                    }
                    cached.close()
                }
            }
            return pacer.runPaced(request, chain.call()::isCanceled) {
                val response = chain.proceed(request)
                try {
                    if (response.networkResponse?.code == 200) {
                        // Commit at EOF before releasing either the URL or the IEM permit.
                        if (response.body.source().request(SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES + 1)) {
                            throw IOException("Tile response exceeded size limit")
                        }
                    }
                    traffic.record(request, response, waited)
                    response
                } catch (error: IOException) {
                    response.close()
                    throw error
                }
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            traffic.record(request, null, canceled = true)
            throw IOException("Interrupted waiting for tile", error)
        } catch (error: IOException) {
            traffic.record(request, null, canceled = chain.call().isCanceled())
            throw error
        } finally {
            if (leader) {
                active.remove(request.url, done)
                done.countDown()
            }
        }
    }
}
