# Catalog signing tools

> **Moved:** `sign_ogc_catalog.py` now lives at [`tools/release/sign_ogc_catalog.py`](../../../tools/release/sign_ogc_catalog.py).

`sign_ogc_catalog.py` generates an offline Ed25519 keypair, validates a schema v2
catalog (canonical BOM-free asset: [`../../../app/src/main/assets/default_ogc_catalog.json`](../../../app/src/main/assets/default_ogc_catalog.json)), and writes/verifies a
Base64 detached signature (`v1.json.sig`) matching
`com.geoauto.app.catalog.CatalogSignatureVerifier`. Needs `pip install cryptography`
(falls back to the `openssl` CLI).

```powershell
python tools/release/sign_ogc_catalog.py keygen --out-dir $env:USERPROFILE\geosweep-offline-keys
python tools/release/sign_ogc_catalog.py sign --input app\src\main\assets\default_ogc_catalog.json `
  --private-key $env:USERPROFILE\geosweep-offline-keys\catalog_signing_private.pem `
  --out-sig .\out\v1.json.sig --copy-catalog-to .\out\v1.json
python tools/release/sign_ogc_catalog.py verify --input .\out\v1.json --sig .\out\v1.json.sig --public-key <pem|hex|base64>
```

## Key handling

- **Never commit private keys** (`*.pem`, `offline-keys/`, keystores, `keystore.properties`).
  Generate them outside the repository, store offline/in a password manager, and
  back them up separately.
- Only the **public** key may be embedded in the app or published.
- Do not paste keys, passphrases or signing output into logs, issues or CI output.
- Rotating a key requires shipping an app version that trusts the new public key
  before signing catalogs with it.
- Run `git status` before committing; `keygen --out-dir` inside the repo is discouraged.
