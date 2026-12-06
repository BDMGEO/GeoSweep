/**
 * GeoSweep Reusable Web Components (Shadow DOM, Zero Dependencies)
 * Drop-in custom elements for https://geosweep.app/ and documentation:
 *   <geosweep-architecture-diagram></geosweep-architecture-diagram>
 *   <geosweep-edr-corridor></geosweep-edr-corridor>
 *   <geosweep-protocol-matrix></geosweep-protocol-matrix>
 *   <geosweep-recipe-card></geosweep-recipe-card>
 */
(function () {
  const TEMPLATES = {
    "geosweep-architecture-diagram": `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 680" width="1200" height="680" role="img" aria-label="GeoSweep Unified DI and Split-Stream Architecture">
  <defs>
    <radialGradient id="bgGrad" cx="25%" cy="20%" r="85%">
      <stop offset="0%" stop-color="#14243E"/>
      <stop offset="100%" stop-color="#090F1A"/>
    </radialGradient>
    <marker id="arrowCyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#38BDF8"/>
    </marker>
    <marker id="arrowGreen" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#10B981"/>
    </marker>
    <marker id="arrowAmber" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#F59E0B"/>
    </marker>
  </defs>
  <rect width="1200" height="680" fill="url(#bgGrad)"/>
  <g stroke="#38BDF8" stroke-opacity="0.06" stroke-width="1">
    <line x1="0" y1="0" x2="0" y2="680"/>
    <line x1="64" y1="0" x2="64" y2="680"/>
    <line x1="128" y1="0" x2="128" y2="680"/>
    <line x1="192" y1="0" x2="192" y2="680"/>
    <line x1="256" y1="0" x2="256" y2="680"/>
    <line x1="320" y1="0" x2="320" y2="680"/>
    <line x1="384" y1="0" x2="384" y2="680"/>
    <line x1="448" y1="0" x2="448" y2="680"/>
    <line x1="512" y1="0" x2="512" y2="680"/>
    <line x1="576" y1="0" x2="576" y2="680"/>
    <line x1="640" y1="0" x2="640" y2="680"/>
    <line x1="704" y1="0" x2="704" y2="680"/>
    <line x1="768" y1="0" x2="768" y2="680"/>
    <line x1="832" y1="0" x2="832" y2="680"/>
    <line x1="896" y1="0" x2="896" y2="680"/>
    <line x1="960" y1="0" x2="960" y2="680"/>
    <line x1="1024" y1="0" x2="1024" y2="680"/>
    <line x1="1088" y1="0" x2="1088" y2="680"/>
    <line x1="1152" y1="0" x2="1152" y2="680"/>
    <line x1="0" y1="0" x2="1200" y2="0"/>
    <line x1="0" y1="64" x2="1200" y2="64"/>
    <line x1="0" y1="128" x2="1200" y2="128"/>
    <line x1="0" y1="192" x2="1200" y2="192"/>
    <line x1="0" y1="256" x2="1200" y2="256"/>
    <line x1="0" y1="320" x2="1200" y2="320"/>
    <line x1="0" y1="384" x2="1200" y2="384"/>
    <line x1="0" y1="448" x2="1200" y2="448"/>
    <line x1="0" y1="512" x2="1200" y2="512"/>
    <line x1="0" y1="576" x2="1200" y2="576"/>
    <line x1="0" y1="640" x2="1200" y2="640"/>
  </g>
  <text x="40" y="54" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="28" font-weight="700">GeoSweep v1.0 — Unified DI &amp; Split-Stream Architecture</text>
  <text x="40" y="84" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="15">Eliminates OkHttpClient leaks, MapView lifecycle bugs &amp; Android Auto invalidate() storms</text>
  <line x1="360" y1="195" x2="426" y2="250" stroke="#38BDF8" stroke-width="2.5" marker-end="url(#arrowCyan)"/>
  <line x1="360" y1="385" x2="426" y2="350" stroke="#38BDF8" stroke-width="2.5" marker-end="url(#arrowCyan)"/>
  <line x1="360" y1="565" x2="426" y2="440" stroke="#10B981" stroke-width="2.5" marker-end="url(#arrowGreen)"/>
  <line x1="740" y1="270" x2="806" y2="195" stroke="#38BDF8" stroke-width="2.5" marker-end="url(#arrowCyan)"/>
  <line x1="740" y1="345" x2="806" y2="385" stroke="#10B981" stroke-width="2.5" marker-end="url(#arrowGreen)"/>
  <line x1="740" y1="430" x2="806" y2="565" stroke="#F59E0B" stroke-width="2.5" marker-end="url(#arrowAmber)"/>
  <rect x="40" y="120" width="320" height="150" rx="12" fill="#0F172A" fill-opacity="0.94" stroke="#38BDF8" stroke-width="1.8"/>
  <rect x="40" y="120" width="320" height="34" rx="12" fill="#38BDF8" fill-opacity="0.16"/>
  <text x="54" y="142" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">AppServicesContainer (DI)</text>
  <text x="54" y="178" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Single Shared OkHttpClient</text>
  <text x="54" y="199" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• HttpRequestUtil.setOkHttpClient()</text>
  <text x="54" y="220" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• AuthInterceptor + NetworkMonitor</text>
  <text x="54" y="241" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Injectable Clock &amp; LocationSource</text>
  <rect x="40" y="310" width="320" height="150" rx="12" fill="#0F172A" fill-opacity="0.94" stroke="#0284C7" stroke-width="1.8"/>
  <rect x="40" y="310" width="320" height="34" rx="12" fill="#0284C7" fill-opacity="0.16"/>
  <text x="54" y="332" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">Tiered Storage Engine</text>
  <text x="54" y="368" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Tier 1: files/basemaps/*.pmtiles</text>
  <text x="54" y="389" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Tier 1: MapLibre OfflineManager</text>
  <text x="54" y="410" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Tier 2: cache/ogc-tiles/ (LRU)</text>
  <text x="54" y="431" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Zero Network Leaks in Offline Mode</text>
  <rect x="40" y="500" width="320" height="130" rx="12" fill="#0F172A" fill-opacity="0.94" stroke="#10B981" stroke-width="1.8"/>
  <rect x="40" y="500" width="320" height="34" rx="12" fill="#10B981" fill-opacity="0.16"/>
  <text x="54" y="522" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">Local Geospatial Core</text>
  <text x="54" y="558" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• OgcEdrCorridorClient (CRS84)</text>
  <text x="54" y="579" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• LocalGeofenceEngine (Zero Cloud)</text>
  <text x="54" y="600" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• FieldCoordinateFormatter</text>
  <rect x="430" y="190" width="310" height="290" rx="12" fill="#0F172A" fill-opacity="0.94" stroke="#F59E0B" stroke-width="1.8"/>
  <rect x="430" y="190" width="310" height="34" rx="12" fill="#F59E0B" fill-opacity="0.16"/>
  <text x="444" y="212" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">LiveGeoRepository</text>
  <text x="444" y="248" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="12.5">Split Reactive StateFlows:</text>
  <text x="444" y="290" fill="#F59E0B" font-family="DejaVu Sans, sans-serif" font-size="12.5">1. High-Freq Stream (2s GPS)</text>
  <text x="444" y="311" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">   -&gt; lat, lon, bearing, speed</text>
  <text x="444" y="332" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">   -&gt; Direct to MapLibre Surface</text>
  <text x="444" y="374" fill="#F59E0B" font-family="DejaVu Sans, sans-serif" font-size="12.5">2. Low-Freq Template Stream</text>
  <text x="444" y="395" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">   -&gt; distinctUntilChanged()</text>
  <text x="444" y="416" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">   -&gt; EDR summary, status badge</text>
  <text x="444" y="437" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">   -&gt; Safe Screen.invalidate()</text>
  <rect x="810" y="120" width="350" height="150" rx="12" fill="#0F172A" fill-opacity="0.94" stroke="#38BDF8" stroke-width="1.8"/>
  <rect x="810" y="120" width="350" height="34" rx="12" fill="#38BDF8" fill-opacity="0.16"/>
  <text x="824" y="142" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">Phone UI (Jetpack Compose)</text>
  <text x="824" y="178" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• MapViewLifecycleHost</text>
  <text x="824" y="199" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• DisposableEffect + LifecycleObserver</text>
  <text x="824" y="220" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• 6-Hour Playback &amp; Swipe Curtain</text>
  <text x="824" y="241" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• GeoRecipe QR Import / Export</text>
  <rect x="810" y="305" width="350" height="165" rx="12" fill="#0F172A" fill-opacity="0.94" stroke="#10B981" stroke-width="1.8"/>
  <rect x="810" y="305" width="350" height="34" rx="12" fill="#10B981" fill-opacity="0.16"/>
  <text x="824" y="327" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">Android Auto (CarAppService)</text>
  <text x="824" y="363" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• BuildConfig.DEBUG HostValidator</text>
  <text x="824" y="384" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• NavigationTemplate (Passive Mode)</text>
  <text x="824" y="405" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Presentation Surface (stableArea)</text>
  <text x="824" y="426" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• MapActionStrip + CarToast (No Misuse)</text>
  <rect x="810" y="505" width="350" height="125" rx="12" fill="#0F172A" fill-opacity="0.94" stroke="#0284C7" stroke-width="1.8"/>
  <rect x="810" y="505" width="350" height="34" rx="12" fill="#0284C7" fill-opacity="0.16"/>
  <text x="824" y="527" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">Glance Home Widget</text>
  <text x="824" y="563" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Resizable Viewport Snapshot</text>
  <text x="824" y="584" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• WorkManager Background Sync</text>
  <text x="824" y="605" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Geodesic 1 / 2.5 / 5 mi Rings</text>
</svg>`,
    "geosweep-edr-corridor": `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 620" width="1200" height="620" role="img" aria-label="GeoSweep OGC API EDR Corridor-Ahead and 4D Query">
  <defs>
    <radialGradient id="bgGrad" cx="25%" cy="20%" r="85%">
      <stop offset="0%" stop-color="#14243E"/>
      <stop offset="100%" stop-color="#090F1A"/>
    </radialGradient>
    <marker id="arrowCyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#38BDF8"/>
    </marker>
    <marker id="arrowGreen" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#10B981"/>
    </marker>
    <marker id="arrowAmber" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#F59E0B"/>
    </marker>
  </defs>
  <rect width="1200" height="620" fill="url(#bgGrad)"/>
  <g stroke="#38BDF8" stroke-opacity="0.06" stroke-width="1">
    <line x1="0" y1="0" x2="0" y2="620"/>
    <line x1="64" y1="0" x2="64" y2="620"/>
    <line x1="128" y1="0" x2="128" y2="620"/>
    <line x1="192" y1="0" x2="192" y2="620"/>
    <line x1="256" y1="0" x2="256" y2="620"/>
    <line x1="320" y1="0" x2="320" y2="620"/>
    <line x1="384" y1="0" x2="384" y2="620"/>
    <line x1="448" y1="0" x2="448" y2="620"/>
    <line x1="512" y1="0" x2="512" y2="620"/>
    <line x1="576" y1="0" x2="576" y2="620"/>
    <line x1="640" y1="0" x2="640" y2="620"/>
    <line x1="704" y1="0" x2="704" y2="620"/>
    <line x1="768" y1="0" x2="768" y2="620"/>
    <line x1="832" y1="0" x2="832" y2="620"/>
    <line x1="896" y1="0" x2="896" y2="620"/>
    <line x1="960" y1="0" x2="960" y2="620"/>
    <line x1="1024" y1="0" x2="1024" y2="620"/>
    <line x1="1088" y1="0" x2="1088" y2="620"/>
    <line x1="1152" y1="0" x2="1152" y2="620"/>
    <line x1="0" y1="0" x2="1200" y2="0"/>
    <line x1="0" y1="64" x2="1200" y2="64"/>
    <line x1="0" y1="128" x2="1200" y2="128"/>
    <line x1="0" y1="192" x2="1200" y2="192"/>
    <line x1="0" y1="256" x2="1200" y2="256"/>
    <line x1="0" y1="320" x2="1200" y2="320"/>
    <line x1="0" y1="384" x2="1200" y2="384"/>
    <line x1="0" y1="448" x2="1200" y2="448"/>
    <line x1="0" y1="512" x2="1200" y2="512"/>
    <line x1="0" y1="576" x2="1200" y2="576"/>
  </g>
  <text x="40" y="54" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="28" font-weight="700">GeoSweep Differentiator — OGC API - EDR Corridor-Ahead &amp; 4D</text>
  <text x="40" y="84" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="15">Projects a 5–25 mi WKT LINESTRING along driving heading + vertical Z-level &amp; local geofence alerts</text>
  <rect x="40" y="115" width="650" height="465" rx="14" fill="#0B1628" stroke="#334155" stroke-width="2"/>
  <circle cx="165" cy="455" r="55" fill="none" stroke="#38BDF8" stroke-opacity="0.42" stroke-width="1.6" stroke-dasharray="6 4"/>
  <text x="186" y="473" fill="#38BDF8" fill-opacity="0.72" font-family="DejaVu Sans, sans-serif" font-size="11">1 mi</text>
  <circle cx="165" cy="455" r="115" fill="none" stroke="#38BDF8" stroke-opacity="0.42" stroke-width="1.6" stroke-dasharray="6 4"/>
  <text x="246" y="473" fill="#38BDF8" fill-opacity="0.72" font-family="DejaVu Sans, sans-serif" font-size="11">2.5 mi</text>
  <circle cx="165" cy="455" r="190" fill="none" stroke="#38BDF8" stroke-opacity="0.42" stroke-width="1.6" stroke-dasharray="6 4"/>
  <text x="321" y="473" fill="#38BDF8" fill-opacity="0.72" font-family="DejaVu Sans, sans-serif" font-size="11">5 mi</text>
  <polygon points="148,435 182,475 565,225 525,175" fill="#38BDF8" fill-opacity="0.18" stroke="#38BDF8" stroke-width="1.8" stroke-dasharray="8 4"/>
  <polygon points="410,210 540,185 610,260 495,330 395,280" fill="#F59E0B" fill-opacity="0.28" stroke="#F59E0B" stroke-width="2.2"/>
  <line x1="165" y1="455" x2="545" y2="200" stroke="#38BDF8" stroke-width="3" marker-end="url(#arrowCyan)"/>
  <text x="430" y="262" fill="#F59E0B" font-family="DejaVu Sans, sans-serif" font-size="12" font-weight="700">SVR T-STORM POLYGON</text>
  <circle cx="165" cy="455" r="11" fill="#0284C7" stroke="#FFFFFF" stroke-width="3"/>
  <text x="70" y="148" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">CORRIDOR QUERY: 15 mi Ahead • Bearing 048°</text>
  <rect x="725" y="115" width="435" height="145" rx="12" fill="#0F172A" stroke="#38BDF8" stroke-width="1.8"/>
  <text x="741" y="142" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">1. OGC API - EDR Corridor Request</text>
  <text x="741" y="171" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">GET /collections/hrrr-wind/corridor</text>
  <text x="741" y="193" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">coords=LINESTRING(-75.56 39.07, -75.34 39.22)</text>
  <text x="741" y="215" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">corridor-width=4&amp;width-units=mi&amp;z=850</text>
  <text x="741" y="237" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">f=CoverageJSON  (Strictly CRS84 lon,lat)</text>
  <rect x="725" y="280" width="435" height="135" rx="12" fill="#0F172A" stroke="#0284C7" stroke-width="1.8"/>
  <text x="741" y="307" fill="#0284C7" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">2. 4D Vertical Level (Z) &amp; Time (T)</text>
  <text x="741" y="336" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">Active Levels: Surface (2m) | 850 hPa | 500 hPa</text>
  <text x="741" y="358" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">Peak Wind Along Corridor: 46 kt @ +9.2 mi</text>
  <text x="741" y="380" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">Freezing Level: 9,400 ft  •  Valid: 13:20 UTC</text>
  <rect x="725" y="435" width="435" height="145" rx="12" fill="#0F172A" stroke="#F59E0B" stroke-width="1.8"/>
  <text x="741" y="462" fill="#F59E0B" font-family="DejaVu Sans, sans-serif" font-size="15" font-weight="700">3. Zero-Cloud On-Device Geofence Alert</text>
  <text x="741" y="491" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">Android Auto CarToast (Local Geometry Math):</text>
  <text x="741" y="513" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="12.5">&quot;Severe T-Storm Warning 3.2 mi ahead (048°)&quot;</text>
  <text x="741" y="535" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Point-in-Polygon + Haversine Distance</text>
  <text x="741" y="557" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="12.5">• Zero Telemetry Sent to External Servers</text>
</svg>`,
    "geosweep-protocol-matrix": `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 580" width="1200" height="580" role="img" aria-label="GeoSweep Protocol Compatibility Matrix">
  <defs>
    <radialGradient id="bgGrad" cx="25%" cy="20%" r="85%">
      <stop offset="0%" stop-color="#14243E"/>
      <stop offset="100%" stop-color="#090F1A"/>
    </radialGradient>
    <marker id="arrowCyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#38BDF8"/>
    </marker>
    <marker id="arrowGreen" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#10B981"/>
    </marker>
    <marker id="arrowAmber" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#F59E0B"/>
    </marker>
  </defs>
  <rect width="1200" height="580" fill="url(#bgGrad)"/>
  <g stroke="#38BDF8" stroke-opacity="0.06" stroke-width="1">
    <line x1="0" y1="0" x2="0" y2="580"/>
    <line x1="64" y1="0" x2="64" y2="580"/>
    <line x1="128" y1="0" x2="128" y2="580"/>
    <line x1="192" y1="0" x2="192" y2="580"/>
    <line x1="256" y1="0" x2="256" y2="580"/>
    <line x1="320" y1="0" x2="320" y2="580"/>
    <line x1="384" y1="0" x2="384" y2="580"/>
    <line x1="448" y1="0" x2="448" y2="580"/>
    <line x1="512" y1="0" x2="512" y2="580"/>
    <line x1="576" y1="0" x2="576" y2="580"/>
    <line x1="640" y1="0" x2="640" y2="580"/>
    <line x1="704" y1="0" x2="704" y2="580"/>
    <line x1="768" y1="0" x2="768" y2="580"/>
    <line x1="832" y1="0" x2="832" y2="580"/>
    <line x1="896" y1="0" x2="896" y2="580"/>
    <line x1="960" y1="0" x2="960" y2="580"/>
    <line x1="1024" y1="0" x2="1024" y2="580"/>
    <line x1="1088" y1="0" x2="1088" y2="580"/>
    <line x1="1152" y1="0" x2="1152" y2="580"/>
    <line x1="0" y1="0" x2="1200" y2="0"/>
    <line x1="0" y1="64" x2="1200" y2="64"/>
    <line x1="0" y1="128" x2="1200" y2="128"/>
    <line x1="0" y1="192" x2="1200" y2="192"/>
    <line x1="0" y1="256" x2="1200" y2="256"/>
    <line x1="0" y1="320" x2="1200" y2="320"/>
    <line x1="0" y1="384" x2="1200" y2="384"/>
    <line x1="0" y1="448" x2="1200" y2="448"/>
    <line x1="0" y1="512" x2="1200" y2="512"/>
    <line x1="0" y1="576" x2="1200" y2="576"/>
  </g>
  <text x="40" y="50" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="26" font-weight="700">GeoSweep — Open Geospatial Protocol &amp; Server Compatibility</text>
  <text x="40" y="76" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="14">Clear expectations for r/gis, r/selfhosted &amp; custom server operators (v1.0 vs v1.1)</text>
  <rect x="40" y="102" width="1120" height="40" rx="8" fill="#1E293B"/>
  <text x="60" y="127" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">PROTOCOL / FORMAT</text>
  <text x="330" y="127" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">STATUS</text>
  <text x="510" y="127" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">IMPLEMENTATION NOTES &amp; TESTED SERVERS</text>
  <rect x="40" y="150" width="1120" height="46" rx="6" fill="#0F172A" fill-opacity="0.92"/>
  <text x="60" y="178" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">OGC API - Tiles</text>
  <rect x="326" y="160" width="142" height="26" rx="12" fill="#10B981" fill-opacity="0.16" stroke="#10B981" stroke-width="1.2"/>
  <text x="342" y="177" fill="#10B981" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">v1.0 NATIVE</text>
  <text x="510" y="178" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">WebMercatorQuad ({z}/{y}/{x}) • pygeoapi, GeoServer, pg_tileserv</text>
  <rect x="40" y="202" width="1120" height="46" rx="6" fill="#131F35" fill-opacity="0.92"/>
  <text x="60" y="230" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">OGC API - EDR</text>
  <rect x="326" y="212" width="142" height="26" rx="12" fill="#10B981" fill-opacity="0.16" stroke="#10B981" stroke-width="1.2"/>
  <text x="342" y="229" fill="#10B981" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">v1.0 NATIVE</text>
  <text x="510" y="230" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">/position &amp; /corridor • CoverageJSON • Strictly CRS84 POINT(lon lat)</text>
  <rect x="40" y="254" width="1120" height="46" rx="6" fill="#0F172A" fill-opacity="0.92"/>
  <text x="60" y="282" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">PMTiles (v3)</text>
  <rect x="326" y="264" width="142" height="26" rx="12" fill="#10B981" fill-opacity="0.16" stroke="#10B981" stroke-width="1.2"/>
  <text x="342" y="281" fill="#10B981" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">v1.0 NATIVE</text>
  <text x="510" y="282" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">MapLibre 11.7+ pmtiles:// • Single-file offline &amp; S3/CDN basemaps</text>
  <rect x="40" y="306" width="1120" height="46" rx="6" fill="#131F35" fill-opacity="0.92"/>
  <text x="60" y="334" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">GeoJSON / OGC Features</text>
  <rect x="326" y="316" width="142" height="26" rx="12" fill="#10B981" fill-opacity="0.16" stroke="#10B981" stroke-width="1.2"/>
  <text x="342" y="333" fill="#10B981" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">v1.0 NATIVE</text>
  <text x="510" y="334" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">Live warning polygons &amp; local on-device geofencing</text>
  <rect x="40" y="358" width="1120" height="46" rx="6" fill="#0F172A" fill-opacity="0.92"/>
  <text x="60" y="386" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">STAC API + COG (TiTiler)</text>
  <rect x="326" y="368" width="142" height="26" rx="12" fill="#38BDF8" fill-opacity="0.16" stroke="#38BDF8" stroke-width="1.2"/>
  <text x="342" y="385" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">v1.1 ROADMAP</text>
  <text x="510" y="386" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">Viewport search + dynamic colormap &amp; band-math raster tiles</text>
  <rect x="40" y="410" width="1120" height="46" rx="6" fill="#131F35" fill-opacity="0.92"/>
  <text x="60" y="438" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">FlatGeobuf (.fgb)</text>
  <rect x="326" y="420" width="142" height="26" rx="12" fill="#38BDF8" fill-opacity="0.16" stroke="#38BDF8" stroke-width="1.2"/>
  <text x="342" y="437" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">v1.1 ROADMAP</text>
  <text x="510" y="438" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">HTTP range-request bbox streaming for large vector datasets</text>
  <rect x="40" y="462" width="1120" height="46" rx="6" fill="#0F172A" fill-opacity="0.92"/>
  <text x="60" y="490" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">WMS 1.3.0 / WMTS</text>
  <rect x="326" y="472" width="142" height="26" rx="12" fill="#F59E0B" fill-opacity="0.16" stroke="#F59E0B" stroke-width="1.2"/>
  <text x="342" y="489" fill="#F59E0B" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">PARTIAL</text>
  <text x="510" y="490" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">Supported via XYZ/WebMercator tile template &amp; GetLegendGraphic</text>
  <rect x="40" y="514" width="1120" height="46" rx="6" fill="#131F35" fill-opacity="0.92"/>
  <text x="60" y="542" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="13.5" font-weight="700">Proprietary Esri REST</text>
  <rect x="326" y="524" width="142" height="26" rx="12" fill="#EF4444" fill-opacity="0.16" stroke="#EF4444" stroke-width="1.2"/>
  <text x="342" y="541" fill="#EF4444" font-family="DejaVu Sans, sans-serif" font-size="11.5" font-weight="700">NOT PLANNED</text>
  <text x="510" y="542" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">Use open OGC API or GeoJSON export bridge instead</text>
</svg>`,
    "geosweep-recipe-card": `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 480" width="1000" height="480" role="img" aria-label="GeoSweep GeoRecipe 1-Tap Preset Card">
  <defs>
    <radialGradient id="bgGrad" cx="25%" cy="20%" r="85%">
      <stop offset="0%" stop-color="#14243E"/>
      <stop offset="100%" stop-color="#090F1A"/>
    </radialGradient>
    <marker id="arrowCyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#38BDF8"/>
    </marker>
    <marker id="arrowGreen" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#10B981"/>
    </marker>
    <marker id="arrowAmber" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="#F59E0B"/>
    </marker>
  </defs>
  <rect width="1000" height="480" fill="url(#bgGrad)"/>
  <g stroke="#38BDF8" stroke-opacity="0.06" stroke-width="1">
    <line x1="0" y1="0" x2="0" y2="480"/>
    <line x1="64" y1="0" x2="64" y2="480"/>
    <line x1="128" y1="0" x2="128" y2="480"/>
    <line x1="192" y1="0" x2="192" y2="480"/>
    <line x1="256" y1="0" x2="256" y2="480"/>
    <line x1="320" y1="0" x2="320" y2="480"/>
    <line x1="384" y1="0" x2="384" y2="480"/>
    <line x1="448" y1="0" x2="448" y2="480"/>
    <line x1="512" y1="0" x2="512" y2="480"/>
    <line x1="576" y1="0" x2="576" y2="480"/>
    <line x1="640" y1="0" x2="640" y2="480"/>
    <line x1="704" y1="0" x2="704" y2="480"/>
    <line x1="768" y1="0" x2="768" y2="480"/>
    <line x1="832" y1="0" x2="832" y2="480"/>
    <line x1="896" y1="0" x2="896" y2="480"/>
    <line x1="960" y1="0" x2="960" y2="480"/>
    <line x1="0" y1="0" x2="1000" y2="0"/>
    <line x1="0" y1="64" x2="1000" y2="64"/>
    <line x1="0" y1="128" x2="1000" y2="128"/>
    <line x1="0" y1="192" x2="1000" y2="192"/>
    <line x1="0" y1="256" x2="1000" y2="256"/>
    <line x1="0" y1="320" x2="1000" y2="320"/>
    <line x1="0" y1="384" x2="1000" y2="384"/>
    <line x1="0" y1="448" x2="1000" y2="448"/>
  </g>
  <rect x="30" y="30" width="940" height="420" rx="18" fill="#0F172A" fill-opacity="0.95" stroke="#38BDF8" stroke-width="2"/>
  <text x="62" y="80" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="26" font-weight="700">GeoRecipe — 1-Tap Preset Sharing</text>
  <text x="62" y="108" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="14.5">Share complete OGC layer stacks, legends &amp; range rings via QR or deep link (zero secrets)</text>
  <text x="62" y="162" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="14" font-weight="700">Preset Name:</text>
  <text x="205" y="162" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">NOAA MRMS + GOES-East Convective Stack</text>
  <text x="62" y="198" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="14" font-weight="700">Layers (3):</text>
  <text x="205" y="198" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">1. MRMS Reflectivity (10m temporal) • 2. GOES IR • 3. NWS Polygons</text>
  <text x="62" y="234" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="14" font-weight="700">EDR Endpoint:</text>
  <text x="205" y="234" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">pygeoapi /collections/hrrr-surface/corridor (CRS84)</text>
  <text x="62" y="270" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="14" font-weight="700">Legend Stops:</text>
  <text x="205" y="270" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">20 dBZ (#4ADE80) → 40 dBZ (#FACC15) → 55+ dBZ (#EF4444)</text>
  <text x="62" y="306" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="14" font-weight="700">Deep Link:</text>
  <text x="205" y="306" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">geosweep://import?url=https://geosweep.app/presets/mrms.json</text>
  <text x="62" y="342" fill="#F8FAFC" font-family="DejaVu Sans, sans-serif" font-size="14" font-weight="700">Security:</text>
  <text x="205" y="342" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="13">API keys &amp; Bearer tokens automatically stripped before export</text>
  <rect x="62.0" y="378" width="93.3" height="22" fill="#4ADE80"/>
  <rect x="155.3" y="378" width="93.3" height="22" fill="#16A34A"/>
  <rect x="248.7" y="378" width="93.3" height="22" fill="#FACC15"/>
  <rect x="342.0" y="378" width="93.3" height="22" fill="#F97316"/>
  <rect x="435.3" y="378" width="93.3" height="22" fill="#EF4444"/>
  <rect x="528.7" y="378" width="93.3" height="22" fill="#B91C1C"/>
  <text x="62" y="416" fill="#94A3B8" font-family="DejaVu Sans, sans-serif" font-size="11.5">15 dBZ          25 dBZ          35 dBZ          45 dBZ          55 dBZ          65+ dBZ</text>
  <rect x="721" y="134" width="228" height="228" rx="14" fill="#FFFFFF"/>
  <rect x="735.0" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="748.3" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="761.7" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="775.0" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="815.0" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="855.0" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="881.7" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="895.0" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="908.3" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="921.7" y="148.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="161.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="161.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="828.3" y="161.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="161.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="921.7" y="161.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="174.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="761.7" y="174.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="174.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="174.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="895.0" y="174.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="921.7" y="174.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="188.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="188.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="815.0" y="188.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="855.0" y="188.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="188.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="921.7" y="188.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="748.3" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="761.7" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="775.0" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="828.3" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="881.7" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="895.0" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="908.3" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="921.7" y="201.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="228.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="775.0" y="228.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="815.0" y="228.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="855.0" y="228.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="895.0" y="228.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="748.3" y="241.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="241.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="828.3" y="241.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="241.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="908.3" y="241.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="268.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="775.0" y="268.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="815.0" y="268.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="855.0" y="268.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="895.0" y="268.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="748.3" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="761.7" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="775.0" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="828.3" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="908.3" y="281.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="294.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="294.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="308.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="761.7" y="308.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="308.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="815.0" y="308.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="855.0" y="308.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="895.0" y="308.0" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="321.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="321.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="828.3" y="321.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="868.3" y="321.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="908.3" y="321.3" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="735.0" y="334.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="748.3" y="334.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="761.7" y="334.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="775.0" y="334.7" width="12.5" height="12.5" fill="#090F1A"/>
  <rect x="788.3" y="334.7" width="12.5" height="12.5" fill="#090F1A"/>
  <text x="735" y="392" fill="#38BDF8" font-family="DejaVu Sans, sans-serif" font-size="13" font-weight="700">Scan to Import in GeoSweep</text>
</svg>`
  };

  Object.entries(TEMPLATES).forEach(([tagName, svgMarkup]) => {
    if (customElements.get(tagName)) return;
    class GeoSweepVisualElement extends HTMLElement {
      connectedCallback() {
        const shadow = this.attachShadow({ mode: "open" });
        const maxWidth = this.getAttribute("max-width") || "100%";
        const caption = this.getAttribute("caption") || "";
        shadow.innerHTML = `
          <style>
            :host {
              display: block;
              max-width: ${maxWidth};
              margin: 1.25rem auto;
              font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
            }
            figure {
              margin: 0;
              background: #090F1A;
              border: 1px solid #334155;
              border-radius: 14px;
              overflow: hidden;
              box-shadow: 0 12px 32px rgba(0, 0, 0, 0.35);
            }
            .svg-wrap svg { display: block; width: 100%; height: auto; }
            figcaption {
              padding: 0.75rem 1rem;
              font-size: 0.875rem;
              color: #94A3B8;
              background: #0F172A;
              border-top: 1px solid #1E293B;
            }
          </style>
          <figure>
            <div class="svg-wrap">${svgMarkup}</div>
            ${caption ? `<figcaption>${caption}</figcaption>` : ""}
          </figure>
        `;
      }
    }
    customElements.define(tagName, GeoSweepVisualElement);
  });
})();
