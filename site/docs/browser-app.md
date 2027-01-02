# GeoSweep Browser App

Use the interactive map at [geosweep.app/app/](../app/) in a modern browser, without downloading an APK. The browser app is deployed and available now. The current signed Android release is v1.1.2.
Browser app: Saved maps, preferences, credentials, and tracks belong to this browser's site storage. They do not sync with the Android app.

## Open The Map

1. Open [geosweep.app/app/](../app/) over HTTPS. On a normal visit, the map starts automatically.
2. If the launch chooser appears, choose Full Map, Car for a simplified parked or passenger view, or Compact for a small viewport, then select Start Map.
3. OpenFreeMap basemap tiles and live IEM radar imagery need internet access.
4. Use the layer button to switch NEXRAD reflectivity or GOES-East Band 13 infrared, adjust opacity, choose the color-assist palette, or open custom services. Select Identify, then a map point, to request point data.

The Car layout is a browser presentation mode. It does not connect to Android Auto or apply the native app's vehicle-speed gate.

## Location, Distance Rings, And Tracks

Use the location control to request browser geolocation permission and center the map. Location accuracy and heading support depend on the browser and device. Toggle the Distance rings control to show or hide the rings.

Location recording is optional in the location panel. Records stay in browser storage on that device and can be exported as GeoJSON Text Sequences (`.geojsonl`).

## Save A Basemap For Offline Use

While online, open Offline Maps to save the current viewport. Set a name and zoom range, review the estimate, then download. The browser app allows up to 8 regions, 20,000 tiles, and 256 MiB total, with a 150 MiB free-space reserve. Use Request Persistent Storage to ask the browser to protect saved data from routine eviction; the browser may decline.

Once the app shell and a region are stored, reopen the app and choose that region offline. Basemaps can display without a connection; radar, satellite imagery, forecasts, and EDR requests need a network. Browser settings or the operating system can clear or evict site storage. The app shell is cached by the same-origin service worker in `sw.js`. On iPhone or iPad, add GeoSweep to the Home Screen before saving regions for the best available persistence; browser and operating system storage policies still apply.

## Custom OGC Services And Credentials

In Map Layers, expand Advanced & Custom OGC Server to add an EDR point service, raster tiles, or vector tiles. Browse Public Collections requests the entered service base URL's `/collections?f=json` endpoint and lists up to 300 valid collection IDs and titles without sending saved credentials; it does not follow collection metadata links. Endpoints must use public HTTPS and permit browser CORS requests. Never put keys in a URL.

Credentials remain in tab memory unless Remember encrypted credential on this device is selected. Saved credentials use Web Crypto and IndexedDB for at-rest encryption. A malicious script running on the site could still use a credential.

Open Settings and expand Portable Settings to export JSON with Export JSON or Copy JSON, or use Paste settings JSON or Select a settings file to Preview JSON before Apply Settings. Portable settings include built-in presets, units, and public collection URLs; credentials and custom tile templates are excluded.

## Browser App And Android App

The browser app has an interactive map, weather overlays, point identify, custom OGC services, browser-local saved basemaps, diagnostics, and optional track recording. It does not provide Android home-screen widgets, Android Auto integration, Android Keystore-backed storage, or Android background transfer jobs. Browser geolocation, storage persistence, and installed-app behavior vary by browser and device.

The browser app is deployed at [geosweep.app/app/](../app/). Cross-browser runtime QA (QA-33) remains pending. See the [changelog](../changelog.html), [capability matrix](../features.html#capability-matrix), and [Android Auto & Offline Maps guide](./android-auto-and-offline.html) for current track details.

## Diagnostics

Tap the status pill to open Diagnostics. The session report covers the current tab and excludes coordinates, region names, and request URLs. Copy or download it when reporting a browser issue. Provider outages, CORS policy, browser storage quotas, and location permissions can affect results independently of GeoSweep.
