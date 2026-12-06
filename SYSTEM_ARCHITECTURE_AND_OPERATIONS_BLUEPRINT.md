# GeoSweep — System Architecture, Resilience, & Operations Blueprint

Production Engineering Architecture, Edge Infrastructure, and Operational Guardrails for Android Mobile, Android Auto, and AppWidget Surfaces.

# Executive Architectural Summary

GeoSweep is an open-spec, zero-tracking, multi-surface geospatial intelligence and radar visualization platform built for Android (Mobile, Foldables, Large Screens, Glance Widgets, and Android Auto). The platform consumes OGC API - Features, OGC API - Tiles, CoverageJSON, and WMS/XYZ endpoints across public agencies, research institutions, and community pygeoapi nodes.

This document defines the production engineering principles, strict concurrency guarantees, hardware resilience policies, and release controls mandated across all sub-systems.

# 1. Master Structural Pillars Overview

| Pillar | Domain | Why It Matters | Primary Owner | Key Gotchas & Mitigations |
| --- | --- | --- | --- | --- |
| Pillar 1: Modular Topology |  | Enforces strict compile boundaries, isolates renderer runtimes, and prevents transitive dependency sprawl. | Principal Android Architect | MapLibre/CarApp leaks into domain; circular dependencies; R8 reflection stripping. Enforce pure Kotlin domain and ABI guards. |
| Pillar 2: Multi-Surface State |  | Unifies Phone, Android Auto, and Glance widgets onto a single immutable state engine without divergent cache bugs. | Mobile Core Team Lead | Live stream frame updates overriding scrubbed temporal positions; multi-surface duplicate requests. Enforce single-source StateFlow contracts. |
| Pillar 3: Catalog Governance |  | Decouples app client releases from remote provider API modifications and deprecations without telemetry tracking. | Infrastructure / API Lead | Silent upstream URL breakage; stale offline bootstraps. Enforce ETag caching, strict schema validation, and bundled fallback. |
| Pillar 4: Fair-Use & Rate Limits |  | Prevents public infrastructure IP blacklisting across NOAA, IEM, and community hosts. | Network / Edge Engineer | OkHttp User-Agent blocking; 429 throttling spikes. Enforce identifiable User-Agent, domain concurrency pools, and Retry-After backoff. |
| Pillar 5: Cache Tier Isolation |  | Protects mission-critical vector offline basemaps from eviction during high-frequency radar raster playback loops. | Storage / System Engineer | Disk-full crashes (ENOSPC); high-churn radar purging vector tiles. Partition SQLite/MBTiles from disk caches; enforce pre-flight free-space quotas. |
| Pillar 6: Coordinate Guardrails |  | Eliminates silent rendering inversion, projection offsets, and datetime anomalies across international boundaries. | Geodesic / Math Specialist | Axis swapping (lon/lat vs lat/lon); tile scheme inversion ({z}/{y}/{x} vs {z}/{x}/{y}); DST temporal loop collapse. Standardize on UTC and CRS84. |
| Pillar 7: Thermal & Wake Policy |  | Prevents dashboard mounting overheating, thermal frame throttling, and Play Vitals wake-lock battery flags. | Performance Engineer | Vehicle windshield thermal soaking; unconstrained redraw loops. Throttle GPS by velocity, lock redraws to frame arrival, and constrain WorkManager. |
| Pillar 8: Automotive Lifecycle |  | Ensures regulatory driver distraction safety compliance and crash-free projection transitions on Android Auto. | Automotive Lead | Premature NavigationManager invocation killing active navigation; projection reconnect crashes. Decouple routing flags and isolate Screen lifecycles. |
| Pillar 9: OEM Fragmentation |  | Ensures survival against aggressive OEM battery daemons and varying foldable screen folding postures. | Client QA / Platform Lead | Samsung One UI deep sleeping Glance workers; gesture navigation conflict on edge panning. Apply foreground promotions and WindowMetrics reactive layouts. |
| Pillar 10: Keystore & Privacy |  | Protects private community API tokens and preserves zero-tracker anonymity guarantees across all transports. | Security & Compliance Officer | Accidental token leakage into crash dumps or diagnostics; plaintext backups. Enforce Android Keystore, EncryptedSharedPreferences, and stripped logs. |
| Pillar 11: Local Observability |  | Triages field failures without telemetry SDKs, external trackers, or GDPR/CCPA compliance liabilities. | Site Reliability Engineer | Inability to reproduce edge bugs without live analytics. Rely strictly on Play Console Vitals and local, user-sanitized diagnostic summaries. |
| Pillar 12: A11y & Visual Safety |  | Guarantees critical weather visibility for color-impaired operators and prevents UI truncation under large OS fonts. | Design Systems Lead | Red-green colorblindness on standard radar reflectivity; broken HUD layouts at 1.5x font scale. Implement Color Universal Design and scalable Compose layouts. |
| Pillar 13: Deterministic CI |  | Guarantees build repeatability, prevents flaky regression pipelines, and verifies edge-case protocol handling. | Build & Release Engineer | Remote server flakiness failing CI runs; cross-device visual drift. Enforce 100% offline MockWebServer suites and Robor электри Compose screenshot tests. |
| Pillar 14: Release Governance |  | Safeguards application signing keys, integrity attestations, and post-shrink symbolication pipelines. | Release Manager | App hijacking; un-symbolicated production crash stacks in Google Play. Enforce hardware security modules, protected signing keys, and R8 artifact storage. |
| Pillar 15: Preset Ecosystem |  | Enables distributed community curation of spatial data feeds without introducing systemic security or load risks. | Community Ecosystem Lead | Malformed user presets causing boot loops; distributed DoS on niche pygeoapi instances. Enforce schema migrations, URI sandboxing, and request pacing. |

