# GeoSweep Browser App

GeoSweep's browser app is available at [geosweep.app/app/](https://geosweep.app/app/). It runs in a modern browser without an APK download. The v1.1.1 browser app is in development; the latest signed Android APK remains v1.0.1.

## Start A Map

1. Open [geosweep.app/app/](https://geosweep.app/app/) over HTTPS.
2. Choose **Full Map** for the standard layout, **Car** for a simplified parked or passenger view, or **Compact** for a small viewport.
3. Select **Start Map**. The map loads OpenFreeMap basemap tiles and live radar imagery from Iowa Environmental Mesonet (IEM). Internet access is needed for live layers.
4. Use the layer button to switch between NEXRAD reflectivity and GOES-East Band 13 infrared, adjust opacity, choose the color-assist palette, or open advanced custom services. Tap **Identify**, then a map point, to request point data.

The **Car** layout is a browser presentation mode. It does not connect to Android Auto and does not apply the native app's vehicle-speed gate.

## Location, Rings, And Tracks

Use the location control to request browser geolocation permission and center the map. The browser supplies location and heading when available; accuracy and heading support depend on the device and browser. Distance rings can be toggled from the map controls.

Location recording is optional and controlled from the location panel. Track records remain in browser storage on that device and can be exported as GeoJSON Text Sequences (`.geojsonl`). Review the selected recording controls before starting a track.

## Save A Basemap For Offline Use

Open **Offline Maps** while online to save the current viewport. Set the region name and minimum and maximum zoom, review the estimate, then download. The browser app allows up to 8 regions, 20,000 tiles, and 256 MiB in total, with a 150 MiB free-space reserve. Saved basemaps are stored in that browser's site storage. Use **Request Persistent Storage** to ask the browser to protect that storage from routine eviction; the browser may decline.

After the app shell and a region have been stored, reopen the app and choose a saved region while offline. Basemaps can display without a connection; radar, satellite imagery, forecasts, and EDR requests need network access. Browser storage can be cleared by browser settings or evicted by the operating system. On iPhone or iPad, add GeoSweep to the Home Screen before saving regions for the best available persistence.

## Custom OGC Services And Credentials

In **Map Layers**, expand **Advanced & Custom OGC Server** to browse public EDR collections or add an EDR point service, raster tiles, or vector tiles. Custom endpoints must use public HTTPS and permit browser CORS requests. A provider may require credentials or impose its own limits. Never put keys in a URL.

Custom service credentials stay in tab memory unless you select **Remember encrypted credential on this device**. Saved credentials use browser Web Crypto and IndexedDB; this is at-rest encryption, and a malicious script executing on the site could still use a credential. Clear stored credentials through the custom service controls when they are no longer needed.

## Browser App And Android App

The browser app provides an interactive map, weather overlays, point identify, custom OGC services, browser-local saved basemaps, diagnostics, and optional track recording. Browser data is separate from Android app data and is not synchronized automatically. The browser app does not provide Android home-screen widgets, Android Auto integration, Android Keystore-backed storage, or Android background transfer jobs. Browser geolocation, storage persistence, and installed-app behavior vary by browser and device.

The browser app is implemented in the repository; release and device coverage differ from the signed Android APK. See the [changelog](../changelog.html), [capability matrix](../features.html#capability-matrix), and [Android Auto & Offline Maps guide](./android-auto-and-offline.html) for current track details.

## Diagnostics

Tap the status pill to open **Diagnostics**. The session report covers the current tab and excludes coordinates, region names, and request URLs. Copy or download it when reporting a browser issue. Provider outages, CORS policy, browser storage quotas, and device location permissions can affect results independently of GeoSweep.
