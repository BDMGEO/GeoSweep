# Supercell v2 Brand Mark, Clear-Space & Color/Typography Token Spec

This specification defines the authoritative visual identity tokens for **GeoSweep** (`app.geosweep`), verified against `Color.kt`, `Type.kt`, `GeoSweepBrandComponents.kt`, `ic_launcher_foreground.xml`, `widget_preview_geosweep.xml`, `CarPalette.kt`, and `site/styles.css`.

---

## 1. Supercell v2 Brand Mark & Clear-Space Rules

### Emblem Anatomy
1. **Canvas / Backdrop:** Radial navy gradient `#162A4A` → `#090F1A` (`SweepNavy950`).
2. **Concentric Dashed Geodesic Rings (`#38BDF8`):** 3 concentric rings representing `1 mi`, `2.5 mi`, and `5 mi` at `0.85` / `0.70` / `0.48` opacity.
3. **Stepped 6-Band NEXRAD Supercell (9:00 / Lower-Left Quadrant, clipped inside outer ring):**
   - Band 1 (Light Rain): `#4ADE80`
   - Band 2 (Moderate Rain): `#16A34A`
   - Band 3 (Convective Core): `#FACC15`
   - Band 4 (Heavy Precip): `#F97316`
   - Band 5 (Severe Core): `#EF4444`
   - Band 6 (Extreme / Hail): `#B91C1C`
4. **Upper-Right Radar Sweep Wedge:** `#38BDF8` gradient (`0°–62°`) opposite the supercell so neither element muddies the other.
5. **Center Location Puck + Heading Arrow:** `#0284C7` (`SweepBlue600`) with crisp `#FFFFFF` stroke.

### Clear-Space & Minimum Sizing
- **Clear-Space Rule (`X` = height of emblem or wordmark cap-height):**
  - Maintain a minimum **`0.5×` clear zone** around the emblem/lockup on compact UI surfaces (headers, cards, badges).
  - Maintain a **`1.0×` clear zone** on hero banners, press kits, and print materials (reference: `site/assets/geosweep-brand-clearspace-guide.png`).
- **Adaptive Icon Safe Zone:** All critical geometry in `app/src/main/res/drawable/ic_launcher_foreground.xml` is strictly constrained within the center `66 × 66 dp` circle (`r <= 30 dp` on the `108 × 108 dp` viewport) to prevent clipping under Pixel Circle, One UI Squircle, and Android Auto rounded-square masks.
- **Minimum Sizes:** Emblem >= `24 dp` (UI) / `48 dp` (launcher); Horizontal Lockup >= `120 px` wide; Stacked Lockup >= `96 px` wide.
- **Do Not:** Recolor the 6 stepped supercell bands, swap the `#0284C7` GPS puck to another hue, stretch/skew the emblem, or place the full-color lockup on uncontrasted mid-tone grays.

### Static vs. Animated Surface Matrix (CRITICAL)
| Surface | Allowed Mark Variant | Implementation |
| :--- | :--- | :--- |
| **Phone In-App Loading / About** | Animated WebP (`geosweep_logo_animated.webp`) or Compose `GeoSweepEmblem` | `res/raw/geosweep_logo_animated.webp` (honors `ANIMATOR_DURATION_SCALE` / reduced motion). |
| **Website (`geosweep.app`)** | Static SVG or Animated WebP/GIF | Honors `@media (prefers-reduced-motion: reduce)` in `site/styles.css`. |
| **Jetpack Glance Home-Screen Widget** | **STATIC ONLY** | `GeoMapAppWidget` + `widget_preview_geosweep.xml` (`#090F1A`, `#0F172A`, `#38BDF8`, `#10B981`, `#F59E0B`). Animated loops are prohibited in `RemoteViews`. |
| **Android Auto (`GeoCarAppService`)** | **STATIC ONLY** | `CarIcon` static monochrome/adaptive vector + `GeoSweepCarPalette`. Continuous animation is prohibited by Car App Quality Guidelines. |

---

## 2. Verified Night HUD & Daylight Color Tokens

`GeoSweepTheme` deliberately disables Android wallpaper Dynamic Color (`Theme.kt`) so HUD contrast remains calibrated over radar reflectivity, satellite imagery, and vector/raster basemaps.

