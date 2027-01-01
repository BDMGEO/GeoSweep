import { setupServices } from "./custom-services.js";
import { customTile, showCustom, clearCustom, setCustomOpacity } from "./custom-tiles.js";
import { parseWebDeepLink } from "./deep-links.js";
import { readPreferences, writePreferences } from "./preferences.js";
import { setupLocation } from "./location-panel.js";
import { recordEvent, setupDiagnostics, recordFrame } from "./diagnostics.js";
import { setupOffline } from "./offline-panel.js";
import { offlineTile, regionStyle } from "./offline.js";
import { configureMapLabels } from "./map-labels.js";
import { loadCatalog } from "./catalog-repo.js";
import { layers as bundled } from "./catalog.js";
import { identify } from "./identify.js";
import { decodeSettings, encodeSettings } from "./portable-config.js";
import { rings, visibleRingLabels } from "./rings.js";
import { scanTime, radarStatus, radarNow, syncClock, clockOffset } from "./radar.js";
import { bootGuard, recoveryReport } from "./safe-mode.js";
import { clearHistory, radarTile, tileStats } from "./tiles.js";
import { recolor } from "./palette.js";
import { frames, frameLabel, FramePool, rollingEnd } from "./playback.js";
import { archiveInstant, localInput, refreshClock } from "./local-time.js";

const el = id => document.getElementById(id);
function setSpeed(value) {
  const speed = el("speed");
  speed.value = String(value);
  speed.textContent = speed.value + "×";
  speed.setAttribute("aria-label", "Playback speed: " + speed.textContent + ". Change speed");
}
el("speed").onclick = () => {
  const speeds = [1, 2, 4];
  setSpeed(speeds[(speeds.indexOf(Number(el("speed").value)) + 1) % speeds.length]);
};
const enabled = id => el(id).getAttribute("aria-pressed") === "true";
const day = () => document.documentElement.dataset.theme === "day";
let savedRegion = null;
const requestedMode = new URLSearchParams(location.search).get("mode");
let mode = ["full", "car", "widget"].includes(requestedMode) ? requestedMode
  : (window.innerWidth <= 320 || window.innerHeight <= 320) ? "widget" : "full";
const simple = el("simple-bar");
document.querySelector('[data-layout="' + mode + '"]').setAttribute("aria-current", "page");
el("parked").hidden = mode !== "car";
el("main-content").dataset.mode = mode;
simple.hidden = mode === "full";
if (mode === "widget") el("simple-latest").textContent = "Refresh";
const weatherAvailable = () => !savedRegion && navigator.onLine;
const style = () => savedRegion ? regionStyle(savedRegion, day()) : "https://tiles.openfreemap.org/styles/" + (day() ? "liberty" : "dark");
const controls = ["settings", "location", "regions", "zoom-in", "zoom-out", "radar", "rings", "units", "playback", "layers", "identify"];
const statusCopy = document.querySelector(".status-copy");
let storage;
try { storage = window.sessionStorage; } catch { /* Use memory only. */ }
const guard = bootGuard(storage);
let gpuFailure = false;
const scrub = el("scrub");
const archive = el("archive");
const archiveZone = el("archive-zone");
const ringIds = ["rings-0", "rings-1", "rings-2"];
let map, pool, polling, request, lastScan, timeline, seekTimer;
const preferences = readPreferences();
let metric = preferences.metric;
const historyOptions = [360, 300, 240, 180, 120, 60, 30];
let historyMinutes = preferences.minutes;
el("palette").setAttribute("aria-pressed", String(preferences.assist));
syncUnits();
function saveDisplay() {
  writePreferences({ minutes: historyMinutes, assist: enabled("palette"), metric });
}
// Only parse this page's query. The same static app can run on a project subpath.
const linkTarget = parseWebDeepLink("https://geosweep.app/app/" + location.search);
const linkedCenter = linkTarget?.latitude != null ? [linkTarget.longitude, linkTarget.latitude] : null;
const linkedLayer = bundled.findIndex(layer => layer.id === linkTarget?.presetId);
let overlay = Math.max(linkedLayer, 0);
if (linkTarget) {
  const hint = [linkedCenter?.slice().reverse().join(", "), bundled[linkedLayer]?.title].filter(Boolean);
  if (hint.length) el("launch-note").textContent += " Open " + hint.join(" with ") + ".";
}
let customLayer = null;
const custom = setupServices(layer => {
  switchLayer(-1);
  showCustom(map, layer);
  customLayer = layer;
  syncLayer();
  status();
});
let layers = bundled;
let services = [];
let opacity = layers.map(layer => layer.opacity);
const satellite = () => overlay === 1;
let lastSatelliteRequest = 0;
let playing = false;
let skippedFrame = false;
let follow = true;
let selected = null;
let scanUnavailable = false;
let radarError = false;
let mapError = false;

