# GeoSweep — Product Scope, Sideload Track & Open Decisions

> **Enforced by code:** `compileSdk = 37.2` / `targetSdk = 36`, `minSdk = 26`, `applicationId = "app.geosweep"`, MapLibre `13.8.1`, Car App `1.7.0`, `ENFORCE_CAR_PARK_GATE` flavors, `minCarApiLevel = "7"`, and `WEATHER` category are checked by `RepoPolicyContractTest.kt`. Public doc terms and `QA_TEST_MATRIX.csv` parity are checked by `tools/checks/validate_repo_policy.py`.

## Active Launch Track: GitHub Releases (Sideload-Only)
- Default v1.0 launch track is direct APK sideloading (`:app:assembleSideloadRelease`, `ENFORCE_CAR_PARK_GATE = false`) with SHA-256/`apksigner` verification and optional Obtainium tracking. Do not show live Play Store or Closed Beta CTAs unless the owner re-enables Play.
- Always include the 3-step Android Auto sideload note wherever sideloading is documented: Android Auto on phone -> tap **Version** 10 times -> enable **Unknown sources**.
- `assetlinks.json` contains only the single local release keystore SHA-256 fingerprint for sideload-only distribution (never fabricate or leave Play placeholder strings).
- For 2027 Android Developer Verification: note January 2027 rollout (full enforcement expected March 1, 2027) on Play-certified devices, ADB/uncertified exemptions, and the owner's two non-Play options (free Limited Distribution `<= 20` devices or `$25` Android Developer Console).

## Open Product Decisions (Stop & Ask Owner Before Hardcoding)
1. Whether **Point Identify** triggers on any single map tap or only when an inspect mode is toggled on.
2. Whether the Identify sheet's **Imperial / Metric** toggle updates locally or syncs globally.
3. Whether **Advanced & Custom OGC Server** expands inline inside `OgcLayerManagerSheet` or opens a full screen.
4. What the top-right **Filter** icon on the Offline Maps screen controls.

Confirm the `geosweep://import` vs. `geosweep://preset` contract before adding new custom-scheme deep links; keep `https://geosweep.app/open` degrading gracefully when the app is absent.
