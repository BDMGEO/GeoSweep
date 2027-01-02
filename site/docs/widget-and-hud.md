Widgets, Geodesy & Accessibility

# Glance Widgets, Range Rings, & HUD Controls

How GeoSweep's resizable Jetpack Glance widgets, WGS84 concentric range rings, Colorblind-Safe (CUD)
radar palette, and 3-strike Safe Mode recovery work together for glanceable situational awareness.

## Responsive Jetpack Glance Widgets (`SizeMode.Responsive`)

Built on Jetpack Glance `1.2.0` and WorkManager `2.12.0`,
GeoSweep's home-screen widget renders a full-bleed radar canvas across four responsive size buckets
(`110×110`, `180×110`, `250×110`, and `250×220 dp`) with the bottom control bar removed across all sizes:

### Interactive Top-Header Status Pill

The top ribbon displays the GeoSweep icon and an interactive `LIVE` / `STALE` / `PAUSED` / `LOADING...` / `Offline` pill. Tapping `LIVE` pauses periodic background sync; tapping `PAUSED` or `Offline` triggers a single latest-frame fetch while remaining paused. Tapping the map body launches `MainActivity` at the widget's viewport.

### Reconfigurable Preview & Offline Fallback

`GeoWidgetConfigActivity` lets you pan and zoom an offline preview map, switch between GPS follow and pinned WGS84 coordinates, and toggle Range Rings, Blue Location Dot, and Live Background Updates independently. Periodic sync honors `NetworkType.UNMETERED`, battery-not-low, and Power Saver guards; interactive refreshes use `NetworkType.CONNECTED`.

- Snapshot coverage. Each refresh requests only overlay tiles that overlap the widget. Beyond the source zoom limit, the widget fetches each parent tile once and crops it for the visible area.

- Per-widget settings. Each widget keeps its own viewport and saved snapshot.

- Static iconography: Home-screen widgets always use the static Supercell v2 mark and respect launcher dark and light contrast.

## Spherical Great-Circle Range Rings & Heading Fusion

- True geodesic distance: `RangeRingGeometryBuilder` computes 72-vertex spherical great-circle rings at `1 mi, 2.5 mi, and 5 mi` (or `1.6 km, 4.0 km, and 8.0 km` when Metric units are selected in Settings & About).

- ±180° Antimeridian splitting: Rings crossing the International Date Line split cleanly into `MultiLineString` segments so lines never stretch horizontally across the world map.

- Stationary-to-driving heading fusion: Uses magnetometer compass while stationary and smoothly transitions to GPS course-over-ground with dual-threshold hysteresis (`2.2 / 1.2 m/s`, `α = 0.25` angular smoothing).

- Cold-start location seeding: Hydrates your last valid fix from backup-excluded app-private storage (`geosweep_last_location.xml`, persisted on moves `≥ 250 m`) and seeds from the platform last-known location before the first live GNSS callback (v1.0.1 used `FusedLocationProviderClient.lastLocation`; v1.1.2 uses `PlatformLocationSource`)—keeping `hasGpsFix` false so seeded coordinates never overwrite a live fix or trigger automatic OGC API - EDR queries or drive-track writes.

## Location Services & Heading

Android location updates are shared by active map, widget, and related consumers; the app uses platform location updates and a fused heading that combines compass orientation while stationary with course over ground while moving. Location permission and device settings control access. A seeded last-known position may appear before a live fix, so a displayed position alone does not establish current GNSS lock.

The [GNSS dashboard](./diagnostics-and-recovery.html#gnss) explains receiver status, accuracy, and its four diagnostic lenses. Heading and position quality depend on the handset, receiver, sky view, and surrounding obstructions.

## Colorblind-Safe (CUD) Radar Palette & Accessibility

Standard green-yellow-red NEXRAD reflectivity ramps can collapse for red-green color vision deficiency.
GeoSweep includes an optional Color Universal Design (CUD / Okabe-Ito) radar palette pairing
high-separation sky-blue, yellow, orange, and magenta reflectivity steps with distinct non-color ring styles:

- 1 mi inner ring: Solid stroke

- 2.5 mi middle ring: Dashed stroke

- 5 mi outer ring: Dotted stroke

- Touch & font scaling: All primary HUD buttons maintain ≥ 48 dp touch targets, tabular numerals (`tnum`), TalkBack state descriptions, and non-clipping layouts up to 1.5×–2.0× system font scaling.

## 3-Strike Safe Mode Recovery

If a malformed custom OGC style or corrupted cache triggers 3 rapid crashes within 10 seconds before
GeoSweep reaches a 5-second healthy startup mark, `SafeModeRecoveryScreen` opens
automatically and pauses live layers. From there you can Reset Catalog to Defaults,
Clear Ephemeral Tile Cache (leaving offline basemaps intact), Export Crash Diagnostics,
and Restart GeoSweep. See [Diagnostics & Safe Mode](./diagnostics-and-recovery.html) for full details.

## FTUE Safety Notice, Denied-GPS Fallback, & `.geojsonl` Drive Tracks

- One-shot FTUE Safety Notice: First-time launch displays a concise driving-safety and local-privacy notice once before entering the HUD.

- Non-blocking Denied-GPS fallback: Denying location permission shows a dismissible banner while keeping pan and zoom, 6-hour radar playback, and tap-to-identify OGC API - EDR fully functional.

- Opt-in RFC 8142 `.geojsonl` drive tracks: Local drive-track logging is off by default. When explicitly enabled in Settings & About, tracks are written only to app-private storage, excluded from cloud and device backups, and erasable in one tap via Delete All Tracks.