function status() {
  if (!pool) return;
  el("simple-play").textContent = playing ? "Pause" : "Play";
  el("simple-play").disabled = !weatherAvailable() || timeline.length < 2;
  el("simple-latest").disabled = el("simple-identify").disabled = !weatherAvailable();
  if (!weatherAvailable()) {
    el("frame-time").removeAttribute("data-latest");
    statusCopy.textContent = savedRegion ? "OFFLINE · " + savedRegion.name : "OFFLINE · Weather paused";
    if (mapError) statusCopy.textContent = "Offline map incomplete";
    el("status").dataset.state = "stale";
    el("frame-time").textContent = "Offline";
    return;
  }
  const shown = pool.current?.time;
  el("frame-time").toggleAttribute("data-latest", shown == null);
  const { label, state = "" } = customLayer ? { label: customLayer.title }
    : !enabled("radar") ? { label: "Weather off" }
    : radarError ? { label: pool.current ? "Update failed" : "Frame unavailable", state: "stale" }
    : satellite() ? { label: pool.pending ? "Loading satellite…" : "GOES-East · Time unknown" }
    : radarStatus({ current: pool.current, pending: pool.pending, playing, lastScan, scanUnavailable });
  const text = mapError ? "Basemap incomplete · " + label : label;
  if (statusCopy.textContent !== text) statusCopy.textContent = text;
  el("status").dataset.state = mapError ? "stale" : state;
  el("frame-time").textContent = !enabled("radar") ? "Weather off"
    : pool.current ? frameLabel(shown) : "No frame";
}

function setWindow(end) {
  const minutes = historyMinutes;
  timeline = frames(end, minutes);
  document.querySelectorAll(".time-scale span").forEach((item, i) => {
    item.textContent = "-" + Math.round(minutes * (3 - i) / 3) + "m";
  });
  scrub.max = timeline.length - 1;
  el("play").disabled = timeline.length < 2;
  syncScrub();
}

function paintRange(input) {
  input.style.setProperty("--progress", (Number(input.value) / Math.max(1, Number(input.max))) * 100 + "%");
}

function syncScrub() {
  scrub.value = selected === null ? scrub.max : timeline.indexOf(selected);
  paintRange(scrub);
  scrub.setAttribute("aria-valuetext", frameLabel(selected));
}

function pause() {
  clearTimeout(seekTimer);
  seekTimer = null;
  skippedFrame = false;
  playing = false;
  el("play").setAttribute("aria-label", "Play");
  pool?.cancel();
}

function show(time, force = false) {
  if (!weatherAvailable() || !pool || !enabled("radar")) return;
  radarError = false;
  if (satellite()) lastSatelliteRequest = Date.now();
  pool.show(satellite() ? null : time, !satellite() && enabled("palette"),
    playing ? 400 / Number(el("speed").value) : 0, force, satellite());
  status();
}

function advance(index = Number(scrub.value)) {
  const next = (index + 1) % timeline.length;
  show(timeline[next]);
}

function displayed(time) {
  skippedFrame = false;
  selected = time;
  syncScrub();
  status();
  if (playing) advance();
}

function unavailable(failed) {
  recordEvent("frame");
  // Permit one isolated gap. Never loop through an outage or a provider cooldown.
  if (playing && !skippedFrame && failed?.time != null && timeline.length > 2 &&
      tileStats().cooldownUntil <= Date.now() && weatherAvailable()) {
    skippedFrame = true;
    advance(timeline.indexOf(failed.time));
    return;
  }
  pause();
  radarError = true;
  selected = pool.current?.time ?? null;
  if (selected !== null && !timeline.includes(selected)) setWindow(selected);
  if (!satellite() && pool.current && pool.current.assist !== enabled("palette")) {
    el("palette").setAttribute("aria-pressed", String(pool.current.assist));
    saveDisplay();
  }
  syncScrub();
  status();
}

function liveEnd() {
  return lastScan ?? rollingEnd(radarNow());
}

