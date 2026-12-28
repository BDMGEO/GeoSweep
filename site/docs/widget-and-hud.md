Widgets, Geodesy & Accessibility
          

# Glance Widgets, Range Rings, & HUD Controls

          

            How GeoSweep's resizable Jetpack Glance widgets, WGS84 concentric range rings, Colorblind-Safe (CUD)
            radar palette, and 3-strike Safe Mode recovery work together for glanceable situational awareness.
          

          
            

## Responsive Jetpack Glance Widgets (4×2 & 2×2)

            

              Built on Jetpack Glance `1.1.1` and WorkManager `2.12.0`,
              GeoSweep's home-screen widget adapts automatically to launcher cell dimensions:
            
            
              
                

### 4×2 Wide Layout (≥ 230 dp)

                

Displays the live offscreen-composited map with radar overlay, concentric range rings, `LIVE` / `STALE` timestamp badge, and full-size (≥ 48 dp) Zoom Out, Zoom In, Recenter, and Refresh controls.
              
              
                

### 2×2 Compact & Offline Fallback

                

Strips inline buttons to prevent clipping on tight launcher grids—tapping the map body deep-links directly into `MainActivity` at the matching viewport. When offline, `NetworkType.CONNECTED` constraints preserve battery and render the last cached frame with an amber `Offline – Cached` badge.
              
            
            
              
- Per-widget state isolation: Viewports and cached snapshot PNGs are namespaced by `appWidgetId`, so placing separate Home and Commute widgets never causes collisions.
              
- Static iconography: Home-screen widgets always use the static Supercell v2 mark and respect launcher dark and light contrast.
            

          

          
            

## WGS84 Geodesic Range Rings & Heading Fusion

            
              
- True geodesic distance: `RangeRingGeometryBuilder` computes 72-vertex spherical-Earth rings at `1 mi, 2.5 mi, and 5 mi` (or `2 km, 5 km, and 10 km` when Metric units are selected in Settings & About).
              
- ±180° Antimeridian splitting: Rings crossing the International Date Line split cleanly into `MultiLineString` segments so lines never stretch horizontally across the world map.
              
- Stationary-to-driving heading fusion: Uses magnetometer compass while stationary and smoothly transitions to GPS course-over-ground with dual-threshold hysteresis (`2.2 / 1.2 m/s`, `α = 0.25` angular smoothing).
              
- Cold-start location seeding: Hydrates your last valid fix from backup-excluded app-private storage (`geosweep_last_location.xml`, persisted on moves `≥ 250 m`) and seeds from `FusedLocationProviderClient.lastLocation` before the first live GNSS callback—keeping `hasGpsFix` false so seeded coordinates never overwrite a live fix or trigger automatic OGC API - EDR queries or drive-track writes.
            

          

          
            

## Colorblind-Safe (CUD) Radar Palette & Accessibility

            

              Standard green-yellow-red NEXRAD reflectivity ramps can collapse for red-green color vision deficiency.
              GeoSweep includes an optional Color Universal Design (CUD / Okabe-Ito) radar palette pairing
              high-separation sky-blue, yellow, orange, and magenta reflectivity steps with distinct non-color ring styles:
            
            
              
- 1 mi inner ring: Solid stroke
              
- 2.5 mi middle ring: Dashed stroke
              
- 5 mi outer ring: Dotted stroke
              
- Touch & font scaling: All primary HUD buttons maintain ≥ 48 dp touch targets, tabular numerals (`tnum`), TalkBack state descriptions, and non-clipping layouts up to 1.5×–2.0× system font scaling.
            

          

          
            

## 3-Strike Safe Mode Recovery

            

              If a malformed custom OGC style or corrupted cache triggers 3 rapid crashes within 10 seconds before
              GeoSweep reaches a 5-second healthy startup mark, `SafeModeRecoveryScreen` opens
              automatically and pauses live layers. From there you can Reset Catalog to Defaults,
              Clear Ephemeral Tile Cache (leaving offline basemaps intact), Export Crash Diagnostics,
              and Restart GeoSweep. See [Diagnostics & Safe Mode](./diagnostics-and-recovery.html) for full details.
            
          

          
            

## FTUE Safety Notice, Denied-GPS Fallback, & `.geojsonl` Drive Tracks

            
              
- One-shot FTUE Safety Notice: First-time launch displays a concise driving-safety and local-privacy notice once before entering the HUD.
              
- Non-blocking Denied-GPS fallback: Denying location permission shows a dismissible banner while keeping pan and zoom, 6-hour radar playback, and tap-to-identify OGC API - EDR fully functional.
              
- Opt-in RFC 8142 `.geojsonl` drive tracks: Local drive-track logging is off by default. When explicitly enabled in Settings & About, tracks are written only to app-private storage, excluded from cloud and device backups, and erasable in one tap via Delete All Tracks.
