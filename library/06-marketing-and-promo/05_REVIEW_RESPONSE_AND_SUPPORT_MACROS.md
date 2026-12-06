# GeoSweep — Play Store Review-Response & Support Macros

Keep every reply **calm, specific, appreciative, and instrument-grade** (never defensive or overly salesy).

---

## 1. Positive / 5-Star Review
> Thanks for the kind words—glad GeoSweep is working well for your setup! If there's a specific public OGC API - Tiles or EDR feed you'd like to see added to the starter catalog, feel free to drop us a note at support@geosweep.app.

## 2. "Android Auto Doesn't Show GeoSweep"
> Thanks for flagging this. Because GeoSweep uses Android Auto's Navigation template, make sure GeoSweep is enabled in your phone's **Android Auto → Customize launcher** settings and that you're running the latest build from Google Play (sideloaded builds require Android Auto Developer Mode → Unknown sources). If it still doesn't appear, email your phone model and Android version to support@geosweep.app and we'll look right into it.

## 3. "How Do I Add My Own OGC / pygeoapi Server?"
> Open **Layers → Add Server**, enter your server's base URL (GeoSweep queries `/collections` automatically), and add any optional API Key or Bearer header if your endpoint is private. For custom tile templates, GeoSweep uses OGC `WebMercatorQuad` `{z}/{y}/{x}` ordering. Full setup examples are available at https://geosweep.app.

## 4. Bug Report / Crash / Feed Timeout
> Thanks for reporting this—sorry you ran into trouble. Could you tap **Diagnostics → Copy Diagnostic Summary** inside GeoSweep and send it along with your device model to support@geosweep.app? That gives us the exact HTTP status and tile/EDR error without needing any background tracking SDKs, so we can fix it in the next update.

## 5. Feature Request
> Great suggestion—logged for our roadmap. GeoSweep is actively developed around open OGC standards and clean phone/widget/Android Auto workflows, and user requests directly shape upcoming releases.

## 6. Weather Latency / "Radar Was Behind" Review
> Thanks for the feedback. GeoSweep streams directly from upstream public or user-configured radar/satellite servers (like NOAA/IEM), which can occasionally lag real-time conditions by several minutes. That's why GeoSweep displays the exact frame timestamp in the bottom-left timeline and flags feeds as **STALE** when upstream updates fall behind.
