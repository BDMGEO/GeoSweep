Self-Hoster Recipe
          

# Self-Hosting pygeoapi for GeoSweep

          

            Run your own OGC API - Tiles and OGC API - EDR server with Docker Compose
            and expose it privately to your Android phone and Android Auto head unit over HTTPS or Tailscale MagicDNS—with
            zero public port forwarding.
          

          
            

## 1. Minimal Docker Compose Stack

            

              GeoSweep enforces HTTPS (`cleartextTrafficPermitted="false"`) for all external and
              Tailscale hosts. Place `pygeoapi` behind a TLS reverse proxy (such as Caddy or
              `tailscale serve`):
            
            

```text
# docker-compose.yml
services:
  pygeoapi:
    image: geopython/pygeoapi:0.25.0
    container_name: geosweep-pygeoapi
    restart: unless-stopped
    ports:
      - "127.0.0.1:5000:80"
    volumes:
      - ./pygeoapi-config.yml:/pygeoapi/local.config.yml:ro
      - ./data:/data:ro
    environment:
      - PYGEOAPI_CONFIG=/pygeoapi/local.config.yml
      - PYGEOAPI_OPENAPI=/pygeoapi/local.openapi.yml
```

            

Note: The official `geopython/pygeoapi:0.25.0` container entrypoint automatically generates `/pygeoapi/local.openapi.yml` from `local.config.yml` at startup. To supply a pre-generated schema, bind-mount `./local.openapi.yml:/pygeoapi/local.openapi.yml:ro`.
          

          
            

## 2. Expose Privately Over HTTPS with Tailscale

            

              Enable MagicDNS and HTTPS certificates in your Tailscale admin console, then proxy port `5000`
              to your tailnet domain. GeoSweep's `NetworkMonitor` automatically detects active VPN
              transport in Diagnostics.
            
            

```text
# Publish local pygeoapi over trusted HTTPS on your tailnet
tailscale serve --bg http://127.0.0.1:5000

# Verify OGC collections discovery from your workstation or phone browser
curl -s "https://ogc-box.your-tailnet.ts.net/collections?f=json" | head -c 400
```

            
              Android 16 Local-Network Note: If connecting over a private LAN or Tailscale subnet on
              Android 16 (`API 36`), ensure local network access is permitted for GeoSweep in
              Android App Permissions and always use your valid HTTPS hostname rather than raw HTTP IP addresses.
            
          

          
            

## 3. Required pygeoapi Config Settings

            

              Confirm that your `pygeoapi-config.yml` sets `server.url`
              to your external HTTPS URL (so generated tile and EDR links match your TLS origin) and enables CORS if you
              also inspect collections from a browser:
            
            

```text
server:
  bind:
    host: 0.0.0.0
    port: 80
  url: https://ogc-box.your-tailnet.ts.net
  cors: true
  pretty_print: false
  limits:
    default_items: 25
    max_items: 100
```

          

          
            

## 4. Connect & Authenticate in GeoSweep

            
              
1. 
                Open Map Layers → Add Custom OGC Server
                Paste your HTTPS base URL (`https://ogc-box.your-tailnet.ts.net`) and verify the
                `/collections` preflight check returns HTTP `200`.
              
              
2. 
                Attach Optional Bearer Token or API Key
                If your reverse proxy enforces auth, enter your token in the credential field. GeoSweep encrypts it
                locally via Android Keystore (AES-GCM) and injects it strictly for your matching origin.
              
              
3. 
                Export a Sanitized PortableConfig JSON
                Share your endpoint and layer presets across devices from Settings & About—secrets
                are automatically stripped from exported JSON.