### Night HUD Tokens (Default / Low-Light)
| Token (`Color.kt`) | Hex | Role |
| :--- | :---: | :--- |
| `SweepNavy950` / `NightBgCanvas` | `#090F1A` | Deep canvas, icon backdrop, `onStatusWarn` / `onAccentRadar` |
| `SweepSlate900` / `NightSurfaceSolid` | `#0F172A` | HUD surface (`NightSurfaceGlass` = `#0F172A` @ 85% alpha; `hudSurface` @ 92% alpha) |
| `SweepSlate800` / `NightSurfaceElevated` | `#1E293B` | Elevated sheet cards & control containers |
| `SweepBorder` / `NightBorderSubtle` | `#334155` | `1 dp` HUD card & pill outlines |
| `SweepCyan400` / `NightAccentRadar` | `#38BDF8` | Range rings (`1 / 2.5 / 5 mi`), active timeline track, sweep accent |
| `SweepBlue600` / `NightAccentPrimary` | `#0284C7` | GPS location puck core & primary interactive buttons |
| `StatusLiveGreen` / `NightStatusLive` | `#10B981` | `LIVE` status badge & `Offline Ready` indicator |
| `StatusStaleAmber` / `NightStatusWarn` | `#F59E0B` | `STALE` lag warning pill (`STALE -6m`) |
| `StatusErrorRed` / `NightStatusError` | `#EF4444` | Error alerts & destructive delete actions |
| `NightTextPrimary` / `NightTextSecondary` | `#F8FAFC` / `#94A3B8` | Primary & secondary HUD typography |

### Daylight Tokens (High-Glare / Bright Cabin)
| Token (`Color.kt`) | Hex | Role |
| :--- | :---: | :--- |
| `DaySurface` / `DayBgCanvas` | `#F8FAFC` | Light canvas background |
| `DaySurfaceSolid` / `DaySurfaceGlass` | `#FFFFFF` | Daylight HUD pill/card surface (`DaySurfaceGlass` = `#FFFFFF` @ 92% alpha) |
| `DaySurfaceVariant` / `DaySurfaceElevated` | `#E2E8F0` | Elevated card & segmented control track |
| `DayBorderSubtle` | `#CBD5E1` | `1 dp` Daylight HUD card & pill outlines |
| `DayPrimary` / `DayAccentRadar` | `#0369A1` | Daylight primary accent, active timeline, & high-contrast range ring accent |
| `SweepBlue600` (`puckBlue`) | `#0284C7` | GPS location puck core (note: earlier draft `#1D78C1` is standardized to `#0369A1` / `#0284C7` in `Color.kt`) |
| `DayStatusLive` / `DayStatusWarn` / `DayStatusError` | `#059669` / `#D97706` / `#DC2626` | Daylight `LIVE`, `STALE`, and Error badges |
| `DayTextPrimary` / `DayTextSecondary` | `#0F172A` / `#475569` | High-contrast Daylight ink |

### Android Auto `CarColor` Pairs (`CarPalette.kt`)
- `NavigationCardBackground`: Light `#0369A1` / Dark `#0F172A`
- `IdentifyAccent`: Light `#0284C7` / Dark `#38BDF8`
- `StaleWarning`: Light `#B45309` / Dark `#F59E0B`

### Color Universal Design (Okabe–Ito) Radar Palette (`Color.kt`)
Toggleable in `Map Layers`: `#38BDF8` (Light), `#0072B2` (Moderate), `#F0E442` (Mod-Heavy), `#E69F00` (Heavy), `#CC79A7` (Severe), `#E11D48` (Extreme).

---

## 3. Typography & Tabular Numerals (`Type.kt` & `styles.css`)

- **Font Family:** System Sans-Serif (`Roboto` / `Inter`) for UI prose; Monospace (`Roboto Mono`) for coordinates, timestamps, and URLs.
- **Tabular Numerals (`fontFeatureSettings = "tnum"` / `.tnum`):**
  - **Enforced on:** `TelemetryNumericStyle`, `labelLarge/Medium/Small`, and all `GeoSweepMonoStyles` (`timestampPill`, `telemetryValue`, `coordinateBadge`) so live coordinates (`POINT(-94.5245 39.3553)`), `LIVE 11:35 PM` / `STALE -6m` timestamps, wind/temp readouts (`34.0 °F`), and latency/cache metrics (`1340 ms`, `85%`) never jitter horizontally during updates.
  - **Omitted on:** `bodyLarge`, `bodyMedium`, `bodySmall`, `headlineMedium/Small`, and `title*` to preserve natural kerning across enlarged accessibility font scales (`1.5×–2.0×`).
- **Shapes (`Shape.kt`):** `8 dp` (small chips), `12 dp` (cards/buttons), `16 dp` (bottom sheets & floating HUD bars).
