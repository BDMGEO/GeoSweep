# Remaining manual steps

This checklist covers the manual, external, and target-hardware steps that require your repository access, signing keys, or physical/Play-enabled devices. For full implementation and verification boundaries, see [implementation status](implementation-status.md).

## 1. Push commits and configure GitHub release secrets

1. Review the local commits on `main` and push when ready (`git push origin main`). Pushing triggers [`.github/workflows/android-ci.yml`](../.github/workflows/android-ci.yml).
2. In your GitHub repository settings, create the `production-release` environment used by [`.github/workflows/release.yml`](../.github/workflows/release.yml).
3. Add these four secrets to `production-release` (see [release signing and secrets](development.md#release-signing-and-secrets)):
   - `GEOSWEEP_RELEASE_KEYSTORE_BASE64` — Base64-encoded release `.jks` / PKCS12 keystore
   - `GEOSWEEP_STORE_PASSWORD` — keystore password
   - `GEOSWEEP_KEY_ALIAS` — signing key alias
   - `GEOSWEEP_KEY_PASSWORD` — key password
4. To trigger a signed release build on GitHub, push a `v*.*.*` tag or run the **Signed Release Build** workflow manually (`workflow_dispatch`).

## 2. Hosted signed OGC catalog (optional)

1. Generate an offline Ed25519 keypair outside the repository using [`sign_ogc_catalog.py`](../library/03-android-engineering/tools/sign_ogc_catalog.py) (see [catalog signing tools](../library/03-android-engineering/tools/README.md)). Never commit private keys (`*.pem`, `offline-keys/`).
2. Sign your schema-v2 catalog JSON (`default_ogc_catalog.json` must be UTF-8 without a BOM) and publish the catalog JSON and `.sig` file to your HTTPS host (`CatalogRepository.DEFAULT_REMOTE_CATALOG_URL` / `DEFAULT_REMOTE_SIGNATURE_URL` or updated URLs).
3. Pass the 64-character hex Ed25519 public key at build time via `GEOSWEEP_CATALOG_PUBKEY_HEX` (Gradle property or environment variable). Without it, builds safely fall back to the bundled asset [`app/src/main/assets/default_ogc_catalog.json`](../app/src/main/assets/default_ogc_catalog.json).

## 3. Live Android Auto DHU and head-unit validation

`GeoAuto_API_35` ships only `/product/priv-app/AndroidAutoStubPrebuilt` (`1.2.542030-stub`), which cannot host a DHU connection. To verify [`GeoCarAppService`](../app/src/main/java/com/geoauto/app/car/GeoCarAppService.kt) and host allowlist enforcement live:

1. Connect a physical Android phone or a Google Play-enabled emulator that has the full Android Auto companion app (`com.google.android.projection.gearhead`) installed and its **Head unit server** running (via Android Auto Developer Settings).
2. Forward the DHU port and launch `desktop-head-unit.exe` (installed in the Miniforge SDK at `%USERPROFILE%\miniforge3\envs\geoauto-android\Android\Sdk\extras\google\auto\desktop-head-unit.exe`):

   ```powershell
   adb forward tcp:5277 tcp:5277
   & "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk\extras\google\auto\desktop-head-unit.exe"
   ```

3. Test both a debuggable build (`ALLOW_ALL_HOSTS_VALIDATOR`) and a signed release build (`hosts_allowlist_sample`) to confirm host validation, surface rendering, `stableArea` padding, and touch/rotary actions.

## 4. Remaining target-hardware and endpoint checks

- **Physical GNSS & compass sensors**: Verify driving vs. stationary heading transitions (`HeadingSensorFusion`) and range rings on physical hardware.
- **Authenticated OGC endpoint**: Test Keystore-backed Bearer/API-key credentials against a real authenticated OGC/EDR server.
- **Offline region downloads & IEM radar**: Re-test offline download/pause/resume/delete against a numeric loopback or HTTPS style URL, and exercise live/archive IEM radar playback on a device or emulator.

## 5. Enable GitHub Pages and optional `geosweep.app` custom domain

1. Merge the static website changes into `main` and push (`git push origin main`).
2. In your GitHub repository, open **Settings → Pages → Build and deployment → Source** and select **GitHub Actions** (uses [`.github/workflows/deploy-pages.yml`](../.github/workflows/deploy-pages.yml) to validate and upload [`site/`](../site/)).
3. Verify the preview deployment at `https://bdmgeo.github.io/GeoSweep/` before attaching a custom domain.
4. *(Optional)* To attach the `geosweep.app` custom domain:
   - At your DNS registrar, configure GitHub Pages' four apex `A` records (`185.199.108.153`, `185.199.109.153`, `185.199.110.153`, and `185.199.111.153`) and an optional `www` `CNAME` pointing to `bdmgeo.github.io`.
   - Copy or rename [`site/CNAME.example`](../site/CNAME.example) to `site/CNAME` containing `geosweep.app`, or enter `geosweep.app` in **Settings → Pages → Custom domain**.
   - Once DNS verification completes, enable **Enforce HTTPS** (required for `.app` HSTS compliance).
   - Update canonical `<link>` tags, Open Graph/Twitter `og:url`/`og:image` tags, `site/robots.txt`, and `site/sitemap.xml` `<loc>` URLs from `https://bdmgeo.github.io/GeoSweep/` to `https://geosweep.app/`, then re-run `python tools/validate_site.py`.
   - Align [`site/.well-known/assetlinks.json`](../site/.well-known/assetlinks.json) with your release Android `applicationId` and real Play App Signing / release keystore SHA-256 fingerprints (`app/build.gradle.kts` currently sets `applicationId = "com.geoauto.app"`, whereas the template in `assetlinks.json` uses the planned `app.geosweep` package name).

## 6. Repository social preview and Play Console launch checklist

1. In GitHub **Settings → General → Social preview**, upload [`github-social-preview-1280x640.png`](../library/05-launch-seo-and-legal/github-social-preview-1280x640.png) (and use [`social-header-banner-1500x500.png`](../library/05-launch-seo-and-legal/social-header-banner-1500x500.png) on external social profiles).
2. Follow [launch and release readiness](launch-and-release-readiness.md) before Play Store Closed Testing, screenshot/DHU demo capture, `targetSdk = 36` upgrade, R8 release verification, or public launch posts.
