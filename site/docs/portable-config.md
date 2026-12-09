Configuration Portability & Security
          
# PortableConfig JSON, QR Import & Encrypted Auth

          
            Move your custom OGC endpoints, layer opacities, and unit preferences between devices using sanitized JSON or QR codes—while
            keeping private API keys and Bearer tokens locked inside Android Keystore (AES-GCM).
          

          
            
## 1. Zero-Secret PortableConfig Schema v1

            
              PortableConfigCodec exports and imports your configuration in a strict, machine-validated schema
              (view JSON Schema). During export, GeoSweep strips all credentials,
              URL userInfo, query strings, and fragments; on import, unsafe or non-HTTPS URLs are rejected.
            

            
```text
{
  "schemaVersion": 1,
  "measurementSystem": "IMPERIAL",
  "themeMode": "NIGHT_HUD",
  "edrEndpoint": {
    "baseUrl": "https://ogc.example.org",
    "collectionId": "surface_obs"
  },
  "layers": [
    {
      "id": "custom-radar",
      "title": "Self-Hosted Radar",
      "urlTemplate": "https://ogc.example.org/collections/radar/tiles/WebMercatorQuad/{z}/{y}/{x}",
      "opacity": 0.75,
      "enabled": true
    }
  ]
}
```

          

          
            
## 2. Optional QR-Code Import & Camera Rationale

            
              On Custom OGC Server, you can tap the QR icon to scan a PortableConfig QR code from your workstation monitor.
              GeoSweep declares android.permission.CAMERA with required="false", requests it only when you tap the QR button,
              never saves or transmits photos, and always provides a manual clipboard paste fallback.
            

          

          
            
## 3. Android Keystore (AES-GCM) Origin-Scoped Credentials

            
              
- Optional API keys (X-API-Key) and Bearer tokens (Authorization: Bearer ...) are encrypted locally via Android Keystore AES-GCM in ogc_credentials.xml.
              
- OgcCredentialInterceptor injects stored headers strictly on requests matching the exact configured HTTPS origin.
              
- ogc_credentials.xml is explicitly excluded from Android cloud backups and device-to-device transfers in backup_rules.xml and data_extraction_rules.xml.
            

          

          
            Edit this page on GitHub
            •
            Report a documentation issue
