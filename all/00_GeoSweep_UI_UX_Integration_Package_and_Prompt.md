# **GeoSweep UI/UX Integration Package & Coding Agent Prompt**

**Package Folder:** GeoSweep Assessment / 2026-12-06\_GeoSweep\_UI\_UX\_Integration\_Package  
**Date:** December 6, 2026  
**Target Platform:** Android (Jetpack Compose, Jetpack Glance, AndroidX Car App Library / Android Auto Coolwalk)  
**Target Baseline:** applicationId \= "app.geosweep", compileSdk \= 36, targetSdk \= 36, MapLibre Native 16 KB aligned

# **Part 1: Ready-to-Paste Coding Agent Prompt**

Copy and paste the prompt below into your coding agent (Android Studio Agent, Claude Code, Gemini CLI, or Codex) alongside this specification document and the 14 numbered reference mockup images in this folder:PROMPT START

You are a Senior Android UI/UX Engineer specializing in Jetpack Compose, MapLibre Native, Jetpack Glance, and the AndroidX Car App Library (Android Auto Coolwalk).Your task is to implement the approved GeoSweep UI/UX overhaul defined in `00_GeoSweep_UI_UX_Integration_Package_and_Prompt` and visually referenced by the 14 numbered mockup files (`01_Main_Map_HUD_Night_Slim_Zoom.jpg` through 14\_Android\_Auto\_Parked\_Handoff\_and\_Daylight\_Ref.jpg) in this package.**Execution Rules:**

1. **Follow the Design Tokens Strictly:** Implement all Night HUD (`#090F1A`, `#0F172A`, `#1E293B`, `#38BDF8`, `#10B981`, `#F59E0B`) and Daylight (`#F8FAFC`, `#FFFFFF`, `#0369A1`, `#0F172A`) tokens in `GeoSweepTheme` before modifying individual screens. Use tabular monospace numerals (`fontFeatureSettings = "tnum"`) for all timestamps, coordinates, latencies, and telemetry values.  
2. **Respect Approved Navigation Controls:** Do NOT add on-screen pan D-pad buttons or Android Auto directional pan chevrons. Map panning must be direct 1-finger touch drag on mobile and `SurfaceCallback.onScroll` (plus native rotary focus traversal) on Android Auto. Include only the slim, compact `+` / `−` zoom pill (`SlimZoomPill`, \~38dp visual width with 48dp accessible touch target) in the lower-right corner above the timeline scrubber on mobile and in the lower-right `MapActionStrip` on Android Auto.  
3. **Clean Up Known Mockup Artifacts:** While implementing, apply all 4 cleanup rules in Section D: (a) use the crosshair Identify icon on the 3rd right-rail button in both Night and Daylight modes and render range-ring labels on a single axis, (b) use monotonic dBZ breaks on the Colorblind CUD legend bar, (c) render only one Unmetered/Metered badge on the Diagnostics Network card and omit hex spec labels from Android Auto Parked Setup buttons, and (d) pull verified Safety Notice copy from `strings.xml`.  
4. **Enforce Privacy & Automotive Safety Boundaries:** Never auto-trigger background 500m EDR `identifyAt()` calls (explicit tap only); keep `Record RFC 8142 .geojsonl Tracks` OFF by default; wrap Android Auto `Setup on Phone` in `ParkedOnlyOnClickListener`; gate 6-hour animated radar playback on Android Auto via `CarHardwareManager` (`speedMps >= 0.5f` pauses and snaps to latest static frame); never hardcode secrets or log tokens.  
5. **Work Incrementally & Verify:** Implement in the order of Section E (Theme & Reusable Primitives \-\> Main Map HUD & Edge States \-\> Bottom Sheets & Utility Screens \-\> FTUE \-\> Glance Widgets \-\> Android Auto). After each milestone, run `./gradlew :app:testDebugUnitTest :app:lintVitalRelease` and fix all warnings/failures before moving to the next screen. If a requirement in Section D (Unresolved Questions) blocks an implementation decision, stop and ask for confirmation before guessing.

