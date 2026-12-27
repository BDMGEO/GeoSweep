Point Telemetry & CoverageJSON
          

# Querying OGC API - EDR Point Telemetry

          

            Practical reference for OGC API - Environmental Data Retrieval (EDR) point queries in GeoSweep:
            `CRS84` `POINT(lon lat)` formatting, `f=json`
            request negotiation, `CoverageJSON` parsing, unit conversion, and bounded HUD summaries.
          

          
            

## CRS84 POINT(lon lat) & f=json Request Format

            

              Point Identify runs only on explicit user action—when you tap the map in Identify mode, tap My GPS,
              press Identify on Android Auto, or trigger Identify from the Glance widget. Automatic background
              or driving EDR polling is disabled by default to preserve privacy and minimize cellular traffic.
            
            

              With the default endpoint active, GeoSweep routes US coordinates directly through live NOAA/NWS
              (`https://api.weather.gov/points/{lat},{lon}`) for station observations and
              hourly forecasts. The hosted global GeoSweep OGC API - EDR 1.0 `CoverageJSON` bridge
              (`edr.geosweep.app`) is configured for non-US queries and US fallback, with availability dependent on deployment and upstream providers;
              for non-US, marine, or global points today, configure a regional meteorological agency or self-hosted
              `pygeoapi` OGC API - EDR server in Custom OGC Server so
              `OgcEdrClient` queries it directly.
            
            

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

                

                  Multi-parameter responses cap cleanly at 2 lines on the phone HUD (with an inline Expand/Collapse toggle),
                  1 line on the Glance widget, and bounded single-line `CarToast` readouts via `GeoWeatherCarScreen` and `GeoCarMapRendererBridge.triggerPointIdentify(...)` on Android Auto so map controls always stay reachable.
                
              
            
          

          
            

## Current Scope & Roadmap Boundaries

            
              Planned for v1.1+ (not in v1.0.0): Heading-projected OGC API - EDR `LINESTRING`
              corridor queries and interactive vertical `z`-level pressure and altitude selectors remain
              roadmap items tracked on the [Public Roadmap](../changelog.html#roadmap).
