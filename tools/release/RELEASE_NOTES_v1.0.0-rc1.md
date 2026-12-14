# GeoSweep v1.0.0-rc1 (Pre-Release)

Open-standards, source-available Android weather radar, satellite imagery, and OGC geospatial viewer for Android phones, Jetpack Glance home-screen widgets, and passive Android Auto (`WEATHER` category).

## Highlights
- **Platform Baseline:** `app.geosweep`, Android 8.0–16 (`minSdk = 26`, `targetSdk = 36`), MapLibre Native `11.8.0` (16 KB ELF `PT_LOAD` & `PT_GNU_RELRO` verified), Android for Cars App Library `1.7.0`.
- **Reliable OGC API - EDR Point Identify:** Routes US coordinates through NOAA/NWS and global coordinates through the GeoSweep OGC API - EDR `CoverageJSON` bridge (`CRS84 POINT(lon lat)`, `f=json`), replacing the failing `icoads-sst` / `msc-geomet-rdpa` demo defaults.
- **6-Hour Radar Playback & Satellite Layers:** IEM NEXRAD N0Q 5-minute UTC loop backed by bounded `SlidingRasterFramePool`, `STALE >= 10 min` HTTP `Date` freshness tracking, Okabe-Ito colorblind-safe (CUD) palette toggle, and calibrated NASA SatCORPS transparent cloud overlay.
- **Resilient Basemaps & Offline Regions:** OpenFreeMap primary with VersaTiles failover, numeric `127.0.0.1` loopback offline style server, and API 34+ user-initiated background downloads.
- **Passive Android Auto Coexistence:** Uses `MapWithContentTemplate` (`WEATHER` category, zero `RoutingInfo` takeover) so Google Maps or Waze keeps active turn-by-turn navigation. The `sideload` APK keeps continuous radar loop enabled (`ENFORCE_CAR_PARK_GATE = false`).
- **Privacy & Security:** Zero ad SDKs, zero analytics SDKs, explicit-only EDR Identify, Android Keystore AES-GCM origin-scoped credentials, and opt-in local `.geojsonl` drive tracks (off by default, excluded from cloud backups).

## Artifacts & Verification
Verify the downloaded APK against `SHA256SUMS.txt` before installing:

```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --verbose --print-certs app-sideload-release.apk
```

### Android Auto Sideload Note
To enable a sideloaded APK on Android Auto, open Android Auto settings on your phone, tap **Version** 10 times to unlock Developer Settings, and enable **Unknown sources**.

## License & Support
Source-available under **PolyForm Noncommercial 1.0.0**. Support & bug reports: `support@geosweep.app` or [https://geosweep.app/support.html](https://geosweep.app/support.html).