**PROMPT END**

# **Part 2: Package File Map & Screen Inventory**

| \# | Mockup File in This Folder | Screen / Feature Name | Surface & Orientation | Key Visible Feature(s) |
| :---- | :---- | :---- | :---- | :---- |
| 1 | 01\_Main\_Map\_HUD\_Night\_Slim\_Zoom.jpg | Main Map HUD (Night) | Mobile, Portrait (9:16) | Live NEXRAD radar, 1 / 2.5 / 5 mi geodesic rings, LIVE 19:55 UTC pill, 4-button right rail, slim \+/− zoom pill, \-6h to Now scrubber |
| 2 | 02\_Main\_Map\_HUD\_Daylight\_Slim\_Zoom.jpg | Main Map HUD (Daylight) | Mobile, Portrait (9:16) | High-contrast daylight vector basemap, deep ocean blue rings/controls, frosted white LIVE pill, slim \+/− zoom pill, 6-hour scrubber |
| 3 | 03\_Map\_HUD\_Edge\_States\_Stale\_429\_CUD.jpg | Map HUD Edge States (Stale/429 & Colorblind CUD) | Mobile, Portrait pair | Amber STALE \-35m pill, Rate limited (429) \- retrying in 45s chip, tunnel SIGNAL LOSS state, Okabe-Ito CUD dBZ radar palette with solid/dashed/dotted rings |
| 4 | 04\_OGC\_Point\_Identify\_Telemetry\_Sheet.jpg | OGC Point Identify Telemetry Sheet | Mobile, Portrait (9:16) | Map crosshair pin, Point Identify bottom sheet, POINT(-75.5602 39.0707) badge, Imperial/Metric toggle, 2x2 telemetry cards, NOAA/NWS OGC API \- EDR footer |
| 5 | 05\_OGC\_Layer\_Manager\_Sheet.jpg | OGC Layer Manager Sheet | Mobile, Portrait (9:16) | Map Layers sheet, toggles & opacity sliders for US NEXRAD, NASA SatCORPS, OpenFreeMap, Radar Palette toggle, collapsed Advanced & Custom OGC Server row |
| 6 | 06\_Custom\_OGC\_Server\_Portable\_Config.jpg | Custom OGC Server & Portable Config | Mobile, Portrait (9:16) | OGC API Endpoint URL input, Valid WebMercatorQuad badge, Bearer Token Keystore AES-GCM card, Import JSON / QR & Export Config, Save and Connect CTA |
| 7 | 07\_Offline\_Basemaps\_Manager.jpg | Offline Basemaps Manager | Mobile, Portrait (9:16) | Cyan dashed viewport preview, Persistent Basemaps storage meter, Delaware Coast Region active download card (68%, Z4-Z12), Chesapeake Corridor saved row, Download Current Viewport CTA |
| 8 | 08\_Onboarding\_FTUE\_Denied\_GPS.jpg | Onboarding FTUE & Denied-GPS Flow | Mobile, Portrait pair | One-shot Safety & Live Data Notice modal (I Understand), non-blocking GPS off \- viewing map and radar banner with Enable GPS pill |
| 9 | 09\_Network\_OGC\_Diagnostics\_Sheet.jpg | Network & OGC Diagnostics Sheet | Mobile, Portrait (9:16) | 5G \+ Tailscale VPN latency card, Signed Catalog Verified (Ed25519) card, Cache & Storage breakdown (Clear Cache), Export Redacted Log & Run Endpoint Check |
| 10 | 10\_Safe\_Mode\_Recovery\_Screen.jpg | Safe-Mode Recovery Screen | Mobile, Portrait (9:16) | Amber shield header, 3 recovery action cards (Reset Catalog to Defaults, Clear Ephemeral Tile Cache, Export Crash Diagnostics), Restart GeoSweep CTA |
| 11 | 11\_Settings\_and\_About\_Screen.jpg | Settings & About Screen | Mobile, Portrait (9:16) | Theme & Units segmented pills, Record RFC 8142 .geojsonl Tracks toggle \+ Export Tracks, Zero Ad SDKs • Zero Analytics • On-Device GPS badge, legal/license rows |
| 12 | 12\_Home\_Screen\_Glance\_Widgets\_4x2\_2x2.jpg | Home-Screen Glance Widgets | Launcher (4x2 & 2x2) | 4x2 wide widget with 4 bottom buttons (Zoom Out, Zoom In, Recenter, Refresh), 2x2 compact active widget (no buttons), 2x2 offline amber fallback (Offline \- Cached 19:30) |
| 13 | 13\_Android\_Auto\_Coolwalk\_Live\_Radar\_Compact\_Zoom.jpg | Android Auto Coolwalk Live Radar | Car Head Unit (16:9) | Left dock rail (Recenter, Range Rings, Identify, Layers, muted Play with PAUSED DRIVING lock), LIVE 19:55 pill, compact \+/− zoom pill, split-screen navigation coexistence |
| 14 | 14\_Android\_Auto\_Parked\_Handoff\_and\_Daylight\_Ref.jpg | Android Auto Parked-Only Setup Handoff | Car Head Unit (16:9) | GeoSweep Setup MessageTemplate, "Location permission is not enabled yet. Park safely to finish setup on your phone.", Setup on Phone & View Map Only buttons |

