package com.geoauto.app.testing

import com.geoauto.app.data.EdrResult
import com.geoauto.app.data.GnssProfile
import com.geoauto.app.data.IdentifyState
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.LocationState
import com.geoauto.app.location.HeadingFusionState
import com.geoauto.app.location.HeadingMode
import com.geoauto.app.offline.OfflineDownloadScheduler
import com.geoauto.app.offline.OfflineRegionPhase
import com.geoauto.app.offline.OfflineRegionSummary
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.temporal.PlaybackPhase
import com.geoauto.app.temporal.PlaybackState
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.testing.PropertyCheck.nextAlphaNum
import com.geoauto.app.testing.PropertyCheck.nextNonFiniteOrWeirdFloat
import com.geoauto.app.ui.FtuePreferencesStorage
import com.geoauto.app.ui.FtueStep
import com.geoauto.app.ui.GeoSweepFtueGate
import com.geoauto.app.ui.NotificationPrompt
import com.geoauto.app.ui.diagnostics.DiagnosticsBackoffStatus
import com.geoauto.app.ui.diagnostics.DiagnosticsCatalogStatus
import com.geoauto.app.ui.diagnostics.DiagnosticsNetworkStatus
import com.geoauto.app.ui.diagnostics.DiagnosticsUiState
import com.geoauto.app.widget.WidgetFeedMode
import com.geoauto.app.widget.WidgetSnapshotRenderer
import com.geoauto.app.widget.resolveStatusPillVisuals
import okhttp3.MediaType.Companion.toMediaType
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
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Deterministic, mock-free property-based tests for the state-machine, concurrency,
 * retry-gate, and temporal alignment bug classes fixed since `a7499aa`.
 */
class StateMachineAndSyncPropertyTest {

    private class InMemoryFtueStorage(initialAccepted: Boolean = false) : FtuePreferencesStorage {
        private val map = mutableMapOf<String, Boolean>(
            GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE to initialAccepted
        )
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = map[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) {
            map[key] = value
        }
    }

    private sealed interface FtueEvent {
        data class Sync(val hasLocation: Boolean, val autoHandoff: Boolean) : FtueEvent
        data class AcceptSafety(val hasLocation: Boolean) : FtueEvent
        data class AutoHandoff(val hasLocation: Boolean) : FtueEvent
        data object ConfirmLocationRationale : FtueEvent
        data object DismissLocationRationale : FtueEvent
        data class PermissionResult(val granted: Boolean, val showRationale: Boolean) : FtueEvent
        data class TapEnableGps(val hasLocation: Boolean) : FtueEvent
        data class StartForegroundTracking(val needsNotificationPermission: Boolean) : FtueEvent
        data object ConfirmNotificationRationale : FtueEvent
        data object DismissNotificationRationale : FtueEvent
    }

