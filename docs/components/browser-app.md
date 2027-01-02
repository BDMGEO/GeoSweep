# Browser App

GeoSweep's browser app is implemented in `site/app/` as a static JavaScript web app using the vendored MapLibre GL JS runtime. It is part of v1.1.2 and opens directly in a browser without installing or downloading an Android package. The app is deployed at [https://geosweep.app/app/](https://geosweep.app/app/). Cross-browser compatibility, permission flows, persistence, and runtime behavior remain pending QA (QA-33).

## Browser Capabilities

The browser app includes:

- Interactive map controls with NEXRAD radar and GOES-East infrared presets, six-hour playback, opacity and palette controls, and distance rings.
- User-initiated location centering and optional track recording through the browser Geolocation API. A browser permission prompt and a secure context are required; track recording is off until started.
- Explicit Point Identify against NOAA/NWS within the supported US area or a saved custom EDR collection. Custom raster and vector tile layers are supported.
- Browser-local preferences, saved custom service definitions, optional encrypted credential persistence using Web Crypto AES-GCM, and Portable Config import/export.
- Saved offline basemap regions using browser storage, up to eight regions, 20,000 tiles, and 256 MiB, with 150 MiB free-space headroom. Browser storage can be evicted unless the browser grants persistent storage. Radar and forecasts require a network connection.
- Session diagnostics and exportable local drive tracks.

The service worker (`sw.js`) caches the static application shell for offline reloads; it does not make radar or forecast feeds available offline. On iPhone and iPad, users can add the site to the Home Screen, subject to browser-managed storage persistence.

These are browser implementations with browser-specific storage, permissions, and lifecycle behavior. Browser credential encryption uses a non-extractable Web Crypto key stored by the browser; it is not Android Keystore storage. Saved regions use IndexedDB and are not Android offline-region downloads.

## Platform Boundary

The browser app does not provide Android launcher integration, Jetpack Glance widgets, Android Auto, Android background services, or native Android GNSS diagnostics. It has no vehicle speed lockout; its `Car` layout is a display layout for parked or passenger use. Online map content and custom endpoint requests go directly from the browser to the configured or public provider, subject to browser CORS and the provider's policies.

Use [implementation status](../implementation-status.md) for verification state and [the privacy policy](../../PRIVACY.md) for data handling disclosures. The static site subsystem and deployment structure are documented in [GitHub Pages website](github-pages-website.md).