async function checkScan() {
  if (!weatherAvailable() || !pool || !follow || !enabled("radar") || document.hidden || request) return;
  if (satellite()) {
    if (!pool.pending && (radarError || Date.now() - lastSatelliteRequest >= 600000)) show(null, true);
    return;
  }
  const controller = new AbortController();
  request = controller;
  const timeout = setTimeout(() => controller.abort(), 15000);
  try {
    const scan = await scanTime(controller.signal);
    if (controller !== request || !follow) return;
    const refresh = (lastScan && scan !== lastScan) || scanUnavailable || radarError;
    lastScan = scan;
    scanUnavailable = false;
    setWindow(scan);
    if (refresh && !pool.pending) show(null, true);
  } catch {
    if (controller === request && follow) {
      recordEvent("scan");
      scanUnavailable = true;
      setWindow(liveEnd());
      if (radarError && !pool.pending) show(null, true);
    }
  } finally {
    clearTimeout(timeout);
    if (controller === request) request = null;
    status();
  }
}

function stopScan() {
  request?.abort();
  request = null;
}

function updateCenter() {
  const { lng, lat } = map.getCenter().wrap();
  el("coords").textContent = lat.toFixed(3) + "°, " + lng.toFixed(3) + "°";
  const data = rings(lng, lat, metric);
  el("distances").textContent = enabled("rings")
    ? data.features.map(f => f.properties.label).join(" · ") : "Rings off";
  map.getSource("rings")?.setData(data);
  const center = map.getCenter();
  const labels = el("ring-labels").children;
  const points = data.features.map(feature => {
    const [x, y] = feature.properties.labelPosition;
    const point = map.project([x + 360 * Math.round((center.lng - x) / 360), y]);
    return point.x < -80 || point.x > map.getContainer().clientWidth + 80 ||
      point.y < -32 || point.y > map.getContainer().clientHeight + 32 ? null : point;
  });
  const visible = visibleRingLabels(points, map.project(center));
  data.features.forEach((feature, i) => {
    const label = labels[i];
    const point = points[i];
    label.hidden = !enabled("rings") || !visible[i];
    if (!label.hidden) {
      label.textContent = feature.properties.label;
      label.style.transform = "translate(" + Math.round(point.x) + "px," +
        Math.round(point.y) + "px) translate(-50%,-50%)";
    }
  });
}

function syncBasemap() {
  const visible = enabled("basemap-toggle");
  const amount = visible ? Number(el("basemap-opacity").value) : 0;
  el("basemap-opacity").disabled = !visible;
  paintRange(el("basemap-opacity"));
  el("base-value").textContent = visible ? amount + "%" : "Off";
  if (map?.getLayer("basemap-dimmer")) map.setPaintProperty("basemap-dimmer", "background-opacity", 1 - amount / 100);
}
el("basemap-toggle").onclick = () => {
  el("basemap-toggle").setAttribute("aria-pressed", String(!enabled("basemap-toggle")));
  syncBasemap();
};
el("basemap-opacity").oninput = syncBasemap;
function loadLayers() {
  configureMapLabels(map);
  map.addLayer({ id: "basemap-dimmer", type: "background", paint: {
    "background-color": day() ? "#f8fafc" : "#090f1a", "background-opacity": 0
  } });
  syncBasemap();
  map.addSource("rings", { type: "geojson", tolerance: 0, data: { type: "FeatureCollection", features: [] } });
  ringIds.forEach((id, i) => map.addLayer({
    id, source: "rings", type: "line", filter: ["==", ["get", "index"], i],
    layout: { visibility: enabled("rings") ? "visible" : "none", "line-cap": "butt" },
    paint: { "line-color": day() ? "#0284c7" : "#38bdf8", "line-width": [2.6, 2.4, 2.2][i], "line-opacity": [0.95, 0.85, 0.75][i] }
  }));
  updateCenter();
  pool = new FramePool(map, displayed, unavailable, (frame, state, duration) => {
    // Keep a live frame in the same five-minute slot when metadata arrives late.
    frame.healthTime ??= frame.time ?? liveEnd();
    recordFrame(frame.healthTime, state, duration);
  });
  simple.inert = false;
  controls.forEach(id => { el(id).disabled = false; });
  syncConnection();
  guard.healthy();
}

function syncConnection() {
  if (!pool) return;
  const available = weatherAvailable();
  pause();
  clearInterval(polling);
  stopScan();
  for (const id of ["radar", "layers", "identify"]) el(id).disabled = !available;
  syncLayer();
  if (available) {
    if (customLayer && !map.getLayer("custom-ogc-" + customLayer.id)) showCustom(map, customLayer);
    show(selected);
    checkScan();
    if (mode !== "widget") polling = setInterval(checkScan, 60000);
  } else {
    setIdentifyMode(false);
    clearCustom(map);
    pool.clear();
    el("playback").disabled = true;
    for (const id of ["identify-sheet", "layer-sheet"]) el(id).close();
  }
  status();
}

