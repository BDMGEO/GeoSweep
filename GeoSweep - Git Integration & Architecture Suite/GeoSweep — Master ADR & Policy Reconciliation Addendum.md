# GeoSweep — Master ADR & Policy Reconciliation Addendum

- **Document Path:** `GeoSweep - Git Integration & Architecture Suite/GeoSweep — Master ADR & Policy Reconciliation Addendum.md`

- **Status:** Historical proposal; not canonical or binding for the current repository

- **Supersedes:** Conflicting directives in ARCHITECTURE_AND_NOTES.md (com.geoauto.app / API 35), SYSTEM_ARCHITECTURE_AND_OPERATIONS_BLUEPRINT (Pillar 8 driving animation, SQLCipher, EncryptedSharedPreferences), and the v2 Master Consolidation Prompt.

- **Scope:** Reconciles all 28 system-level gaps (S-01–S-28) alongside prior architectural, integration, code, brand, and external compliance findings (F-01–F-24, G-01–G-10, D-01–D-10, B-01–B-10, E-01–E-09).

> **Current-repository notice (2026-12-06):** This addendum describes a proposed `app.geosweep` / API 36 / multi-module / Android Auto WEATHER architecture. The checked-in app is still a single `:app` module with `com.geoauto.app`, SDK 35, and a projected Android Auto `NAVIGATION` service. Its proposed decisions have not been adopted wholesale. Use [`library/03-android-engineering/APP_AND_BRAND_INTEGRATION_REVIEW.md`](../library/03-android-engineering/APP_AND_BRAND_INTEGRATION_REVIEW.md) for source-checked findings and [`docs/implementation-status.md`](../docs/implementation-status.md) for verified state. Validate current Android/Play policies before acting on dated policy claims in this historical proposal.

# 1. Locked Platform & Build Baseline

All Gradle modules, CI workflows, and external coding agents must adhere to the following locked configuration:

| Parameter | Canonical v1.0 Decision | Superseded / Retired Setting |
| --- | --- | --- |
| Application ID | app.geosweep (applicationIdSuffix = ".debug" for debug) | com.geoauto.app |
| SDK Targets | compileSdk = 36, targetSdk = 36, minSdk = 26 (Phone/Widget) | compileSdk = 35, targetSdk = 35 |
| Android Auto OS Floor | Android 11 (API 30+) for Car App testing & distribution | Pixel XL (Android 10) listed as Auto target |
| Android Auto Category | androidx.car.app.category.WEATHER + MapWithContentTemplate | NAVIGATION + NavigationTemplate / RoutingInfo |
| Driving Radar Rule | Paused while driving (static latest frame); 6h animation in Park only | Pillar 8 auto-looping radar when out of Park |
| Map Engine & Native ABI | MapLibre Native 11.7.0+ (verified 16 KB ELF page aligned) | MapLibre 11.5.2 (unverified 16 KB alignment) |
| Database & Caching | Standard Room (no SQLCipher) + Tier-1 files/basemaps/ (.pmtiles/offline) + Tier-2 LRU cache/ | Room + SQLCipher + monolithic cache |
| Credential Storage | Jetpack DataStore + Google Tink (Android Keystore AES-256-GCM) | Deprecated EncryptedSharedPreferences |
| Backup & Extraction | Explicit data_extraction_rules.xml & backup_rules.xml excluding Keystore prefs & caches | android:allowBackup="true" with no rules |
| Drive Track Logging | GeoJSON Text Sequences (.geojsonl, RFC 8142) with 10 MB rotation | Monolithic .geojson FeatureCollection append |

# 2. Core Architecture Decision Records (ADRs)

## ADR-001: Canonical Package, SDK Floor & Device Matrix (S-01, S-22)

- **Decision:** Lock the single multi-module Gradle repository (:app, :core-ogc, :core-location, :core-database, :feature-map, :feature-auto, :feature-widget) to app.geosweep, compileSdk = 36, and targetSdk = 36.

- **Android Auto Floor:** Maintain minSdk = 26 for smartphone and Glance widget compatibility, while restricting Android Auto QA, Desktop Head Unit (DHU) validation, and Play Store form-factor support to Android 11+ (API 30–36) devices. Reclassify the Pixel XL (Android 10 max) in QA_TEST_MATRIX.csv as Phone & Widget only.

- **Original documentation proposal (not adopted):** Archive superseded Drive drafts and make the ADR highest precedence. For this repository, current source plus `docs/architecture.md`, `docs/implementation-status.md`, and the source-checked review in `library/` govern implementation; this addendum remains proposal material.

