# v1.1 Spec: Synchronized Multi-Layer Temporal Playback, Swipe Curtain & Legend Schema

## 1. Synchronized Multi-Layer UTC Timeline
* **Problem:** Consumer weather apps typically animate one layer at a time.
* **Solution:** Drive all time-enabled layers from a single **Master UTC Clock** (`Instant`) inside `TemporalPlaybackController`.
  * Each layer declares its own `cadenceMinutes` (e.g., MRMS radar = 2–5 min, GOES-East IR = 10 min, NWS warnings = valid-time window).
  * For any master clock tick `T`, each layer snaps to its **nearest available frame `<= T`** (within a configurable max lag tolerance, e.g., 20 min).
  * Pre-allocate a bounded MapLibre raster layer ring buffer per active temporal layer and swap `rasterOpacity` (`0f` vs `userOpacity`) to eliminate frame flicker.
  * All math executes strictly in **UTC `Instant`** (preventing Daylight Saving Time spring-forward/fall-back loop collapse), formatting to `ZoneId.systemDefault()` only in the UI overlay.

## 2. Phone-Only Split-Screen Swipe Curtain
* **Use Case:** Compare two timestamps (e.g., radar `-2h` vs `Now`) or two spectral products (e.g., GOES Visible vs Band 13 IR) side by side.
* **Implementation:** Synchronize two stacked MapLibre surfaces (or a clipped shader/overlay container) with a draggable vertical divider handle (`Modifier.draggable`) on the phone screen. Strictly disabled on Android Auto for driver distraction compliance.

## 3. Legend & Color-Ramp Discovery Schema
* Because OGC API - Tiles `/collections` rarely embeds color-ramp metadata, GeoSweep extends its catalog & GeoRecipe JSON with an explicit optional legend block:
```json
{
  "legendUnits": "dBZ",
  "legendStops": [
    { "value": 5,  "hexColor": "#04e9e7", "label": "Light" },
    { "value": 30, "hexColor": "#019f00", "label": "Moderate" },
    { "value": 50, "hexColor": "#ff0000", "label": "Heavy" },
    { "value": 65, "hexColor": "#ff00ff", "label": "Hail" }
  ],
  "fallbackLegendUrl": "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q.cgi?SERVICE=WMS&REQUEST=GetLegendGraphic&FORMAT=image/png&LAYER=nexrad-n0q"
}
```
* Renders as a compact, colorblind-aware gradient pill above the bottom-left date stamp with dynamic `1.3x–1.5x` font-scale support.
