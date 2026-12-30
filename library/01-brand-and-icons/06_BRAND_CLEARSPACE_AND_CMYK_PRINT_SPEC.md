# GeoSweep — Brand Clear-Space, CMYK Print Swatches, & Badge Compliance

Visual reference sheet: `graphics/geosweep-brand-clearspace-guide.png`

---

## 1. Complete Screen (HEX / RGB) & Print (CMYK) Swatch Table

| Token / Swatch | Role | HEX | RGB | CMYK (Print Approx.) |
| :--- | :--- | :---: | :---: | :---: |
| **`SweepNavy950`** | Deep Canvas / Icon BG | `#090F1A` | `9, 15, 26` | `C85 M70 Y50 K75` (280% TAC) |
| **`SweepSlate900`** | HUD Surface | `#0F172A` | `15, 23, 42` | `C88 M74 Y46 K65` |
| **`SweepSlate800`** | Elevated Sheet | `#1E293B` | `30, 41, 59` | `C82 M65 Y40 K50` |
| **`SweepCyan400`** | Radar Sweep & Range Rings | `#38BDF8` | `56, 189, 248` | `C68 M10 Y0 K0` |
| **`SweepBlue600`** | GPS Dot & Heading Arrow | `#0284C7` | `2, 132, 199` | `C88 M35 Y0 K0` |
| **`StatusLiveGreen`** | LIVE Badge | `#10B981` | `16, 185, 129` | `C76 M0 Y58 K0` |
| **`StatusStaleAmber`** | STALE Warning | `#F59E0B` | `245, 158, 11` | `C0 M42 Y96 K0` |
| **Supercell Band 1** | Light Green Outer Rain | `#4ADE80` | `74, 222, 128` | `C66 M0 Y68 K0` |
| **Supercell Band 2** | Rich Radar Green | `#16A34A` | `22, 163, 74` | `C82 M10 Y90 K2` |
| **Supercell Band 3** | Bright Yellow | `#FACC15` | `250, 204, 21` | `C2 M16 Y95 K0` |
| **Supercell Band 4** | Vivid Orange | `#F97316` | `249, 115, 22` | `C0 M66 Y95 K0` |
| **Supercell Band 5** | Bright Red | `#EF4444` | `239, 68, 68` | `C0 M84 Y76 K0` |
| **Supercell Band 6** | Deep Crimson Core | `#B91C1C` | `185, 28, 28` | `C16 M96 Y94 K8` |

*(Note: CMYK figures are calibrated coated-stock approximations; request a press proof before large print runs such as stickers or conference posters.)*

---

## 2. Clear-Space, Minimum Sizing, & Misuse Rules
* **Clear Space:** Maintain at least **`0.25×`** the emblem's diameter free of text, borders, or other logos on all four sides.
* **Minimum Sizes:**
  * Standalone Emblem: `24 dp` (digital) / `10 mm` (print).
  * Horizontal Lockup: `140 px` wide (digital) / `35 mm` wide (print).
* **Background Pairing:**
  * Dark backgrounds (`#090F1A`–`#1E293B`): Use `geosweep-lockup-horizontal-dark` or `mono-white`.
  * Light / white backgrounds: Use `geosweep-lockup-horizontal-light` (includes rounded navy badge tile) or `mono-dark`.
* **Do NOT:**
  * Stretch or distort the circular range rings.
  * Recolor the stepped supercell bands or swap the blue GPS puck to another hue.
  * Add drop shadows, outlines, or bevels to the monochrome icons.
  * Place text, badges, or logos onto the text-free Google Play LiveOps artwork (`play-liveops-*.png`).

---

## 3. Official Google Play Badge Compliance
When adding the official `Get it on Google Play` badge to `geosweep.app`, GitHub README, or slide decks:
1. Download the unmodified official SVG/PNG directly from the **Google Play Badge Generator** (`play.google.com/intl/en_us/badges/`).
2. Keep clear space around the badge equal to at least **¼ of the badge's height**.
3. Minimum height: **28 px** (digital) / **7.6 mm** (print). Never alter its colors, aspect ratio, or wording.
