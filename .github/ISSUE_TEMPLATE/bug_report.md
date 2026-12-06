---
name: Bug Report
about: Report a reproducible bug on the GeoSweep Android app, home-screen widget, or Android Auto surface.
title: "[Bug]: "
labels: ["bug"]
---

> **Security Reminder:** **Never** paste Bearer tokens, API keys, private server passwords, or unredacted credentials/logs into a public GitHub issue. Use `Copy Sanitized Diagnostics` or `Copy Sanitized Config JSON` from the app, and redact any private URLs before posting.

## Affected Surface
- [ ] Phone (`MainActivity` / Compose HUD / MapLibre)
- [ ] Home-Screen Widget (`GeoMapAppWidget` / Jetpack Glance)
- [ ] Android Auto (`GeoCarAppService` / `CarMapRenderer`)
- [ ] Build / Tooling / Static Site

## Environment
- **Device or Emulator Model:** (e.g., Pixel 8, `GeoAuto_API_35`, DHU v2.0.0)
- **Android Version & API Level:** (GeoSweep supports Android 8.0+ / API 26+)
- **App Version / Git Commit:** (e.g., `0.1.0-draft` or commit SHA)
- **Network State:**
  - [ ] Wi-Fi
  - [ ] Cellular / 5G
  - [ ] Tailscale / VPN
  - [ ] Offline
- **Location Source:**
  - [ ] Simulated (emulator / mock GPS)
  - [ ] Physical GNSS / device sensors

## Steps to Reproduce
1.
2.
3.

## Expected Behavior
Describe what you expected to happen.

## Observed Behavior
Describe what actually happened, including exact error text or HTTP status codes.

## Sanitized Diagnostics & Logs
Paste sanitized diagnostics, `PortableConfig` JSON (stripped of credentials and query strings), or a redacted `logcat` excerpt below.
```text
(Paste sanitized diagnostics or redacted logcat here)
```
