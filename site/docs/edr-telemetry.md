Point Telemetry & CoverageJSON
          
# Querying OGC API - EDR Point Telemetry

          
            Practical reference for OGC API - Environmental Data Retrieval (EDR) point queries in GeoSweep:
            CRS84 POINT(lon lat) formatting, f=json
            request negotiation, CoverageJSON parsing, unit conversion, and bounded HUD summaries.
          

          
            
## CRS84 POINT(lon lat) & f=json Request Format

            
              Point Identify runs only on explicit user action—when you tap the map in Identify mode, tap My GPS,
              press Identify on Android Auto, or trigger Identify from the Glance widget. Automatic background
              or driving EDR polling is disabled by default to preserve privacy and minimize cellular traffic.
            

            
              With the default endpoint active, NwsPointTelemetryClient queries NOAA/NWS
              (https://api.weather.gov/points/{lat},{lon}) for station observations and
              hourly forecasts and falls back to https://demo.pygeoapi.io/master
              (icoads-sst) on HTTP 404 for marine or international points. When you
              configure a custom OGC API - EDR server, OgcEdrClient queries it directly.
            

            
              OgcCoordinateFormatter.formatCrs84Point(lon, lat) validates finite bounds
              (lon in -180.0..180.0, lat in
              -90.0..90.0) and emits Well-Known Text in CRS84 longitude-first order.
            

            
```text
# Active OGC API - EDR position request (CRS84 longitude-first, f=json)
GET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602%2039.0707)&f=json

# Optional parameter filter and ISO-8601 timestamp
GET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602%2039.0707)&parameter-name=TMP&datetime=2026-12-08T16:00:00Z&f=json
```

            
              Why f=json is used: GeoSweep sends
              Accept: application/prs.coverage+json, application/json alongside
              f=json so pygeoapi and other OGC EDR implementations
              return CoverageJSON cleanly without HTTP 400 format-negotiation errors.
            
          

          
            
## Parsing CoverageJSON (domain, parameters, ranges)

            
              
                
                  SectionParsed FieldsGeoSweep Handling
                
                
                  
                    domain
                    type and named axes (x, y, t)
                    Reads each axis's values array; maps null, "NaN", and non-finite numbers to CoverageValue.Missing.
                  
                  
                    parameters
                    id, description, unit.symbol, unit.label
                    Supports both string units and structured CoverageJSON unit objects (symbol.value and label.en).
                  
                  
                    ranges
                    parameterId, axisNames, shape, values
                    Pairs each range value with its first axis coordinate (such as timestamp) and formats missing readings as --.
                  
                
              

            
            
```text
{
  "type": "Coverage",
  "domain": {
    "type": "Domain",
    "axes": {
      "x": { "values": [-75.5602] },
      "y": { "values": [39.0707] },
      "t": { "values": ["2026-12-08T16:00:00Z"] }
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
                  Speed: converts between m/s, km/h, and mph with strict dimensional validation.
                

                
            Edit this page on GitHub
            •
            Report a docs issue
          
        
              
                
### Bounded Multi-Surface Readouts

                
                  Multi-parameter responses cap cleanly at 2 lines on the phone HUD (with an inline Expand/Collapse toggle),
                  1 line on the Glance widget, and bounded single-line CarToast readouts via GeoWeatherCarScreen / GeoCarMapRendererBridge.triggerPointIdentify(...) on Android Auto so map controls always stay reachable.
                

              
            
          

          
            
## Current Scope & Roadmap Boundaries

            
              Planned for v1.2+ (not in v1.0.0): Heading-projected EDR LINESTRING
              corridor queries and interactive vertical z-level pressure/altitude selectors remain
              roadmap items tracked on the Public Roadmap.
