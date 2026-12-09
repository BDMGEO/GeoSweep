Open Geospatial Consortium Setup
          
# OGC API - Tiles, EDR, SatCORPS & Catalog Setup

          
            Configure standard OGC API - Tiles, OGC API - Environmental Data Retrieval (EDR),
            NASA SatCORPS raster layers, signed Ed25519 catalog presets, and private pygeoapi instances
            in GeoSweep.
          

          
            
## OGC API - Tiles (WebMercatorQuad {z}/{y}/{x})

            
              Layer templates in MapLayerConfig and OgcLayerManagerSheet
              validate strict OGC tile matrix ordering: {z}/{y}/{x} (tileMatrix, tileRow, tileCol).
              Both raster and vector tile layers are supported (vector layers also require a non-blank sourceLayer
              and a style primitive of line, fill, or circle).
            

            
```text
# OGC API - Tiles template (WebMercatorQuad — tileMatrix / tileRow / tileCol)
GET https://your-ogc-server.example/collections/obs/tiles/WebMercatorQuad/{z}/{y}/{x}

# Optional temporal parameter for time-enabled OGC tile collections
GET https://your-ogc-server.example/collections/radar_reflectivity/tiles/WebMercatorQuad/{z}/{y}/{x}?datetime={isoTimestamp}
```

            
              Tile order safeguard: MapLayerConfig rejects templates where
              {x} precedes {y} or {z}.
              Standard slippy {z}/{x}/{y} basemap templates are handled separately by the Glance widget
              snapshot renderer and the temporal radar playback path.
            
          

          
            
## OGC API - EDR Position Identify (CRS84 POINT(lon lat))

            
              Point identification in OgcEdrClient and OgcCoordinateFormatter
              formats every Well-Known Text point query in CRS84 longitude-first order:
              POINT(lon lat). Requests explicitly pass f=json alongside
              Accept: application/prs.coverage+json, application/json to ensure compatibility with
              pygeoapi and agency EDR servers.
            

            
```text
# OGC API - EDR Position Query (CRS84 longitude-first, f=json)
GET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602%2039.0707)&f=json
```

            See OGC API - EDR Telemetry for full CoverageJSON parsing and unit conversion details.

          

          
            
## NASA SatCORPS cloud_eff_particle_size Raster Preset

            
              OgcLayerManagerSheet includes a preconfigured SatCORPS
              cloud_eff_particle_size raster preset pointing at the
              gcc_geo_leo_spatial WebMercator {z}/{y}/{x} route.
            

            
              
- Dynamic freshness lookup: When opened, SatcorpsDataFreshnessClient queries /api/datastores/gcc_geo_leo/freshness under /api/zarr so timestamps are never hardcoded.
              
- Cache policy: Classified as REALTIME_NETWORK_ONLY so satellite imagery is never mistaken for current conditions while offline.
            

          

          
            
## Signed Ed25519 OGC Catalog Presets

            
              CatalogRepository and Ed25519CatalogSignatureVerifier
              deliver curated OGC layer presets without bundling extra third-party cryptography libraries:
            

            
              
- API 33+ platform verification: On Android 13+, uses the platform KeyFactory/Signature (Ed25519) against the pinned public key.
              
- Bounded conditional fetch: Uses HTTPS If-None-Match ETag headers, enforces a 512 KiB payload cap, verifies the detached Base64 .sig file, and validates schema v2 and non-blank attributions.
              
- Fail-closed bundled fallback: On API 26–32, offline, or if signature validation fails, GeoSweep loads the bundled schema-v2 default_ogc_catalog.json.
            

          

          
            
## Self-Hosted pygeoapi, Tailscale VPN & Keystore Credentials

            
              Point GeoSweep at your own pygeoapi instance over HTTPS or a Tailscale VPN mesh.
              Optional API keys and Bearer tokens are encrypted locally via Android Keystore (AES-GCM)
              and injected strictly for matching origins. Follow the full Self-Hosting pygeoapi Guide for Docker Compose, TLS, and CORS templates.
            

          

          
            
## PortableConfig JSON Export & Import

            
              From Settings & About, PortableConfigCodec (schema v1) copies
              and imports non-secret configuration JSON containing endpoints, layer presets, and METRIC or
              IMPERIAL unit preferences. To prevent accidental credential leaks, the codec rejects any
              URL containing userInfo, query parameters, or fragments, and never exports stored tokens.
            

            
```text
{
  "schemaVersion": 1,
  "endpoints": [
    {
      "name": "Self-Hosted pygeoapi",
      "url": "https://ogc.tailnet.example/master",
      "collectionId": "surface_obs"
    }
  ],
  "layerPresets": [
    {
      "name": "SatCORPS Cloud Effective Particle Size",
      "enabled": true,
      "opacity": 0.75
    }
  ],
  "unitPreference": "IMPERIAL"
}
```

          
          
            Edit this page on GitHub
            •
            Report a docs issue
