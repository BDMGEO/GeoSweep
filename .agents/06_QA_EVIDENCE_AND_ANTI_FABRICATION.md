# GeoSweep — QA Evidence & Anti-Fabrication Gatekeeper

> **Enforced by `tools/checks/validate_repo_policy.py`:** `docs/QA_TEST_MATRIX.csv` parity (`>= 10 min` STALE, `Android Keystore AES-GCM`, `API 30+` Auto min, `ENFORCE_CAR_PARK_GATE` flavors, zero `EncryptedSharedPreferences` or `> 25 min`).

## Strict Anti-Fabrication & Media Rejection
- **Zero Synthetic Evidence:** Never invent or stub SHA-256 fingerprints, `apksigner`/`readelf`/`zipalign`/Gradle outputs, DHU/widget/vehicle screenshots, thermal soak numbers, or live latency claims.
- **Blocked Tagging:** When a task needs an offline keystore, physical phone, head unit, or human capture, mark it **`[!] Blocked on External Asset`** and provide exact owner commands + pass/fail criteria.
- **Reject Public Visuals Containing:** `-debug` / `.debug` build strings, high error counters (`IOException`), `emulator-5554` / `AndroidAutoStubPrebuilt`, OEM car bezels/logos, or quarantined v1.1 conceptual diagrams.

## Three-Tier Verification Protocol
1. **Tier 1 (Agent-Executable):** Gradle unit tests + `lintVitalSideloadRelease` + `tools/checks/verify_16kb_elf_alignment.py` + `apksigner verify` + `tools/checks/validate_site.py` + `tools/checks/validate_repo_policy.py` + `tools/checks/check_contrast.py`.
2. **Tier 2 (API 36 Emulator):** Cold launch on 16 KB AVD, `RESTRICT_LOCAL_NETWORK`, resize/rotation + process death, Predictive Back, `127.0.0.1` offline download (`0 -> 100%`) + Airplane Mode cutover, HTTP `429` cooldown, and 3-strike Safe Mode.
3. **Tier 3 (Physical Hardware & DHU — Never Stub Emulator):** Live 6h N0Q soak, live non-demo EDR Identify, GNSS/compass fusion, tunnel/network handoff, multi-widget isolation + TalkBack/`2.0x` scale, Android Auto *Unknown sources*, `sensor speed 0/15`, Coolwalk coexistence without cancelling Google Maps/Waze, and thermal stability.

## Execution Discipline
- Separate **implemented**, **build/test verified**, and **runtime verified**.
- Mark tasks done only after verification commands pass; record exact paths/outputs/commits.
- **Two-Strike Escape Hatch:** Stop and ask the owner if a fix fails verification twice or requires a breaking API/schema/policy change.
- Refuse to treat build pollution (`app/build/`, `*.dex`, `*.class`), superseded trackers, or archived draft manifests as authoritative.
