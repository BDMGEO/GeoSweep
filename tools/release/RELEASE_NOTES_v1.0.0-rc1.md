# GeoSweep v1.0.0-rc1 (Pre-Release)

Open-standards, source-available Android weather radar, satellite imagery, and OGC geospatial viewer for Android phones, Jetpack Glance home-screen widgets, and passive Android Auto (`WEATHER` category).

## Highlights
- **Platform Baseline:** `app.geosweep`, Android 8.0–16 (`minSdk = 26`, `targetSdk = 36`), MapLibre Native `11.8.0` (strict 16 KB ELF `PT_LOAD`, `PT_GNU_RELRO`, and APK `ZIP_STORED` checks), Android for Cars App Library `1.7.0`.
- **Reliable OGC API - EDR Point Identify:** US coordinates route via NOAA/NWS (`api.weather.gov`) and global coordinates via the GeoSweep OGC API - EDR `CoverageJSON` bridge (`edr.geosweep.app`), with tightened US bounding boxes and 8-second upstream timeouts.
- **6-Hour Radar Playback & Satellite Layers:** IEM NEXRAD N0Q 5-minute UTC loop with bounded `SlidingRasterFramePool`, `STALE >= 10 min` HTTP `Date` freshness tracking, Okabe-Ito colorblind-safe (CUD) palette, and transparent Viridis NASA SatCORPS cloud microphysics overlay.
- **Passive Android Auto Coexistence:** `MapWithContentTemplate` (`WEATHER` category, zero `RoutingInfo` takeover). `sideload` APK keeps continuous 6-hour radar playback (`ENFORCE_CAR_PARK_GATE = false`); `play` APK enforces Park-only gating at `>= 0.5 m/s`.

## Artifacts & Verification
Verify downloaded APKs against `SHA256SUMS.txt` before installing:

```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --verbose --print-certs geosweep-v1.0.0-rc1-sideload-release.apk
```

### Android Auto Sideload Note
To enable a sideloaded APK on Android Auto, open Android Auto settings on your phone, tap **Version** 10 times to unlock Developer Settings, and enable **Unknown sources**.

## License & Support
Source-available under **PolyForm Noncommercial 1.0.0** (GeoSweep name and Supercell v2 emblem All Rights Reserved). Support: `support@geosweep.app` or [https://geosweep.app/support.html](https://geosweep.app/support.html).
