package com.geoauto.app.testing

import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.NetworkTelemetryStore
import com.geoauto.app.networking.SafeRedirectAndSizeInterceptor
import com.geoauto.app.temporal.SlidingRasterFramePool
import com.geoauto.app.temporal.TimeSliceTileUrlMatcher
import com.geoauto.app.testing.PropertyCheck.nextAlphaNum
import com.geoauto.app.testing.PropertyCheck.nextSecretToken
import com.geoauto.app.ui.diagnostics.DiagnosticsAlertSanitizer
import com.geoauto.app.ui.diagnostics.RateLimitCooldownAlert
import com.geoauto.app.ui.diagnostics.RecentFailureAlert
import com.geoauto.app.ui.offline.MAX_OFFLINE_REGION_NAME_LENGTH
import com.geoauto.app.ui.offline.normalizeRegionNameForSave
import com.geoauto.app.ui.offline.sanitizeRegionNameInput
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class DeepAuditPropertyTest {

    @Test
    fun catalogVersionComparisonFollowsNumericSemverAndRejectsNegatives() {
        val invalid = listOf("", "  ", "-1.0.0", "1.-2.0", "1.0.-3", "abc", "1.x.0", null)
        for (bad in invalid) {
            assertFalse("Invalid minSupportedVersion '$bad' must not force update", CatalogRepository.isAppUpdateRequired("1.0.0", bad))
            if (bad != null) {
                assertFalse("Invalid currentVersion '$bad' must not force update", CatalogRepository.isAppUpdateRequired(bad, "2.0.0"))
            }
        }
        // Classic lexicographical trap
        assertFalse(CatalogRepository.isAppUpdateRequired("1.10.0", "1.9.0"))
        assertTrue(CatalogRepository.isAppUpdateRequired("1.9.0", "1.10.0"))
        assertFalse(CatalogRepository.isAppUpdateRequired("1.2", "1.2.0"))
        assertFalse(CatalogRepository.isAppUpdateRequired("1.2.0-rc1+build9", "1.2.0"))

        PropertyCheck.forAll(
            name = "CatalogRepository.isAppUpdateRequired order axioms",
            generator = { rng ->
                Triple(
                    listOf(rng.nextInt(0, 15), rng.nextInt(0, 15), rng.nextInt(0, 15)),
                    listOf(rng.nextInt(0, 15), rng.nextInt(0, 15), rng.nextInt(0, 15)),
                    rng.nextBoolean(),
                )
            },
        ) { (a, b, withSuffix) ->
            val sa = a.joinToString(".") + if (withSuffix) "-rc1+meta" else ""
            val sb = b.joinToString(".")
            // Reflexive
            assertFalse(CatalogRepository.isAppUpdateRequired(sa, sa))
            // Exact numeric comparison
            val cmp = compareTuples(a, b)
            assertEquals("Mismatch comparing $sa vs $sb", cmp < 0, CatalogRepository.isAppUpdateRequired(sa, sb))
            if (cmp < 0) {
                assertFalse("Antisymmetry violated for $sa vs $sb", CatalogRepository.isAppUpdateRequired(sb, sa))
            }
        }
    }

    @Test
    fun timeSliceTileUrlMatcherSkipsPreflightsAndDecodesAllSupportedFormats() {
        val latestEpoch = Instant.parse("2026-12-27T18:00:00Z").toEpochMilli()
        val matcher = TimeSliceTileUrlMatcher { latestEpoch }
        val compactFmt = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(ZoneOffset.UTC)

        PropertyCheck.forAll(
            name = "TimeSliceTileUrlMatcher WMS preflight skip & tile matching",
            generator = { rng ->
                val minutesBack = rng.nextInt(1, 72) * 5
                val epoch = latestEpoch - minutesBack * 60_000L
                val z = rng.nextInt(3, 12)
                val x = rng.nextInt(0, 1024)
                val y = rng.nextInt(0, 1024)
                listOf(epoch, minutesBack.toLong(), z.toLong(), x.toLong(), y.toLong())
            },
        ) { (epoch, _, z, x, y) ->
            val iso = Instant.ofEpochMilli(epoch).toString()
            val encodedIso = iso.replace(":", "%3A")
            val compact = compactFmt.format(Instant.ofEpochMilli(epoch))

            // 1. 32x32 WMS preflight MUST be skipped regardless of case.
            val preflightUrl = "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi" +
                "?SERVICE=WMS&REQUEST=GetMap&BBOX=-105,40,-104,41&width=32&height=32&TIME=$encodedIso"
            assertNull("32x32 preflight must be skipped", matcher.match(preflightUrl))

            // 2. Normal 256x256 WMS GetMap MUST match exact epoch.
            val wmsUrl = "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi" +
                "?SERVICE=WMS&REQUEST=GetMap&BBOX=-105,40,-104,41&WIDTH=256&HEIGHT=256&TIME=$encodedIso"
            val wmsMatch = matcher.match(wmsUrl)
            assertNotNull("256x256 WMS GetMap must match", wmsMatch)
            assertEquals(epoch, wmsMatch!!.epochMillis)
            assertTrue(wmsMatch.tileKey.startsWith("wms:"))

            // 3. Decoded & encoded datetime= query param MUST match identically.
            val xyzRaw = "https://tiles.example.com/radar/$z/$x/$y.png?datetime=$iso"
            val xyzEnc = "https://tiles.example.com/radar/$z/$x/$y.png?datetime=$encodedIso"
            assertEquals(epoch, matcher.match(xyzRaw)?.epochMillis)
            assertEquals(epoch, matcher.match(xyzEnc)?.epochMillis)

            // 4. Compact 12-digit UTC token MUST match.
            val compactUrl = "https://tiles.example.com/archive/$compact/$z/$x/$y.png"
            assertEquals(epoch, matcher.match(compactUrl)?.epochMillis)
        }

        // 5. IEM relative offset tokens (-m05m .. -m50m)
        for (min in listOf(5, 10, 15, 25, 50)) {
            val padded = min.toString().padStart(2, '0')
            val url = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913-m${padded}m/6/12/24.png"
            assertEquals(latestEpoch - min * 60_000L, matcher.match(url)?.epochMillis)
        }
    }

    @Test
    fun diagnosticsAlertSanitizerStripsSecretsHandlesAtInPathAndBoundsAlerts() {
        // '@' in path/query must never confuse host extraction.
        assertEquals(
            "ogc.example.com",
            DiagnosticsAlertSanitizer.sanitizeHost("https://ogc.example.com/users/admin@evil.org/tiles?email=a@b.com")
        )
        assertEquals(
            "ogc.example.com:8443",
            DiagnosticsAlertSanitizer.sanitizeHost("https://user:secret@ogc.example.com:8443/path@x")
        )

        val secretParams = listOf("token", "auth_token", "client_secret", "x-api-key", "api_key", "session_id", "secret", "password")
        val schemes = listOf("Bearer", "Basic", "Digest", "Token")
        PropertyCheck.forAll(
            name = "DiagnosticsAlertSanitizer secret redaction & length cap",
            generator = { rng ->
                val secret = "TOK_${rng.nextSecretToken()}"
                val text = when (rng.nextInt(3)) {
                    0 -> "HTTP 401 ${schemes[rng.nextInt(schemes.size)]} $secret " + "x".repeat(rng.nextInt(0, 200))
                    1 -> "Failed https://user:$secret@ogc.example.com/tiles?${secretParams[rng.nextInt(secretParams.size)]}=$secret"
                    else -> "${secretParams[rng.nextInt(secretParams.size)]}=$secret timeout after 2500ms"
                }
                secret to text
            },
        ) { (secret, raw) ->
            val sanitized = DiagnosticsAlertSanitizer.sanitizeFailureMessage(raw)
            assertFalse("Secret leaked: $sanitized", sanitized.contains(secret))
            assertTrue("Message exceeded 140 chars: ${sanitized.length}", sanitized.length <= 140)
        }

        // Countdown ticks must not alter RateLimitCooldownAlert.dismissKey.
        val expiry = 1_700_000_000_000L
        val tick1 = RateLimitCooldownAlert("ogc.example.com", remainingSeconds = 42, expiresAtEpochMs = expiry)
        val tick2 = RateLimitCooldownAlert("OGC.EXAMPLE.COM", remainingSeconds = 1, expiresAtEpochMs = expiry)
        val negTick = RateLimitCooldownAlert("ogc.example.com", remainingSeconds = -5, expiresAtEpochMs = expiry)
        assertEquals(tick1.dismissKey, tick2.dismissKey)
        assertEquals(0, negTick.sanitizedRemainingSeconds)
        assertFalse(negTick.isActive)

        // Future failure timestamps must never emit negative relative ages.
        val failure = RecentFailureAlert("timeout", occurredAtEpochMs = 5_000L)
        assertEquals("Just now", failure.formatRelativeAge(nowEpochMs = 1_000L))
    }

    @Test
    fun networkTelemetryStoreEnforcesBoundsNonNegativeCountersAndReset() {
        assertTrue(runCatching { NetworkTelemetryStore(failureHistoryLimit = 0) }.isFailure)
        assertTrue(runCatching { NetworkTelemetryStore(failureHistoryLimit = -3) }.isFailure)

        val limit = 5
        val store = NetworkTelemetryStore(failureHistoryLimit = limit)
        PropertyCheck.forAll(
            name = "NetworkTelemetryStore bounds & non-negative counters",
            trials = 100,
            generator = { rng ->
                listOf(
                    rng.nextLong(-100L, 5_000L),
                    rng.nextLong(-100L, 100_000L),
                    rng.nextLong(-100L, 10_000L),
                    if (rng.nextBoolean()) 1L else 0L,
                )
            },
        ) { (latency, down, up, okFlag) ->
            store.recordRequest(
                latencyMs = latency,
                bytesDownloaded = down,
                bytesUploaded = up,
                success = okFlag == 1L,
                failureReason = "err",
            )
            val s = store.state.value
            assertTrue("Failure count exceeded limit: ${s.recentFailureCount}", s.recentFailureCount <= limit)
            assertTrue("Negative latency: ${s.lastLatencyMs}", s.lastLatencyMs >= 0L)
            assertTrue("Negative bytes downloaded: ${s.sessionBytesDownloaded}", s.sessionBytesDownloaded >= 0L)
            assertTrue("Negative bytes uploaded: ${s.sessionBytesUploaded}", s.sessionBytesUploaded >= 0L)
        }

        store.resetSessionStats()
        val after = store.state.value
        assertEquals(0, after.sessionRequests)
        assertEquals(0, after.recentFailureCount)
        assertEquals(0L, after.sessionBytesDownloaded)
        assertEquals(0L, after.sessionBytesUploaded)
        assertNull(after.lastFailure)
    }

    @Test
    fun layerCacheStatsHitRateAlwaysBoundedZeroToHundred() {
        PropertyCheck.forAll(
            name = "LayerCacheStats.hitRatePercent in 0..100",
            generator = { rng -> rng.nextInt(0, 10_000) to rng.nextInt(0, 10_000) },
        ) { (hits, misses) ->
            val stats = LayerCacheStats(
                layerId = "nexrad",
                layerName = "NEXRAD",
                cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                sessionHits = hits,
                sessionNetworkFetches = misses,
            )
            assertTrue("hitRatePercent out of range: ${stats.hitRatePercent}", stats.hitRatePercent in 0..100)
            if (hits + misses == 0) assertEquals(0, stats.hitRatePercent)
            if (hits > 0 && misses == 0) assertEquals(100, stats.hitRatePercent)
        }
    }

    @Test
    fun offlineRegionNameSanitizationIsIdempotentAndCapsLength() {
        PropertyCheck.forAll(
            name = "OfflineRegionNameHardening idempotence & length cap",
            generator = { rng ->
                val pad = " ".repeat(rng.nextInt(0, 10))
                pad + rng.nextAlphaNum(0, 150) + pad
            },
        ) { raw ->
            val sanitized = sanitizeRegionNameInput(raw)
            assertTrue(sanitized.length <= MAX_OFFLINE_REGION_NAME_LENGTH)
            assertEquals(sanitized, sanitizeRegionNameInput(sanitized))

            val saved = normalizeRegionNameForSave(raw)
            assertTrue(saved.length <= MAX_OFFLINE_REGION_NAME_LENGTH)
            assertEquals(saved, saved.trim())
            assertEquals(saved, normalizeRegionNameForSave(saved))
        }
    }

    @Test
    fun safeRedirectInterceptorAlwaysBlocksRedirectsToLocalOrMappedIpv6Targets() {
        val blockedTargets = listOf(
            "http://127.0.0.1/secret",
            "https://10.0.0.5/secret",
            "https://172.16.0.1/secret",
            "https://192.168.1.1/secret",
            "https://100.64.0.1/secret",
            "https://169.254.169.254/latest/meta-data/",
            "https://[::1]/secret",
            "https://[fc00::1]/secret",
            "https://[::ffff:127.0.0.1]/secret",
            "https://[::ffff:c0a8:0101]/secret",
            "https://nas.local/secret",
        )
        for (location in blockedTargets) {
            val client = OkHttpClient.Builder()
                .addInterceptor(SafeRedirectAndSizeInterceptor())
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", location)
                        .body("".toResponseBody(null))
                        .build()
                }
                .build()
            val call = client.newCall(Request.Builder().url("https://public.example.com/tiles").build())
            val outcome = runCatching { call.execute().close() }
            assertTrue(
                "Redirect to $location must be blocked with IOException",
                outcome.exceptionOrNull() is IOException
            )
        }
    }

    @Test
    fun mapLibreEffectiveOpacityAlwaysFiniteAndPreloadsHiddenFrames() {
        assertTrue(
            "Hidden frames must use tiny non-zero preload opacity",
            SlidingRasterFramePool.mapLibreEffectiveOpacity(0f) > 0f &&
                SlidingRasterFramePool.mapLibreEffectiveOpacity(0f) < 0.01f
        )
        PropertyCheck.forAll(
            name = "SlidingRasterFramePool.mapLibreEffectiveOpacity bounds",
            generator = { rng -> rng.nextDouble(-1.0, 2.0).toFloat() },
        ) { raw ->
            val effective = SlidingRasterFramePool.mapLibreEffectiveOpacity(raw)
            assertTrue("Effective opacity must be finite: $effective", effective.isFinite())
            assertTrue("Effective opacity must be in (0, 1]: $effective", effective in 0.0f..1.0f && effective > 0f)
        }
    }

    private fun compareTuples(a: List<Int>, b: List<Int>): Int {
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val ai = a.getOrElse(i) { 0 }
            val bi = b.getOrElse(i) { 0 }
            if (ai != bi) return ai.compareTo(bi)
        }
        return 0
    }
}