# 2. In-Depth Structural Pillars & Operational Specifications

## Pillar 1: Modular Codebase & Package Topology

### Importance

GeoSweep avoids monolithic codebase anti-patterns by enforcing architectural layer separation. The Android Auto runtime environment enforces strict memory constraints, and headless unit tests must execute in standard JVM instances without mocking Android SDK graphics bindings. Separating spatial computation from UI and hardware drivers guarantees sustained development velocity and high unit-test coverage.

### Implementation Pattern

The system is partitioned into explicit Gradle modules governed by ABI visibility boundaries:

- :app — Aggregates dependencies, provides Hilt/Dagger dependency injection roots, and configures build variants.

- :core-ogc — Pure Kotlin module containing OGC API - Features, OGC API - Tiles, WMS, and CoverageJSON parsers. Zero Android dependencies.

- :core-location — Android-dependent hardware abstraction handling Google Play Services fused location, Android Open Source Project (AOSP) GNSS location providers, dead reckoning filters, and NMEA log parsers.

- :core-database — Room database, SQLCipher integration, MBTiles driver, and cache tier metadata stores.

- :feature-map — MapLibre Native SDK integration, custom Metal/Vulkan/OpenGL shaders, spatial UI HUD overlays, and temporal scrubber controls.

- :feature-auto — Android Auto Car App Library Screens, CarAppService, and driving-state templates.

- :feature-widget — Jetpack Glance AppWidget receivers, state workers, and Glance composables.

+-----------------------------------------------------------+

|                          :app                             |

+-----------------------------+-----------------------------+

|

+----------------------+----------------------+

|                                             |

v                                             v

+--------------+                             +---------------+

| :feature-map |                             | :feature-auto |

+-------+------+                             +-------+-------+

|                                            |

|              +-----------------+           |

+------------> | :feature-widget | <---------+

|              +--------+--------+           |

|                       |                    |

+-----------------------+--------------------+

|

+------------------------+--------------------+

|                                             |

v                                             v

+------------------+                         +------------------+

|  :core-location  |                         |  :core-database  |

+--------+---------+                         +--------+---------+

|                                            |

+--------------------+-----------------------+

|

v

+-----------------+

|    :core-ogc    | (Pure Kotlin / Zero Android)

+-----------------+

### Specific Gotchas & Mitigations

- **Circular Dependencies:** Inter-module cross-talk between :feature-map and :feature-auto is prevented by moving shared view-state models into immutable contracts housed in :core-ogc and :core-database.

- **Renderer Leaks into Domain:** Direct references to org.maplibre.android.maps.* or androidx.car.app.* inside :core-ogc are blocked at compile time via Gradle dependency rules. Decoupled repository interfaces translate data structures into engine-neutral primitives.

- **R8 Reflection Stripping:** ProGuard/R8 optimization rules strip data classes serialized through reflection. GeoSweep eliminates reflection entirely by using Kotlinx Serialization with explicit @Serializable compile-time code generation across all network payloads.

## Pillar 2: Multi-Surface State, Sync, & Concurrency Contract

### Importance

Users frequently run GeoSweep simultaneously across their mobile screen, car dashboard display, and home-screen glance widgets. If state isn't unified, cache thrashing, duplicate network bandwidth consumption, and desynchronized temporal radar playback loops will occur.

### Implementation Pattern

All application components bind to a single immutable state engine located in a foreground-promoted application context. The state machine is built around an actor-like pattern exposing StateFlow<MapPlaybackState> and accepting operations via a bounded Channel<PlaybackCommand>:

