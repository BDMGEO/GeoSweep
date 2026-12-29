Temporal Playback Architecture
          

# 6-Hour Radar Playback in MapLibre Native

          

            Technical guide to GeoSweep's `TemporalPlaybackController`, on-demand
            MapLibre Native 13.8.1 `RasterLayer` opacity swaps, Iowa Environmental Mesonet
            (IEM) N0Q WMS-T frame alignment, 2012+ historical archive windows, and server-anchored `STALE`
            feed-lag detection.
          

          
            

## Sliding RasterLayer Pool & Opacity Swaps

            

              Swapping tile URLs on a single map layer during animation causes visible blanking between scans. Instead,
              `TemporalPlaybackController` uses `SlidingRasterFramePool`
              to manage a bounded pool of discrete MapLibre Native `RasterSource` and
              `RasterLayer` instances:
            
            
              
- Paused. Only the selected scan stays mounted. Hiding it at zero opacity releases its tile sources.
              
- Playing. Phone and Android Auto prepare at most one upcoming scan. Under severe memory or thermal pressure, only the current scan stays active.
              
- Map coverage. MapLibre selects tiles for the view without an extra lower-zoom pass. Tiles along the edges can extend beyond the screen. GeoSweep no longer probes every timestamp. A missing scan can leave a gap in playback.
              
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
              
            
          

          
            

## Reusing Radar Tiles After Restart

            

              The six-hour window controls how much history you can play. The shared 250 MiB disk cache can keep tiles across normal app restarts.
              Return to the same service, time, area, and zoom to reuse eligible tiles. Storage pressure or clearing the cache can remove them earlier.
            
            
              
- Fixed timestamps. Eligible images can stay fresh for up to seven days from download, subject to shorter service limits. Other eligible active imagery uses a six-hour limit.
              
- IEM N0Q archive. Once a scan is at least ten minutes old, GeoSweep can reuse an expired image for up to seven days after download when the service permits it. Mandatory revalidation and explicit refresh still apply. This exception is specific to the built-in radar service. The original scan time remains visible.
              
- Concurrent requests. If two views request the same tile, the second waits for the first download and checks the cache. A rate-limit cooldown still permits eligible disk reads.
              
- Persisted active layer state: `GeoSweepPreferencesStore` persists active NEXRAD and basemap visibility, opacity, and active playback layer (`RADAR_LIVE` or `OBSERVATIONS`) across restarts.
              
- Check reuse. Open [Diagnostics](./diagnostics-and-recovery.html) to compare disk hits, downloads, repeated URLs, and rate limits. Saved offline basemaps use separate storage.