# **Part 3: Per-Screen Implementation Specifications**

## **1\. Main Map HUD (Night & Daylight)**

* **Screen Name:** `MainMapHudScreen` \| **Package:** `app.geosweep.ui.map` (migrating from `com.geoauto.app` prior to Play Store upload)  
* **Purpose:** Primary live geospatial situational-awareness canvas displaying vector basemap, NEXRAD/OGC raster layers, geodesic distance rings, and 6-hour temporal radar playback.  
* **Layout & Hierarchy:** Full-bleed edge-to-edge `Box` wrapping MapLibre `MapView` (`map_libre_canvas`) with `WindowInsets.safeDrawing` padding on floating HUD chrome:  
  * `hud_timestamp_pill`: Top-center (`paddingTop = 12.dp`), adaptive width (`widthIn(min = 180.dp)` with text wrap at 1.5x-2.0x font scale), emerald `10.dp` `hud_status_dot`, `"LIVE"`, and monospace `"19:55 UTC"`.  
  * `hud_action_rail`: Top-right (`paddingEnd = 12.dp`, `paddingTop = 64.dp`, `spacedBy(10.dp)`), 4 `48.dp x 48.dp` touch targets (`44.dp` visual, `12.dp` radius): `btn_layers`, `btn_range_rings`, `btn_identify`, `btn_recenter`.  
  * `hud_zoom_pill`: Bottom-right above scrubber (`paddingEnd = 12.dp`, `paddingBottom = 12.dp`), slim `38.dp` visual width (`48.dp` min touch width, `18.dp` radius) containing `btn_zoom_in` (`+`), `1.dp` divider, `btn_zoom_out` (`−`). No pan buttons.  
  * `hud_timeline_scrubber`: Bottom-center (`fillMaxWidth()`, `paddingHorizontal = 16.dp`, `paddingBottom = 16.dp`, `heightIn(min = 64.dp)`, `24.dp` radius), `btn_play_pause` (`44.dp` circle) and `slider_radar_timeline` (`-6h`, `-4h`, `-2h`, `Now`).  
* **Interactions & Accessibility:** 1-finger drag pans map and disengages Follow Mode (highlighting `btn_recenter`); `+`/`−` animate smooth \+/-1.0 zoom steps with haptics; register `setSystemGestureExclusionRects` around `hud_timeline_scrubber`; announce active frame via TalkBack `stateDescription`.  
* **Assets:** `ic_hud_layers.xml`, `ic_hud_rings.xml`, `ic_hud_identify.xml`, `ic_hud_recenter.xml`, `ic_hud_zoom_in.xml`, `ic_hud_zoom_out.xml`, `ic_hud_play.xml`, `ic_hud_pause.xml`, `ic_user_puck_chevron.xml`.

