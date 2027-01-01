# GeoSweep Release Signing & Key Escrow Runbook

This runbook governs release signing for `app.geosweep` (`com.geoauto.app`), Play App Signing upload key management, GitHub Actions release secrets, and the separate Ed25519 catalog verification key.

## Published Sideload Releases

The public Android channel is [GitHub Releases](https://github.com/BDMGEO/GeoSweep/releases). Preserve the existing tags, binaries, and generated comparison links. The public release pages include curated summaries, per-APK checksums, signer verification instructions, and the original generated history. Keep the developer registration statement current when account evidence changes.

| Release | Summary for installers |
| --- | --- |
| [v1.1.2](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.2) | Version code 10102. Separate job ID ranges for offline transfers and scheduled work, localized labels, and updated Android libraries. Use the APK and checksums from this tag together. |
| [v1.1.1](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.1) | Use the signed Android APK or [open the browser map](https://geosweep.app/app/). Android includes native GNSS diagnostics, PMTiles basemap recovery, and NOAA/NWS default Identify in supported US areas. Custom OGC API - EDR collections remain available. The release includes a CycloneDX software bill of materials. |
| [v1.1.0](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.0) | Published January 1, 2027 at 02:53 UTC. [v1.1.1](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.1) superseded this Android release 3 hours and 26 minutes later. Install v1.1.2. |
| [v1.0.1](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.0.1) | Fixed widget freshness and rendering, reduced playback flashes, improved redacted diagnostics, and addressed Android Auto startup and listing issues. New installations should use [v1.1.2](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.2). |
| [v1.0.0](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.0.0) | First public sideload release of `app.geosweep` for Android 8.0+ (minimum API 26, target API 36). Includes six-hour radar playback, Glance widgets, and passive Android Auto. Install [v1.1.2](https://github.com/BDMGEO/GeoSweep/releases/tag/v1.1.2) for the latest fixes. |

### Verification Block

Download the sideload APK and `SHA256SUMS.txt` from the same release. Set `tag` to the release you downloaded. Run these commands with Android SDK Build Tools on your path.

```sh
tag=v1.1.2
apk="geosweep-${tag}-sideload-release.apk"
grep -F "  $apk" SHA256SUMS.txt | sha256sum -c - && apksigner verify --verbose --print-certs "$apk"
```

Require an OK checksum and a successful signature check. Compare the signer certificate SHA-256 with the [Android App Links record](https://geosweep.app/.well-known/assetlinks.json), ignoring case and colons. The four sideload APKs from v1.0.0 through v1.1.1 matched their respective checksum files and this signer on January 1, 2027.

```text
99:65:98:E8:4A:AE:A4:49:78:7C:F3:A1:3F:82:4E:8D:CF:C9:8C:38:37:B7:58:19:F2:59:37:F2:53:97:B1:C7
```

**Android Developer Verification** for `app.geosweep` remains unconfirmed as of January 1, 2027. Record the status and confirmation date only after checking the developer console. Signing and registration are separate checks.

For Android Auto sideload discovery, open Android Auto on the phone, tap **Version** ten times, then enable **Unknown sources** in developer settings.

### Repository Description

GeoSweep is an open-standards, source-available radar and OGC viewer for Android (API 26+), Glance widgets, and Android Auto (API 30+), with a no-download browser map at https://geosweep.app/app/.

## 1. Play Upload Key vs. Google Play App Signing

Google Play distribution is deferred. The following key roles apply if the project enrolls in Play App Signing. Preserve the original sideload signer for GitHub updates. A Play upload key reset cannot replace that signer.

- **App Signing Key (held by Google Play):** Google manages and secures the production APK/AAB distribution signing key used to sign deliverables delivered to end-user devices. Never share or attempt to extract this key.
- **Play Upload Key (`geosweep-upload.jks`):** Held by the GeoSweep release engineering team and stored in the GitHub `production-release` environment secrets. Used exclusively to sign release `.aab` / `.apk` artifacts produced by CI (`:app:bundlePlayRelease`, `:app:assemblePlayRelease`, and `:app:assembleSideloadRelease`) before upload to Play Console.

### Generating the Play Upload Keystore

Generate `geosweep-upload.jks` on an air-gapped or trusted offline workstation (never inside the repository):

```bash
keytool -genkeypair -v \
  -keystore geosweep-upload.jks \
  -storetype PKCS12 \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -alias geosweep-upload
```

Export the upload certificate PEM for Play Console enrollment if needed, and record the SHA-256 fingerprint:

```bash
keytool -list -v -keystore geosweep-upload.jks -alias geosweep-upload
```

> **Note:** Check `.gitignore` before handling any key material. `*.jks`, `*.keystore`, `*.pem`, `*.p12`, `*.crt`, `offline-keys/`, and `keystore.properties` are gitignored and must never be committed.

## 2. Offline Escrow Procedure

1. Store an encrypted copy of `geosweep-upload.jks`, its `storePassword`, `keyAlias`, `keyPassword`, and SHA-256 fingerprint in **two independent offline escrow locations** (e.g., encrypted hardware security vault / organization password manager + offline encrypted USB media in physical custody).
2. Store the **catalog Ed25519 signing private key** (`offline-keys/`) separately in offline escrow; never store the catalog private key in GitHub Actions or alongside the Android upload keystore.
3. Verify backup integrity after creation by decoding/listing the escrowed keystore with `keytool -list -v` on an offline machine and confirming the SHA-256 fingerprint matches Play Console's registered upload certificate.

## 3. GitHub `production-release` Environment Secrets & Repository Rulesets

The [`.github/workflows/release.yml`](../../.github/workflows/release.yml) workflow is bound to the protected `production-release` GitHub environment (already configured with required reviewer `BDMGEO`).

### Active Repository Rulesets

| Ruleset (ID) | Target | Enforcement & Bypass | Key Rules |
| --- | --- | --- | --- |
| **Protect main** (`30951114`) | `~DEFAULT_BRANCH` (`main`) | `active`; `RepositoryRole` admin (`actor_id: 5`) bypass is `pull_request` only | Blocks deletion and force-push; requires linear history, squash-only PRs (`required_approving_review_count: 0`, dismiss stale reviews, resolved review threads), `CodeQL` (`high_or_higher` security / `errors` alerts), and GitHub Actions (`integration_id: 15368`) checks: `Validate site, docs, and repo policy`, `Unit tests (JDK 17, SDK 37.2)`, and `Release lint, bundle, debug APKs & 16 KB check (JDK 17, SDK 37.2)` |
| **Protect release tags** (`30951115`) | `refs/tags/v*` | `active`; `RepositoryRole` admin (`actor_id: 5`) bypass is `always` | Blocks `creation`, `update`, `deletion`, and `non_fast_forward`; pushing a new `v*` tag locally prints GitHub's expected `"Bypassed rule violations"` notice |

> **Workflow notes:**
> - `quality` in [`.github/workflows/android-quality.yml`](../../.github/workflows/android-quality.yml) is intentionally left **optional** because its workflow-level `paths:` filter skips docs/site-only PRs and would otherwise deadlock them.
> - [`.github/workflows/release.yml`](../../.github/workflows/release.yml) triggers on `push: tags: ['v*.*.*']` and uses `gh release create ... --verify-tag` against pre-pushed tags rather than creating tags with `GITHUB_TOKEN`.
> - GitHub Actions default workflow permissions are `read` with `can_approve_pull_request_reviews: false`.

Configure the following secrets in **Settings → Environments → `production-release`**:

| Secret Name | Purpose | Notes |
| --- | --- | --- |
| `GEOSWEEP_RELEASE_KEYSTORE_BASE64` | Base64-encoded `geosweep-upload.jks` | Encode without line wrapping (`base64 -w 0 geosweep-upload.jks`) |
| `GEOSWEEP_KEYSTORE_PASSWORD` | Password protecting the `.jks` keystore | Workflow also accepts legacy `GEOSWEEP_STORE_PASSWORD` fallback |
| `GEOSWEEP_KEY_ALIAS` | Alias inside `geosweep-upload.jks` (e.g. `geosweep-upload`) | Must match the key generated above |
| `GEOSWEEP_KEY_PASSWORD` | Password for the private key entry | In PKCS12 keystores, typically matches keystore password |
| `GEOSWEEP_CATALOG_PUBKEY_HEX` | Optional 64-char hex raw Ed25519 public key | Exposed as `BuildConfig.CATALOG_ED25519_PUBKEY_HEX`; empty string safely falls back to bundled catalog |

### Local Release Signing (Without CI)

For local release verification only, create a temporary `keystore.properties` at the repository root (gitignored) or export `GEOSWEEP_STORE_FILE`, `GEOSWEEP_STORE_PASSWORD`, `GEOSWEEP_KEY_ALIAS`, and `GEOSWEEP_KEY_PASSWORD`, then delete `keystore.properties` immediately after verification.

## 4. APK Signature Schemes (`enableV2Signing` / `enableV3Signing`)

[`app/build.gradle.kts`](../../app/build.gradle.kts) configures the `release` `signingConfig` with:

```kotlin
enableV2Signing = true
enableV3Signing = true
```

- **v2 (APK Signature Scheme v2)** protects the entire APK archive and is required for Android 7.0+ (GeoSweep `minSdk = 26`).
- **v3 (APK Signature Scheme v3)** supports key rotation metadata and modern Android verification (`targetSdk = 36`).
- **16 KB ELF Alignment Gate:** Both CI and Release workflows run [`tools/checks/verify_16kb_elf_alignment.py`](../../tools/checks/verify_16kb_elf_alignment.py) against flavored release outputs (e.g., `app/build/outputs/bundle/playRelease/app-play-release.aab` / `app/build/outputs/apk/sideload/release/app-sideload-release.apk`) to confirm all 64-bit `PT_LOAD` segments meet `p_align >= 0x4000` (16384 bytes).

## 5. Play Upload Key Reset Procedure

If `geosweep-upload.jks` is lost, expired, or suspected compromised:

1. **Revoke / Freeze CI:** Temporarily pause tag releases and remove or rotate the compromised secrets in the `production-release` GitHub environment.
2. **Generate New Upload Key:** Generate a fresh 4096-bit RSA PKCS12 upload keystore (`geosweep-upload-v2.jks`) offline and export its public certificate PEM:
   ```bash
   keytool -export -rfc \
     -keystore geosweep-upload-v2.jks \
     -alias geosweep-upload \
     -file upload_certificate.pem
   ```
3. **Request Reset in Google Play Console:**
   - Open **Play Console → GeoSweep → Setup → App integrity → App signing**.
   - Select **Request upload key reset**, choose the reason (lost or compromised), and upload `upload_certificate.pem`.
   - Wait for Google Play support approval and the stated activation timestamp (existing users are unaffected because Google's App Signing key does not change).
4. **Update Escrow & GitHub Secrets:** Escrow `geosweep-upload-v2.jks` offline, then update `GEOSWEEP_RELEASE_KEYSTORE_BASE64`, `GEOSWEEP_KEYSTORE_PASSWORD`, `GEOSWEEP_KEY_ALIAS`, and `GEOSWEEP_KEY_PASSWORD` in `production-release`.
5. **Verify:** Trigger a `workflow_dispatch` build of `release.yml`, confirm `verify_16kb_elf_alignment.py` passes, and upload the newly signed `.aab` to the Play Console **Internal testing** track to confirm Play accepts the new upload certificate.
