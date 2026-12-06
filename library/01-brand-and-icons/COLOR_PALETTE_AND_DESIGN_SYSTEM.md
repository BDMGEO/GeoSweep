# GeoSweep — Color Palette & Material 3 Design System

## 1. Design Philosophy
GeoSweep is an **instrument-grade geospatial HUD**. Colors must:
1. Keep **radar reflectivity, satellite infrared/visible clouds, and color-ramped OGC rasters** visually unobstructed.
2. Prevent night-driving glare on **Android Auto** head units and OLED screens (Samsung S22 Ultra, Pixel 11 Pro XL, standard Pixel).
3. Maintain **WCAG AA+ contrast (>= 4.5:1)** on floating translucent HUD cards over both bright satellite imagery and dark night basemaps.

---

## 2. Core Brand & Semantic Color Palette

### Dark / Night Mode (Primary & Android Auto Default)
| Token Name | Role | Hex | RGB | Usage |
| :--- | :--- | :--- | :--- | :--- |
| `SweepNavy950` | App Background / Deep Canvas | `#090F1A` | `9, 15, 26` | App background, splash screen, adaptive icon background |
| `SweepSlate900` | HUD Card Surface (92% alpha) | `#0F172A` | `15, 23, 42` | Bottom-left date stamp card, GPS/EDR HUD, playback bar |
| `SweepSlate800` | Elevated Surface / Sheet | `#1E293B` | `30, 41, 59` | Bottom sheets, Layer Manager, Diagnostics panel |
| `SweepBorder` | Subtle Hairline Border | `#334155` | `51, 65, 85` | 1dp card outlines for legibility over dark basemaps |
| `SweepCyan400` | Primary Brand Accent / Sweep | `#38BDF8` | `56, 189, 248` | Radar sweep arc, range rings (`1 / 2.5 / 5 mi`), active timeline track & moving dot |
| `SweepBlue600` | Location Puck Core | `#0284C7` | `2, 132, 199` | Solid blue GPS dot & directional heading arrow fill |
| `SweepTextPrimary` | Primary Typography | `#F8FAFC` | `248, 250, 252` | Coordinates, timestamps, EDR values |
| `SweepTextSecondary` | Secondary Typography | `#94A3B8` | `148, 163, 184` | Axis labels (`-6h`, `Now`), units, secondary metadata |

### Day / Light Mode (Phone Daylight & Android Auto Day Mode)
| Token Name | Role | Hex | RGB | Usage |
| :--- | :--- | :--- | :--- | :--- |
| `DaySurface` | HUD Card Surface (94% alpha) | `#F8FAFC` | `248, 250, 252` | Floating cards over daylight basemaps |
| `DaySurfaceVariant` | Secondary Container | `#E2E8F0` | `226, 232, 240` | Action chips, inactive track |
| `DayPrimary` | Primary Action / Accent | `#0369A1` | `3, 105, 161` | High-contrast blue buttons & timeline progress in sunlight |
| `DayTextPrimary` | Primary Typography | `#0F172A` | `15, 23, 42` | Crisp dark slate text |
| `DayTextSecondary` | Secondary Typography | `#475569` | `71, 85, 105` | Subtitles, `-6h`/`Now` labels |

### Status & Telemetry Accents
| Token Name | Role | Hex | Usage |
| :--- | :--- | :--- | :--- |
| `StatusLiveGreen` | Live Feed Active | `#10B981` | `LIVE` badge dot when newest frame is current |
| `StatusStaleAmber` | Feed Lag / Metered Warning | `#F59E0B` | `STALE` badge (>25m lag), metered cellular warning |
| `StatusErrorRed` | Offline / HTTP Error / Alert | `#EF4444` | EDR error, offline warning, severe threshold alert |

---

## 3. Typography & Layout Rules
- **Font Family:** System **Roboto** / **Inter** (sans-serif) with **`fontFeatureSettings = "tnum"` (tabular numerals)** on all latitude/longitude coordinates, speeds, timestamps, and EDR telemetry so numbers never jitter horizontally as values update.
- **Corner Radius:** `16dp` on bottom sheets, `12dp` on floating HUD cards (`TemporalDateStampOverlay`), `8dp` on compact status pills.
- **Responsive Spacing (Regular Pixel vs. Pixel XL / S22 Ultra):**
  - Always apply `Modifier.safeDrawingPadding()` on floating map overlays.
  - Keep `TemporalDateStampOverlay` constrained to `widthIn(min = 190.dp, max = 240.dp)` so it never crowds the bottom HUD on 6.1"–6.3" standard Pixel screens.