## **2\. Map HUD Edge States (Stale/429 & Colorblind CUD)**

* **Screen Name:** `MapHudEdgeStateOverlays` \| **Package:** `app.geosweep.ui.map.overlays`  
* **Purpose:** Communicates degraded network/GNSS states (`STALE -35m`, HTTP `429` retry countdown, tunnel `SIGNAL LOSS`) and provides a Color Universal Design (Okabe-Ito) colorblind-safe radar palette with distinct solid (`1 mi`), dashed (`2.5 mi`), and dotted (`5 mi`) ring strokes.  
* **UI IDs:** `hud_stale_pill` (`#F59E0B` fill, `#090F1A` text), `hud_backoff_chip` (`"Rate limited (429) - retrying in 45s"` \+ `btn_dismiss_backoff`), `hud_cud_legend_card` (bottom-left `168.dp` wide, monotonic dBZ ticks).  
* **Integration:** Observe `FreshnessClockEvaluator` (anchored to HTTP `Date` headers) and `FairUseBackoffInterceptor`.

## **3\. OGC Point Identify Telemetry Sheet**

* **Screen Name:** `OgcPointIdentifySheet` \| **Package:** `app.geosweep.ui.identify`  
* **Purpose:** Displays on-demand OGC API \- EDR environmental telemetry for a user-tapped map coordinate.  
* **Layout & UI IDs:** Material 3 `ModalBottomSheet` over `map_identify_crosshair` SymbolLayer: `txt_identify_title` (`"Point Identify"`), `toggle_identify_units` (`Imperial` \| `Metric`), `badge_identify_coords` (`"POINT(-75.5602 39.0707)"` CRS84 longitude-first), 2x2 grid (`card_temp`, `card_wind`, `card_precip`, `card_dewpoint` in `24sp` Bold Monospace `tnum`), footer `txt_edr_attribution` (`"NOAA / NWS OGC API - EDR"`) \+ `badge_edr_live`.  
* **Interactions:** Fire `OgcEdrClient.identifyAt(lon, lat)` only on explicit user tap (never background 500m polling). Show 4 skeleton cards while loading and inline `"Endpoint unavailable"` with `Retry` / `Switch Server` on error.

## **4\. OGC Layer Manager Sheet**

* **Screen Name:** `OgcLayerManagerSheet` \| **Package:** `app.geosweep.ui.layers`  
* **Purpose:** Manages active OGC raster/basemap layers, opacity sliders, Classic vs. Colorblind CUD radar palette, and progressive disclosure to custom OGC server settings.  
* **UI IDs:** `txt_layers_title` (`"Map Layers"`), `btn_layers_close`, `card_layer_nexrad` (ON 75% \+ dBZ bar), `card_layer_satcorps` (OFF), `card_layer_basemap` (ON), `toggle_radar_palette` (`Classic NEXRAD` \| `Colorblind CUD`), `row_advanced_ogc` (`"Advanced & Custom OGC Server"`).  
* **Interactions:** Toggling `US NEXRAD` ON immediately activates the 6-hour timeline scrubber; show out-of-CONUS hint if viewport is outside US radar coverage.

## **5\. Custom OGC Server & Portable Config Screen**