function loading() {
  setIdentifyMode(false);
  simple.inert = true;
  pause();
  clearInterval(polling);
  stopScan();
  pool?.dispose();
  pool = null;
  mapError = false;
  radarError = false;
  el("status").dataset.state = "";
  statusCopy.textContent = "Loading map…";
  controls.forEach(id => { el(id).disabled = true; });
}

function recover(gpu) {
  gpuFailure = gpu;
  el("launch-title").textContent = "Safe Mode";
  el("launch-note").textContent = gpu
    ? "WebGL could not start. Check browser graphics support before restarting."
    : "Repeated map starts failed. Map loading is paused.";
  el("start").hidden = true;
  el("map-launch").hidden = false;
  el("recovery").hidden = false;
  statusCopy.textContent = "Safe mode";
  el("clear-history").focus();
}

el("clear-history").onclick = () => {
  clearHistory();
  el("recovery-result").textContent = "Cached radar frames cleared.";
};
el("reset-display").onclick = () => {
  historyMinutes = 30;
  setSpeed(1);
  archive.value = "";
  selected = null;
  follow = true;
  metric = false;
  overlay = 0;
  opacity = layers.map(layer => layer.opacity);
  syncUnits();
  for (const id of ["radar", "rings", "palette"]) {
    el(id).setAttribute("aria-pressed", String(id !== "palette"));
  }
  setWindow(liveEnd());
  saveDisplay();
  el("recovery-result").textContent = "Default radar and range settings restored.";
};
el("export-report").onclick = () => {
  const report = new Blob([recoveryReport(guard, gpuFailure)], { type: "application/json" });
  const link = document.createElement("a");
  link.href = URL.createObjectURL(report);
  link.download = "geosweep-startup.json";
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
};
el("restart").onclick = () => {
  guard.clear();
  savedRegion = null;
  el("main-content").removeAttribute("data-offline");
  el("recovery").hidden = true;
  el("recovery-result").textContent = "";
  el("start").hidden = false;
  el("launch-note").textContent = "Load map tiles from OpenFreeMap and radar imagery from IEM for the area you view.";
  el("start").click();
};

function failed(error) {
  recordEvent("startup");
  loading();
  map?.remove();
  map = null;
  const gpu = /webgl|gpuinitialization/i.test(error?.message ?? "");
  if (guard.failed() || gpu) {
    recover(gpu);
    return;
  }
  statusCopy.textContent = "Map unavailable. Check your connection and WebGL 2.";
  el("launch-title").textContent = "Map unavailable";
  el("start").textContent = "Try Again";
  el("map-launch").hidden = false;
  el("start").focus();
}

loading();
setWindow(liveEnd());
statusCopy.textContent = "Map preview";
el("start").addEventListener("click", () => selectMap(null));
setupLocation(() => map);
setupOffline(() => map, () => savedRegion, selectMap);
setupDiagnostics(() => ({
  online: navigator.onLine,
  offset: clockOffset(),
  custom: !!customLayer && weatherAvailable(),
  saved: !!savedRegion,
  active: enabled("radar") && weatherAvailable() && !!pool,
  satellite: satellite(),
  scan: lastScan,
  end: timeline.at(-1),
  historical: !follow,
  minutes: historyMinutes,
  mounted: Number(!!pool?.current) + Number(!!pool?.pending),
  pending: !!pool?.pending
}));
for (const type of ["online", "offline"]) {
  window.addEventListener(type, () => {
    recordEvent(type);
    syncConnection();
  });
}

function selectMap(region) {
  if (!region && !navigator.onLine) {
    statusCopy.textContent = "Open a saved map while offline.";
    el("launch-title").textContent = "Offline Maps";
    el("launch-note").textContent = "Open a saved map, or reconnect to load live radar.";
    el("map-launch").hidden = false;
    return;
  }
  savedRegion = region;
  el("main-content").toggleAttribute("data-offline", !!region);
  if (!map) {
    launch();
    return;
  }
  loading();
  map.setMinZoom(0);
  map.setMaxZoom(22);
  if (region) {
    map.jumpTo({ center: region.center, zoom: region.zoom, bearing: 0, pitch: 0 });
    map.setMinZoom(region.minZoom);
    map.setMaxZoom(region.maxZoom + 2);
  }
  map.setStyle(style(), { diff: false });
}