## ADR-002: Android Auto WEATHER Category, MapWithContentTemplate & Paused-While-Driving Policy (S-17, S-19, S-20, S-24)

- **Category & Template Migration (S-20):** Migrate GeoCarAppService from androidx.car.app.category.NAVIGATION (NavigationTemplate) to androidx.car.app.category.WEATHER using MapWithContentTemplate. Remove all RoutingInfo / Step telemetry hacks and never call NavigationManager.navigationStarted(), preserving passive coexistence alongside Google Maps and Waze.

- **Driving-State Animation Reversal (S-19):** Reverse Pillar 8's driving-playback rule. Weather radar animations must not play on the car surface while the vehicle is moving:

- **In Park (speed == 0 / Park gear):** Allow 6-hour animated loop playback and discrete step controls.

- **Driving (Out of Park / speed > 0):** Immediately pause playback, snap to the latest static frame (Now), and update only on discrete new-frame ingestion or manual tap.

- **Car UX & Distraction Guardrails (S-17, S-24):**

- **Annotation Cap:** Enforce a hard ceiling of $\le$ 5 unique weather map annotations rendered simultaneously on the car surface.

- **Typography & Touch Targets:** Render map-surface text at $\ge$ 24 dp and map markers/icons at $\ge$ 36 x 36 dp, respecting onStableAreaChanged(Rect) padding.

- **ActionStrip & Task Depth:** Keep ActionStrip strictly for stateless triggers (Identify, Recenter, Layers). Move stateful toggles (layers, range rings) into a 1-tap ListTemplate drawer keeping all task flows $\le$ 3 steps (hard cap 5).

- **Rotary & Audio Focus:** Verify all MapWithContentTemplate actions in DHU rotary-only mode. Any future TTS proximity chime must request AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK rather than stealing navigation audio focus.

- **Host Validation:** Gate HostValidator.ALLOW_ALL_HOSTS_VALIDATOR behind BuildConfig.DEBUG (or a dedicated sideload product flavor); production release builds must use R.array.hosts_allowlist_sample.

## ADR-003: Storage Tiers, Offline Caching & Binary Hygiene (S-01, S-03, S-18, S-25)

- **Offline Strategy (S-01):** Standardize v1.0 on MapLibre Native 11.7.0+ with strict two-tier storage isolation:

