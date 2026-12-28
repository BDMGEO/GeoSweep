# Security Policy

## Reporting a Vulnerability

If you discover a security issue in GeoSweep, please report it privately using **either** channel below:

1. **GitHub Private Vulnerability Reporting (Preferred):** Open a private draft advisory at [`https://github.com/BDMGEO/GeoSweep/security/advisories/new`](https://github.com/BDMGEO/GeoSweep/security/advisories/new).
2. **Email:** **[support@geosweep.app](mailto:support@geosweep.app)** (alias: **[security@geosweep.app](mailto:security@geosweep.app)**). Machine-readable disclosure metadata is published at [`https://geosweep.app/.well-known/security.txt`](site/.well-known/security.txt).

We aim to acknowledge reports within **72 hours**.

- **Do not open public GitHub issues** containing credentials, Bearer tokens, API keys, private server URLs, signing material, or unredacted device logs.
- Include the affected surface (Phone, Glance Widget, Android Auto, or build/catalog tooling), Android version and API level, app version or commit SHA, and sanitized reproduction steps.

---

## Security Architecture Summary

GeoSweep targets **Android 8.0+ (API 26+)** (`minSdk = 26`, `targetSdk = 36`) and implements defense-in-depth controls verifiable directly in the repository source:

### 1. Android Keystore (AES-GCM) Credentials & Encrypted Configuration

- **Origin-Scoped OGC Credentials:** [`AndroidKeystoreOgcCredentialProvider`](app/src/main/java/com/geoauto/app/data/network/AndroidKeystoreOgcCredentialProvider.kt) encrypts optional Bearer tokens and API keys using an Android Keystore AES-256-GCM key and stores ciphertext in app-private `ogc_credentials.xml`. Stored credentials are bound to canonical HTTPS origins (scheme, host, and port) and injected only on matching origins by [`OgcCredentialInterceptor`](core/src/main/java/com/geoauto/app/networking/OgcCredentialInterceptor.kt).
- **Encrypted Applied Configuration:** [`OgcMapConfigurationStore`](app/src/main/java/com/geoauto/app/config/OgcMapConfigurationStore.kt) persists applied OGC endpoints and layer selections as AES-GCM ciphertext in app-private DataStore (`ogc_map_configuration.preferences_pb`) using a dedicated Android Keystore key.
- **Sanitized Portable Export:** [`PortableConfig`](app/src/main/java/com/geoauto/app/config/PortableConfig.kt) and [`CustomOgcServerScreen`](app/src/main/java/com/geoauto/app/ui/ogc/CustomOgcServerScreen.kt) strip credentials, authorization headers, query parameters, and fragments on export and reject URLs containing embedded credentials or query strings on import.

### 2. Scoped Network Security & Backup Exclusions

- **No Global Cleartext Traffic:** Production [`app/src/main/res/xml/network_security_config.xml`](app/src/main/res/xml/network_security_config.xml) sets `<base-config cleartextTrafficPermitted="false">` trusting system CAs only, and restricts cleartext HTTP strictly to the local loopback address (`127.0.0.1` with `includeSubdomains="false"`) for `OfflineStyleFileServer`. Emulator loopback (`10.0.2.2`) and user-installed CAs are isolated exclusively to [`app/src/debug/res/xml/network_security_config.xml`](app/src/debug/res/xml/network_security_config.xml).
- **Payload Size Caps & SSRF Redirect Hardening:** [`SafeRedirectAndSizeInterceptor`](app/src/main/java/com/geoauto/app/networking/SafeRedirectAndSizeInterceptor.kt) blocks redirects from non-local origins to loopback, RFC 1918 private, link-local, ULA IPv6, `.local`, and unspecified (`0.0.0.0` / `::`) targets, and enforces a `512 KiB` (`524,288`-byte) EDR transport cap and a `5 MiB` tile cap. [`OgcEdrClient`](core/src/main/java/com/geoauto/app/data/OgcEdrClient.kt), [`NwsPointTelemetryClient`](app/src/main/java/com/geoauto/app/data/NwsPointTelemetryClient.kt), and [`OgcEndpointDiscoveryClient`](core/src/main/java/com/geoauto/app/data/network/OgcEndpointDiscoveryClient.kt) enforce bounded `512 KiB` streaming UTF-8 reads and cap CoverageJSON parameters, ranges, values, and summary output. [`CatalogRepository`](app/src/main/java/com/geoauto/app/catalog/CatalogRepository.kt) enforces `MAX_CATALOG_BYTES = 512 KiB` and `MAX_SIGNATURE_BYTES = 4 KiB`.
- **Deep-Link & Clipboard Hardening:** [`DeepLinkParser`](app/src/main/java/com/geoauto/app/ui/DeepLinkParser.kt) rejects cleartext `http://`, loopback, and LAN/private OGC endpoints, and [`MainActivity`](app/src/main/java/com/geoauto/app/ui/MainActivity.kt) / [`CustomOgcServerScreen`](app/src/main/java/com/geoauto/app/ui/ogc/CustomOgcServerScreen.kt) require explicit user confirmation before applying external link or QR-scanned endpoints. Diagnostics, portable configuration, and opt-in drive-track clipboard copies are size-bounded, sanitized, and flagged `ClipDescription.EXTRA_IS_SENSITIVE`.
- **Backup Exclusions:** [`backup_rules.xml`](app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml) exclude `ogc_credentials.xml`, `datastore/ogc_map_configuration.preferences_pb`, `datastore/geoauto_widget_viewport.preferences_pb`, `geosweep_last_location.xml`, optional `drive_tracks/`, `geoauto_drive_track_prefs.xml`, `widget_frames/`, `basemaps/`, `mbgl-offline.db*`, `cache/`, and `geoauto_boot_health.xml` from Android cloud backups and device-transfer backups.

### 3. API 33+ Ed25519 Signed-Catalog Verification

- [`Ed25519CatalogSignatureVerifier`](app/src/main/java/com/geoauto/app/catalog/CatalogSignatureVerifier.kt) and [`CatalogRepository`](app/src/main/java/com/geoauto/app/catalog/CatalogRepository.kt) verify detached Base64 Ed25519 signatures over remote catalog bytes on **Android 13+ (API 33+)** using `BuildConfig.CATALOG_ED25519_PUBKEY_HEX`, persist the verified `.sig` sidecar, and re-verify cached catalog payloads on every load.
- Verification **fails closed** to the bundled catalog asset ([`default_ogc_catalog.json`](app/src/main/assets/default_ogc_catalog.json)) whenever the device is below API 33, no public key is configured, or signature or schema-v2 validation fails.

### 4. Fair-Use Rate-Limit Circuit Breaker

- [`FairUseBackoffInterceptor`](core/src/main/java/com/geoauto/app/ogc/FairUseBackoffInterceptor.kt) honors HTTP `429`, `502`, and `503` responses (and trips a cooldown after 3 consecutive network/timeout failures) with bounded local per-host cooldowns so repeated client triggers do not send redundant upstream requests during cooldown. [`ServerClockInterceptor`](core/src/main/java/com/geoauto/app/networking/ServerClockInterceptor.kt) anchors `STALE >= 10 min` evaluations to trusted-host HTTP `Date` headers, ignoring cache-only responses and clamping clock skew to `±24 h`.

### 5. Android Auto Release Host Allowlist

- [`CarHostValidators`](app/src/main/java/com/geoauto/app/car/CarHostValidators.kt) enforces Google's Android Auto host allowlist (`androidx.car.app.R.array.hosts_allowlist_sample`) in non-debuggable release builds, restricting `ALLOW_ALL_HOSTS_VALIDATOR` to debuggable development builds only.

### 6. Zero Committed Signing Keys or PEMs

- Release APK signing reads from gitignored `keystore.properties` or `GEOSWEEP_*` environment variables ([`app/build.gradle.kts`](app/build.gradle.kts)).
- [`.gitignore`](.gitignore) excludes `*.pem`, `offline-keys/`, `keystore.properties`, `*.jks`, and `*.keystore`.

### 7. Email Authentication & Deliverability Runbook

To prevent domain spoofing on `support@geosweep.app` and `security@geosweep.app`, operators verify SPF, DKIM, and DMARC DNS records quarterly:

```sh
dig +short TXT geosweep.app
dig +short TXT _dmarc.geosweep.app
dig +short TXT default._domainkey.geosweep.app
```

---

## Verification Scope

See [`docs/implementation-status.md`](docs/implementation-status.md) for the exact separation between **implemented**, **unit-test/build verified**, and **runtime verified** security controls (including known gaps such as authenticated OGC endpoint testing and live Android Auto Desktop Head Unit validation).
