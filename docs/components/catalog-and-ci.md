# Signed catalog, release signing, and CI

**Status: wired, unit-tested, and release-APK verified; bundled fallback UI checked on `GeoAuto_API_35`; remote signed catalog fetch and GitHub Actions runs remain unexercised.**

## Catalog components

| Item | Location |
| --- | --- |
| Models | [CatalogModels.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogModels.kt) |
| Repository | [CatalogRepository.kt](../../app/src/main/java/com/geoauto/app/catalog/CatalogRepository.kt) |
| Parser (`OgcCatalogParser`) | [OgcCatalogParser.kt](../../app/src/main/java/com/geoauto/app/catalog/OgcCatalogParser.kt) |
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
- `OgcLayerManagerSheet` displays an optional `"Catalog presets"` section. `CatalogLayerMapper` only offers `"Add preset"` for OGC `{z}/{y}/{x}` layers; `ZXY` temporal layers display `"XYZ temporal (use playback selector)"`.
- EDR `format` remains `json` (never `CoverageJSON`) because the pygeoapi demo rejects `f=CoverageJSON` with HTTP 400.

## Decisions

- **Tink pack not integrated.** The app keeps its Android Keystore AES-GCM credential storage; adding Tink would duplicate it.
- **API 33+ gated platform Ed25519.** Chosen instead of adding Tink or BouncyCastle; devices below API 33 or builds without `GEOSWEEP_CATALOG_PUBKEY_HEX` safely use the bundled asset.
- **Bundled asset BOM stripped.** `app/src/main/assets/default_ogc_catalog.json` is stored as UTF-8 without a BOM so `sign_ogc_catalog.py` and strict JSON parsers accept it cleanly.

## Verification

- Unit tests in `CatalogRepositoryTest` (11 tests) verify `Ed25519CatalogSignatureVerifier` (valid signature, tampered payload, 1-byte tampered signature fail-closed to bundled asset, wrong key, malformed Base64, blank key, API 32 gating), `minSupportedAppVersion` flagging, conditional GET / 304 / cache / bundled fallback, parsing of `app/src/main/assets/default_ogc_catalog.json`, and `CatalogLayerMapper` filtering.
- `python tools/release/sign_ogc_catalog.py` `keygen`, `sign`, and `verify` succeeded against `app/src/main/assets/default_ogc_catalog.json` in a temporary directory outside the repository (deleted immediately afterward).
- On `GeoAuto_API_35` (`emulator-5554`), opening `"OGC Layers"` displayed `"Catalog presets"`, `"Bundled fallback"`, friendly `"Using built-in verified catalog"`, 1-tap `"Activate"` radar buttons, `"Colorblind-Safe Radar (CUD)"`, and the collapsed `"Advanced / Custom OGC Server"` section (containing raw verifier code & discovery inputs). Live remote signed-catalog fetch with a configured public key was not tested.

## Tools, release signing, and CI

- [sign_ogc_catalog.py](../../tools/release/sign_ogc_catalog.py) and [README](../../library/03-android-engineering/tools/README.md): never commit private keys. `.gitignore` excludes `*.pem`, `offline-keys/`, `*.jks`, `*.keystore`, and `keystore.properties`.
- [app/build.gradle.kts](../../app/build.gradle.kts) enables R8 (`isMinifyEnabled = true`, `isShrinkResources = true`), `enableV2Signing = true`, `enableV3Signing = true`, `useLegacyPackaging = false`, and reads release signing from `keystore.properties` or environment variables (`GEOSWEEP_STORE_FILE`, `GEOSWEEP_STORE_PASSWORD`, `GEOSWEEP_KEY_ALIAS`, `GEOSWEEP_KEY_PASSWORD`). Verified locally with a temporary PKCS12 keystore (`:app:assembleRelease`, `:app:lintVitalRelease`, `:app:bundleRelease`, `signing-config-versions.json` v2/v3 check, and `tools/checks/verify_16kb_elf_alignment.py` passing `PT_LOAD p_align=0x4000` on all 6 `.so` libraries); temporary keystore deleted immediately after verification.
- [android-ci.yml](../../.github/workflows/android-ci.yml): JDK 17, SDK 37.2 (`platforms;android-37.2`), path-filtered across `detect-changes`, `validate-docs-and-worker` (Python quality/contracts, `tools/run_checks.py`, generated corpus drift check), `unit-tests` (`:core:test`, `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`, `:jacocoMergedReport` with Robolectric JaCoCo reporting and an 80% coverage floor / 1 pp drop guard), `publish-coverage-badge` (orphan `badges` branch on `main`), and `release-and-lint` (`:app:dependencyGuard`, `:app:runtimeIntegrity`, `:app:lintPlayRelease`, `:app:lintSideloadRelease`, `:app:assemblePlayRelease`, `:app:assembleSideloadRelease`, `:app:bundlePlayRelease`, `:app:assemblePlayDebug`, `:app:assembleSideloadDebug`, 16 KB ELF alignment, 64 MiB APK budget, and SARIF upload).
- [release.yml](../../.github/workflows/release.yml): triggers on `v*.*.*` tags and `workflow_dispatch`, targets the `production-release` GitHub environment, verifies the tag matches `versionName`, checks `:app:runtimeIntegrity`, and requires secrets `GEOSWEEP_RELEASE_KEYSTORE_BASE64`, `GEOSWEEP_KEYSTORE_PASSWORD` (or `GEOSWEEP_STORE_PASSWORD`), `GEOSWEEP_KEY_ALIAS`, and `GEOSWEEP_KEY_PASSWORD` to run `:core:test`, `:app:testPlayDebugUnitTest`, `:app:testSideloadDebugUnitTest`, `:app:lintPlayRelease`, `:app:lintSideloadRelease`, `:app:bundlePlayRelease`, `:app:assemblePlayRelease`, `:app:assembleSideloadRelease`, APK metadata/`apksigner` checks, and `tools/checks/verify_16kb_elf_alignment.py`. See [release-signing-runbook.md](../operations/release-signing-runbook.md) and [development.md](../development.md#release-signing-and-secrets) for secret details.