- **Tier 1 (****files/basemaps/**** — Persistent Offline):** Managed .pmtiles basemap archives (including a bundled ~1–2 MB z0–z5 fallback coastline PMTiles asset for Airplane Mode first launches) plus synthesized local style JSONs for OFFLINE_CACHEABLE static OGC layers.

- **Tier 2 (****cache/ogc_tiles/**** — Ephemeral LRU):** Bounded 250 MB okhttp3.Cache for volatile 6-hour radar/satellite frames, ensuring live tiles cannot evict offline basemaps.

- **Drop SQLCipher (S-18):** Use standard Room in :core-database for catalog metadata, offline region indexes, and cache statistics; remove SQLCipher to avoid ~5–10 MB per-ABI binary bloat and extra native crash surface.

- **16 KB Page Alignment (S-03):** Pin a 16 KB-aligned MapLibre Native release and enforce a CI check (readelf -l verifying 0x4000 LOAD alignment) plus release .aab verification on a 16 KB Android 16 AVD.

- **Crash-Safe Drive Track Logging (S-25):** Replace monolithic .geojson appends with GeoJSON Text Sequences (.geojsonl, RFC 8142) — one self-contained GeoJSON Feature per line — with a 10 MB per-file rotation cap and on-demand export to standard .geojson FeatureCollection via the Storage Access Framework.

## ADR-004: Keystore Security, Auto Backup Exclusions & Preset Sandboxing (S-02, S-09, S-10, S-11, S-28)

- **Tink + DataStore (S-02):** Replace deprecated androidx.security:security-crypto (EncryptedSharedPreferences) with Jetpack DataStore encrypted via Google Tink (tink-android AndroidKeysetManager backed by Android Keystore AES-256-GCM).

- **Backup & Restore Exclusions (S-28):** Configure android:dataExtractionRules="@xml/data_extraction_rules" (API 31+) and android:fullBackupContent="@xml/backup_rules" (API 26–30) to exclude Tink Keystore-encrypted credential files, Tier-1 offline basemaps, and Tier-2 tile caches — preventing AEADBadTagException crash loops on device restore. Device migration uses the explicit Export/Import Config JSON workflow (with secrets stripped).

- **Preset & Deep-Link Sandboxing (S-09, S-11):**

- Validate all imported JSON presets and geosweep://preset links against an explicit URI allowlist (https:// by default; RFC 1918 / Tailscale 100.64.0.0/10 requires explicit user confirmation).

- Scope stored API keys strictly to their exact (scheme, host, port) tuple so a malicious preset cannot redirect credentials to an attacker-controlled host.

- Verify https://geosweep.app/catalog/v1.json with strict schema validation and an embedded public-key signature (or pinned SHA-256 manifest digest) before replacing the bundled default_ogc_catalog.json.

- **Self-Hosted TLS (S-10):** Ship a scoped network_security_config.xml enforcing HTTPS globally while permitting user-added CAs and opt-in local cleartext only for private LAN/Tailscale debug/self-hosted ranges.

## ADR-005: Location, Foreground Services & Jan 2027 Geofencing Policy (S-04, S-16, S-21)

- **Foreground Service Scope (S-04, S-21):**

- Keep GeoForegroundLocationService (foregroundServiceType="location") strictly bound to active, user-visible live map or Android Auto sessions.

- Never invoke startForegroundService() from WidgetSnapshotWorker (use FusedLocationProviderClient.lastLocation / passive updates instead).

- Wrap service promotion in a try/catch (e: ForegroundServiceStartNotAllowedException) and verify Lifecycle.State.STARTED; fall back to CarHardwareManager sensors or passive fused location if blocked.

- **Jan 27, 2027 Geofencing Rule (S-21):** Do not use a foreground location service for background warning-polygon geofencing. Perform spatial polygon proximity checks only while the map is actively open in the foreground, or via Android's GeofencingClient / constrained WorkManager polling.

- **Zero-State & Denied-Location Fallback (S-16):** If ACCESS_FINE_LOCATION is denied or GPS is unavailable on first launch, hide the blue puck and range rings, center on the active catalog's default bounding box (or bundled z0–z5 coastline basemap when offline), allow full panning, 6-hour playback, and tap-to-identify EDR queries, and display a non-blocking *"Enable GPS for Range Rings"* chip.

## ADR-006: Multi-Surface Concurrency, Networking & Geospatial Correctness (S-05–S-08, S-12–S-15, S-26, S-27)

- **Locale-Safe Formatting (S-05):** Enforce Locale.US across all WKT POINT(lon lat), bounding box, and query-parameter formatters ("POINT(%.6f %.6f)".format(Locale.US, lon, lat)), backed by HttpUrl.Builder encoding.

- **Multi-Widget Isolation (S-06):** Namespace all WidgetViewportStore DataStore keys (lat_${appWidgetId}, zoom_${appWidgetId}, etc.) and snapshot PNGs (widget_map_frame_${appWidgetId}.png) by appWidgetId, purging them in GlanceAppWidget.onDelete().

- **Process Death & Dual-Surface Arbitration (S-07, S-08):**

- Persist camera target (lat, lon, zoom, bearing), active scrubbed timestamp, follow mode, and selected EDR coordinate in SavedStateHandle.

- Add a surface-priority arbiter in AppServicesContainer: when CarMapRenderer is active and phone MainActivity reaches ON_STOP, pause the phone MapView render loop and release non-essential frame textures while keeping the Car surface capped at 30 fps.

- **Startup Crash-Loop Safe Mode (S-12):** Track consecutive launch failures within 10 seconds in unencrypted SharedPreferences; after 3 consecutive crashes, boot into Safe Mode (bundled fallback catalog, cleared Tier-2 cache, custom presets paused) with a 1-tap reset option.

- **Geodesic, OGC & Clock Guardrails (S-13, S-14, S-15):**

- Split 1 / 2.5 / 5 mi geodesic ring LineStrings cleanly across the $\pm 180^{\circ}$ antimeridian into MultiLineString geometries.

- Enforce limit + next link pagination for OGC API - Features and explicit WMS 1.3.0 (lat,lon for EPSG:4326) vs. CRS84 (lon,lat) axis handling.

- Anchor STALE lag calculations (> 25 min) against the HTTP Date response header (or server collection temporal extent) rather than trusting raw device Instant.now() when clock skew is detected.

- **NAT64/IPv6 & Tailscale Handoffs (S-26):** Call okHttpClient.connectionPool.evictAll() whenever NetworkMonitor detects a transport (WIFI $\leftrightarrow$ CELLULAR) or VPN interface change, and avoid hardcoded IPv4 literals so IPv6-only cellular networks and Tailscale MagicDNS resolve cleanly.

- **Dynamic On-Map Attribution (S-27):** Require an attribution string on every catalog and preset layer, rendering a dynamic, non-intrusive attribution badge (e.g., OpenStreetMap / NOAA/IEM) directly on the phone map canvas and widget footer.

## ADR-007: Google Play 2026–2027 Compliance & License Automation (S-18, S-23, E-01–E-09)

- **Developer Identity & Account Readiness (S-23):** Add Android Developer Identity Verification (alongside Nov 2026 Trader Status, 12-tester/14-day closed testing, and the Jan 27, 2027 ACCESS_FINE_LOCATION declaration) to 06_GOOGLE_PLAY_COMPLIANCE_AND_CLOSED_TESTING.md.

- **Automated OSS Notices (S-18):** Integrate AboutLibraries (or Cash App Licensee) in Gradle to generate the in-app Open-Source Licenses screen automatically on every build, eliminating manual drift in 09_THIRD_PARTY_NOTICES.md.

# 3. Drop-In Production Artifacts

## A. data_extraction_rules.xml (API 31+) & backup_rules.xml (API 26–30)

<!-- app/src/main/res/xml/data_extraction_rules.xml -->

<?xml version="1.0" encoding="utf-8"?>

<data-extraction-rules>

<cloud-backup>

<exclude domain="file" path="datastore/geosweep_secure_credentials.preferences_pb" />

<exclude domain="sharedpref" path="geosweep_tink_keyset.xml" />

<exclude domain="file" path="basemaps/" />

<exclude domain="database" path="mbgl-offline.db" />

<exclude domain="root" path="cache/" />

</cloud-backup>

<device-transfer>

<exclude domain="file" path="datastore/geosweep_secure_credentials.preferences_pb" />

<exclude domain="sharedpref" path="geosweep_tink_keyset.xml" />

<exclude domain="root" path="cache/" />

</device-transfer>

</data-extraction-rules>



<!-- app/src/main/res/xml/backup_rules.xml -->

<?xml version="1.0" encoding="utf-8"?>

<full-backup-content>

<exclude domain="file" path="datastore/geosweep_secure_credentials.preferences_pb" />

<exclude domain="sharedpref" path="geosweep_tink_keyset.xml" />

<exclude domain="file" path="basemaps/" />

<exclude domain="database" path="mbgl-offline.db" />

</full-backup-content>

## B. network_security_config.xml (S-10)

<?xml version="1.0" encoding="utf-8"?>

<network-security-config>

<base-config cleartextTrafficPermitted="false">

<trust-anchors>

<certificates src="system" />

<certificates src="user" />

</trust-anchors>

</base-config>

<debug-overrides>

<trust-anchors>

<certificates src="user" />

</trust-anchors>

</debug-overrides>

</network-security-config>

## C. AndroidManifest.xml — WEATHER Car App Service & Backup Wiring (S-20, S-28)

<uses-permission android:name="androidx.car.app.MAP_TEMPLATES" />

<uses-permission android:name="androidx.car.app.ACCESS_SURFACE" />

<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />

<uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />

<application

android:name=".GeoSweepApplication"

android:allowBackup="true"

android:dataExtractionRules="@xml/data_extraction_rules"

android:fullBackupContent="@xml/backup_rules"

android:networkSecurityConfig="@xml/network_security_config">

<meta-data

android:name="com.google.android.gms.car.application"

android:resource="@xml/automotive_app_desc" />

<service

android:name=".car.GeoCarAppService"

android:exported="true">

<intent-filter>

<action android:name="androidx.car.app.CarAppService" />

<category android:name="androidx.car.app.category.WEATHER" />

</intent-filter>

</service>

<service

android:name=".location.GeoForegroundLocationService"

android:exported="false"

android:foregroundServiceType="location" />

</application>

## D. Driving-State Animation Lock & MapWithContentTemplate Guard (S-19, S-20, S-24)

class GeoCarPlaybackPolicy {

companion object {

const val MAX_WEATHER_ANNOTATIONS = 5

private const val DRIVING_SPEED_THRESHOLD_MPS = 0.5f

}

fun enforceDrivingConstraint(

isParked: Boolean,

speedMps: Float,

playbackController: TemporalPlaybackController

) {

val vehicleMoving = !isParked || speedMps >= DRIVING_SPEED_THRESHOLD_MPS

if (vehicleMoving && playbackController.state.value.isPlaying) {

playbackController.pauseAndSnapToLatest()

}

}

}

## E. OkHttp Transport-Handoff Pool Eviction (S-26) & Rotating .geojsonl Logger (S-25)

fun onNetworkTransportChanged(okHttpClient: OkHttpClient) {

okHttpClient.connectionPool.evictAll()

}

class RotatingGeoJsonlLogger(

private val logDir: File,

private val maxBytesPerFile: Long = 10L * 1024L * 1024L

) {

@Synchronized

fun appendFeatureLine(featureJson: String) {

logDir.mkdirs()

val activeFile = File(logDir, "drive_track_active.geojsonl")

if (activeFile.exists() && activeFile.length() >= maxBytesPerFile) {

val archived = File(logDir, "drive_track_${System.currentTimeMillis()}.geojsonl")

activeFile.renameTo(archived)

}

activeFile.appendText("${featureJson.replace("\n", " ")}\n")

}

}

# 4. Complete Reconciliation Matrix (S-01–S-28)

| Gap ID | Resolution Summary | Governing ADR | CI / QA Verification Gate |
| --- | --- | --- | --- |
| S-01 | Canonical Git spec; API 36 + app.geosweep; PMTiles/Tier-1 locked |  | Gradle build + retired Drive drafts |
| S-02 | Tink + DataStore replaces deprecated EncryptedSharedPreferences |  | Dependency lint check (no security-crypto) |
| S-03 | MapLibre 11.7.0+ verified 16 KB ELF alignment |  | CI readelf -l (0x4000) + 16 KB AVD |
| S-04 | Guarded FGS promotion; no FGS from WidgetSnapshotWorker |  | Android 15/16 locked-screen DHU test |
| S-05 | Locale.US enforced on all WKT/URL float formatting |  | JUnit test under Locale.GERMANY |
| S-06 | appWidgetId-namespaced DataStore keys & snapshot PNGs |  | Dual-widget (2x2 + 4x4) AVD test |
| S-07 | Camera, timestamp & follow mode saved in SavedStateHandle |  | "Don't keep activities" process-death test |
| S-08 | Surface-priority arbiter pauses phone GL loop on ON_STOP |  | Simultaneous Phone + DHU memory profile |
| S-09 | URI allowlist & host-scoped credentials for geosweep:// |  | Unit tests for SSRF & host-redirect traps |
| S-10 | Scoped network_security_config.xml (HTTPS default + user CA) |  | Local pygeoapi TLS & Tailscale smoke test |
| S-11 | Signed / schema-validated catalog/v1.json with fallback |  | MockWebServer tamper & invalid-JSON test |
| S-12 | 3-strike 10-second crash-loop Safe Mode boot |  | Corrupt-cache instrumentation test |
| S-13 | $\pm 180^{\circ}$ antimeridian splitting into MultiLineString rings |  | JUnit geometry test at (179.99, 0.0) |
| S-14 | OGC Features next-link pagination + WMS 1.3.0 axis rules |  | MockWebServer paginated polygon fixture |
| S-15 | STALE lag anchored to HTTP Date / server temporal extent |  | JUnit test with +10 min skewed clock |
| S-16 | Zero-state denied-GPS mode + bundled z0–z5 coastline PMTiles |  | First launch in Airplane Mode + Deny GPS |
| S-17 | DHU rotary-only navigation + AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK |  | DHU rotary-mode pass |
| S-18 | SQLCipher removed; automated Gradle OSS license plugin |  | APK Analyzer size check + Licenses screen |
| S-19 | Paused-while-driving radar rule (Park-only 6h animation) |  | DHU drive-state transition test |
| S-20 | WEATHER category + MapWithContentTemplate + $\le$ 5 annotations |  | Play Console Car App review checklist |
| S-21 | No FGS for geofencing (Jan 27, 2027 Play policy) |  | Manifest & service audit |
| S-22 | Android Auto floor set to API 30; Pixel XL phone/widget-only |  | Updated QA_TEST_MATRIX.csv |
| S-23 | Developer Identity Verification added to compliance playbook |  | Play Console account status check |
| S-24 | $\ge$ 24 dp car text, $\ge$ 36 dp icons, stateless ActionStrip, $\le$ 3 steps |  | DHU visual & task-depth audit |
| S-25 | RFC 8142 .geojsonl drive logs with 10 MB file rotation |  | Kill-mid-write recovery unit test |
| S-26 | connectionPool.evictAll() on transport/VPN handoffs; IPv6 safe |  | Wi-Fi $\leftrightarrow$ 5G + Tailscale toggle test |
| S-27 | Dynamic on-map ODbL / NOAA attribution pill per active layer |  | Phone & widget screenshot check |
| S-28 | data_extraction_rules.xml + backup_rules.xml Keystore exclusions |  | adb shell bmgr backup/restore dry run |