* **Screen Name:** `CustomOgcServerScreen` \| **Package:** `app.geosweep.ui.ogc`  
* **Purpose:** Configures custom OGC API \- Tiles/EDR endpoints, Android Keystore AES-GCM Bearer tokens, and portable JSON/QR import/export.  
* **UI IDs:** `btn_back`, `btn_qr_scan`, `input_ogc_url` (`KeyboardType.Uri`, validates HTTPS \+ `{z}/{y}/{x}`), `badge_url_validation` (`"Valid WebMercatorQuad"`), `switch_bearer_auth`, `input_bearer_token` (masked), `badge_keystore_encryption` (`"Encrypted via Android Keystore (AES-GCM)"`), `btn_import_config` (`"Import JSON / QR"`), `btn_export_config` (`"Export Config"`), `txt_export_privacy_note` (`"Credentials are never exported in plaintext."`), `btn_save_connect`.  
* **Integration:** Backed by `AndroidKeystoreOgcCredentialProvider` and `PortableConfigCodec`; request `CAMERA` permission just-in-time only on `btn_qr_scan`.

## **6\. Offline Basemaps Manager**

* **Screen Name:** `OfflineBasemapsScreen` \| **Package:** `app.geosweep.ui.offline`  
* **Purpose:** Downloads, pauses, monitors, and deletes persistent offline vector basemap regions isolated from ephemeral radar caches.  
* **UI IDs:** `offline_map_preview` (`180.dp` with cyan dashed bounding box), `card_storage_meter` (`"Persistent Basemaps"`, `"142 MB used"` / `"4.2 GB free"`), `card_active_download` (`"Delaware Coast Region"`, `"124 / 182 tiles"`, `"Z4-Z12"`, `68%`, `btn_pause_resume`), `row_saved_region` (`"Chesapeake Corridor"`, `"Offline Ready"`, `btn_delete_region`), sticky `btn_download_viewport`.  
* **Integration:** Uses MapLibre `OfflineManager` via `127.0.0.1` loopback style server inside a foreground/user-initiated transfer job; exclude `mbgl-offline.db` and `basemaps/` in `backup_rules.xml`.

## **7\. Onboarding FTUE & Denied-GPS Flow**

* **Screen Name:** `GeoSweepFtueGate` \| **Package:** `app.geosweep.ui.ftue`  
* **Purpose:** Displays one-shot `Safety & Live Data Notice` on first launch and keeps the map immediately browsable if GPS is denied.  
* **UI IDs:** `dialog_safety_notice` (`ic_safety_radar`, `txt_safety_title`, `txt_safety_body`, `btn_safety_accept` `"I Understand"`), `banner_gps_off` (`"GPS off - viewing map and radar"` \+ `btn_enable_gps` `"Enable GPS"`).  
* **Interactions:** Never fire system permission prompts on cold start; show contextual rationale on tap; swap chip to `"Settings"` if permanently denied.

## **8\. Network & OGC Diagnostics Sheet**

* **Screen Name:** `DiagnosticsSheet` \| **Package:** `app.geosweep.ui.diagnostics`  
* **Purpose:** Zero-tracker field diagnostics for transport/VPN, Ed25519 signed catalog verification, fair-use backoff, and cache storage.  
* **UI IDs:** `card_diag_network` (`"5G + Tailscale VPN"`, single `"Unmetered"` badge, `"Latency: 42 ms"`), `card_diag_catalog` (`"Signed Catalog Verified (Ed25519)"`, `"Basemap Active: OpenFreeMap Dark"`, `"Fair-Use Backoff: Clear"`), `card_diag_storage` (`"Ephemeral Radar Cache 28 MB"`, `"Persistent Basemaps 142 MB"`, `btn_clear_ephemeral_cache`), `btn_export_redacted_log`, `btn_run_endpoint_check`.

## **9\. Safe-Mode Recovery Screen**

* **Screen Name:** `SafeModeRecoveryScreen` \| **Package:** `app.geosweep.ui.recovery`  
* **Purpose:** Intercepts 3-strike startup crash loops, pausing live map layers and offering non-destructive recovery without initializing MapLibre.  
* **UI IDs:** `ic_recovery_shield` (`#F59E0B`), `txt_recovery_title` (`"Safe-Mode Recovery"`), `card_reset_catalog` (`"Reset Catalog to Defaults"`), `card_clear_cache` (`"Clear Ephemeral Tile Cache"`), `card_export_crash` (`"Export Crash Diagnostics"`), `btn_restart_app` (`"Restart GeoSweep"`).

