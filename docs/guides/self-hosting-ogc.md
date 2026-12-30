# Self-Hosting OGC API Endpoints for GeoSweep

This guide documents how to run self-hosted **OGC API - Tiles** and **OGC API - Environmental Data Retrieval (EDR)** services (for example, `pygeoapi`, GeoServer, or a custom reverse-proxied service) for **GeoSweep** (`app.geosweep`).

---

## 1. OGC API - Tiles Requirements (`WebMercatorQuad` `{z}/{y}/{x}`)

GeoSweep's phone layer pipeline (`MapLayerConfig` and `OgcLayerManagerSheet`) validates **OGC API - Tiles** templates using `WebMercatorQuad` (`EPSG:3857`) and strict `{z}/{y}/{x}` (`tileMatrix / tileRow / tileCol`) ordering:

```http
# Raster or vector tile template (WebMercatorQuad, {z}/{y}/{x})
GET https://ogc.example.org/collections/{collectionId}/tiles/WebMercatorQuad/{z}/{y}/{x}

# Optional temporal query parameter for time-enabled tile layers
GET https://ogc.example.org/collections/{collectionId}/tiles/WebMercatorQuad/{z}/{y}/{x}?datetime={isoTimestamp}
```

### Checklist for Tile Operators

- **Index Order:** Serve `{z}/{y}/{x}` (`tileMatrix/tileRow/tileCol`). GeoSweep rejects OGC tile templates where `{x}` precedes `{y}` or `{z}` (standard `{z}/{x}/{y}` slippy URLs are handled only by the Glance widget basemap renderer and temporal `XYZ_TEMPORAL` catalog entries).
- **Vector Tiles:** If serving MVT/PBF vector tiles, include the exact `sourceLayer` name and choose a style primitive (`line`, `fill`, or `circle`) in GeoSweep's OGC Layer Manager.
- **Collection Discovery:** Expose standard `/collections` JSON metadata so GeoSweep can list available collections dynamically when you probe your server base URL.
- **Fair-Use Rate Limiting**. Return `Retry-After` in seconds or as an HTTP date with HTTP `429` or `503`. GeoSweep pauses new requests to that host and port for the indicated interval, defaulting to 10 seconds. Use `Cache-Control`, `ETag`, and stable timestamped tile URLs to allow reuse and conditional checks.

---

## 2. OGC API - EDR Requirements (`CRS84`, `POINT(lon lat)`, `f=json`)

GeoSweep's `OgcEdrClient` and `OgcCoordinateFormatter` query `/collections/{collectionId}/position` in **CRS84 longitude-first order**:

```http
GET https://ogc.example.org/collections/{collectionId}/position?coords=POINT(-75.5602%2039.0707)&f=json
Accept: application/prs.coverage+json, application/json
```

### Checklist for EDR Operators

- **Coordinate Order:** Parse `POINT(lon lat)` with longitude first (`-180.0..180.0`) and latitude second (`-90.0..90.0`) in `CRS84`.
- **Format Parameter (`f=json`):** Ensure your server accepts `f=json` (and `Accept: application/prs.coverage+json, application/json`) and returns a valid `CoverageJSON` payload. Note that some `pygeoapi` deployments return HTTP 400 (`Invalid format requested`) if `f=CoverageJSON` is passed, which is why GeoSweep explicitly sends `f=json`.
- **CoverageJSON Structure:** Return top-level `domain` (`axes` values), `parameters` (`description`, `unit.symbol` / `unit.label`), and `ranges` (`axisNames`, `shape`, `values`). GeoSweep's `UnitConverter` automatically converts supported temperature (`K`, `°C`, `°F`) and speed (`m/s`, `km/h`, `mph`) dimensions between Metric and Imperial display preferences.
- **Payload Bounding (Two-Tier Defense-in-Depth):** Keep single-point `CoverageJSON` responses concise (under `512 KiB`, enforced at both the parser layer by `OgcEdrClient.MAX_EDR_BYTES` and the OkHttp transport layer by `SafeRedirectAndSizeInterceptor`, alongside a `5 MiB` tile ceiling). Multi-parameter responses are displayed inside a bounded, scrollable HUD summary card (`lastIdentifySummary`) so bottom controls remain accessible.

