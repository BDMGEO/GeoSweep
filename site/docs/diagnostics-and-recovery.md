Resilience & Field Debugging
          

# Diagnostics, Fair-Use Backoff, & Safe Mode

          

            GeoSweep ships zero third-party crash trackers. Instead, it gives operators local-first field diagnostics,
            strict upstream rate-limit backoff, cryptographic catalog verification, and an automatic 3-strike Safe Mode screen.
          

          
            

## 1. 3-Strike Safe-Mode Recovery Guard

            

              `BootHealth` and `CrashLoopSafeModeGuard` monitor startup stability. If a malformed custom OGC style
              or corrupted cache causes 3 rapid crashes within 10 seconds before GeoSweep reaches its 5-second healthy mark,
              `SafeModeRecoveryScreen` opens automatically without initializing MapLibre or live network layers.
            
            
              
- Reset Catalog to Defaults: Restores the bundled, verified `default_ogc_catalog.json`.
              
- Clear Ephemeral Tile Cache: Purges both `cacheDir/ogc_shared_http_cache` and the 6-hour frame cache index in `cacheDir/ogc_tiles/` without touching your saved persistent offline basemaps (`filesDir/basemaps/` and `mbgl-offline.db`).
              
- Export Crash Diagnostics: Copies or shares a sanitized metadata log with zero secrets.
              
- Restart GeoSweep: Resets the crash counter and relaunches `MainActivity` normally.
            

          

          
            

## 2. HTTP 429 / 503 Per-Host Fair-Use Backoff

            

              `FairUseBackoffInterceptor` protects both public agency servers and your own self-hosted `pygeoapi` instance
              from retry storms. When an upstream host returns HTTP `429` or `503`, GeoSweep honors the numeric
              `Retry-After` header (clamped between `1 s` and `300 s`, defaulting to `10 s`)
              and synthesizes local cooldown responses with zero extra upstream hits until the timer clears.
            
          

          
            

## 3. Ed25519 Signed Catalog Verification

            

              On Android 13+ (`API 33+`), `CatalogRepository` verifies remote schema-v2 catalogs using detached Base64
              Ed25519 `.sig` signatures (enforcing a `512 KiB` size cap and conditional `ETag` caching).
              If signature verification fails by even 1 byte, or if no remote key is configured, GeoSweep fails closed to the bundled starter catalog.
            
          

          
            

## 4. Network & Cache Diagnostics Sheet

            

              Open Diagnostics from the quick menu to inspect active transport (Wi-Fi, 5G, Tailscale/VPN, or Offline),
              HTTP latency, per-layer hit rates, and the shared HTTP cache size. Clearing this cache leaves saved offline basemaps intact.
            
            
              
- Disk hits count tiles served by OkHttp without a network request. Archive hits and hits after waiting for an identical request are included in this total.
              
- Downloads count HTTP 200 responses. Repeats track the last 4,096 distinct downloaded URLs in this session. A different time, zoom, or tile area can require a new download.
              
- Revalidated (304) means the server confirmed a saved tile was still valid. The image body stayed on disk.
              
- HTTP 429 counts rate limits returned by a service. Blocked by cooldown counts attempts GeoSweep stopped locally. Wait for the cooldown to end before retrying gaps.
              
- Shared HTTP Cache shows disk space in use. Writes and aborted writes cover all shared HTTP entries since launch. Per-layer bytes served include repeated reads.
            

            

              To check reuse, pause on a fixed archive time, pan away, and return at the same zoom. Compare downloads and hits. MapLibre can also reuse tiles without contacting OkHttp, so both counters may stay unchanged.
              Resetting counters keeps the tiles. Clearing the cache removes them.
              Tapping
              Export Redacted Log automatically strips `Authorization` headers, API keys, and query secrets.