    @Test
    fun geoSweepFtueGateEnforcesSafetyBarrierAndNoOverlapAcrossArbitraryEventStreams() {
        PropertyCheck.forAll(
            name = "GeoSweepFtueGate safety barrier & no modal overlap",
            trials = 200,
            generator = { rng ->
                val initialAccepted = rng.nextBoolean()
                val events = List(rng.nextInt(5, 35)) {
                    when (rng.nextInt(10)) {
                        0 -> FtueEvent.Sync(rng.nextBoolean(), rng.nextBoolean())
                        1 -> FtueEvent.AcceptSafety(rng.nextBoolean())
                        2 -> FtueEvent.AutoHandoff(rng.nextBoolean())
                        3 -> FtueEvent.ConfirmLocationRationale
                        4 -> FtueEvent.DismissLocationRationale
                        5 -> FtueEvent.PermissionResult(rng.nextBoolean(), rng.nextBoolean())
                        6 -> FtueEvent.TapEnableGps(rng.nextBoolean())
                        7 -> FtueEvent.StartForegroundTracking(rng.nextBoolean())
                        8 -> FtueEvent.ConfirmNotificationRationale
                        else -> FtueEvent.DismissNotificationRationale
                    }
                }
                initialAccepted to events
            },
        ) { (initialAccepted, events) ->
            val storage = InMemoryFtueStorage(initialAccepted)
            val gate = GeoSweepFtueGate(storage)

            for (event in events) {
                val before = gate.state.value
                val acceptedBefore = gate.hasAcceptedSafetyNotice()

                when (event) {
                    is FtueEvent.Sync -> gate.syncInitialState(event.hasLocation, event.autoHandoff)
                    is FtueEvent.AcceptSafety -> gate.onSafetyAccepted(event.hasLocation)
                    is FtueEvent.AutoHandoff -> gate.onAutoSetupHandoff(event.hasLocation)
                    FtueEvent.ConfirmLocationRationale -> gate.onLocationRationaleConfirmed()
                    FtueEvent.DismissLocationRationale -> gate.onLocationRationaleDismissed()
                    is FtueEvent.PermissionResult -> gate.onLocationPermissionResult(event.granted, event.showRationale)
                    is FtueEvent.TapEnableGps -> gate.onEnableGpsTapped(event.hasLocation)
                    is FtueEvent.StartForegroundTracking -> {
                        val canStartImmediately = gate.onStartForegroundTrackingRequested(event.needsNotificationPermission)
                        assertEquals(!event.needsNotificationPermission, canStartImmediately)
                        if (!event.needsNotificationPermission) {
                            assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
                        }
                    }
                    FtueEvent.ConfirmNotificationRationale -> gate.onNotificationRationaleConfirmed()
                    FtueEvent.DismissNotificationRationale -> gate.onNotificationRationaleDismissed()
                }

                val after = gate.state.value
                assertEquals(
                    "hasAcceptedSafetyNotice must match step",
                    after.step !is FtueStep.AwaitingSafetyNotice,
                    after.hasAcceptedSafetyNotice,
                )
                if (!acceptedBefore && event !is FtueEvent.AcceptSafety) {
                    assertEquals("Cannot bypass safety notice via $event (before=$before)", FtueStep.AwaitingSafetyNotice, after.step)
                    assertEquals(NotificationPrompt.IDLE, after.notificationPrompt)
                }
                if (after.notificationPrompt == NotificationPrompt.SHOWING_RATIONALE &&
                    before.notificationPrompt != NotificationPrompt.SHOWING_RATIONALE
                ) {
                    assertFalse(
                        "Cannot open notification rationale over ${after.step}",
                        after.step is FtueStep.AwaitingSafetyNotice ||
                            after.step is FtueStep.LocationRationale ||
                            after.step is FtueStep.RequestingLocationPermission,
                    )
                }
            }
        }
    }

    private fun clientWith(
        interceptor: FairUseBackoffInterceptor,
        handler: (Request) -> Response,
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(interceptor)
        .addInterceptor { chain -> handler(chain.request()) }
        .build()

    private fun executeGet(client: OkHttpClient, url: String): Response =
        client.newCall(Request.Builder().url(url).build()).execute()

    private fun stubResponse(request: Request, code: Int, retryAfterSec: Int? = null): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("status $code")
            .body("".toResponseBody("text/plain".toMediaType()))
        if (retryAfterSec != null) {
            builder.header("Retry-After", retryAfterSec.toString())
        }
        return builder.build()
    }