## **10\. Settings & About Screen**

* **Screen Name:** `SettingsAboutScreen` \| **Package:** `app.geosweep.ui.settings`  
* **Purpose:** Centralizes Theme/Units preferences, opt-in local drive-track logging, and privacy/legal attribution.  
* **UI IDs:** `toggle_theme` (`Auto` \| `Night HUD` \| `Daylight`), `toggle_units` (`Imperial (mi)` \| `Metric (km)`), `switch_drive_tracks` (`"Record RFC 8142 .geojsonl Tracks"`, defaults to OFF), `btn_export_tracks`, `badge_privacy_zero_sdks` (`"Zero Ad SDKs • Zero Analytics • On-Device GPS"`), `row_privacy_policy` (`https://geosweep.app/privacy`), `row_safety_disclaimer`, `row_oss_licenses`.

## **11\. Home-Screen Glance Widgets (4x2 & 2x2)**

* **Screen Name:** `GeoMapAppWidget` \| **Package:** `app.geosweep.widget`  
* **Purpose:** Adaptive home-screen radar glance widget with offline caching.  
* **Responsive Breakpoints (`SizeMode.Responsive`):** Compact (`< 230.dp` width / `2x2`): map \+ header \+ `LIVE 19:55` pill only (no buttons); Wide (`>= 230.dp` / `4x2`): adds 4 equal-weight `48.dp` buttons (`Zoom Out`, `Zoom In`, `Recenter`, `Refresh`); Offline Fallback: amber `Offline - Cached 19:30` pill \+ `"Showing cached radar data / No connection"`.  
* **Integration:** Namespace DataStore viewports and snapshot PNGs by `appWidgetId`, raise `minResizeWidth` to `180dp`, and constrain `WidgetSnapshotWorker` to `NetworkType.CONNECTED`.

## **12\. Android Auto Coolwalk Live Radar**

* **Screen Name:** `GeoWeatherCarScreen` / `GeoMapCarScreen` \| **Package:** `app.geosweep.auto`  
* **Purpose:** Glanceable in-vehicle weather radar in passive Coolwalk split-screen coexistence alongside turn-by-turn navigation.  
* **Layout & Interactions:** Left `ActionStrip` (`Recenter`, `Range Rings`, `Identify`, `Layers`, muted Play with amber `PAUSED DRIVING` lock badge); lower-right `MapActionStrip` (`+` / `−` only; no pan chevrons); `CarTimelineStampView` (`LIVE 19:55`, \>= 24dp). Direct touch panning via `SurfaceCallback.onScroll`; `CarHardwareManager` pauses 6-hour playback when `speedMps >= 0.5f`; cap `CarMapRenderer` at 30 fps (10 fps under severe thermal pressure).

## **13\. Android Auto Parked-Only Setup Handoff**

* **Screen Name:** `ParkedPhoneSetupScreen` \| **Package:** `app.geosweep.auto`  
* **Purpose:** Safely gates Android Auto launch when `ACCESS_FINE_LOCATION` is not yet granted.  
* **Layout & Interactions:** Car App Library `MessageTemplate` (`"GeoSweep Setup"`, `"Location permission is not enabled yet. Park safely to finish setup on your phone."`, `"Setup on Phone"` wrapped in `ParkedOnlyOnClickListener`, and `"View Map Only"`). Auto-pops on `onResume` once location permission is granted.

# **Part 4: Shared Design Tokens & Reusable Components**

