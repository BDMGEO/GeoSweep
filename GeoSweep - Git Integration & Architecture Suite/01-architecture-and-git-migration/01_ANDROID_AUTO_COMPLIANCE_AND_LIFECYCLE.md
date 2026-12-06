# Android Auto Compliance, Lifecycle & Surface Remediation Guide

This document resolves the four highest-risk Android Auto defects identified in the `GeoAutoMap` v0.1.0 draft before Play Store submission and daily vehicle use.

---

## 1. Flavor-Gated `HostValidator` (Play Store Security Requirement)

* **Draft Defect:** `GeoCarAppService.kt` unconditionally returns `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR`. Google Play rejects production Car apps using `ALLOW_ALL_HOSTS_VALIDATOR` as a host-spoofing security risk.
* **Fix:** Define `sideload` and `play` product flavors (or gate on `BuildConfig.DEBUG || BuildConfig.ALLOW_SIDELOAD_HOSTS`).
  * `sideload` / `debug`: Returns `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` for ADB sideloading and DHU testing.
  * `playRelease`: Uses `HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()`.

---

## 2. Eliminating `RoutingInfo` Template Misuse

* **Draft Defect:** The v0.1.0 draft placed OGC API - EDR telemetry strings inside `RoutingInfo` / `Step` with `Distance.create(0.0, Distance.UNIT_KILOMETERS)`. Google's Car App review team flags using turn-by-turn routing cards for non-navigation telemetry.
* **Compliant Pattern:**
  * Keep `NavigationTemplate` for custom MapLibre `Surface` access (declared under `androidx.car.app.category.NAVIGATION`).
  * **Do not** call `NavigationManager.navigationStarted()` during passive radar/overlay viewing — this preserves active turn-by-turn routes in Google Maps or Waze.
  * Surface EDR point-identify results via:
    1. A brief `CarToast` when the user taps **Identify**;
    2. A `MessageInfo` / compact `stableArea`-anchored HUD pill rendered inside the `Presentation` frame over `MapView` (read-only, high-contrast, DPI-scaled);
    3. `ActionStrip` (Identify, Play/Pause 6h, Layer Cycle) + `MapActionStrip` (Zoom +, Zoom -, Recenter, Pan).
  * **Future Watch:** Evaluate Google's official Car App **Weather** category as Android Auto expands non-navigation map-surface templates in `androidx.car.app:1.8+`.

---

## 3. Preventing `Screen.invalidate()` Rate-Limit Storms

* **Draft Defect:** `GeoMapCarScreen` called `invalidate()` on every `LiveGeoRepository.state` emission (every 2-second GPS tick). Android Auto enforces strict template-refresh quotas and will throttle or disconnect noisy apps.
* **Fix:** Partition state into two independent streams:
  1. **Canvas Stream (High-Frequency):** GPS `(lat, lon)`, fused heading, range rings, and 6-hour playback frame index feed directly into `CarMapRenderer` (`MapLibreMap` + `CarTimelineStampView`) — **zero `invalidate()` calls**.
  2. **Template Stream (Low-Frequency):** `CarTemplateUiState(isPlaying, isOffline, isStale, activeLayerName)` collected with `.distinctUntilChanged()` — calls `invalidate()` only when button labels or status icons actually change.

---

## 4. MapLibre 13.x Vulkan vs. OpenGL ES on Android Auto `VirtualDisplay`

* **Important 2026 Platform Note:** MapLibre Native Android `13.0.0+` switched the default `org.maplibre.gl:android-sdk` artifact to **Vulkan** (`org.maplibre.gl:android-sdk-opengl` remains available for OpenGL ES).
* **Validation Rule:** Always verify `CarMapRenderer` (`DisplayManager.createVirtualDisplay` + `createDisplayContext(vd.display)` + `Presentation`) on both the Android Auto DHU and a physical head unit. If any target head unit exhibits surface-swap glitches under Vulkan on `VirtualDisplay`, swap the dependency to `org.maplibre.gl:android-sdk-opengl:13.5.5` without changing a single line of Kotlin.
* **Thermal Cap:** Lock the car `MapView` to `30 fps` (`mapView.setMaximumFps(30)`) and drop to `10 fps` or render-on-demand when `PowerManager.THERMAL_STATUS_SEVERE` is reported.
