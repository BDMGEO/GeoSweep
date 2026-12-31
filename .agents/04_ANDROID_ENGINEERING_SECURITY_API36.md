# GeoSweep — Android Engineering & API 36 Judgment Guardrail

> **Enforced by `RepoPolicyContractTest.kt`:** `compileSdk = 37.2` / `targetSdk = 36`, `minSdk = 26`, `app.geosweep`, `useLegacyPackaging = false` (16 KB), `enableV3Signing = true`, `isMinifyEnabled`/`isShrinkResources`, ProGuard keeps & log stripping, `127.0.0.1`-only cleartext (`includeSubdomains="false"`), backup/data-extraction exclusions, zero `ACCESS_BACKGROUND_LOCATION`/ad SDKs/`EncryptedSharedPreferences`/`ALLOW_ALL_HOSTS_VALIDATOR`/`KEYCODE_BACK`/`onBackPressed()`, zero `NavigationTemplate`/`NavigationManager`/`RoutingInfo`/`Step` in `car/`, zero `setForeground()`/`startForegroundService()` in `WidgetSnapshotWorker`, `THERMAL_STATUS_SEVERE` handling, `StaleDataPolicy` `10 min`, `MapLibre.getInstance` ordering, UTF-8 no-BOM catalog, and `AntimeridianRingSplitter` wiring.

## Security & Network Judgment Not Caught Statically
- **SSRF & Payload Caps:** Reject `HTTPS -> HTTP` downgrade redirects and redirects targeting loopback/private/link-local IPs unless the user explicitly configured that origin. Bound `OgcEdrClient` CoverageJSON and custom tile response sizes (`512 KiB` discipline) to prevent OOMs.
- **Fair-Use & Failover:** Never default to `demo.pygeoapi.io` or hammer `tile.openstreetmap.org` from Glance widget refreshes. Honor `Cache-Control`/`ETag` (`>= 7-day` basemap cache floor), respect pinned archives and maintain OpenFreeMap recovery through the optional HTTPS style, completed region, and bundled boundaries, and evict stale OkHttp pools across VPN/Wi-Fi/cellular handoffs.
- **Explicit-Only Egress & Zero-Secret Export:** `OgcEdrClient.identifyAt(lon, lat)` fires only on explicit user action (never auto/500 m polling). `PortableConfigCodec` JSON/QR exports must strip all secrets; credentials stay origin-scoped in Android Keystore AES-GCM.

## API 36 Runtime, Auto & Widget Resilience
- **Local Network (`RESTRICT_LOCAL_NETWORK`):** Surface clear diagnostics for LAN self-hosters (`192.168.x.x`, `10.x.x.x`, `.local`) instead of silent `EPERM`/`ECONNABORTED`.
- **Large Screens & Predictive Back:** Keep `SavedStateHandle` persistence for playback timestamp, viewport, follow mode, and sheets across rotation/process death. Route all back navigation via `OnBackPressedDispatcher` / Compose `BackHandler`.
- **Background Jobs:** Keep offline downloads on API 34+ User-Initiated Data Transfer Jobs (`OfflineDownloadJobService`).
- **Field Ergonomics:** Keep `setSystemGestureExclusionRects` on the bottom timeline scrubber; anchor `STALE >= 10 min` to server HTTP `Date` headers; accept external Bluetooth/USB RTK mock-location fixes.
- **Android Auto:** Keep `CarMapRenderer` capped at `30 fps` (stepping down under `THERMAL_STATUS_SEVERE`).
- **Widgets:** Isolate config and snapshot bitmaps per `appWidgetId`; require `NetworkType.CONNECTED` with clean offline fallback.

## Verification & Escape Hatch
- Primary commands live in `AGENTS.md`. For release artifacts also run `tools/checks/verify_16kb_elf_alignment.py` + `apksigner verify --verbose --print-certs <apk>`.
- Stop and ask the owner if a change alters a locked signing/permission/schema contract or fails verification twice.
