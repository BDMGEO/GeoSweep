# Signed catalog, release signing, and CI

**Status: wired, unit-tested, and release-APK verified; bundled fallback UI checked on `GeoAuto_API_35`; remote signed catalog fetch and GitHub Actions runs remain unexercised.**

## Catalog components

| Item | Location |
| --- | --- |
| Models | [CatalogModels.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogModels.kt) |
| Repository + `OgcCatalogParser` | [CatalogRepository.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogRepository.kt) |
| Verifier interface + `Ed25519CatalogSignatureVerifier` | [CatalogSignatureVerifier.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogSignatureVerifier.kt) |
| Preset mapper (`{z}/{y}/{x}` filter) | [CatalogLayerMapper.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogLayerMapper.kt) |
| Bundled schema-v2 catalog asset | [default_ogc_catalog.json](../../app/src/main/assets/default_ogc_catalog.json) |
| Service container & UI wiring | [AppServicesContainer.kt](../../app/src/main/java/com/geoauto/app/AppServicesContainer.kt), [OgcLayerManagerSheet.kt](../../app/src/main/java/com/geoauto/app/ui/layers/OgcLayerManagerSheet.kt) |
| Unit tests | [CatalogRepositoryTest.kt](../../app/src/test/java/com/geoauto/app/catalog/CatalogRepositoryTest.kt) |

Behavior:
- `Ed25519CatalogSignatureVerifier` uses platform `KeyFactory`/`Signature` (`Ed25519` with `EdDSA` fallback) gated behind Android 13+ (`API 33+`), keeping `minSdk = 26` without external crypto dependencies.
- `BuildConfig.CATALOG_ED25519_PUBKEY_HEX` is read from Gradle property or environment variable `GEOSWEEP_CATALOG_PUBKEY_HEX` (defaults to `""`).
- When `signatureVerifier.isSupported` is `false` (API < 33 or blank/invalid public key), `CatalogRepository.resolveCatalog()` skips remote and cached catalogs and falls back directly to `app/src/main/assets/default_ogc_catalog.json` (`CATALOG_VERIFIER_UNAVAILABLE_USED_BUNDLED`).
- When supported, `CatalogRepository` performs conditional HTTPS GET (`If-None-Match` ETag), enforces a 512 KiB size cap, verifies the detached Base64 Ed25519 `.sig`, validates schema v2 and non-blank attribution, and falls back to verified disk cache or bundled asset.
- `OgcLayerManagerSheet` displays an optional `"Catalog presets"` section alongside the preserved SatCORPS `cloud_eff_particle_size` preset (`/api/datastores/gcc_geo_leo/freshness`). `CatalogLayerMapper` only offers `"Add preset"` for OGC `{z}/{y}/{x}` layers; `ZXY` temporal layers display `"XYZ temporal (use playback selector)"`.
- EDR `format` remains `json` (never `CoverageJSON`) because the pygeoapi demo rejects `f=CoverageJSON` with HTTP 400.

## Decisions

- **Tink pack not integrated.** The app keeps its Android Keystore AES-GCM credential storage; adding Tink would duplicate it.
- **API 33+ gated platform Ed25519.** Chosen instead of adding Tink or BouncyCastle; devices below API 33 or builds without `GEOSWEEP_CATALOG_PUBKEY_HEX` safely use the bundled asset.
- **Bundled asset BOM stripped.** `app/src/main/assets/default_ogc_catalog.json` was copied from [default_ogc_catalog.schema-v2.json](../../library/03-android-engineering/default_ogc_catalog.schema-v2.json) without its UTF-8 BOM so `sign_ogc_catalog.py` and strict JSON parsers accept it.

## Verification

- Unit tests in `CatalogRepositoryTest` (11 tests) verify `Ed25519CatalogSignatureVerifier` (valid signature, tampered payload, 1-byte tampered signature fail-closed to bundled asset, wrong key, malformed Base64, blank key, API 32 gating), `minSupportedAppVersion` flagging, conditional GET / 304 / cache / bundled fallback, parsing of `app/src/main/assets/default_ogc_catalog.json`, and `CatalogLayerMapper` filtering.
- `python library/03-android-engineering/tools/sign_ogc_catalog.py` `keygen`, `sign`, and `verify` succeeded against `app/src/main/assets/default_ogc_catalog.json` in a temporary directory outside the repository (deleted immediately afterward).
- On `GeoAuto_API_35` (`emulator-5554`), opening `"OGC Layers"` displayed `"Catalog presets"`, `"Bundled fallback"`, friendly `"Using built-in verified catalog"`, 1-tap `"Activate"` radar buttons, `"Colorblind-Safe Radar (CUD)"`, SatCORPS freshness (`2026-12-07T00:00 UTC`), and the collapsed `"Advanced / Custom OGC Server"` section (containing raw verifier code & discovery inputs). Live remote signed-catalog fetch with a configured public key was not tested.

## Tools, release signing, and CI

- [sign_ogc_catalog.py](../../library/03-android-engineering/tools/sign_ogc_catalog.py) and [README](../../library/03-android-engineering/tools/README.md): never commit private keys. `.gitignore` excludes `*.pem`, `offline-keys/`, `*.jks`, `*.keystore`, and `keystore.properties`.
- [app/build.gradle.kts](../../app/build.gradle.kts) enables R8 (`isMinifyEnabled = true`, `isShrinkResources = true`), `enableV2Signing = true`, `enableV3Signing = true`, `useLegacyPackaging = false`, and reads release signing from `keystore.properties` or environment variables (`GEOSWEEP_STORE_FILE`, `GEOSWEEP_STORE_PASSWORD`, `GEOSWEEP_KEY_ALIAS`, `GEOSWEEP_KEY_PASSWORD`). Verified locally with a temporary PKCS12 keystore (`:app:assembleRelease`, `:app:lintVitalRelease`, `:app:bundleRelease`, `signing-config-versions.json` v2/v3 check, and `tools/verify_16kb_elf_alignment.py` passing `PT_LOAD p_align=0x4000` on all 6 `.so` libraries); temporary keystore deleted immediately after verification.
- [android-ci.yml](../../.github/workflows/android-ci.yml): JDK 17, Platform 36, runs `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`, `:app:lintVitalPlayRelease`, `:app:bundlePlayRelease`, `:app:assemblePlayDebug`, `:app:assembleSideloadDebug`, and `tools/verify_16kb_elf_alignment.py` on `app-play-release.aab` (not yet executed on GitHub).
- [release.yml](../../.github/workflows/release.yml): targets the `production-release` GitHub environment and requires secrets `GEOSWEEP_RELEASE_KEYSTORE_BASE64`, `GEOSWEEP_KEYSTORE_PASSWORD` (or `GEOSWEEP_STORE_PASSWORD`), `GEOSWEEP_KEY_ALIAS`, and `GEOSWEEP_KEY_PASSWORD` to run `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`, `:app:lintVitalPlayRelease`, `:app:bundlePlayRelease`, `:app:assemblePlayRelease`, `:app:assembleSideloadRelease`, and `tools/verify_16kb_elf_alignment.py` (not yet executed on GitHub). See [RELEASE_SIGNING_RUNBOOK.md](../RELEASE_SIGNING_RUNBOOK.md) and [development.md](../development.md#release-signing-and-secrets) for secret details.
