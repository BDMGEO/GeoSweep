## Summary of Change
Briefly describe what changed and why.

## Flavor & Surface Impact
- [ ] Phone HUD (`MainActivity` / Compose sheets)
- [ ] Home-Screen Widget (`GeoMapAppWidget` / Jetpack Glance)
- [ ] Android Auto (`GeoCarAppService` / `CarMapRenderer`)
- [ ] Build flavor impact checked: `play` (`ENFORCE_CAR_PARK_GATE = true`) vs. `sideload` (`ENFORCE_CAR_PARK_GATE = false`)
- [ ] Documentation / tooling / CI only

## Documentation Updated
- [ ] [`docs/implementation-status.md`](/docs/implementation-status.md) updated if feature status, verification evidence, or known gaps changed
- [ ] [`docs/architecture.md`](/docs/architecture.md) updated if shared services, lifecycle, or integration constraints changed
- [ ] Not applicable (explain why)

## Verification
Report only checks actually run after the final edit, noting exact commands, target device/emulator, and any unverified gaps.

### 1. Build, Unit Tests, & 16 KB ELF Alignment
- [ ] `./gradlew --no-daemon :core:test :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintPlayRelease :app:lintSideloadRelease :jacocoMergedReport`
- [ ] `python3 tools/checks/verify_16kb_elf_alignment.py <apk-or-aab>` (required if touching native libraries, Gradle, or packaging)
- **Observed Result:** (e.g., suites/tests passed, failures/skips)

### 2. Emulator / Device Runtime
- [ ] Verified on emulator or physical device (specify serial, Android/API level, network state, and simulated vs. physical GNSS)
- [ ] Not run / not applicable for this change
- **Observed Result & Unverified Boundaries:**

### 3. Static Site & Markdown Validator
- [ ] `python3 tools/checks/validate_site.py`
- **Observed Result:**

## Security, Hygiene, & Licensing Checklist
- [ ] Zero committed credentials, API keys, Bearer tokens, keystores (`*.jks`, `*.keystore`, `keystore.properties`), or signing keys (`*.pem`, `offline-keys/`)
- [ ] `app/src/main/assets/default_ogc_catalog.json` remains UTF-8 **without** a BOM
- [ ] Technical claims follow [`AGENTS.md`](/AGENTS.md) and [`docs/AGENTS.md`](/docs/AGENTS.md) (Android 8.0+ / API 26+, Android Keystore AES-GCM, `STALE >= 10 min`, `{z}/{y}/{x}` tile order, `POINT(lon lat)` in `CRS84`)
- [ ] **Contribution License Acknowledgment:** For external source-code PRs, I confirm I have prior maintainer approval and have signed (or am submitting alongside) the required CLA / dual-licensing grant described in [`CONTRIBUTING.md`](/CONTRIBUTING.md)