data class MapPlaybackState(

val temporalFrames: List<RadarFrameMetadata> = emptyList(),

val currentScrubIndex: Int = 0,

val isLiveStreaming: Boolean = true,

val isScrubbingLocked: Boolean = false,

val playbackSpeedMs: Long = 500L,

val activeBoundingBox: BoundingBox,

val lastSyncTimestampUtc: Instant = Instant.EPOCH

)

sealed interface PlaybackCommand {

data class ScrubTo(val frameIndex: Int) : PlaybackCommand

data object ResumeLiveSync : PlaybackCommand

data class UpdateBounds(val bounds: BoundingBox) : PlaybackCommand

data class IngestFrames(val frames: List<RadarFrameMetadata>) : PlaybackCommand

}

### Specific Gotchas & Mitigations

- **Live Ingestion Yanking Scrub Position:** When a user scrubs back 4 hours to analyze a storm cell, a periodic 5-minute background network fetch must not reset the scrubber position. Mitigation: Incoming frame ingestion updates temporalFrames while recalculating currentScrubIndex to maintain the precise timestamp reference, leaving isLiveStreaming = false intact until the user explicitly taps "Resume Live".

- **Duplicate Multi-Surface Requests:** When Phone and Android Auto launch concurrently, both surfaces request tile sets for identical geographic sectors. Mitigation: Centralize all I/O inside a shared state repository that multiplexes ongoing Coroutine jobs using shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5000), replay = 1).

## Pillar 3: Remote Static Catalog & Schema Drift Governance

### Importance

GeoSweep operates without dynamic cloud intermediaries. It references static data catalogs hosted at https://geosweep.app/catalog/v1.json to discover endpoints (NOAA MRMS, IEM NEXRAD, Environment Canada, and community pygeoapi instances). Catalog drift, upstream endpoint termination, or content delivery failures must not break client startup.

### Implementation Pattern

The client uses an immutable offline-first catalog resolution strategy:

- Verify locally persisted catalog in encrypted application cache.

- If network is available, send a GET request using If-None-Match (ETag) and If-Modified-Since HTTP headers.

- If an HTTP 304 response is received, continue using the cached catalog.

- If an HTTP 200 response is received, validate the downloaded catalog against the local JSON Schema using compiled Kotlinx Serialization deserializers before updating the disk cache.

- If an HTTP 4xx/5xx error occurs, parsing fails, or network is unreachable, fallback immediately to default_ogc_catalog.json bundled directly into the assets bundle of the APK.

### Specific Gotchas & Mitigations

- **Unannounced Upstream URL Modality Changes:** Remote data providers periodically change URL schemes (e.g., deprecating EPSG:4326 WMS layers in favor of EPSG:3857 WMTS). Mitigation: The schema incorporates strict validation fallbacks with multi-endpoint redundancy per region.

- **Telemetry Leakage:** Fetching remote configuration must not leak device fingerprint data. The request omits advertising IDs, Android IDs, and hardware specs, transmitting only minimal HTTP headers over TLS 1.3.

## Pillar 4: Tile-Provider Fair-Use, User-Agent Governance, & Rate-Limit Backoff

### Importance

Free, open scientific and public-interest spatial infrastructures (e.g., Iowa Environmental Mesonet, OpenFreeMap, USGS, and university pygeoapi deployments) operate under strict server resource constraints. Malformed or overly aggressive polling patterns lead to automated firewall IP bans that degrade app reliability for everyone.

### Implementation Pattern

All network access is mediated through a single, strictly configured OkHttpClient instance. Per-host connection pools and concurrency throttles are applied using OkHttp Dispatcher rules:

val okHttpClient = OkHttpClient.Builder()

.dispatcher(Dispatcher().apply {

maxRequests = 32

maxRequestsPerHost = 4 // Absolute limit per spatial provider host

})

.addInterceptor { chain ->

val original = chain.request()

val request = original.newBuilder()

.header("User-Agent", "GeoSweep/1.0 (+https://geosweep.app; contact@geosweep.app)")

.header("Accept-Encoding", "gzip, deflate, br")

.build()

chain.proceed(request)

}

.addInterceptor(RateLimitBackoffInterceptor())

.build()

### Specific Gotchas & Mitigations

