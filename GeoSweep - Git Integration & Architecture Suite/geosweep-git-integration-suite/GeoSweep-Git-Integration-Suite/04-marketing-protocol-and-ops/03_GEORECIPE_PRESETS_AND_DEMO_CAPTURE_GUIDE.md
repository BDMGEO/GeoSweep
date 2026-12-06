# GeoRecipe 1-Tap Presets & Real-Device Demo Capture Guide

## 1. Shareable `geosweep://preset` Deep-Link & QR Pattern
Users should never have to type long OGC URLs on a phone keyboard.
* **Deep Link Format:** `geosweep://preset?url=https://geosweep.app/presets/us-severe-weather.json`
* **Host Preset Gallery on `geosweep.app/presets/`:** Display each preset with a 1-tap deep-link button (mobile) and a scannable QR code (desktop).

### Starter Preset Example (`us-severe-weather.json`)
```json
{
  "schemaVersion": 1,
  "id": "us-severe-weather-v1",
  "title": "US Severe Weather (MRMS + GOES-East IR)",
  "description": "6-hour IEM NEXRAD base reflectivity synced with GOES-East Band 13 infrared clouds.",
  "layers": [
    {
      "id": "iem-nexrad-n0q",
      "name": "NEXRAD Base Reflectivity",
      "protocol": "xyz",
      "urlTemplate": "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png",
      "cachePolicy": "REALTIME_NETWORK_ONLY",
      "opacity": 0.72,
      "temporalCadenceMinutes": 5,
      "legendUnits": "dBZ",
      "legendStops": [
        { "value": 10, "hexColor": "#04e9e7", "label": "Light" },
        { "value": 35, "hexColor": "#019f00", "label": "Mod" },
        { "value": 55, "hexColor": "#ff0000", "label": "Heavy" }
      ]
    },
    {
      "id": "goes-east-ir13",
      "name": "GOES-East Band 13 IR",
      "protocol": "xyz",
      "urlTemplate": "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/goes-east-ir-13-900913/{z}/{x}/{y}.png",
      "cachePolicy": "REALTIME_NETWORK_ONLY",
      "opacity": 0.45,
      "temporalCadenceMinutes": 10
    }
  ],
  "edrEndpoint": {
    "baseUrl": "https://demo.pygeoapi.io/master",
    "collectionId": "icoads-sst",
    "supportsCorridor": false
  }
}
```

---

## 2. 15-Second Proof-of-Coexistence Demo Capture Checklist
Before launching on `r/AndroidAuto`, Product Hunt, or Show HN, capture one crisp 15-second screen recording on the **Android Auto Desktop Head Unit (DHU)** (generic emulator frame, zero OEM branding):
1. **0:00–0:04:** Show an active turn-by-turn route running in Google Maps on Coolwalk split-screen.
2. **0:04–0:08:** Tap **GeoSweep** in the launcher — show live radar + `1 / 2.5 / 5 mi` range rings + bottom-left `-6h → Now` timeline animating smoothly while Google Maps navigation stays active in the split card.
3. **0:08–0:12:** Tap **Identify** — show the crisp `CarToast` returning live OGC EDR telemetry.
4. **0:12–0:15:** Switch back to Google Maps to prove the active route was never cancelled.