async function launch() {
  if (!guard.begin()) {
    recover(false);
    return;
  }
  el("map-launch").hidden = true;
  loading();
  try {
    if (!savedRegion) syncClock().then(tick);
    const [gl, catalog] = await Promise.all([
      import("./vendor/maplibre-gl.mjs"),
      savedRegion ? null : loadCatalog()
    ]);
    if (catalog?.version) {
      layers = catalog.layers;
      services = catalog.services;
      opacity = layers.map(layer => layer.opacity);
      layers.forEach((layer, i) => { el("preset-" + i).textContent = layer.title; });
      el("catalog-status").textContent = "Verified catalog " + catalog.version;
    } else if (catalog?.unavailable) {
      el("catalog-status").textContent = "Using bundled catalog. Update unavailable or unverified.";
    }
    gl.addProtocol("geosweep-offline", offlineTile);
    gl.addProtocol("customogc", customTile);
    gl.addProtocol("iem", radarTile);
    gl.addProtocol("goes", radarTile);
    gl.addProtocol("assist", async ({ url }, controller) => {
      const { data } = await radarTile({ url: url.replace(/^assist:/, "iem:") }, controller);
      return { data: await recolor(data) };
    });
    map = new gl.Map({
      container: "map", style: style(),
      center: savedRegion?.center ?? linkedCenter ?? [-98.5795, 39.8283], zoom: savedRegion?.zoom ?? linkTarget?.zoom ?? (linkedCenter ? 10 : 4.5),
      minZoom: savedRegion?.minZoom ?? 0, maxZoom: savedRegion ? savedRegion.maxZoom + 2 : 22,
      attributionControl: false
    });
    map.on("style.load", loadLayers);
    map.on("click", event => {
      if (!enabled("identify") || !weatherAvailable()) return;
      setIdentifyMode(false);
      identify(event.lngLat.wrap(), [...services, ...custom.services()], metric);
    });
    map.on("resize", () => { if (pool) updateCenter(); });
    map.on("move", () => { if (pool) updateCenter(); });
    map.on("error", event => {
      if (event.sourceId?.startsWith("custom-ogc-")) {
        el("custom-note").textContent = "Tiles unavailable. Check CORS, the template and the source format.";
        return;
      }
      if (event.sourceId?.startsWith("radar-")) return;
      if (!pool) failed(event.error);
      else {
        recordEvent("map");
        mapError = true;
        status();
      }
    });
  } catch (error) {
    failed(error);
  }
}

window.addEventListener("geosweep:theme-change", () => {
  if (!map) return;
  loading();
  map.setStyle(style(), { diff: false });
});
document.addEventListener("visibilitychange", () => {
  if (document.hidden && playing) {
    pause();
    status();
  }
  else if (!document.hidden) {
    tick();
    if (mode !== "widget") checkScan();
  }
});
el("zoom-in").onclick = () => map.zoomIn();
el("zoom-out").onclick = () => map.zoomOut();
function syncUnits() {
  el("units").setAttribute("aria-pressed", String(metric));
  el("imperial").setAttribute("aria-pressed", String(!metric));
}
el("imperial").onclick = el("units").onclick = event => {
  metric = event.currentTarget.id === "units";
  saveDisplay();
  syncUnits();
  updateCenter();
};
el("classic").onclick = () => {
  if (enabled("palette")) toggleDisplay("palette");
};
for (const id of ["radar", "rings", "palette"]) {
  el(id).onclick = () => {
    if (id !== "palette" || !enabled("palette")) toggleDisplay(id);
  };
}
function toggleDisplay(id) {
  if (id === "radar" && customLayer) return switchLayer(-1);
  el(id).setAttribute("aria-pressed", String(!enabled(id)));
  if (id === "rings") {
    ringIds.forEach(key => map.setLayoutProperty(key, "visibility", enabled(id) ? "visible" : "none"));
    updateCenter();
    return;
  }
  pause();
  if (id === "palette") {
    saveDisplay();
  }
  syncLayer();
  if (enabled("radar")) {
    show(selected);
    checkScan();
  } else {
    stopScan();
    pool.clear();
  }
  status();
}

