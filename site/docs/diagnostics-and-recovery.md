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

## 2. HTTP 429 / 502 / 503 Per-Host Cooldowns

After a service returns HTTP 429, 502, or 503, GeoSweep pauses new network requests to that host and port.
It reads `Retry-After` as seconds or an HTTP date and waits 10 seconds if the header is missing or invalid.
Fresh tiles can still load from disk. If a tile needs validation or a download, wait for the cooldown to end before retrying.

## 3. Ed25519 Signed Catalog Verification

On Android 13+ (`API 33+`), `CatalogRepository` verifies remote schema-v2 catalogs using detached Base64
Ed25519 `.sig` signatures (enforcing a `512 KiB` size cap and conditional `ETag` caching).
If signature verification fails by even 1 byte, or if no remote key is configured, GeoSweep fails closed to the bundled starter catalog.

## 4. Network & Cache Diagnostics Sheet

Open Diagnostics from the quick menu to inspect active transport (Wi-Fi, 5G, Tailscale/VPN, or Offline),
HTTP latency, per-layer hit rates, and the shared HTTP cache size. Clearing this cache leaves saved offline basemaps intact.

- Tile requests cover completed calls from maps and widgets through the shared HTTP client. A repeat request can end in a disk hit, a download, or an error.

- Disk hits include hits after waiting for another request and hits during cooldown. A cache-only miss means no eligible copy was available locally.

- Downloads are HTTP 200 tile transfers. Repeat downloads count URLs downloaded again. Each repeat counter tracks its own last 4,096 distinct URLs since launch or reset.

- Revalidated (304) counts checks where the service confirmed a saved tile was still valid without sending the tile body again.

- HTTP 429 counts rate limits returned by a service. Blocked by cooldown counts attempts GeoSweep stopped locally. Wait for the cooldown to end before retrying gaps.

- Errors include other unsuccessful tile responses and read failures. Canceled tracks interrupted requests, which can happen when the view changes.

- Shared HTTP Cache shows disk space in use. Writes and aborted writes cover all shared HTTP entries since launch. Per-layer bytes served include repeated reads.

To check reuse, pause on a fixed archive time, pan away, and return at the same zoom. Compare repeat requests with repeat downloads. MapLibre can reuse tiles without contacting OkHttp, so both counters may stay unchanged.
Resetting counters keeps the tiles. Clearing the cache removes them.
Tapping
Export Redacted Log automatically strips `Authorization` headers, API keys, and query secrets.
