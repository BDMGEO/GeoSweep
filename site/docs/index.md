GeoSweep Documentation Hub
          

# Operator Guides, Self-Hosting, & Compliance Docs

          

            Reference documentation for configuring open OGC spatial services, running self-hosted `pygeoapi`
            instances, understanding Android Auto passive coexistence and offline caching, and tuning widgets, range rings,
            and colorblind-safe radar palettes on Android 8.0+ (API 26–36).
          

          
            

Interactive `Ctrl/Cmd+K` documentation search requires JavaScript; all operator guides and policy references are linked directly below and in the sidebar navigation.
          

          
            Shipping vs. Roadmap Transparency: Every guide distinguishes v1.0.0 shipping capabilities
            from v1.1+ roadmap proposals. Check the [Capability Matrix](../features.html#capability-matrix)
            or [Changelog & Roadmap](../changelog.html) for current release status.
          

          
            

## User & Operator Guides

            
              
                

### [OGC Setup & Data Feeds](./ogc-setup.html)

                

Configure OGC API - Tiles (`{z}/{y}/{x}`), OGC API - EDR (`POINT(lon lat)` & `f=json`), signed Ed25519 catalogs, and `PortableConfig` JSON.
              
              
                

### [OGC API - EDR Telemetry](./edr-telemetry.html)

                

Query OGC API - EDR position endpoints in `CRS84`, parse `CoverageJSON` domains and ranges, convert Imperial and Metric units, and inspect bounded HUD summaries.
              
              
                

### [6-Hour Radar Playback](./radar-playback.html)

                

Preloaded MapLibre Native `RasterLayer` opacity swaps, IEM N0Q WMS-T 5-minute UTC cadence, 3-minute safety offset, 2012+ archive windows, and `STALE` lag detection.
              
              
                

### [Android Auto & Offline Maps](./android-auto-and-offline.html)

                

Passive `WEATHER` coexistence (`MapWithContentTemplate`, Car App Library 1.7.0), dual `play` and `sideload` speed gating, Coolwalk `stableArea` insets, release host allowlists, and `OFFLINE_CACHEABLE` vs. `REALTIME_NETWORK_ONLY` rules.
              
              
                

### [Widget, Range Rings & HUD](./widget-and-hud.html)

                

Jetpack Glance `4×2` and `2×2` widgets, per-widget state isolation, `1 mi, 2.5 mi, and 5 mi` geodesic rings, heading fusion, Colorblind-Safe (CUD) radar palette, and Safe Mode recovery.
              
              
                

### [Self-Hosting pygeoapi & Tailscale](./self-hosting.html)

                

Step-by-step Docker Compose recipe for hosting your own `pygeoapi` OGC API - Tiles & OGC API - EDR server over HTTPS or Tailscale MagicDNS, plus CORS and Android 16 local-network notes.
              
              
                

### [Diagnostics, Backoff & Safe Mode](./diagnostics-and-recovery.html)

                

Automatic 3-strike Safe-Mode Recovery guard, HTTP 429 and 503 per-host fair-use cooldowns, Ed25519 catalog verification, and redacted diagnostics exports.
              
              
                

### [Portable Config & Keystore Auth](./portable-config.html)

                

Zero-secret `PortableConfig` v1 JSON and QR migration across devices with Android Keystore AES-GCM credential encryption.
              
              
                

### [Science & Geodesic Accuracy](./science-and-accuracy.html)

                

Server-anchored `≥ 10 min` `STALE` calibration, IEM N0Q dBZ reflectivity scales, and WGS84 ±180° antimeridian ring splitting.
              
            
          

          
            

## Policy, Security, & Release Resources

            
              
                

### [Privacy Policy](../privacy.html)

                

On-device GPS processing, zero ad or analytics SDKs, Keystore AES-GCM credentials, opt-in `.geojsonl` drive tracks, and zero-cookie web analytics.
              
              
                

### [Security Architecture](../security.html)

                

Origin-scoped credential injection, Ed25519 catalog verification, scoped network security, and disclosure policy.
              
              
                

### [Open-Source Notices](../notices.html)

                

License disclosures for MapLibre Native 11.8.0 (BSD-2-Clause), Jetpack Compose, Car App Library 1.7.0, Glance 1.1.1, and OkHttp 4.12.0.