el("play").onclick = () => {
  if (playing) {
    pause();
    if (!pool.current) show(selected);
    syncScrub();
    status();
    return;
  }
  pause();
  follow = false;
  stopScan();
  playing = true;
  el("play").setAttribute("aria-label", "Pause");
  advance();
};
scrub.oninput = () => {
  pause();
  follow = false;
  stopScan();
  const time = timeline[Number(scrub.value)];
  paintRange(scrub);
  scrub.setAttribute("aria-valuetext", frameLabel(time));
  seekTimer = setTimeout(() => {
    seekTimer = null;
    show(time);
  }, 80);
};
// Commit the final selection immediately on pointer release or keyboard change.
scrub.onchange = () => {
  if (seekTimer === null) return;
  clearTimeout(seekTimer);
  seekTimer = null;
  show(timeline[Number(scrub.value)]);
};
function syncHistory() {
  for (const id of ["quick-history", "settings-history"]) {
    const range = el(id);
    range.value = historyOptions.indexOf(historyMinutes);
    range.disabled = el("playback").disabled;
    range.setAttribute("aria-valuetext", historyMinutes + " minutes");
    range.labels[0].querySelector("output").textContent = "-" + historyMinutes + " min";
    paintRange(range);
  }
}
function selectHistory(event) {
  historyMinutes = historyOptions[event.target.value];
  syncHistory();
  saveDisplay();
  pause();
  const end = follow ? liveEnd() : timeline.at(-1);
  setWindow(end);
  if (!follow && !timeline.includes(selected)) show(timeline[0]);
  else show(selected);
}
for (const id of ["quick-history", "settings-history"]) {
  el(id).oninput = selectHistory;
}
el("latest").onclick = () => {
  pause();
  follow = true;
  selected = null;
  setWindow(liveEnd());
  show(null, true);
  checkScan();
};
archive.required = true;
archive.oninput = () => archive.setCustomValidity("");
function archiveBounds() {
  const format = archiveZone.value === "utc" ? ms => new Date(ms).toISOString().slice(0, 16) : localInput;
  archive.min = format(Date.UTC(2012, 0, 1));
  archive.max = format(rollingEnd(radarNow()));
}
archiveZone.onchange = () => {
  archive.setCustomValidity("");
  archiveBounds();
};
el("apply-archive").onclick = () => {
  const end = archiveZone.value === "utc" ? Date.parse(archive.value + "Z") : archiveInstant(archive.value);
  archive.setCustomValidity(archive.value && !Number.isFinite(end)
    ? "This time does not exist in your time zone. Choose another time." : "");
  if (!archive.reportValidity()) return;
  pause();
  stopScan();
  follow = false;
  setWindow(end);
  archive.closest("details").open = false;
  el("settings-sheet").close();
  show(timeline.at(-1));
};
function tick() {
  const zone = refreshClock();
  const name = zone || "Device time";
  if (archiveZone.options[0].textContent !== name) archiveZone.options[0].textContent = name;
  archiveBounds();
  if (!seekTimer) scrub.setAttribute("aria-valuetext", frameLabel(selected));
  if (follow && !lastScan) setWindow(liveEnd());
  status();
}
tick();
setInterval(tick, 15000);

function syncLayer() {
  const active = enabled("radar");
  el("playback").disabled = !weatherAvailable() || !active || satellite();
  el("playback").hidden = satellite() || !!customLayer;
  el("apply-archive").disabled = el("playback").disabled;
  syncHistory();
  el("overlay-label").textContent = satellite() ? "GOES-East" : "US NEXRAD";
  el("overlay-detail").textContent = satellite() ? "Band 13 Infrared" : "Base Reflectivity";
  el("base-style").textContent = day() ? "Liberty Basemap" : "Dark Basemap";
  el("classic").setAttribute("aria-pressed", String(!enabled("palette")));
  el("base-choice").hidden = !customLayer;
  el("radar").toggleAttribute("data-custom", !!customLayer);
  layers.forEach((layer, i) => {
    el("provider-" + i).textContent = layer.attribution;
    el("preset-" + i).textContent = layer.title;
  });
  el("opacity").disabled = !active;
  el("opacity").value = Math.round(opacity[overlay] * 100);
  el("opacity-value").textContent = active ? el("opacity").value + "%" : "Off";
  el("radar-key").hidden = !active || satellite();
  el("palette-note").hidden = !enabled("palette");
  el("radar-key").classList.toggle("assist", enabled("palette"));
  el("source-info").hidden = active && !satellite();
  el("source-info").textContent = !active ? "Weather overlays are off."
    : layers[overlay].attribution + (satellite() ? ". Latest available cloud imagery. No playback." : ". Five-minute radar frames.");
  for (const input of el("sources").querySelectorAll("input")) {
    input.checked = Number(input.value) === (active ? overlay : -1);
  }
  el("tile-active").hidden = !customLayer;
  if (customLayer) {
    for (const input of el("sources").querySelectorAll("input")) input.checked = false;
    el("tile-active").textContent = "Active layer · " + customLayer.title;
    el("source-info").textContent = customLayer.attribution;
    el("overlay-label").textContent = customLayer.title;
    el("overlay-detail").textContent = "Remove Custom Tiles";
    el("opacity").disabled = false;
    el("opacity").value = Math.round(customLayer.opacity * 100);
    el("opacity-value").textContent = el("opacity").value + "%";
  }
  paintRange(el("opacity"));
  pool.setOpacity(opacity[overlay]);
}

