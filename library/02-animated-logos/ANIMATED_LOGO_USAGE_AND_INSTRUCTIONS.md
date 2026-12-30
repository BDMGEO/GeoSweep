# GeoSweep Animated Logo — Usage Guide, Placement Matrix, & Regeneration Instructions

Technical specification, platform matrix, and script regeneration parameters for the GeoSweep dynamic brand assets.

## 1. Overview & Included Files

The GeoSweep animated logo functions as an instrument-grade visual anchor across product surfaces, technical documentation, and web properties. The animation loop incorporates four synchronised tactical visualization layers:

- **Continuous Radar Sweep:** A 360-degree clockwise sweeping beam accompanied by a trailing cyan gradient wedge representing active positional scanning.
- **Dynamic Heading Vector:** A directional blue heading pointer rotating smoothly across compass bearings, simulating real-time GPS tracking and course adjustments.
- **Pulsing Location Halo:** A subtle concentric cyan emitter expanding from the primary coordinate origin point.
- **Radar Echo Blips:** Faint spatial targets that illuminate with instantaneous peak luminance as the sweep beam intersects their azimuth, decaying smoothly into the background.

### Asset Manifest (`library/02-animated-logos/`)

| File Name | Format | Size / Specs | Primary Use Case |
| --- | --- | --- | --- |
| `geosweep-supercell-v2-animated-512x512.gif` | Animated GIF | 512×512 | Social media embeds, marketing launch videos, high-res fallback |
| `geosweep-supercell-v2-animated-256x256.gif` | Animated GIF | 256×256 | GitHub markdown documentation, pull requests, dashboard widgets (copied to `site/assets/`) |
| `geosweep-supercell-v2-animated-512x512.webp` | Animated WebP | 512×512, RGBA | Native Android in-app screens (`app/src/main/res/raw/geosweep_logo_animated.webp`), modern web runtimes (copied to `site/assets/`) |
| `geosweep-supercell-v2-animated-preview-strip.png` | Static PNG | 6-frame horizontal contact strip | Style guides, static asset inspection, print media inserts |

> **Note:** Earlier draft filenames (`geosweep-logo-animated-*`, `generate_animated_logo.py`, `geosweep-logo-animated.svg`, and `geosweep-animated-logo-bundle.zip`) are not present in this repository. Use the `geosweep-supercell-v2-animated-*` assets above and static `<symbol id="geosweep-mark-v2">` from `site/assets/icons.svg` for reduced-motion web fallbacks.

## 2. Where You Can Use the Animated Logo (Placement & Format Matrix)

Select asset formats according to target runtime constraints, rendering engine capabilities, and UI safety boundaries.

| Placement Surface | Recommended Format | Size & Loop Profile | Implementation & Performance Notes |
| --- | --- | --- | --- |
| Android In-App Splash / Loading | Animated WebP or Native AVD | 192–512 dp, infinite loop during boot | Android 12+ system splash uses AnimatedVectorDrawable (<1000 ms limit). For bootstrapping and tile init overlays, load WebP via Coil or ImageDecoder. |
| In-App Tile Buffering & OGC Sync | Animated WebP or 256×256 GIF | 48–72 dp, continuous loop | Deploy within diagnostics sheets, offline pack downloads, and 6-hour vector tile buffering modals. Low CPU overhead. |
| About / Diagnostics Screen Header | Animated WebP | 96–128 dp, continuous loop | Anchors application metadata with a high-fidelity instrument display. Alpha channel preserves dark theme layering. |
| GitHub README & Documentation | `geosweep-supercell-v2-animated-256x256.gif` | 256×256 standard (max-width constrained) | GitHub markdown strips external SVG SMIL scripts and inline CSS animations. Quantized GIF guarantees universal rendering. |
| Project Website (geosweep.app) | `geosweep-supercell-v2-animated-512x512.webp` (or static `icons.svg` `#geosweep-mark-v2`) | 512×512 WebP with static fallback | Honor `@media (prefers-reduced-motion: reduce)`. |
| Social Media & Product Demos | 512×512 GIF or MP4 frame convert | 512×512 or 1080p video container | Bluesky, Mastodon, X, and LinkedIn render GIF directly. Convert raw frames to MP4 (h.264) for YouTube and Play Store promos. |
| Home Assistant Dashboard Card | Animated SVG or 256×256 GIF | 64–128 dp equivalent inside Lovelace | Mounts inside custom Picture or Markdown cards to monitor background GeoSweep server ingestion nodes. |
| Restricted Surface: Android Auto | **DO NOT USE (Restricted)** | Static monochrome vector only | Prohibited. Car App Quality Guidelines require distraction-free, non-animated automotive cluster and head-unit layouts. |
| Restricted Surface: Glance Widget | **DO NOT USE (Restricted)** | Static vector / snapshot only | Prohibited. Android RemoteViews do not support continuous multi-frame canvas loops without causing battery drain and IPC failure. |

## 3. Integration Instructions

### A. Android / Jetpack Compose