| Token Name | Night HUD (Dark) | Daylight (Light) | Usage |
| :---- | :---- | :---- | :---- |
| bgCanvas | \#090F1A | \#F8FAFC | Screen & map base background |
| surfaceGlass | \#0F172A (85% alpha) | \#FFFFFF (92% alpha) | Floating HUD pills, bottom sheets, scrubber |
| surfaceElevated | \#1E293B | \#E2E8F0 | Cards, buttons, inactive controls |
| borderSubtle | \#334155 | \#CBD5E1 | 1dp glass borders & dividers |
| accentRadar | \#38BDF8 | \#0369A1 | Range rings, active toggles, sliders, HUD icons |
| accentPrimary | \#0284C7 / \#2563EB | \#0369A1 | Primary CTAs (Save, Download, Restart) |
| statusLive | \#10B981 | \#059669 | LIVE dot, Offline Ready, Ed25519 verified |
| statusWarn | \#F59E0B | \#D97706 | STALE pill, Offline \- Cached, PAUSED DRIVING |
| statusError | \#EF4444 | \#DC2626 | 429 chip accent, delete trash icon |
| textPrimary | \#F8FAFC | \#0F172A | Titles, telemetry values |
| textSecondary | \#94A3B8 | \#475569 | Subtitles, metadata, timestamps |

**Reusable Compose Primitives (`app.geosweep.ui.components`):** `HudGlassCard`, `LiveStatusPill`, `SlimZoomPill`, `SegmentedOptionRow`.

# **Part 5: Unresolved Questions, Mockup Cleanups & Integration Checklist**

## **Unresolved Product Confirmations**

* **Point Identify Trigger:** Immediate single-tap on map vs. active inspect mode toggled by `btn_identify`.  
* **Unit Toggle Scope:** Whether `Imperial`/`Metric` inside `OgcPointIdentifySheet` updates global preferences or is sheet-local.  
* **Layer Manager Advanced Row:** Inline accordion expansion vs. navigating to full-screen `CustomOgcServerScreen`.  
* **Offline Filter Icon:** Confirm whether top-right tune icon controls zoom range (`Z4-Z12`) or Wi-Fi-only downloads.

## **Mockup Artifacts to Clean Up in Code**

* Replace Daylight HUD 3rd right-rail magnifying glass with crosshair `Identify` icon and render range-ring labels on one axis.  
* Fix duplicate `15` tick on `CUD dBZ` legend bar to monotonic dBZ steps.  
* Remove duplicate `"Unmetered"` badge in `DiagnosticsSheet` and spec hex labels (`#2563eb`, `#334155`) from `ParkedPhoneSetupScreen`.  
* Pull verified `strings.xml` copy for `Safety & Live Data Notice`.

## **Integration Checklist**

- [ ] Lock `applicationId = "app.geosweep"`, `compileSdk = 36`, `targetSdk = 36`, and 16 KB-aligned MapLibre Native.  
- [ ] Implement `GeoSweepTheme` tokens and reusable primitives (`HudGlassCard`, `LiveStatusPill`, `SlimZoomPill`, `SegmentedOptionRow`).  
- [ ] Implement `MainMapHudScreen` (direct touch pan, `SlimZoomPill`, gesture-excluded 6-hour scrubber, `SavedStateHandle`) and `MapHudEdgeStateOverlays`.  
- [ ] Wire `OgcPointIdentifySheet`, `OgcLayerManagerSheet`, `CustomOgcServerScreen`, `OfflineBasemapsScreen`, `DiagnosticsSheet`, `SafeModeRecoveryScreen`, and `SettingsAboutScreen`.  
- [ ] Wire `GeoSweepFtueGate` with one-shot Safety Notice and non-blocking `GPS off` banner.  
- [ ] Update `GeoMapAppWidget` with `SizeMode.Responsive` (4x2 vs. 2x2), per-`appWidgetId` state isolation, and `NetworkType.CONNECTED`.  
- [ ] Update Android Auto (`ParkedPhoneSetupScreen`, `GeoWeatherCarScreen`, `CarHardwareManager` park-only animation gate, compact `+`/`−` `MapActionStrip`, 30 fps cap).  
- [ ] Run `./gradlew :app:testDebugUnitTest :app:lintVitalRelease :app:bundleRelease`, verify 1.5x/2.0x font scaling and TalkBack, test 2x2/4x2 widgets, and complete a live Android Auto DHU pass.