function switchLayer(index) {
  clearCustom(map);
  customLayer = null;
  pause();
  stopScan();
  pool.clear();
  if (index !== -1) overlay = index;
  el("radar").setAttribute("aria-pressed", String(index !== -1));
  selected = null;
  follow = true;
  setWindow(liveEnd());
  syncLayer();
  show(null);
  checkScan();
  status();
}

el("sources").onchange = event => switchLayer(Number(event.target.value));
el("opacity").oninput = () => {
  if (customLayer) {
    customLayer.opacity = Number(el("opacity").value) / 100;
    setCustomOpacity(map, customLayer.opacity);
  } else opacity[overlay] = Number(el("opacity").value) / 100;
  syncLayer();
};
const menu = el("quick-menu");
el("settings").onclick = () => { syncHistory(); menu.showModal(); };
menu.onclick = event => {
  if (event.target !== menu) return;
  const box = menu.getBoundingClientRect();
  if (event.clientX < box.left || event.clientX > box.right || event.clientY < box.top || event.clientY > box.bottom) menu.close();
};
el("open-settings").onclick = () => {
  menu.close();
  el("settings-sheet").showModal();
  el("settings-sheet").scrollTop = 0;
};
const daylight = matchMedia("(prefers-color-scheme: light)");
let autoTheme = false;
try { autoTheme = localStorage.getItem("geosweep.app.autoTheme") === "true"; } catch {}
function reflectTheme() {
  const current = autoTheme ? "auto" : day() ? "day" : "night";
  for (const option of document.querySelectorAll("[data-scheme]")) {
    option.setAttribute("aria-pressed", String(option.dataset.scheme === current));
  }
}
function chooseTheme(choice) {
  autoTheme = choice === "auto";
  try { localStorage.setItem("geosweep.app.autoTheme", String(autoTheme)); } catch {}
  if ((autoTheme ? daylight.matches : choice === "day") !== day()) el("theme-toggle").click();
  reflectTheme();
}
for (const option of document.querySelectorAll("[data-scheme]")) {
  option.onclick = () => chooseTheme(option.dataset.scheme);
}
window.addEventListener("geosweep:theme-change", reflectTheme);
daylight.addEventListener("change", () => { if (autoTheme) chooseTheme("auto"); });
if (autoTheme) chooseTheme("auto");
else reflectTheme();
for (const [button, target] of [["settings-offline", "regions"], ["layer-offline", "regions"],
  ["settings-diagnostics", "status"]]) {
  el(button).onclick = () => {
    el(button).closest("dialog").close();
    el(target).click();
  };
}
el("layers").onclick = () => {
  syncLayer();
  el("layer-sheet").showModal();
  el("layer-sheet").scrollTop = 0;
};
function setIdentifyMode(active) {
  for (const id of ["identify", "simple-identify"]) el(id).setAttribute("aria-pressed", String(active));
  const feedback = el("identify-feedback");
  feedback.hidden = !active;
  if (active) {
    const endpoint = [...services, ...custom.services()][0];
    feedback.textContent = "Select a point on the map. Coordinates will be sent to " +
      (endpoint ? new URL(endpoint.url).hostname : "the National Weather Service (within U.S. coverage)") +
      ". Select Identify again or press Escape to cancel.";
  }
  if (map) map.getCanvas().classList.toggle("identify-active", active);
}
el("identify").onclick = () => setIdentifyMode(!enabled("identify"));
document.addEventListener("keydown", event => {
  if (event.key === "Escape" && enabled("identify")) setIdentifyMode(false);
});

