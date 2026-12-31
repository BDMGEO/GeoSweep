# Screenshot Sanitization Checklist

Pre-publication sanitization checklist for **GeoSweep** (`app.geosweep`) screenshots across Android phone, Android Auto / Desktop Head Unit (DHU), home-screen widget, and `https://geosweep.app/` web captures.

> **Scope note:** Public v1.0 screenshots must only depict shipping v1.0 behavior (for example `OGC API - Tiles`, `OGC API - EDR`, Jetpack Glance widgets, and `app.geosweep` signed sideload builds). Do not stage or caption v1.1+ roadmap items as shipping.

## 1. Metadata & Format Hygiene

- [ ] Export final captures as clean **PNG** (UI/text/HUD screenshots) or **WebP** (photo/composite marketing images).
- [ ] Never commit or publish raw camera formats (`.dng`, `.cr2`, `.cr3`, `.nef`, `.arw`, `.heic` originals).
- [ ] Strip EXIF, GPS, XMP, ICC camera profiles, and device serial/model metadata before committing or uploading.
- [ ] Verify stripped output metadata with `exiftool` or equivalent before adding files to `site/` or `library/`:

```powershell
# Inspect metadata (confirm no GPS, serial, author, or timestamp leakage)
exiftool path\to\capture.png

# Strip all metadata in place (creates no backup file)
exiftool -all= -overwrite_original path\to\capture.png
```

- [ ] Confirm filenames are lowercase, descriptive, ASCII-only, and contain no user IDs, device serials, or personal timestamps.

## 2. Sensitive Content & Identity Scrub

- [ ] No personal notifications, message previews, emails, calendar alerts, or app badges in the notification shade or status bar.
- [ ] No personal Google/GitHub account names, avatars, or email addresses visible in Android settings, launchers, or browser chrome.
- [ ] No API keys, bearer tokens, Basic Auth credentials, Ed25519 private keys, keystore passwords, or signing secrets in UI fields, URLs, or terminal captures.
- [ ] No private LAN IP addresses (`192.168.x.x`, `10.x.x.x`, `172.16–31.x.x`), internal hostnames, or local machine usernames in custom `OGC API - Tiles` / `OGC API - EDR` endpoint inputs.
- [ ] No real home/work precise GPS coordinates unless intentionally replaced with a generic demo location (for example, an inland demo coordinate such as `-105.0, 40.0`).
- [ ] No copyrighted third-party map tiles, imagery, or logos displayed without attribution complying with `THIRD_PARTY_NOTICES.md`.

## 3. Capture Environment & Visual Quality

- [ ] Enable a clean status bar (for example, Android Demo Mode via `adb` or system settings) with neutral clock, full battery, clean signal, and zero unrelated icons.
- [ ] Check **Night HUD** and **Daylight** surface legibility: no clipped text, overlapping labels, or illegible map overlays.
- [ ] For Android Auto / DHU captures, confirm projection frame matches the intended head-unit aspect ratio and shows no debug overlays or host desktop windows around the frame.
- [ ] For widget captures, verify per-widget labels, boundary overlays, and timestamps display clean data (no stale/error banners unless specifically documenting offline/`STALE` behavior).
- [ ] For web captures (`https://geosweep.app/`), hide browser extensions, bookmarks bar, dev-tools docks, and personal autofill popups.

## 4. Truth-in-Advertising & Repo Policy

- [ ] Confirm captions describe GeoSweep as **"open-standards, source-available"** under **PolyForm Noncommercial 1.0.0** (never `"open source"`).
- [ ] Use spaced hyphens in labels and captions: `OGC API - Tiles` and `OGC API - EDR`.
- [ ] Do not alter screenshots to hide real latency, `STALE` states, or missing features when using them as QA or hardware-verification evidence.
- [ ] Clearly label **emulator / DHU** captures versus **physical-device** captures; never present an emulator capture as physical hardware proof.

## 5. Final Gate

- [ ] Visual review at 100% zoom confirms no residual PII, tokens, or artifacts.
- [ ] File size meets target budget (see [media-pipeline.md](media-pipeline.md)).
- [ ] Run `python tools/checks/validate_site.py` if any asset under `site/` was added or replaced.
