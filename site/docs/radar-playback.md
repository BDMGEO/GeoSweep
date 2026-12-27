Temporal Playback Architecture
          

# 6-Hour Radar Playback in MapLibre Native

          

            Technical guide to GeoSweep's `TemporalPlaybackController`, preloaded
            MapLibre Native 11.8.0 `RasterLayer` opacity swaps, Iowa Environmental Mesonet
            (IEM) N0Q WMS-T frame alignment, 2012+ historical archive windows, and server-anchored `STALE`
            feed-lag detection.
          

          
            

## Sliding RasterLayer Pool & Opacity Swaps

            

              Swapping tile URLs on a single map layer during animation causes visible blanking between scans. Instead,
              `TemporalPlaybackController` uses `SlidingRasterFramePool`
              to manage a bounded pool of discrete MapLibre Native `RasterSource` and
              `RasterLayer` instances:
            
            
              
- Bounded slot budget: Keeps at most `6` mounted frame slots on phone and `3` slots in Android Auto or under memory and thermal pressure, with `rasterFadeDuration = 0`.
              
- Bounded concurrent preloading: Concurrency is capped at `maxConcurrentPreloads = 3`. HTTP `404` and `204` responses are classified as missing so gaps skip cleanly.
              
- Opacity-only frame stepping: Advancing or scrubbing toggles the outgoing layer to `0f` and the incoming layer to `config.opacity` across `1x`, `2x`, or `4x` speeds.
              
- Gesture-excluded scrubber: The bottom horizontal playback bar registers Android system gesture-exclusion rects so dragging the timeline never accidentally triggers edge-swipe Back navigation.
            

          

          
            

## IEM N0Q WMS-T Cadence & 3-Minute Live Safety Offset

            

```text
# Generated IEM N0Q WMS 1.1.1 tiled request (EPSG:3857 with MapLibre bbox token)
GET https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&FORMAT=image/png&TRANSPARENT=true&LAYERS=nexrad-n0q-wmst&SRS=EPSG:3857&BBOX={bbox-epsg-3857}&WIDTH=256&HEIGHT=256&TIME=2026-12-19T12:30:00Z
```

            
              
- 5-minute UTC alignment: Timestamps floor down to exact 5-minute UTC boundaries (`CADENCE = 5 minutes`).
              
- 3-minute live safety offset: Subtracts 3 minutes from wall-clock UTC before flooring so GeoSweep does not request a mosaic while upstream composite generation is still in flight.
              
- Zoom cap: Radar tiles cap at `maxZoom = 10` and overzoom smoothly in MapLibre to avoid unnecessary upstream tile load.
            

          

          
            

## Configurable Live Rolling Window & 1, 3, and 6-Hour Archive Picker

            
              
                Live rolling and historical archive radar playback window spans
                
                  
                    
                    
                    
                    
                  
                
                
                  
                  
                  
                  
                  
                
              

| Mode | Window Span | Frame Count (5-Min Cadence) | Behavior |
| --- | --- | --- | --- |
| Live Rolling (Default) | 30 minutes (`-30 min`) | `6` frames | Default lookback on launch; refreshes incrementally while retaining overlapping mounted layers. |
| Live Rolling (Configurable) | `-6hr`, `-5hr`, `-4hr`, `-3hr`, `-2hr`, `-1hr`, or `-30 min` | `6`–`72` frames | 1-tap selectable in Quick Settings (before Theme) and Settings & About, synced across phone and Android Auto. |
| Historical Archive | 1 hour | `12` frames | Selectable UTC date and time back to `2012-01-01T00:00:00Z`. |
| Historical Archive | 3 hours | `36` frames | Clamped safely at the January 2012 archive floor. |
| Historical Archive | 6 hours | `72` frames | Full 6-hour archive sweep within the 73-frame radar ceiling (73 inclusive endpoint timestamps: 0 through 360 min). |

            
          

          
            

## -6h → Now Timeline & Server-Anchored STALE Detection

            
              
                

### Moving-Dot Timeline

                

Displays local and explicit UTC timestamps alongside relative age (`LIVE` or `-Xh YYm`). Tap or drag anywhere along the scrubber to jump directly to the nearest scan.
              
              
                

### Per-Layer STALE Thresholds

                

Freshness is anchored against HTTP `Date` response headers so local clock skew cannot mask delayed feeds. By default, 5-minute NEXRAD radar switches from LIVE to STALE when the latest frame lags at or beyond 10 minutes (`≥ 10 min`, configurable per catalog layer—for example, 60–90 minutes for hourly satellite or regional OGC feeds). See [Science & Geodesic Accuracy](./science-and-accuracy.html) for dBZ ramp and scan-vs-wall lag details.
              
            
          

          
            

## Persistent 6-Hour Radar & Active Imagery Tile Retention

            

              Closing and reopening GeoSweep retains downloaded weather radar (`IEM NEXRAD N0Q` WMS-T)
              and active imagery tiles (OGC API - Tiles temporal observations and active raster imagery)
              on disk within the rolling 6-hour window so tiles still inside the window do not need to be re-downloaded on relaunch:
            
            
              
- 6-hour HTTP cache normalization: `SixHourImageryCacheInterceptor` (`SixHourImageryCachePolicy`, `SixHourImageryRequestInterceptor`, and `SixHourImageryResponseInterceptor` in `SharedOkHttpFactory`) normalizes cache headers for eligible HTTP `200` `image/*` tiles in the `250 MiB` `cacheDir/ogc_shared_http_cache`—retaining timestamped scans for their remaining 6-hour window (up to `21,600` seconds) and non-timestamped active imagery tiles for 6 hours while capping retention at the rolling 6-hour window and keeping authenticated requests `private`.
              
- Cross-restart frame probe history: `FileTemporalFrameCacheIndex` (`cacheDir/ogc_tiles/temporal_frame_cache_v1.json`) records successful endpoint probe timestamps across restarts. On relaunch, the controller checks each probe through the shared HTTP cache. Viewport tiles are loaded separately and may be evicted independently. Probe entries expire after 6 hours.
              
- Persisted active layer state: `GeoSweepPreferencesStore` persists active NEXRAD and basemap visibility, opacity, and active playback layer (`RADAR_LIVE` or `OBSERVATIONS`) across restarts.
              
- Isolated ephemeral cleanup: `Diagnostics` reports `Probed Scans (6h)` alongside `Ephemeral Radar Cache`, and clearing ephemeral cache purges both `ogc_shared_http_cache` and the 6-hour frame cache index without touching persistent offline basemaps (`filesDir/basemaps/` and `mbgl-offline.db`).
