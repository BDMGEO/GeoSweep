## Summary of Change
Briefly describe what changed and why.

## Documentation Updated
- [ ] [`docs/implementation-status.md`](docs/implementation-status.md) updated if feature status, verification evidence, or known gaps changed
- [ ] [`docs/architecture.md`](docs/architecture.md) updated if shared services, lifecycle, or integration constraints changed
- [ ] Static site under [`site/`](site/) updated if user-facing product, privacy, or setup guidance changed
- [ ] Not applicable (explain why)

## Verification
Report only checks actually run after the final edit, noting exact commands, target device/emulator, and any unverified gaps.

### 1. Build & Unit Tests
- [ ] `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug`
- [ ] `./gradlew :app:lintVitalRelease`
- **Observed Result:** (e.g., suites/tests passed, failures/skips)

### 2. Emulator / Device Runtime
- [ ] Verified on emulator or physical device (specify serial, Android/API level, network state, and simulated vs. physical GNSS)
- [ ] Not run / not applicable for this change
- **Observed Result & Unverified Boundaries:**

### 3. Static Site & Markdown Validator
- [ ] `python tools/validate_site.py`
- **Observed Result:**

## Security & Repo Hygiene Checklist
- [ ] Zero committed credentials, API keys, Bearer tokens, keystores (`*.jks`, `*.keystore`, `keystore.properties`), or signing keys (`*.pem`, `offline-keys/`)
- [ ] `app/src/main/assets/default_ogc_catalog.json` remains UTF-8 **without** a BOM
- [ ] No root-relative paths starting with `/` in `site/` HTML `href`/`src` attributes
- [ ] Technical claims follow [`AGENTS.md`](AGENTS.md) and [`docs/AGENTS.md`](docs/AGENTS.md) (Android 8.0+ / API 26+, Android Keystore AES-GCM, `f=json` for demo EDR, `{z}/{y}/{x}` tile order, `POINT(lon lat)` in `CRS84`)