    @Test
    fun fairUseBackoffHalfOpenGateAllowsSingleProbeAndNeverWedges() {
        PropertyCheck.forAll(
            name = "FairUseBackoffInterceptor half-open gate single probe & release",
            trials = 50,
            generator = { rng ->
                val retryAfterSec = rng.nextInt(1, 30)
                val probeOutcome = rng.nextInt(4) // 0=200, 1=429, 2=503, 3=IOException
                val waiters = rng.nextInt(2, 6)
                val host = "${rng.nextAlphaNum(3, 10).lowercase()}.example.com"
                listOf(retryAfterSec, probeOutcome, waiters) to "https://$host/tiles/0/0/0.png"
            },
        ) { (params, url) ->
            val (retryAfterSec, probeOutcome, waiters) = params
            val nowMs = AtomicLong(1_000L)
            val interceptor = FairUseBackoffInterceptor(
                clockEpochMs = { nowMs.get() },
                clockElapsedMs = { nowMs.get() },
            )

            // Trigger cooldown via 429 Retry-After.
            executeGet(clientWith(interceptor) { req -> stubResponse(req, 429, retryAfterSec) }, url).close()

            // Advance past cooldown so next caller enters half-open probe.
            nowMs.addAndGet((retryAfterSec + 5L) * 1_000L)

            val probeEntered = CountDownLatch(1)
            val releaseProbe = CountDownLatch(1)
            val proceededCount = AtomicInteger(0)
            val failedFastCount = AtomicInteger(0)

            val probeClient = clientWith(interceptor) { req ->
                proceededCount.incrementAndGet()
                probeEntered.countDown()
                releaseProbe.await(2, TimeUnit.SECONDS)
                when (probeOutcome) {
                    0 -> stubResponse(req, 200)
                    1 -> stubResponse(req, 429, 5)
                    2 -> stubResponse(req, 503, 5)
                    else -> throw IOException("simulated failure")
                }
            }
            val probeThread = thread {
                try {
                    executeGet(probeClient, url).close()
                } catch (_: IOException) {
                    // Expected when probeOutcome == 3
                }
            }

            assertTrue("Probe thread must enter interceptor", probeEntered.await(2, TimeUnit.SECONDS))

            // Concurrent callers while probe is in flight must never stampede.
            val waiterClient = clientWith(interceptor) { req ->
                proceededCount.incrementAndGet()
                stubResponse(req, 200)
            }
            val threads = List(waiters) {
                thread {
                    val resp = executeGet(waiterClient, url)
                    if (resp.code == 429 || resp.code == 503) failedFastCount.incrementAndGet()
                    resp.close()
                }
            }
            threads.forEach { it.join(2_000) }
            assertEquals("Only one half-open probe may proceed", 1, proceededCount.get())
            assertEquals("All concurrent waiters must fail fast", waiters, failedFastCount.get())

            releaseProbe.countDown()
            probeThread.join(2_000)

            // Gate must always be released after probe completes or throws.
            nowMs.addAndGet(60_000L)
            val followUp = executeGet(clientWith(interceptor) { req -> stubResponse(req, 200) }, url)
            assertEquals("Host must never stay wedged after probe outcome=$probeOutcome", 200, followUp.code)
            followUp.close()
        }
    }

