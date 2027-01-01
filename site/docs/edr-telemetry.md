Point Telemetry & CoverageJSON

# Querying OGC API - EDR Point Telemetry

Practical reference for OGC API - Environmental Data Retrieval (EDR) point queries in GeoSweep:
`CRS84` `POINT(lon lat)` formatting, `f=json`
request negotiation, `CoverageJSON` parsing, unit conversion, and bounded HUD summaries.

## CRS84 POINT(lon lat) & f=json Request Format

Point Identify runs only on explicit user action—when you tap the map in Identify mode, tap My GPS,
or press Identify on Android Auto. Automatic background
or driving EDR polling is disabled by default to preserve privacy and minimize cellular traffic.

In the published v1.0.1 app, default Identify routes supported US points to NOAA / NWS and uses Open-Meteo for points outside the approximate US boundary or selected NOAA / NWS failures. This describes v1.0.1 behavior only. The v1.1.2 policy excludes Open-Meteo from default routing: NOAA / NWS is queried only for points within its supported boundary; outside it, GeoSweep returns a local unsupported-region result unless the user has selected a custom OGC API - EDR collection. Custom failures do not silently route to another provider. These policy changes are included in the published v1.1.2 release.
Point responses use `Cache-Control: no-store`. Users can configure a regional agency or self-hosted `pygeoapi` OGC API - EDR server in Custom OGC Server.

`OgcCoordinateFormatter.formatCrs84Point(lon, lat)` validates finite bounds
(`lon` in `-180.0..180.0` and `lat` in
`-90.0..90.0`) and emits Well-Known Text in CRS84 longitude-first order.

```text
# Active OGC API - EDR position request (CRS84 longitude-first, f=json)
GET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602%2039.0707)&f=json

# Optional parameter filter and ISO-8601 timestamp
GET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602%2039.0707)&parameter-name=TMP&datetime=2026-12-19T16:00:00Z&f=json
```

Why `f=json` is used: GeoSweep sends
`Accept: application/prs.coverage+json, application/json` alongside
`f=json` so `pygeoapi` and other OGC API - EDR implementations
return `CoverageJSON` cleanly without HTTP 400 format-negotiation errors.

## Parsing CoverageJSON (domain, parameters, and ranges)

How GeoSweep parses CoverageJSON domain, parameters, and ranges objects

| Section | Parsed Fields | GeoSweep Handling |
| --- | --- | --- |
| `domain` | `type` and named `axes` (`x`, `y`, and `t`) | Reads each axis's `values` array; maps `null`, `"NaN"`, `-999`, `-9999`, and non-finite numbers to `CoverageValue.Missing`. |
| `parameters` | `id`, `description`, `unit.symbol`, and `unit.label` | Supports both string units and structured `CoverageJSON` unit objects (`symbol.value` and `label.en`). |
| `ranges` | `parameterId`, `axisNames`, `shape`, and `values` | Pairs each range value with its first axis coordinate (such as timestamp) and formats missing readings as `--`. |

```text
{
  "type": "Coverage",
  "domain": {
    "type": "Domain",
    "axes": {
      "x": { "values": [-75.5602] },
      "y": { "values": [39.0707] },
      "t": { "values": ["2026-12-19T16:00:00Z"] }
    }
  },
  "parameters": {
    "TMP": {
      "description": "Air temperature",
      "unit": { "symbol": { "value": "°C" }, "label": { "en": "degree Celsius" } }
    }
  },
  "ranges": {
    "TMP": {
      "axisNames": ["t"],
      "shape": [1],
      "values": [12.4]
    }
  }
}
```

## Imperial vs. Metric Unit Conversion & Thresholds

### Supported Dimensions

Temperature: converts between Kelvin, Celsius, and Fahrenheit.
Speed: converts between `m/s`, `km/h`, and `mph` with strict dimensional validation.

### Bounded Multi-Surface Readouts

Multi-parameter responses cap cleanly at 2 lines on the phone HUD (with an inline Expand/Collapse toggle)
and bounded single-line `CarToast` readouts via `GeoWeatherCarScreen` and `GeoCarMapRendererBridge.triggerPointIdentify(...)` on Android Auto so map controls always stay reachable.

## Current Scope & Roadmap Boundaries

Planned for v1.1+ (not in v1.0.1 or v1.1.2): Heading-projected OGC API - EDR `LINESTRING`
corridor queries and interactive vertical `z`-level pressure and altitude selectors remain
roadmap items tracked on the [Public Roadmap](../changelog.html#roadmap).