Render the high-efficiency animated WebP using either Coil 3 or Android's hardware-accelerated ImageDecoder framework.

#### Option 1: Coil 3 (Recommended)

Add the animated decoder module to `build.gradle.kts`:

```kotlin
implementation("io.coil-kt.coil3:coil-compose:3.0.0")
implementation("io.coil-kt.coil3:coil-gif:3.0.0") // Supports Animated WebP and GIF
```

Render inside your composable:

```kotlin
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.gif.AnimatedImageDecoder

@Composable
fun GeoSweepBufferingLogo(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(context)
            .data("android.resource://<package>/raw/geosweep_logo_animated")
            .decoderFactory(AnimatedImageDecoder.Factory())
            .build(),
        contentDescription = "GeoSweep Spatial Engine Active",
        modifier = modifier.size(64.dp)
    )
}
```

#### Option 2: Native Android ImageDecoder (API 28+)

Place `geosweep-supercell-v2-animated-512x512.webp` into `res/raw/geosweep_logo_animated.webp` (already bundled in `app/src/main/res/raw/`).

```kotlin
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.annotation.RawRes

fun bindAnimatedLogo(targetView: ImageView, @RawRes rawAsset: Int) {
    val source = ImageDecoder.createSource(targetView.resources, rawAsset)
    val drawable = ImageDecoder.decodeDrawable(source)
    targetView.setImageDrawable(drawable)
    if (drawable is AnimatedImageDrawable) {
        drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        drawable.start()
    }
}
```

### B. Web Implementation (geosweep.app)

Embed the animated WebP (served from `site/assets/geosweep-supercell-v2-animated-512x512.webp`) while honoring user system accessibility preferences via `<picture>` and CSS media queries:

```html
<picture class="geosweep-brand-mark">
  <!-- Use static fallback when user restricts motion -->
  <source srcset="./assets/geosweep-supercell-v2-icon-512x512.svg" media="(prefers-reduced-motion: reduce)">
  <!-- Animated WebP -->
  <img src="./assets/geosweep-supercell-v2-animated-512x512.webp"
       alt="GeoSweep Radar Logo"
       width="128"
       height="128"
       loading="eager" />
</picture>
```

Keep styling rules in `site/styles.css` (do not add inline `<style>` tags to `site/*.html` under the strict CSP).

### C. GitHub Repository Markdown

Include the 256×256 quantized GIF within README.md docs to ensure inline animation support on GitHub's sanitised CDN:

```html
<p align="center">
  <img src="./library/02-animated-logos/geosweep-supercell-v2-animated-256x256.gif" width="128" height="128" alt="GeoSweep Engine Active">
</p>
```

## 4. Regenerating or Customizing with Python (`generate_animated_logo.py`)

The asset distribution contains a self-contained Python generator that exports SVG, WebP, and multi-tier GIF assets in lockstep.

### Prerequisites

Ensure runtime environment has Python 3.10+ along with raster processing and math backends:

```sh
pip install pillow numpy
```

### Execution

Execute the build script using default calibration targets (72 frames, 24 fps, 3.0-second total cycle duration):

```sh
python generate_animated_logo.py --out ./animated-logo --frames 72 --fps 24
```

### Customization Points

#### Sweep Period & Playback Frequency

Adjust cycle velocity by recalculating the total frame count against the temporal target:

- **2.0-Second Rapid Sweep:** `python generate_animated_logo.py --frames 48 --fps 24`
- **4.0-Second Slow Sweep:** `python generate_animated_logo.py --frames 96 --fps 24`

#### Motion Kinematics

Locate and edit `pointer_bearing_at(t)` inside `generate_animated_logo.py` to change the directional pointer's orientation profile:

```python
def pointer_bearing_at(t: float) -> float:
    """Calculates pointer bearing angle in degrees as a function of normalized time [0.0..1.0]."""
    # Default: Oscillates across distinct quadrants to emulate course corrections
    return (45.0 + 30.0 * np.sin(2.0 * np.pi * t) + 15.0 * np.cos(4.0 * np.pi * t)) % 360.0
```

#### Echo Target Signatures

Configure spatial echoes via the blip manifest array:

```python
# Array signature: (azimuth_degrees, radius_fraction, marker_radius_px, (R, G, B))
blips = [
    (75.0, 0.65, 3.5, (56, 189, 248)),
    (195.0, 0.40, 2.5, (56, 189, 248)),
    (310.0, 0.80, 4.0, (2, 132, 199)),
]

# Set to an empty list for a clean tactical display without persistent blips:
# blips = []
```

#### Color Matrix

Variables within `generate_animated_logo.py` match the GeoSweep Material 3 dark instrumental theme:

```python
COLOR_BACKGROUND = "#090F1A"      # Primary deep background navy
COLOR_RADIAL_CORE = "#162A4A"     # Concentric gradient focal tint
COLOR_SWEEP_ACCENT = "#38BDF8"    # Tactical cyan radar stroke and gradient tail
COLOR_GPS_POINTER  = "#0284C7"    # Solid directional coordinate heading arrow
```