    @Test
    fun offlineDownloadSchedulerGenerationsPreventStaleStopFromSuperseding() {
        PropertyCheck.forAll(
            name = "OfflineDownloadScheduler generation monotonicity & cancellation",
            trials = 150,
            generator = { rng ->
                val regionId = rng.nextLong(1L, 1_000_000L)
                val ops = List(rng.nextInt(3, 20)) { rng.nextInt(3) } // 0=schedule, 1=markCancelled, 2=consumeCancelled
                regionId to ops
            },
        ) { (regionId, ops) ->
            val jobId = OfflineDownloadScheduler.jobIdForRegion(regionId)
            assertTrue(jobId in OfflineDownloadScheduler.JOB_ID_BASE..(OfflineDownloadScheduler.JOB_ID_BASE + 0x000FFFFF))
            assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(jobId, null))

            var prevGen = OfflineDownloadScheduler.currentGeneration(jobId)
            var staleGen: Long? = null
            for (op in ops) {
                when (op) {
                    0 -> {
                        val nextGen = OfflineDownloadScheduler.recordScheduled(jobId)
                        assertTrue("Generation must strictly increase", nextGen > prevGen)
                        assertFalse("recordScheduled must clear cancelled state", OfflineDownloadScheduler.isCancelled(jobId))
                        if (staleGen != null) {
                            assertTrue(
                                "Older generation must be superseded after reschedule",
                                OfflineDownloadScheduler.isGenerationSuperseded(jobId, staleGen),
                            )
                        }
                        assertFalse(OfflineDownloadScheduler.isGenerationSuperseded(jobId, nextGen))
                        staleGen = prevGen
                        prevGen = nextGen
                    }
                    1 -> {
                        OfflineDownloadScheduler.markCancelled(jobId)
                        assertTrue(OfflineDownloadScheduler.isCancelled(jobId))
                    }
                    else -> {
                        OfflineDownloadScheduler.consumeCancelled(jobId)
                        assertFalse(OfflineDownloadScheduler.isCancelled(jobId))
                    }
                }
            }
        }
    }

    @Test
    fun offlineRegionSummaryPhasePreventsInvalidFlagCombinations() {
        PropertyCheck.forAll(
            name = "OfflineRegionSummary sealed phase invariants",
            generator = { rng ->
                val phase = when (rng.nextInt(4)) {
                    0 -> OfflineRegionPhase.Idle
                    1 -> OfflineRegionPhase.Downloading(if (rng.nextBoolean()) null else rng.nextAlphaNum(3, 20))
                    2 -> OfflineRegionPhase.Complete
                    else -> OfflineRegionPhase.Failed(rng.nextAlphaNum(3, 20))
                }
                val completed = rng.nextLong(-10L, 1_000L)
                val required = rng.nextLong(-10L, 1_000L)
                OfflineRegionSummary(
                    id = rng.nextLong(1L, 10_000L),
                    name = rng.nextAlphaNum(1, 16),
                    completedResources = completed,
                    requiredResources = required,
                    phase = phase,
                )
            },
        ) { summary ->
            assertFalse("Cannot be both complete and active", summary.isComplete && summary.isActive)
            assertTrue("progress must be finite in [0,1]", summary.progress.isFinite() && summary.progress in 0f..1f)
            when (val p = summary.phase) {
                OfflineRegionPhase.Idle -> {
                    assertFalse(summary.isComplete)
                    assertFalse(summary.isActive)
                    assertNull(summary.error)
                }
                OfflineRegionPhase.Complete -> {
                    assertTrue(summary.isComplete)
                    assertFalse(summary.isActive)
                    assertNull(summary.error)
                }
                is OfflineRegionPhase.Downloading -> {
                    assertFalse(summary.isComplete)
                    assertTrue(summary.isActive)
                    assertEquals(p.lastError, summary.error)
                }
                is OfflineRegionPhase.Failed -> {
                    assertFalse(summary.isComplete)
                    assertFalse(summary.isActive)
                    assertEquals(p.error, summary.error)
                }
            }
        }
    }

    @Test
    fun diagnosticsUiStateSealedStatusPreventsContradictoryFlags() {
        PropertyCheck.forAll(
            name = "DiagnosticsUiState sealed status parity",
            generator = { rng ->
                val network = if (rng.nextBoolean()) {
                    DiagnosticsNetworkStatus.Offline
                } else {
                    DiagnosticsNetworkStatus.Connected(
                        transportLabel = if (rng.nextBoolean()) "Wi-Fi" else "Cellular",
                        isUnmetered = rng.nextBoolean(),
                        latencyMs = if (rng.nextBoolean()) null else rng.nextInt(1, 5000),
                    )
                }
                val catalog = if (rng.nextBoolean()) {
                    DiagnosticsCatalogStatus.Bundled("bundled-${rng.nextInt(1, 5)}")
                } else {
                    DiagnosticsCatalogStatus.RemoteVerified("v${rng.nextInt(1, 5)}.0")
                }
                val backoff = if (rng.nextBoolean()) {
                    DiagnosticsBackoffStatus.Clear
                } else {
                    val host = "${rng.nextAlphaNum(3, 8).lowercase()}.example.com"
                    DiagnosticsBackoffStatus.Active(
                        statusLabel = "Cooldown",
                        host = host,
                        activeHosts = listOf(host),
                    )
                }
                DiagnosticsUiState(networkStatus = network, catalogStatus = catalog, backoffStatus = backoff)
            },
        ) { state ->
            when (val net = state.networkStatus) {
                DiagnosticsNetworkStatus.Offline -> {
                    assertTrue(state.isOffline)
                    assertFalse(state.isUnmetered)
                    assertNull(state.latencyMs)
                    assertEquals("Offline", state.transportLabel)
                }
                is DiagnosticsNetworkStatus.Connected -> {
                    assertFalse(state.isOffline)
                    assertEquals(net.isUnmetered, state.isUnmetered)
                    assertEquals(net.latencyMs, state.latencyMs)
                    assertEquals(net.transportLabel, state.transportLabel)
                }
            }
            assertEquals(state.catalogStatus is DiagnosticsCatalogStatus.RemoteVerified, state.catalogVerified)
            assertEquals(state.catalogStatus.version, state.catalogVersion)
            when (state.backoffStatus) {
                DiagnosticsBackoffStatus.Clear -> {
                    assertFalse(state.isBackoffActive)
                    assertNull(state.backoffHost)
                    assertTrue(state.activeBackoffHosts.isEmpty())
                    assertTrue(state.activeCooldownAlerts.isEmpty())
                    assertEquals("Clear", state.backoffStatusLabel)
                }
                is DiagnosticsBackoffStatus.Active -> assertTrue(state.isBackoffActive)
            }
        }
    }

    @Test
    fun headingFusionStateHandlesArbitraryMotionAndNonFiniteSensors() {
        PropertyCheck.forAll(
            name = "HeadingFusionState motion mode & finite heading invariants",
            trials = 200,
            generator = { rng ->
                val steps = rng.nextInt(5, 30)
                val modes = HeadingMode.entries
                List(steps) { idx ->
                    val mode = modes[rng.nextInt(modes.size)]
                    val hasBearing = rng.nextBoolean()
                    val hasSpeed = rng.nextBoolean()
                    val speed = rng.nextNonFiniteOrWeirdFloat()
                    val bearing = rng.nextNonFiniteOrWeirdFloat()
                    val compass = rng.nextNonFiniteOrWeirdFloat()
                    val reliable = rng.nextBoolean()
                    val dtMs = rng.nextLong(0L, 15_000L)
                    arrayOf<Any>(idx, mode, hasBearing, hasSpeed, speed, bearing, compass, reliable, dtMs)
                }
            },
        ) { events ->
            val state = HeadingFusionState()
            var nowMs = 10_000L
            for (ev in events) {
                val mode = ev[1] as HeadingMode
                val hasBearing = ev[2] as Boolean
                val hasSpeed = ev[3] as Boolean
                val speed = ev[4] as Float
                val bearing = ev[5] as Float
                val compass = ev[6] as Float
                val reliable = ev[7] as Boolean
                nowMs += ev[8] as Long

                state.setMode(mode)
                state.onLocationUpdate(hasBearing, hasSpeed, speed, bearing, mode, nowMs)
                state.onCompassAccuracyChanged(reliable)
                if (state.shouldProcessCompass(mode, nowMs)) {
                    state.onCompassHeading(compass)
                }
                if (mode == HeadingMode.GPS_ONLY) {
                    assertFalse("GPS_ONLY must never process compass", state.shouldProcessCompass(mode, nowMs))
                }
                val reading = state.heading.value
                assertTrue(
                    "Heading must stay finite in [0,360): ${reading.trueHeadingDegrees}",
                    reading.trueHeadingDegrees.isFinite() && reading.trueHeadingDegrees in 0f..<360f,
                )
            }
        }
    }

    @Test
    fun widgetStatusTimestampPrecedenceAndTenMinuteStaleAlignment() {
        val clock = SimpleDateFormat("HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        PropertyCheck.forAll(
            name = "Widget status timestamp precedence & 10-min STALE alignment",
            trials = 250,
            generator = { rng ->
                val deviceNowMs = 1_700_000_000_000L + rng.nextLong(0L, 86_400_000L)
                val serverOffsetMs = rng.nextLong(-120_000L, 120_000L)
                val ageMs = rng.nextLong(0L, 1_800_000L)
                val previousMs = if (rng.nextBoolean()) 0L else deviceNowMs - ageMs
                val tileInstant = if (rng.nextBoolean()) null else Instant.ofEpochMilli(deviceNowMs + serverOffsetMs - ageMs)
                val radarUnavailable = rng.nextBoolean()
                val feedMode = WidgetFeedMode.entries[rng.nextInt(WidgetFeedMode.entries.size)]
                val offlineCached = rng.nextBoolean()
                val isFetching = rng.nextBoolean()
                arrayOf<Any?>(radarUnavailable, previousMs, tileInstant, serverOffsetMs, deviceNowMs, feedMode, offlineCached, isFetching)
            },
        ) { args ->
            val radarUnavailable = args[0] as Boolean
            val previousMs = args[1] as Long
            val tileInstant = args[2] as Instant?
            val serverOffsetMs = args[3] as Long
            val deviceNowMs = args[4] as Long
            val feedMode = args[5] as WidgetFeedMode
            val offlineCached = args[6] as Boolean
            val isFetching = args[7] as Boolean

            val resolved = WidgetSnapshotRenderer.resolveStatusTimestampMs(
                radarUnavailable = radarUnavailable,
                previousUpdatedMs = previousMs,
                tileTimestamp = tileInstant,
                serverClockOffsetMs = serverOffsetMs,
                deviceNowMs = deviceNowMs,
            )
            when {
                radarUnavailable -> assertEquals(previousMs.takeIf { it > 0L }, resolved)
                tileInstant != null -> assertEquals(tileInstant.toEpochMilli(), resolved)
                else -> assertEquals(deviceNowMs + serverOffsetMs, resolved)
            }

            val ts = resolved ?: 0L
            val (_, _, label) = resolveStatusPillVisuals(
                feedMode = feedMode,
                offlineCached = offlineCached,
                isFetchingSingleFrame = isFetching,
                lastUpdatedMs = ts,
                clock = clock,
                deviceNowMs = deviceNowMs,
                serverClockOffsetMs = serverOffsetMs,
            )
            if (isFetching) {
                assertEquals("LOADING...", label)
            } else if (feedMode == WidgetFeedMode.LIVE && !offlineCached && ts > 0L) {
                val isStale = StaleDataPolicy.isStale(
                    dataTimestamp = Instant.ofEpochMilli(ts),
                    deviceNow = Instant.ofEpochMilli(deviceNowMs),
                    serverClockOffsetMs = serverOffsetMs,
                )
                if (isStale) {
                    assertTrue("Stale LIVE widget must not display LIVE: $label", label.startsWith("STALE"))
                } else {
                    assertTrue("Fresh LIVE widget must display LIVE: $label", label.startsWith("LIVE"))
                }
            }
        }
    }

    @Test
    fun playbackStateSealedPhaseMaintainsDerivedFlagsAndBoundedProgress() {
        PropertyCheck.forAll(
            name = "PlaybackState sealed phase & index bounds",
            generator = { rng ->
                val phase = when (rng.nextInt(5)) {
                    0 -> PlaybackPhase.Empty
                    1 -> PlaybackPhase.Paused
                    2 -> PlaybackPhase.Seeking
                    3 -> PlaybackPhase.Playing
                    else -> PlaybackPhase.Buffering
                }
                val count = rng.nextInt(0, 74)
                val base = Instant.ofEpochMilli(1_700_000_000_000L)
                val timestamps = List(count) { i -> base.plusSeconds(i * 300L) }
                val index = rng.nextInt(-5, count + 5)
                val loaded = rng.nextInt(0, count + 1)
                PlaybackState(
                    phase = phase,
                    currentFrameIndex = index,
                    timestamps = timestamps,
                    framesLoaded = loaded,
                    totalFrames = count,
                )
            },
        ) { state ->
            when (state.phase) {
                PlaybackPhase.Empty, PlaybackPhase.Paused -> {
                    assertFalse(state.isPlaying)
                    assertFalse(state.isBuffering)
                }
                PlaybackPhase.Playing -> {
                    assertTrue(state.isPlaying)
                    assertFalse(state.isBuffering)
                }
                PlaybackPhase.Seeking -> {
                    assertFalse(state.isPlaying)
                    assertTrue(state.isBuffering)
                }
                PlaybackPhase.Buffering -> {
                    assertTrue(state.isPlaying)
                    assertTrue(state.isBuffering)
                }
            }
            assertTrue(state.loadProgress.isFinite())
            if (state.totalFrames == 0) {
                assertEquals(0f, state.loadProgress, 0f)
            } else {
                assertTrue(state.loadProgress in 0f..1f)
            }
            if (state.currentFrameIndex !in state.timestamps.indices) {
                assertNull(state.currentTimestamp)
            } else {
                assertNotNull(state.currentTimestamp)
            }
        }
    }

    @Test
    fun liveGeoStateSealedLocationAndIdentifyPreventStaleFlags() {
        PropertyCheck.forAll(
            name = "LiveGeoState sealed LocationState & IdentifyState invariants",
            generator = { rng ->
                val lat = rng.nextDouble(-90.0, 90.0)
                val lon = rng.nextDouble(-180.0, 180.0)
                val bearing = rng.nextDouble(0.0, 360.0).toFloat()
                val speed = rng.nextDouble(0.0, 50.0).toFloat()
                val ts = rng.nextLong(1L, 2_000_000_000_000L)
                val loc = when (rng.nextInt(4)) {
                    0 -> LocationState.Fallback(lat, lon)
                    1 -> LocationState.Cached(lat, lon)
                    2 -> LocationState.Live(lat, lon, bearing, speed, ts, GnssProfile.entries[rng.nextInt(GnssProfile.entries.size)])
                    else -> LocationState.Stale(lat, lon, bearing, speed, ts)
                }
                val reqId = rng.nextLong(1L, 10_000L)
                val attr = if (rng.nextBoolean()) null else rng.nextAlphaNum(3, 12)
                val summary = rng.nextAlphaNum(1, 20)
                val id = when (rng.nextInt(6)) {
                    0 -> IdentifyState.Idle(summary)
                    1 -> IdentifyState.Loading(reqId, attr, summary)
                    2 -> IdentifyState.Succeeded(reqId, attr, summary, null, EdrResult.Success(summary, null, "{}"))
                    3 -> IdentifyState.RateLimited(reqId, attr, summary, EdrResult.RateLimited(5L, "429"))
                    4 -> IdentifyState.Failed(reqId, attr, summary, if (rng.nextBoolean()) null else EdrResult.UpstreamError(500, "err", retryable = true))
                    else -> IdentifyState.Offline(reqId, attr, summary, EdrResult.Offline("offline"))
                }
                LiveGeoState(location = loc, identify = id)
            },
        ) { state ->
            when (val loc = state.location) {
                is LocationState.Fallback -> {
                    assertFalse(state.hasGpsFix)
                    assertFalse(state.hasCachedLocation)
                    assertFalse(state.locationStale)
                    assertEquals(0L, state.lastFixTimestampMs)
                    assertEquals(0f, state.bearing, 0f)
                    assertEquals(0f, state.speedMps, 0f)
                }
                is LocationState.Cached -> {
                    assertFalse(state.hasGpsFix)
                    assertTrue(state.hasCachedLocation)
                    assertFalse(state.locationStale)
                    assertEquals(0L, state.lastFixTimestampMs)
                    assertEquals(0f, state.bearing, 0f)
                    assertEquals(0f, state.speedMps, 0f)
                }
                is LocationState.Live -> {
                    assertTrue(state.hasGpsFix)
                    assertTrue(state.hasCachedLocation)
                    assertFalse(state.locationStale)
                    assertEquals(loc.fixTimestampMs, state.lastFixTimestampMs)
                    assertEquals(loc.gnssProfile, state.gnssProfile)
                }
                is LocationState.Stale -> {
                    assertTrue(state.hasGpsFix)
                    assertTrue(state.hasCachedLocation)
                    assertTrue(state.locationStale)
                    assertEquals(loc.lastFixTimestampMs, state.lastFixTimestampMs)
                }
            }
            assertEquals(state.identify is IdentifyState.Loading, state.isIdentifying)
            if (state.identify !is IdentifyState.Succeeded) {
                assertNull(state.lastIdentifyCoverage)
            }
            when (state.identify) {
                is IdentifyState.Idle,
                is IdentifyState.Loading -> assertNull(state.lastEdrResult)
                is IdentifyState.Succeeded,
                is IdentifyState.RateLimited,
                is IdentifyState.Offline -> assertNotNull(state.lastEdrResult)
                is IdentifyState.Failed -> Unit
            }
        }
    }
}