- **Default OkHttp User-Agent Dropped by WAFs:** Default okhttp/* User-Agent strings are blocked by Cloudflare, AWS WAF, and government firewalls. Mitigation: Hardcode an explicit, informative User-Agent containing the app identity, application URL, and contact email.

- **HTTP 429 Burst Failures:** When rapid panning triggers rate-limiting responses, naive retry loops worsen downstream server load. Mitigation: The RateLimitBackoffInterceptor parses Retry-After headers (supporting both second intervals and HTTP-date strings). If missing, it applies exponential jittered backoff ($2^n \times 1000\text{ms} \pm 250\text{ms}$ jitter) before giving up and displaying an explicit cooldown indicator on the map interface.

## Pillar 5: Cache Tier Separation & Storage Quota Resilience

### Importance

Raster radar images churn constantly (e.g., 200 to 500 frames generated over a 12-hour monitoring window), whereas offline vector basemaps (e.g., MBTiles packages spanning multiple gigabytes) must persist indefinitely. Conflating these two storage types leads to high-churn radar rasters evicting static basemaps, or full-disk write failures (ENOSPC) crashing the runtime.

### Implementation Pattern

Storage architecture is explicitly bifurcated into distinct partitions:

Internal App Storage (/data/data/app.geosweep/)

├── files/

│   └── basemaps/               <-- TIER 1: PERSISTENT OFFLINE STORAGE

│       ├── natural_earth.mbtiles

│       └── regional_vector.mbtiles (No auto-eviction; user-managed)

└── cache/

├── http_tile_cache/        <-- TIER 2: VOLATILE LRU RASTER CACHE

│   └── okhttp/ (Capped at 512 MB via DiskLruCache)

└── spatial_metadata/       <-- TIER 3: RUNTIME EPHEMERAL CACHE

└── sqlite_wal/ (Frame metadata, deleted on process exit)

### Specific Gotchas & Mitigations

- **Disk-Full Corruptions:** Storage operations verify available disk space via StatFs before requesting new tile packages:
$$\text{FreeSpaceAvailable} > (\text{PackageDownloadSize} \times 1.25) + 50\text{ MB}$$
If this threshold is breached, the client pauses downloads, triggers internal eviction of volatile caches, and notifies the user.

- **Separation of Cache Purging Controls:** The Settings menu provides an explicit "Clear Live Radar Cache" button. This purges volatile frames from Tier 2 while leaving Tier 1 offline vector maps completely intact.

## Pillar 6: Scientific, Coordinate, & Temporal Edge-Case Guardrails

### Importance

Scientific geospatial standards frequently specify conflicting coordinate axis orders, contrasting tile indexing origins, and divergent temporal formatting. Minor parsing oversights can displace imagery by thousands of kilometers, render maps upside-down, or trigger infinite loops across Daylight Saving Time (DST) changes.

### Implementation Pattern

- **Tile Coordinate Scheme Translation:** Translate between OGC API - Tiles / TMS and Web Mercator XYZ:
$$y_{\text{XYZ}} = 2^z - 1 - y_{\text{TMS}}$$

- **Strict Coordinate Normalization:** Enforce OGC CRS84 / GeoJSON standards: Longitude precedes Latitude ([lon, lat]). Parse coordinates directly into strongly-typed value objects:

@JvmInline

value class Longitude(val value: Double) {

init { require(value in -180.0..180.0) { "Longitude $value out of bounds" } }

}

@JvmInline

value class Latitude(val value: Double) {

init { require(value in -90.0..90.0) { "Latitude $value out of bounds" } }

}



- **Temporal Calculations:** Process all temporal operations in standard UTC using java.time.Instant. Disallow calculations based on local wall-clock times.

### Specific Gotchas & Mitigations

- **OGC Tile Index Swapping:** Some providers structure tiles as {z}/{y}/{x} whereas standard Slippy/XYZ maps require {z}/{x}/{y}. Mitigation: The catalog schema strictly specifies the target URL parameter matrix, which is validated using deterministic integration tests before network execution.

- **DST Transitions Breaking Playback Loops:** Scrubbing across a 2:00 AM local time boundary during fallback changes local clock representations. Mitigation: Scrubbing indices rely on monotonic epoch-millisecond arrays. A station frame is marked STALE if:
$$\text{CurrentInstant.toEpochMilli}() - \text{FrameInstant.toEpochMilli}() > 25 \times 60 \times 1000\text{ ms}$$

- **CoverageJSON Sentinel Nulls:** Scientific weather radar models use specific numeric sentinels for missing or invalid data (e.g., -999.0, -9999.0, or NaN). Unhandled sentinels will skew color palettes and break rendering shaders. Mitigation: CoverageJSON parsers convert all declared valid_min/valid_max out-of-range values and known sentinels to Float.NaN, which the GPU fragment shader discards before draw passes.

## Pillar 7: Thermal, Battery, & Wake-Lock Policy

### Importance

Mounted on vehicle dashboards under direct summer sunlight, mobile devices will encounter steep thermal throttling profiles. At the same time, background radar updates must comply with strict Android platform limits to prevent battery drain and avoid Google Play Console Android Vitals excessive wake-lock flags.

### Implementation Pattern

Implement adaptive resource management based on the Android ThermalStatusListener API (available on API level 29 and higher):

class ThermalGovernanceManager(context: Context) : PowerManager.OnThermalStatusChangedListener {

private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

override fun onThermalStatusChanged(status: Int) {

when (status) {

PowerManager.THERMAL_STATUS_MODERATE -> setTargetFps(30)

PowerManager.THERMAL_STATUS_SEVERE -> {

setTargetFps(15)

disableMapShaders()

}

PowerManager.THERMAL_STATUS_CRITICAL -> {

setTargetFps(5)

disableMapShaders()

stopRadarPlaybackLoop()

}

PowerManager.THERMAL_STATUS_NONE -> setTargetFps(60)

}

}

}

### Specific Gotchas & Mitigations

- **Uncapped Playback Draw Loops:** Looping a 10-frame radar loop does not require redrawing the UI at 120Hz. Frame render operations are synchronized strictly to the temporal step cadence (typically 500ms intervals), leaving the map canvas fully static between steps unless touch gestures are active.

- **GPS Polling Draining Battery:** Continuous high-accuracy GPS polling drains the battery when the vehicle or user is stationary. GeoSweep applies dynamic location requests that step down from 1-second intervals to 30-second intervals when the fused location provider indicates a stationary speed ($<0.5\text{ m/s}$) for more than two minutes.

- **Glance AppWidget Refresh Loops:** Glance widgets must not run infinite background refresh loops. Widget data updates are managed through WorkManager with BatteryNotLow and NetworkType.CONNECTED constraints applied, adhering strictly to Android platform execution budgets.

## Pillar 8: Automotive & Form-Factor Lifecycle

### Importance

Android Auto deployments run inside sandboxed projection environments governed by strict driver safety and distraction regulations. Failure to manage navigation state properly or respond gracefully to disconnect events will cause car screen lockups and Play Store rejections.

### Implementation Pattern

The automotive interface is built using Jetpack AndroidX Car App Library templates:

- Construct the primary automotive viewport around NavigationTemplate to support dynamic map panning, HUD alerts, and temporal scrubber actions.

- Decouple automotive UI controllers completely from the mobile Activity lifecycle.

- Listen for projection lifecycle state changes via CarAppService and Session.

### Specific Gotchas & Mitigations

- **Accidental Navigation Hijacking:** Calling NavigationManager.navigationStarted() signals to the car OS that GeoSweep is actively providing turn-by-turn routing. Doing so cancels active routes in Google Maps or Waze, frustrating the driver. Mitigation: GeoSweep operates as an informational spatial radar viewer. It registers NavigationManager callbacks purely to detect vehicle movement, and *never* calls navigationStarted() unless the user explicitly starts an active route within the application.

- **Projection Disconnect Storms:** Rapid unplugging and replugging of USB-C vehicle links can trigger race conditions between Android Auto screen destruction and background data pipelines. Mitigation: All automotive lifecycle flows bind to a lifecycle-aware CarContext. Rendering coroutine scopes are cancelled immediately within Screen.onDestroy() to prevent thread leaks and orphaned OpenGL handles.

- **Distraction-Free Constraints:** The Android Auto runtime limits UI list lengths and restricts animations while the vehicle is in gear (CarColor, button click counts, and step restrictions). The UI automatically locks temporal scrubbing into an automated playback mode whenever the vehicle transmission drops out of "Park".

## Pillar 9: OEM Fragmentation & Launcher Compatibility

### Importance

Android devices exhibit significant behavioral differences across device manufacturers (OEMs). Aggressive battery daemons (e.g., Samsung One UI, Xiaomi HyperOS) terminate background sync workers, custom gesture navigation schemes interfere with spatial map panning, and foldable device hinges trigger unexpected configuration changes.

### Implementation Pattern

GeoSweep uses defensive platform adaptations:

- Employs Jetpack WindowManager to adaptively observe hinge folds, display features, and multi-window bounds.

- Isolates gesture zones using ViewCompat.setSystemGestureExclusionRects() on screen edges where horizontal temporal scrubbers or map controls sit.

- Uses modern system EdgeToEdge display configuration with dynamic padding derived from WindowInsetsCompat.

### Specific Gotchas & Mitigations

- **Aggressive Worker Termination:** Samsung One UI's "Sleeping Apps" engine will terminate Glance widget sync tasks scheduled via WorkManager. Mitigation: Educate the user with an in-app system settings resolution card directing them to the system "Battery Optimization" panel. Sync tasks are also lazily refreshed whenever the user launches their device launcher or returns to the home screen.

- **Gesture Edge Conflicts:** Horizontal panning near device borders can trigger the OS system "Back" gesture instead of scrolling the map. Mitigation: Calculate dynamic gesture exclusion bounding boxes along critical map HUD components, updating the exclusion rectangles as UI components animate.

- **Foldable Screen Inconsistencies:** Unfolding a device causes rapid configuration changes and display metric jumps that can recreate the map view, causing visual stutter. Mitigation: Decouple the MapLibre surface lifecycle from Activity recreation by storing critical projection camera bounds in the shared, retained ViewModel.

## Pillar 10: Security, Keystore, & Zero-Tracker Privacy Boundaries

### Importance

GeoSweep operates under an absolute zero-tracker privacy model. The client collects no personal data, transmits no analytics, and does not retain telemetry logs. However, users can configure custom private API keys to access paid commercial tile providers or restricted agency feeds. These keys must be protected against malicious apps and device-level extraction.

### Implementation Pattern

All private authorization headers and provider tokens are stored using the Android Keystore system through EncryptedSharedPreferences with Master Key encryption (AES-256 GCM):

val masterKey = MasterKey.Builder(context)

.setKeyScheme(MasterKey.KeyScheme.AES256_GCM)

.build()

val securePreferences = EncryptedSharedPreferences.create(

context,

"geosweep_secure_prefs",

masterKey,

EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,

EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM

)

### Specific Gotchas & Mitigations

- **Accidental Key Leaks via Backup:** Default Android backup configurations will upload application preference files to Google Drive, exposing private keys in the cloud. Mitigation: Disable data backups inside the Android Manifest by explicitly declaring android:allowBackup="false" and android:fullBackupContent="false".

- **Credential Leaks in Exports:** The application includes a "Share Diagnostic Configuration" utility. Mitigation: Diagnostic payload generators scrub all strings matching (?i)(key|token|auth|secret|bearer) and mask query parameters on URLs, replacing sensitive values with [REDACTED_BY_GEOSWEEP] before copying text to the clipboard or sharing logs.

## Pillar 11: Observability, Crash Triage, & Local Diagnostics

### Importance

Because GeoSweep contains zero proprietary third-party analytics, crash-reporting SDKs, or remote tracking systems (e.g., zero Firebase, Sentry, or Datadog), debugging production field failures requires an alternative telemetry strategy that preserves user privacy while surfacing critical errors.

### Implementation Pattern

Telemetry and observability rely on a non-invasive, three-tiered diagnostics architecture:

- **Google Play Console Android Vitals:** Used for privacy-safe tracking of crash rates, Application Not Responding (ANR) events, stuck wake-locks, and slow UI rendering frames.

- **In-Memory Ring-Buffer Event Log:** Collects up to 250 local operational events (e.g., HTTP error codes, cache misses, thermal throttling changes, and spatial reprojection warnings) using an internal queue that is never written to disk or transmitted across the network automatically.

- **User-Initiated Diagnostic Summary:** Users can view and manually copy their diagnostic log from the Settings screen. This provides a sanitized Markdown report that can be pasted directly into public GitHub issues.

### Specific Gotchas & Mitigations

- **Inability to Trace Field ANRs:** Without third-party SDKs, tracking elusive ANRs caused by complex spatial math is difficult. Mitigation: Integrate a debug-build StrictMode policy coupled with compile-time thread validation to guarantee that all OGC decoding, geometry clipping, and disk I/O run exclusively on bounded background Coroutine dispatchers (Dispatchers.IO and Dispatchers.Default).

// Example diagnostic export generator (sanitized for privacy)

fun generateSanitizedDiagnosticSummary(context: Context, state: MapPlaybackState): String {

return """

# GeoSweep Diagnostic Summary

- Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})

- Android API: ${Build.VERSION.SDK_INT}

- Device Architecture: ${Build.SUPPORTED_ABIS.firstOrNull()}

- Thermal Throttling Active: ${state.isScrubbingLocked}

- Total Frames Loaded: ${state.temporalFrames.size}

- Bounding Box: [${state.activeBoundingBox.toRedactedString()}]

- Timestamp: ${Instant.now()}

""".trimIndent()

}

## Pillar 12: Accessibility, Color-Vision Safety, & Font Scaling

### Importance

Weather radar, topological relief, and spatial heatmaps convey life-critical environmental information. Standard NEXRAD radar color palettes rely heavily on bright green-to-red gradients, making them unreadable for individuals with Protannomaly or Deuteranomaly (red-green colorblindness). Furthermore, users who enable large system text sizes (up to 200%) can experience broken map control layouts and unreadable HUD statistics.

### Implementation Pattern

- **Color Universal Design (CUD):** Support multiple GPU color palettes out of the box, including Color Universal Design compliant variations, ColorBrewer palettes, and high-contrast Viridis/Inferno options.

- **Color Palette Representation:** Palettes are represented as 1D gradient lookup tables (LUTs) rendered via fragment shaders, enabling users to swap color ramps without re-downloading source radar tiles.

+-------------------------------------------------------+

| Fragment Shader Color Ramp Architecture               |

|                                                       |

| Source Pixel (Intensity) ──> [ LUT 1D Texture ] ──> Output Color

|                              - Default NEXRAD         |

|                              - CUD / Colorblind Safe  |

|                              - Viridis High-Contrast  |

+-------------------------------------------------------+



- **Scalable Vector Typography:** Build UI layouts with flexible Compose containers that adapt smoothly to large system font scales (up to 200%) using sp units and dynamic text wrapping.

### Specific Gotchas & Mitigations

- **Floating HUD Text Truncation:** Fixed-height floating overlays (e.g., temporal scrubbing timestamps and velocity meters) clip text when the user scales OS system fonts to 1.3x–1.5x. Mitigation: Design all HUD elements using dynamic wrap_content properties, horizontal flow containers (FlowRow), and explicit minimum touch boundaries (48dp). Overlays automatically switch to a stacked vertical layout when horizontal space is constrained.

- **TalkBack Dynamic Labeling:** Radar surfaces lack inherent text metadata for screen readers. Mitigation: The root map overlay provides dynamic contentDescription updates during scrubber playback (e.g., "Radar frame showing precipitation over Central Iowa, recorded at 14:35 UTC, light to moderate reflectivity").

## Pillar 13: Deterministic CI Testing

### Importance

Geospatial applications frequently suffer from integration test flakiness due to unstable external agency servers, tile network drops, and cross-device rendering discrepancies. Continuous Integration pipelines must execute in completely isolated, deterministic environments that run reliably without active Internet access.

### Implementation Pattern

The test infrastructure enforces deterministic testing by isolating network and graphics operations:

- **MockWebServer for Protocol Validation:** Replace real upstream endpoints with an embedded MockWebServer loaded with pre-recorded, static OGC tile sets, CoverageJSON payloads, and malformed network responses.

- **Robolectric & Compose Screenshot Testing:** Run multi-viewport Compose screenshot tests directly on host JVM instances, avoiding the overhead and instability of hardware-accelerated Android emulators.

### Specific Gotchas & Mitigations

- **Testing HTTP 429 Edge Cases:** Real-world rate-limit handling is difficult to test reliably against production servers. Mitigation: Unit test suites use deterministic MockWebServer request queues that serve sequences of simulated HTTP 429 errors containing custom Retry-After headers, verifying that client interceptors back off and resume cleanly.

- **CoverageJSON Schema Edge-Case Tests:** Ensure test suites contain fixture payloads covering edge cases such as missing layers, coordinate arrays with NaN sentinels, inverted axis dimensions, and empty radar sweeps.

@Test

fun verifyRateLimitBackoffInterceptor_HonorsRetryAfterHeader() = runTest {

val server = MockWebServer()

server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "2"))

server.enqueue(MockResponse().setResponseCode(200).setBody("{\"type\":\"FeatureCollection\",\"features\":[]}"))

server.start()

val client = createTestOkHttpClient(server)

val startTime = System.currentTimeMillis()

val response = client.newCall(Request.Builder().url(server.url("/ogc/features")).build()).execute()

val elapsed = System.currentTimeMillis() - startTime

assertEquals(200, response.code)

assertTrue(elapsed >= 2000, "Client failed to back off according to the Retry-After header")

server.shutdown()

}

## Pillar 14: Repository, Branching, & Release Signing Governance

### Importance

Loss of release signing keys or mismatches with App Links configurations (assetlinks.json) will disrupt deep-linking, prevent client updates, and compromise software supply chain integrity.

### Implementation Pattern

GeoSweep uses a strict mainline development model:

- Direct commits to the main branch are blocked.

- Merging into main requires peer review approval and green CI checks across the full test matrix.

- Releases are tagged following Semantic Versioning (e.g., v1.4.2+10402).

- Production APK and Android App Bundle (AAB) builds sign artifacts using dedicated production keys stored in hardware-isolated CI secrets.

Feature Branch (feature/*) ──> Pull Request ──> Deterministic CI Checks

│

v

Merge into Main (Squash)

│

v

Tagged Release (e.g., v1.4.2+10402)

│

v

Signed AAB Build (Hardware Keystore)

│

v

R8 ProGuard Mapping Preserved

### Specific Gotchas & Mitigations

- **AssetLinks Verification Failures:** Modifications to application signing certificates break Android App Links validation (https://geosweep.app/.well-known/assetlinks.json), causing spatial links to open in the browser instead of the app. Mitigation: Maintain dual SHA-256 fingerprint records within the static .well-known configuration to support both production Google Play App Signing keys and local internal debug variants seamlessly.

- **Missing R8 Mapping Files for Crash De-obfuscation:** When a release build is assembled, R8 minifies classes, obfuscating stack traces in Google Play Console Android Vitals. Mitigation: The release CI pipeline automatically archives the generated mapping.txt file for every production versionCode into a secure, versioned artifacts bucket, ensuring that any crash stack traces can be cleanly de-obfuscated throughout the app lifecycle.

## Pillar 15: Community Preset Ecosystem & Long-Term Sustainability

### Importance

The long-term value of GeoSweep lies in its ability to support user-contributed presets and self-hosted pygeoapi spatial servers. If preset structures lack versioning controls or fail to isolate custom network endpoints, community-contributed configurations could destabilize the host application or overwhelm community servers.

### Implementation Pattern

User-curated configurations (containing custom layer definitions, bounding boxes, radar color ramps, and API keys) are shared via self-contained, version-tagged JSON payloads:

{

"schemaVersion": 2,

"presetId": "community-noaa-mrms",

"name": "NOAA MRMS Multi-Sensor Precipitation",

"endpoint": {

"type": "OGC_API_TILES",

"baseUrl": "https://example-pygeoapi.org/collections/mrms",

"tileMatrixSet": "WebMercatorQuad",

"minZoom": 3,

"maxZoom": 11

},

"rateLimitPolicy": {

"maxRequestsPerSecond": 4,

"concurrencyCap": 2

}

}

### Specific Gotchas & Mitigations

- **Schema Evolution on Imported Configurations:** Loading an older schemaVersion: 1 preset configuration into an updated client runtime can trigger JSON deserialization crashes. Mitigation: The parser uses an explicit schema migration pattern:

fun migratePresetJson(rawJson: String): JSONObject {

val json = JSONObject(rawJson)

val version = json.optInt("schemaVersion", 1)

return when (version) {

1 -> migrateV1ToV2(json)

2 -> json

else -> throw IllegalArgumentException("Unsupported preset version: $version")

}

}



- **Excessive Load on Community Endpoints:** A trending preset could overwhelm an under-resourced community pygeoapi node with traffic. Mitigation: Presets mandate a rateLimitPolicy block. If omitted, the client applies conservative default limits (maximum 2 concurrent requests, maximum 2 requests per second) to prevent unexpected traffic spikes on community infrastructure.

# Operational Verification Checklist

Before tagging and deploying a production release candidate of GeoSweep, operations teams must complete and sign off on the following verification protocol:

- **Modular Boundaries:** Gradle builds succeed with all sub-modules configured as isolated compile units; zero forbidden framework leaks detected in :core-ogc.

- **Multi-Surface Integrity:** Simultaneous playback tests across mobile screens, Android Auto projection, and Glance widgets confirm synchronized playback timelines without scrubbing jitter.

- **Catalog Fallback:** The application launches and displays cached radar layers in Airplane Mode and under simulated HTTP 500 error responses from the remote catalog server.

- **Rate Limiting & Backoff:** The network interceptor correctly detects simulated HTTP 429 responses, respects Retry-After headers, and displays a graceful cooldown indicator.

- **Cache Segregation:** Clearing volatile radar caches removes short-term frames while leaving all pre-downloaded vector maps completely untouched.

- **Coordinate Normalization:** Integration tests confirm proper coordinate handling ([lon, lat] order and {z}/{x}/{y} tile indexing) with zero layer displacement.

- **Thermal Adaptability:** Frame rate and rendering pipelines scale back cleanly under simulated THERMAL_STATUS_SEVERE and THERMAL_STATUS_CRITICAL conditions.

- **Automotive Distraction Safety:** Android Auto projection runs cleanly; active Google Maps and Waze routes remain uninterrupted when launching GeoSweep.

- **OEM Gesture Stability:** Map edge panning works reliably on devices with gesture navigation enabled, with zero unexpected system "Back" triggers.

- **Zero-Tracker Audit:** Network traffic analysis verifies zero connections to third-party analytics or crash SDKs; diagnostic exports contain only redacted data.

- **Accessibility Compliance:** Dynamic text scaling functions smoothly at 150% without clipping HUD labels; alternate colorblind-safe palettes render with high clarity.

- **Deterministic Test Matrix:** Complete MockWebServer network tests and multi-viewport Compose screenshot regressions pass locally and in the CI pipeline.

- **Release Artifact Security:** The production AAB is signed using the designated production keystore, .well-known/assetlinks.json fingerprints align, and R8 mapping.txt files are archived.
