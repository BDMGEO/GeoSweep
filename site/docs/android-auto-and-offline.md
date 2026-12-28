In-Vehicle & Offline Architecture
          

# Android Auto Coexistence & Offline Caching

          

            Design details for GeoSweep's projected Android Auto experience on Android for Cars App Library 1.7.0,
            Coolwalk split-screen viewport padding, park-gated playback, Day/Night basemap switching, and offline
            basemap caching rules.
          

          
            

## Passive Android Auto Coexistence (WEATHER & MapWithContentTemplate)

            

              `GeoCarAppService` and `GeoWeatherCarScreen` project a
              MapLibre Native 13.8.1 map surface onto the vehicle head unit via `CarMapRenderer` and a dedicated `VirtualDisplay`
              under `androidx.car.app.category.WEATHER` (`MapWithContentTemplate`, `minCarApiLevel = 7`):
            
            
              
- No navigation focus takeover: GeoSweep intentionally never claims active turn-by-turn navigation ownership, so active routes in Google Maps or Waze continue uninterrupted when you glance at live radar.
              
- Dual-flavor playback gate & phone handoff: `CarMotionPlaybackGate` (`CarHardwareManager` speed) locks animated radar playback to the static latest frame at `≥ 0.5 m/s` or when speed is unavailable in `play` builds (`ENFORCE_CAR_PARK_GATE=true`), while `sideload` builds (`ENFORCE_CAR_PARK_GATE=false`) allow continuous 6-hour loops. Server setup and layer editing use `ParkedOnlyOnClickListener` handoffs.
              
- Compact map actions: Exposes glanceable Recenter, Range Rings, Identify (`CarToast`), and Play/Pause actions plus `+ / −` zoom controls without cluttering the center radar viewport.
              
- Thermal & frame-rate discipline: Caps car projection rendering to `30 fps` (stepping down to `10 fps` under severe thermal throttling) and decouples template invalidation from continuous GPS updates so head-unit performance stays smooth on long drives.
            

            

### Distribution Flavors: `sideload` (Distributed) vs. `play` (Source-Only)

            
              
                Comparison of GeoSweep sideload and play flavors on Android Auto
                
                  
                    
                    
                    
                  
                
                
                  
                    
                    
                    
                  
                  
                    
                    
                    
                  
                
              

| Capability | GitHub Releases (`sideload`) | Source Build Flavor (`play`, not on Google Play) |
| --- | --- | --- |
| Park Gate | `ENFORCE_CAR_PARK_GATE = false` (continuous 6h loop) | `ENFORCE_CAR_PARK_GATE = true` (pauses ≥ 0.5 m/s) |
| Head-Unit Setup | Enable Android Auto Developer Settings → Unknown sources; verify APK SHA-256 & Android Developer Verification | Source build only (not published on Google Play) |

            
          

          
            

## Coolwalk Split-Screen, Day/Night Basemaps, & Host Allowlist

            
              
                

### stableArea Insets & Day/Night Styles

                

                  `SurfaceCallback.onStableAreaChanged` feeds MapLibre camera padding so the
                  location puck, heading arrow, and `1 mi, 2.5 mi, and 5 mi` geodesic rings stay
                  inside the unobstructed viewport across Coolwalk split-screen cards. Headlight Day/Night state switches
                  automatically between `openfreemap-liberty` (Day) and `openfreemap-dark` (Night).
                
              
              
                

### Release Host Allowlist

                

                  Debuggable builds permit any car host for Desktop Head Unit (DHU) testing, whereas signed release
                  builds enforce `androidx.car.app.R.array.hosts_allowlist_sample` so only
                  verified Android Auto hosts can bind to `GeoCarAppService`.
                
              
            
          

          
            

## Offline Basemaps & Static Layer Caching Policy

            
              
                Offline caching behavior for static basemaps versus live weather telemetry
                
                  
                    
                    
                    
                  
                
                
                  
                    
                    
                    
                  
                  
                    
                    
                    
                  
                
              

| Policy | Layer Types | Behavior in GeoSweep |
| --- | --- | --- |
| `OFFLINE_CACHEABLE` | Basemaps (`OpenFreeMap` and `VersaTiles`) and static OGC reference layers | Composed into MapLibre style v8 JSON over numeric loopback (`127.0.0.1`) and downloaded into isolated persistent regions (`Z4–Z12`). |
| `REALTIME_NETWORK_ONLY` | Live weather radar, satellite cloud streams, and OGC API - EDR point identify requests | Excluded from permanent offline basemap region downloads, while downloaded radar (`IEM NEXRAD N0Q` WMS-T) and active imagery tiles (OGC API - Tiles) are retained across restarts within the rolling 6-hour window in the isolated ephemeral cache (`cacheDir/ogc_shared_http_cache` and `cacheDir/ogc_tiles/`) and automatically expire past 6 hours so stale storms are never mistaken for live weather; pauses cleanly when connectivity drops. |

            
            

### Storage Limits & Metered-Network Guardrails

            
              
                Offline region quotas and ephemeral disk cache caps
                
                  
                
                
                  
                  
                  
                  
                  
                
              

| Quota / Guard | v1.0 Limit | Enforcement Mechanism |
| --- | --- | --- |
| Maximum Saved Regions | 8 regions | `OfflineCacheLimits` |
| Persistent Basemap Cap | 256 MiB / 20,000 tiles | `filesDir/basemaps/` + `mbgl-offline.db` (excluded from backups) |
| Pre-Flight Free Space Guard | Required + 150 MiB | `StatFs` pre-flight check before transfer |
| Ephemeral Tile Disk Cache | 250 MiB (6h rolling) | Shared OkHttp cache in `cacheDir/ogc_shared_http_cache` + `cacheDir/ogc_tiles/` retaining downloaded radar and active imagery tiles across restarts within the rolling 6-hour window, isolated from permanent offline basemap regions so stale storms are never mistaken for live weather |
| Background Transfer (API 34+) | User-Initiated Job | `OfflineDownloadJobService` (`RUN_USER_INITIATED_JOBS`) over `127.0.0.1` |

            
            
              
- Two-tier storage isolation: Persistent offline basemaps (`filesDir/basemaps/` + `mbgl-offline.db`) stay completely separate from ephemeral tile caches (`cacheDir/ogc_shared_http_cache` and `cacheDir/ogc_tiles/`)—clearing ephemeral cache never deletes your saved offline regions.
              
- Bounded offline quotas: Caps downloads at 8 regions, 256 MiB stored bytes, and 20,000 estimated tiles per region, with pre-flight free-space checks and a Wi-Fi and unmetered-network guard.