const currentConfig = () => encodeSettings(enabled("radar") ? overlay : -1, opacity, metric, custom.endpoints());
el("export-config").onclick = () => {
  const json = currentConfig();
  const link = document.createElement("a");
  link.href = URL.createObjectURL(new Blob([json], { type: "application/json" }));
  link.download = "geosweep-settings.json";
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
};
const file = el("config-file");
const pasted = el("config-text");
let preview;
let revision = 0;
function resetPreview() {
  revision++;
  preview = null;
  el("apply-config").hidden = true;
  el("config-note").textContent = "";
}
function previewConfig(text) {
  try {
    preview = decodeSettings(text);
    preview.endpoints = custom.normalize(preview.endpoints ?? []);
    const title = layers[preview.active]?.title ?? "Basemap only";
    el("config-note").textContent = title + " · " + (preview.metric ? "Metric" : "Imperial") +
      " · Opacity " + preview.opacity.map(value => Math.round(value * 100) + "%").join(" / ");
    el("config-note").textContent += " · Replace collections with " +
      (preview.endpoints.map(item => item.name + " (" + item.url + "/collections/" + item.collectionId + ")").join(", ") || "none");
    el("apply-config").hidden = false;
  } catch {
    preview = null;
    el("config-note").textContent = "Use PortableConfig v1 up to 64 KiB with both built-in presets and up to 16 public HTTPS collections.";
  }
}
pasted.oninput = () => { file.value = ""; resetPreview(); };
el("preview-config").onclick = () => {
  resetPreview();
  previewConfig(pasted.value);
};
el("copy-config").onclick = async () => {
  resetPreview();
  const id = revision;
  const json = currentConfig();
  try {
    await navigator.clipboard.writeText(json);
    if (revision === id) el("config-note").textContent = "Settings copied.";
  } catch {
    if (revision !== id) return;
    file.value = "";
    pasted.value = json;
    pasted.select();
    el("config-note").textContent = "Copy the selected settings manually.";
  }
};
file.onchange = async () => {
  resetPreview();
  pasted.value = "";
  const id = revision;
  const input = file.files[0];
  if (!input) return;
  try {
    if (input.size > 65536) throw new Error();
    const text = await input.text();
    if (revision === id) previewConfig(text);
  } catch {
    if (revision === id) el("config-note").textContent = "Choose a readable file up to 64 KiB.";
  }
};
el("settings-sheet").addEventListener("close", () => {
  resetPreview();
  pasted.value = file.value = "";
});
el("apply-config").onclick = async () => {
  if (!preview || !pool) return;
  const applied = preview;
  el("apply-config").disabled = true;
  try { await custom.importEndpoints(applied.endpoints); }
  catch {
    el("config-note").textContent = "Could not clear previous credentials. Check storage and try again.";
    return;
  } finally { el("apply-config").disabled = false; }
  ({ metric, opacity } = applied);
  saveDisplay();
  syncUnits();
  updateCenter();
  if (pool) switchLayer(applied.active);
  pasted.value = file.value = "";
  resetPreview();
  el("config-note").textContent = "Settings applied.";
};

el("simple-play").onclick = () => el("play").click();
el("simple-latest").onclick = () => el("latest").click();
el("simple-identify").onclick = () => el("identify").click();
el("recenter").onclick = () => map.jumpTo({
  center: savedRegion?.center ?? [-98.5795, 39.8283],
  zoom: savedRegion?.zoom ?? 4.5, pitch: 0, bearing: 0
});

let wakeLock;
const wake = el("wake");
const settingsWake = el("settings-wake");
settingsWake.hidden = wake.hidden = !navigator.wakeLock;
function wakeState(active) {
  for (const button of [wake, settingsWake]) button.setAttribute("aria-pressed", String(active));
  settingsWake.textContent = active ? "Release Screen Wake Lock" : "Keep Screen Awake";
}
settingsWake.onclick = () => wake.click();
async function keepAwake() {
  if (wakeLock || wake.disabled || document.hidden || mode === "widget") return;
  wake.disabled = true;
  try {
    const lock = await navigator.wakeLock.request("screen");
    if (document.hidden || !enabled("wake")) {
      await lock.release();
      return;
    }
    wakeLock = lock;
    wake.textContent = "Awake";
    lock.addEventListener("release", () => {
      if (wakeLock !== lock) return;
      wakeLock = null;
      wake.textContent = "Stay Awake";
      if (!document.hidden) wakeState(false);
    });
  } catch {
    wakeState(false);
    wake.textContent = "Retry Wake";
  } finally {
    wake.disabled = false;
  }
}
wake.onclick = () => {
  wakeState(!enabled("wake"));
  if (enabled("wake")) keepAwake();
  else wakeLock?.release();
};
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && enabled("wake")) keepAwake();
});

el("expand").onclick = () => {
  const wasWidget = mode === "widget";
  mode = "full";
  wakeState(false);
  wakeLock?.release();
  simple.hidden = true;
  el("main-content").dataset.mode = mode;
  history.replaceState(null, "", location.pathname);
  if (wasWidget && weatherAvailable()) {
    checkScan();
    polling = setInterval(checkScan, 60000);
  }
  el("status").focus();
  status();
};

// Start the map as soon as the interface and its handlers are ready.
selectMap(null);