---

## 3. HTTPS TLS, Tailscale VPN, LAN Access, & Auth Headers

- **HTTPS Required Externally:** [`network_security_config.xml`](../../app/src/main/res/xml/network_security_config.xml) enforces `cleartextTrafficPermitted="false"` globally for all external hosts. Terminate TLS with a valid system-trusted certificate (such as Let's Encrypt or Reverse Proxy TLS). Self-signed/user-installed CAs are not trusted in production builds.
- **Tailscale & Private Mesh VPNs:** GeoSweep detects active VPN transport in `NetworkMonitor` and works over encrypted Tailscale HTTPS endpoints (`https://your-node.tailnet.ts.net/...`).
- **Android 16 (`targetSdk = 36`) LAN Restrictions:** On Android 16+, connections to private LAN IPs (`192.168.x.x`, `10.x.x.x`, `.local`) are subject to Android Local Network Protections. Prefer HTTPS hostnames over Tailscale or public TLS rather than raw LAN IP addresses when possible.
- **Authentication Headers:** In **OGC Layers**, you can attach an optional **API Key** (e.g., `X-API-Key`) or **Bearer Token** (`Authorization: Bearer ...`).
  - Credentials are encrypted locally using **Android Keystore (AES-GCM)** (`ogc_credentials.xml`, excluded from cloud/device backups).
  - `OgcCredentialInterceptor` attaches stored credentials **strictly to the matching HTTPS origin** (`scheme + host + port`).
  - `PortableConfigCodec` strips credentials, authorization headers, URL `userInfo`, query strings, and fragments during JSON export/import.

---

## 4. Custom Signed OGC Catalogs (Schema v2)

If you distribute curated presets to a team or community:

1. Author a UTF-8 JSON file **without a UTF-8 BOM** matching [`app/src/main/assets/default_ogc_catalog.json`](../../app/src/main/assets/default_ogc_catalog.json) (`schemaVersion: 2`). Note that BOM-encoded JSON fails `library/03-android-engineering/tools/sign_ogc_catalog.py` (see [`docs/components/catalog-and-ci.md`](../components/catalog-and-ci.md)).
2. Keep `OGC_API_TILES` layers strictly in `{z}/{y}/{x}` (`ZYX`) order and mark `{z}/{x}/{y}` temporal layers as `XYZ_TEMPORAL`.
3. Sign the catalog JSON with your Ed25519 private key (`sign_ogc_catalog.py`), host both the `.json` and detached Base64 `.sig` over HTTPS with `ETag` support (under `512 KiB`), and supply the 64-char hex public key via `GEOSWEEP_CATALOG_PUBKEY_HEX` at build time (API 33+ verifies signatures via platform `Ed25519`).

---

## 5. Minimal `pygeoapi` + Caddy TLS Docker Compose Stack & PortableConfig Schema

For standalone HTTPS hosting without Tailscale Serve, pair `pygeoapi` with Caddy automatic TLS on localhost/LAN:

```yaml
services:
  pygeoapi:
    image: geopython/pygeoapi:latest
    container_name: geosweep-pygeoapi
    restart: unless-stopped
    volumes:
      - ./pygeoapi-config.yml:/pygeoapi/local.config.yml:ro
      - ./data:/data:ro
    environment:
      - PYGEOAPI_CONFIG=/pygeoapi/local.config.yml
      - PYGEOAPI_OPENAPI=/pygeoapi/local.openapi.yml
    expose:
      - "80"

  caddy:
    image: caddy:2-alpine
    container_name: geosweep-caddy
    restart: unless-stopped
    depends_on:
      - pygeoapi
    ports:
      - "443:443"
    volumes:
      - ./Caddyfile:/etc/caddy/Caddyfile:ro
      - caddy_data:/data

volumes:
  caddy_data:
```

Example `Caddyfile`:

```caddyfile
ogc.example.org {
  reverse_proxy pygeoapi:80
}
```

When sharing self-hosted endpoints and layer presets across devices (without exporting secrets), validate your JSON against [`site/schemas/portable-config.v1.schema.json`](../../site/schemas/portable-config.v1.schema.json).
