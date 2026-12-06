# Signed catalog code and CI

**Status: source-added, unwired, not build-verified.** No Gradle task or test was run for
this change; the coordinator builds. Nothing outside `com.geoauto.app.catalog` references it.

## Added source

| Item | Location |
| --- | --- |
| Models | [CatalogModels.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogModels.kt) |
| Repository + `OgcCatalogParser` | [CatalogRepository.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogRepository.kt) |
| Verifier interface (no implementation) | [CatalogSignatureVerifier.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogSignatureVerifier.kt) |
| Unit tests | [CatalogRepositoryTest.kt](../../app/src/test/java/com/geoauto/app/catalog/CatalogRepositoryTest.kt) |

Differences from the suite's pack: parsed with `org.json` instead of kotlinx.serialization;
no `OgcUrlBuilder` (remote URLs must simply be https); tests use an OkHttp interceptor
instead of MockWebServer and a test-only JDK Ed25519 verifier; EDR `format` defaults to
`json` because the pygeoapi demo rejects `f=CoverageJSON` (HTTP 400). No new dependencies.
Behavior: conditional GET with ETag, detached-signature check, 512 KiB cap, strict schema 2 and
attribution validation, fallback to cache then bundled JSON.

## Decisions

- **Tink pack not integrated.** The app keeps its Android Keystore AES-GCM credential
  storage; adding Tink would add a dependency and duplicate it. The pack contained only
  Kotlin/Gradle sources (no notes) and was deleted from the suite folder.
- **No production verifier.** JDK Ed25519 needs API 33+ but minSdk is 26. Choosing an
  implementation (e.g. an API-gated JDK verifier plus a fallback) is a decision for wiring time.
- **Catalog JSON is not an app asset.** Nothing was added to `app/src/main/assets`.

## Library catalog files (consistency check)

- [default_ogc_catalog.json](../../library/03-android-engineering/default_ogc_catalog.json)
  (pre-existing) uses `schemaVersion: "1.0"` with `tileLayers`; it is **not** parseable by
  `OgcCatalogParser`. Left unchanged.
- [default_ogc_catalog.schema-v2.json](../../library/03-android-engineering/default_ogc_catalog.schema-v2.json)
  is the pack's schema-2 catalog matching the new model, with EDR `format` corrected to `json`.
  Its parse has not been executed.
- Both agree with the app's defaults for the pygeoapi demo (`.../master`, OGC tiles
  `{z}/{y}/{x}`, EDR collection `icoads-sst`). **Neither contains the SatCORPS
  `cloud_eff_particle_size` preset** (`gcc_geo_leo`, freshness via `/api/zarr`), so neither
  represents the app's real preset set. The IEM layer URLs and OpenFreeMap styles in the
  catalogs were not checked against the app (the app uses OpenFreeMap `bright`/`dark`).
  The demo EDR route returned HTTP 500 on the emulator (see AGENTS.md); not verified live.

## Tools and CI

- [sign_ogc_catalog.py](../../library/03-android-engineering/tools/sign_ogc_catalog.py) and
  [README](../../library/03-android-engineering/tools/README.md) (key handling; never commit
  private keys). `.gitignore` now excludes `*.pem`, `offline-keys/`, keystores and
  `keystore.properties`. Script was not run.
- [android-ci.yml](../../.github/workflows/android-ci.yml): JDK 17, Platform 35, repo Gradle
  wrapper (8.9; AGP 8.7.2/Kotlin 2.0.21 pinned in Gradle files), runs
  `:app:testDebugUnitTest` and `:app:assembleDebug`. Not executed on GitHub.
  The starter's lint step, `:core-ogc` task and 16 KB alignment check were dropped.
- [release.yml.proposal](../../library/03-android-engineering/release.yml.proposal): proposal
  only, deliberately not under `.github/`. Requires a release signing config that does not
  exist in Gradle today.
