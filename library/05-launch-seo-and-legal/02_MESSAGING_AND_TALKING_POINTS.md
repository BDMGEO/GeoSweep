# GeoSweep — Messaging Framework, Talking Points, & Objection Matrix

## 1. Core Pitch & Boilerplates

### One-Sentence Elevator Pitch (21 words)
> **GeoSweep** streams real-time weather radar, satellite cloud properties, and open OGC environmental telemetry across your phone, home screen, and Android Auto dashboard.

### 25-Word Boilerplate (Social Bios / Directory Listings)
> GeoSweep is a native Android and Android Auto mapping app for real-time weather radar, satellite cloud properties, 6-hour playback, and open OGC API telemetry.

### 50-Word Boilerplate (GitHub / Newsletter / App Directories)
> Built on MapLibre Native and open geospatial standards (OGC API - Tiles and OGC API - EDR), GeoSweep brings real-time weather radar, satellite cloud composites, 6-hour playback, geodesic 1/2.5/5 mi range rings, offline basemaps, and a resizable home-screen widget to Android smartphones and Android Auto—without ads or locked-in weather silos.

### 150-Word Boilerplate (Press Kit / Product Profiles)
> GeoSweep is a native Kotlin and Jetpack Compose Android application designed for real-time Earth observation and atmospheric situational awareness across three unified surfaces: smartphone, resizable Jetpack Glance home-screen widget, and Android Auto head unit. Unlike consumer weather apps tied to a single proprietary feed, GeoSweep connects directly to public or self-hosted OGC API - Tiles (`WebMercatorQuad`) and OGC API - Environmental Data Retrieval (`CoverageJSON`) endpoints. Users can animate the last 6 hours of radar or satellite cloud properties without frame flicker, verify feed freshness with a bottom-left `-6h → Now` moving-dot timeline and stale-data lag badge, track their live position with hybrid compass/GPS heading fusion and true geodesic `1 mi`, `2.5 mi`, and `5 mi` range rings, and cache basemaps for rural cellular dead zones. On Android Auto, GeoSweep runs as a passive overlay viewer alongside Google Maps or Waze without cancelling active turn-by-turn routes.

---

## 2. Audience Messaging Matrix

| Audience Segment | Primary Pain Point | GeoSweep Hero Message | Top 3 Proof Points to Lead With |
| :--- | :--- | :--- | :--- |
| **Meteorologists & Storm Trackers** | Consumer radar apps hide raw scientific layers, lag silently, or lack true distance cues on the road. | *Instrument-grade radar, cloud properties, and distance cues built for live storm tracking.* | 1. Flicker-free **6-hour playback** with `-6h → Now` moving-dot timeline & **STALE** lag detection.<br>2. True geodesic **`1 mi`, `2.5 mi`, and `5 mi` range rings** with hybrid compass/GPS heading.<br>3. **OGC API - EDR** tap-to-identify for surface and vertical (`z`) atmospheric values. |
| **GIS Developers & Self-Hosters** | Almost no mobile or car mapping app natively consumes standard `OGC API - Tiles` (`{z}/{y}/{x}`) and `OGC API - EDR` endpoints. | *Point your phone, widget, and car dash directly at your own `pygeoapi` or agency OGC servers.* | 1. Dynamic **`/collections` discovery** with `{z}/{y}/{x}` `WebMercatorQuad` and `CRS84` `POINT(lon lat)`.<br>2. **Encrypted auth headers** (API Key / Bearer) via Android Keystore + **Tailscale/VPN** network diagnostics.<br>3. **1-tap JSON Config Export/Import** to move server lists and layer presets across devices. |
| **Android Auto Drivers & Commuters** | Checking live radar in the car usually means picking up your phone or cancelling Google Maps/Waze navigation. | *Check live radar on your dashboard without losing Google Maps or Waze turn-by-turn navigation.* | 1. **Passive coexistence** with Google Maps & Waze (never cancels active routes).<br>2. **Coolwalk split-screen** support + automatic **Day/Night** basemap switching.<br>3. **Offline basemap caching** so rural highway dead zones never blank out your map. |

---

## 3. Feature-to-Benefit Translation Table

| Technical Feature | Plain-Language User Benefit |
| :--- | :--- |
| Preloaded MapLibre `RasterLayer` opacity-swapping pool | Smooth 6-hour radar and cloud loops with zero blank-tile flashing. |
| `OgcEdrClient` `CoverageJSON` parser (`POINT(lon lat)`) | Tap anywhere (or press *Identify* on the dash) to read exact temperature, wind, or cloud values with units. |
| Omitting `NavigationManager.navigationStarted()` | Switch freely between Google Maps/Waze directions and GeoSweep radar without cancelling your route. |
| `HeadingSensorFusion` (`TYPE_ROTATION_VECTOR` + GPS course `>= 2 m/s`) | Arrow points where your phone faces while standing still and switches to true travel direction when driving—no red-light map spin. |
| `OfflineManager` dynamic offline style synthesis | Keep basemaps and static reference layers readable through mountain and rural cellular dead zones. |
| Jetpack Glance `SizeMode.Responsive` offscreen tile compositor | Pin a live radar map snapshot (`110×110` to `250×220 dp`) directly on your Android home screen with an interactive top-right status pill. |

---

## 4. Objection-Handling Matrix

| Likely Question / Objection | Grounded, Credible Response |
| :--- | :--- |
| *"Why not just use a mainstream weather radar app?"* | Mainstream apps lock you into one provider's feeds, bundle ad trackers, and rarely support custom OGC servers, Android Auto passive coexistence, or open `CoverageJSON` point telemetry. GeoSweep puts you in control of the data sources. |
| *"Does GeoSweep track or sell my location?"* | No. GPS coordinates are used strictly on-device to center the map, draw `1 / 2.5 / 5 mi` geodesic rings, and send point-identify queries only to the OGC servers you explicitly configure. There are no ad SDKs or third-party location brokers. |
| *"Will it cancel my Google Maps or Waze route in the car?"* | No. GeoSweep intentionally avoids claiming active turn-by-turn navigation focus on Android Auto, so your active route in Google Maps or Waze keeps running in the background. |
| *"What happens when I lose cell signal on a road trip?"* | Any basemap and static OGC layers you pre-downloaded via Offline Maps stay visible, and real-time feeds degrade cleanly to an `Offline • Cached` badge without crashing or draining battery on failed retries. |
| *"Why does the home-screen widget use pan/zoom buttons instead of pinch-dragging?"* | Android's home-screen widget sandbox (`RemoteViews` / Jetpack Glance) does not allow live OpenGL map surfaces or continuous touch-drag. GeoSweep's offscreen tile compositor renders crisp snapshots at any resized grid dimension and gives you instant pan, zoom, GPS-follow, and 1-tap EDR identify buttons—plus 1-tap launch into the full MapLibre map. |
