# GeoSweep — Iconography, Adaptive Icon & Sizing Specification

## 1. Visual Concept for the GeoSweep Icon
The **GeoSweep** mark combines three instantly recognizable elements from the app:
1. **Deep Navy Night-Map Backdrop (`#090F1A` -> `#0F172A`):** Evokes a clean radar/satellite instrument display.
2. **Concentric Dashed Range Rings (`#38BDF8`):** Mirrors the app's `1 mi`, `2.5 mi`, and `5 mi` geodesic distance rings.
3. **Luminous Cyan Radar Sweep Wedge + Center Blue Location Dot & Heading Arrow (`#0284C7` with crisp `#FFFFFF` stroke):** Unmistakably signals live scanning, direction, and Earth observation.

---

## 2. Complete Android, Play Store, Android Auto & Widget Icon Sizing Matrix

| Asset / Target | Dimensions | Format | Safe Zone / Notes |
| :--- | :--- | :--- | :--- |
| **Android Adaptive Icon (Foreground)** | `108 × 108 dp` (`432 × 432 px` @ xxxhdpi) | VectorDrawable XML / SVG | Keep key mark inside center **`66 × 66 dp`** circle (safe zone) so circular, squircle, and rounded-square launcher masks (One UI & Pixel) never clip the sweep. |
| **Android Adaptive Icon (Background)** | `108 × 108 dp` (`432 × 432 px` @ xxxhdpi) | VectorDrawable XML / SVG | Full-bleed radial navy gradient (`#0F172A` to `#090F1A`). |
| **Android 13+ Monochrome / Themed Icon** | `108 × 108 dp` | Single-color VectorDrawable XML | Pure flat silhouette (no gradients/alpha) inside `66 × 66 dp` safe zone for Pixel Material You themed icons. |
| **Legacy Launcher `ic_launcher` (mdpi)** | `48 × 48 px` | PNG / WebP | `res/mipmap-mdpi/` |
| **Legacy Launcher `ic_launcher` (hdpi)** | `72 × 72 px` | PNG / WebP | `res/mipmap-hdpi/` |
| **Legacy Launcher `ic_launcher` (xhdpi)** | `96 × 96 px` | PNG / WebP | `res/mipmap-xhdpi/` |
| **Legacy Launcher `ic_launcher` (xxhdpi)** | `144 × 144 px` | PNG / WebP | `res/mipmap-xxhdpi/` |
| **Legacy Launcher `ic_launcher` (xxxhdpi)** | `192 × 192 px` | PNG / WebP | `res/mipmap-xxxhdpi/` |
| **Google Play Store App Icon** | `512 × 512 px` | 32-bit PNG (no alpha) | Full-bleed square; Google Play applies rounded corners automatically. |
| **Google Play Feature Graphic** | `1024 × 500 px` | PNG / JPEG (no alpha) | Keep text/logo inside center `800 × 380 px` safe area. |
| **Android Auto App Launcher Icon** | Uses Adaptive Icon (`ic_launcher`) | Adaptive XML | Must remain legible at small dashboard grid sizes (~`48–64 dp`) in both Day and Night modes. |
| **Android Auto `ActionStrip` Icons** | `24 × 24 dp` (vector) | VectorDrawable XML | Single-color, 2dp stroke weight (`Identify`, `Play/Pause 6h`, `Recenter`). |
| **Notification / Foreground Service Small Icon** | `24 × 24 dp` | Pure white silhouette XML | Required for `GeoForegroundLocationService` notification on Android 13–16+. |
| **Home-Screen Widget Picker Preview** | `~250 × 140 dp` (`500 × 280 px`) | PNG / XML `previewLayout` | Shown in One UI and Pixel Launcher widget pickers. |

---

## 3. Included SVG Source Assets (`icons/` & `store-graphics/`)
1. `icons/geosweep-app-icon-full-512.svg` — 512×512 master icon for Play Store & web.
2. `icons/geosweep-app-icon-adaptive-bg.svg` — 108×108 adaptive background layer.
3. `icons/geosweep-app-icon-adaptive-fg.svg` — 108×108 adaptive foreground layer (strictly within 66×66 safe zone).
4. `icons/geosweep-app-icon-monochrome.svg` — 108×108 flat monochrome icon for Material You & notification small icon.
5. `store-graphics/geosweep-feature-graphic-1024x500.svg` — 1024×500 Google Play feature banner.
