import { readPreferences, writePreferences } from "./preferences.js";
import { setupLocation } from "./location-panel.js";
import { recordEvent, setupDiagnostics } from "./diagnostics.js";
import { setupOffline } from "./offline-panel.js";
import { offlineTile, regionStyle } from "./offline.js";
import { loadCatalog } from "./catalog-repo.js";
import { layers as bundled, discoverCollections } from "./catalog.js";
import { identify } from "./identify.js";
import { decodeSettings, encodeSettings } from "./portable-config.js";
import { rings } from "./rings.js";
import { scanTime, scanLabel } from "./radar.js";
import { bootGuard, recoveryReport } from "./safe-mode.js";
import { clearHistory, radarTile } from "./tiles.js";
import { recolor } from "./palette.js";
import { frames, frameLabel, FramePool, rollingEnd } from "./playback.js";

const el = id => document.getElementById(id);
const enabled = id => el(id).getAttribute("aria-pressed") === "true";
const day = () => document.documentElement.dataset.theme === "day";
let savedRegion = null;
const requestedMode = new URLSearchParams(location.search).get("mode");
let mode = ["car", "widget"].includes(requestedMode) ? requestedMode : "full";
const simple = el("simple-bar");
document.querySelector('[data-layout="' + mode + '"]').setAttribute("aria-current", "page");
el("parked").hidden = mode !== "car";
el("main-content").dataset.mode = mode;
simple.hidden = mode === "full";
if (mode === "widget") el("simple-latest").textContent = "Refresh";
const weatherAvailable = () => !savedRegion && navigator.onLine;
const style = () => savedRegion ? regionStyle(savedRegion, day()) : "https://tiles.openfreemap.org/styles/" + (day() ? "liberty" : "dark");
const controls = ["location", "regions", "zoom-in", "zoom-out", "radar", "rings", "units", "playback", "layers", "identify"];
const statusCopy = document.querySelector(".status-copy");
let storage;
try { storage = window.sessionStorage; } catch { /* Use memory only. */ }
const guard = bootGuard(storage);
let gpuFailure = false;
const scrub = el("scrub");
const archive = el("archive");
const ringIds = ["rings-0", "rings-1", "rings-2"];
let map, pool, polling, request, lastScan, timeline, seekTimer;
const preferences = readPreferences();
let metric = preferences.metric;
el("window").value = String(preferences.minutes);
el("palette").setAttribute("aria-pressed", String(preferences.assist));
document.querySelector(".unit-value").textContent = metric ? "km" : "mi";
function saveDisplay() {
  writePreferences({ minutes: Number(el("window").value), assist: enabled("palette"), metric });
}
let overlay = 0;
let layers = bundled;
let services = [];
let opacity = layers.map(layer => layer.opacity);
const satellite = () => overlay === 1;
let lastSatelliteRequest = 0;
let playing = false;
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
    statusCopy.textContent = savedRegion ? "Offline · " + savedRegion.name : "Offline · Weather paused";
    if (mapError) statusCopy.textContent = "Offline map incomplete";
    el("status").dataset.state = "stale";
    el("frame-time").textContent = "Offline";
    return;
  }
  const shown = pool.current?.time;
  const label = !enabled("radar") ? "Weather off"
    : radarError ? "Frame unavailable"
    : satellite() ? (pool.pending ? "Loading satellite…" : "GOES-East · Time unknown")
    : pool.pending && !playing ? "Loading radar…"
    : shown != null ? (mode === "car" ? frameLabel(shown) : "Historical radar")
    : scanUnavailable && !lastScan ? "Scan time unavailable"
    : lastScan ? scanLabel(lastScan) + (scanUnavailable ? " · Last known" : "")
    : "Checking radar…";
  statusCopy.textContent = mapError ? "Basemap incomplete · " + label : label;
  el("status").dataset.state = label.includes("STALE") || radarError ? "stale" : "";
  el("frame-time").textContent = !enabled("radar") ? "Weather off"
    : pool.current ? frameLabel(shown) : "No frame";
}

function setWindow(end) {
  timeline = frames(end, Number(el("window").value));
  scrub.max = timeline.length - 1;
  el("play").disabled = timeline.length < 2;
  syncScrub();
}

function syncScrub() {
  scrub.value = selected === null ? scrub.max : timeline.indexOf(selected);
  scrub.setAttribute("aria-valuetext", frameLabel(selected));
}

function pause() {
  clearTimeout(seekTimer);
  playing = false;
  el("play").textContent = "Play";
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

function advance() {
  const next = (Number(scrub.value) + 1) % timeline.length;
  show(timeline[next]);
}

function displayed(time) {
  selected = time;
  syncScrub();
  status();
  if (playing) advance();
}

function unavailable() {
  recordEvent("frame");
  pause();
  radarError = true;
  selected = pool.current?.time ?? null;
  if (selected !== null && !timeline.includes(selected)) setWindow(selected);
  if (!satellite() && pool.current && pool.current.assist !== enabled("palette")) {
    el("palette").setAttribute("aria-pressed", String(pool.current.assist));
    updatePatterns();
    saveDisplay();
  }
  syncScrub();
  status();
}

function liveEnd() {
  return lastScan ?? rollingEnd(Date.now());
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
}

function ringPattern(i) {
  return enabled("palette") ? [[1, 0], [5, 3], [1, 3]][i] : [1, 0];
}

function updatePatterns() {
  ringIds.forEach((key, i) => map.setPaintProperty(key, "line-dasharray", ringPattern(i)));
}

function loadLayers() {
  map.addSource("rings", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
  ringIds.forEach((id, i) => map.addLayer({
    id, source: "rings", type: "line", filter: ["==", ["get", "index"], i],
    layout: { visibility: enabled("rings") ? "visible" : "none" },
    paint: { "line-color": day() ? "#0369a1" : "#38bdf8", "line-width": 2, "line-dasharray": ringPattern(i) }
  }));
  updateCenter();
  pool = new FramePool(map, displayed, unavailable);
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
    show(selected);
    checkScan();
    if (mode !== "widget") polling = setInterval(checkScan, 60000);
  } else {
    pool.clear();
    el("playback").disabled = true;
    for (const id of ["identify-sheet", "layer-sheet"]) el(id).close();
  }
  status();
}

function loading() {
  simple.inert = true;
  pause();
  clearInterval(polling);
  stopScan();
  pool?.dispose();
  pool = null;
  mapError = false;
  radarError = false;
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
  el("window").value = "30";
  el("speed").value = "1";
  archive.value = "";
  selected = null;
  follow = true;
  metric = false;
  overlay = 0;
  opacity = layers.map(layer => layer.opacity);
  document.querySelector(".unit-value").textContent = "mi";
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
  saved: !!savedRegion,
  active: enabled("radar") && weatherAvailable() && !!pool,
  satellite: satellite(),
  scan: lastScan,
  historical: !follow,
  minutes: Number(el("window").value),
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
    gl.addProtocol("iem", radarTile);
    gl.addProtocol("goes", radarTile);
    gl.addProtocol("assist", async ({ url }, controller) => {
      const { data } = await radarTile({ url: url.replace(/^assist:/, "iem:") }, controller);
      return { data: await recolor(data) };
    });
    map = new gl.Map({
      container: "map", style: style(),
      center: savedRegion?.center ?? [-98.5795, 39.8283], zoom: savedRegion?.zoom ?? 4.5,
      minZoom: savedRegion?.minZoom ?? 0, maxZoom: savedRegion ? savedRegion.maxZoom + 2 : 22,
      attributionControl: false
    });
    map.on("style.load", loadLayers);
    map.on("move", () => { if (pool) updateCenter(); });
    map.on("error", event => {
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
  else if (!document.hidden && mode !== "widget") checkScan();
});
el("zoom-in").onclick = () => map.zoomIn();
el("zoom-out").onclick = () => map.zoomOut();
el("units").onclick = () => {
  metric = !metric;
  saveDisplay();
  document.querySelector(".unit-value").textContent = metric ? "km" : "mi";
  updateCenter();
};
for (const id of ["radar", "rings", "palette"]) {
  el(id).onclick = () => {
    el(id).setAttribute("aria-pressed", String(!enabled(id)));
    if (id === "rings") {
      ringIds.forEach(key => map.setLayoutProperty(key, "visibility", enabled(id) ? "visible" : "none"));
      updateCenter();
      return;
    }
    pause();
    if (id === "palette") {
      updatePatterns();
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
  };
}

el("play").onclick = () => {
  if (playing) {
    pause();
    syncScrub();
    status();
    return;
  }
  pause();
  follow = false;
  stopScan();
  playing = true;
  el("play").textContent = "Pause";
  advance();
};
scrub.oninput = () => {
  pause();
  follow = false;
  stopScan();
  const time = timeline[Number(scrub.value)];
  scrub.setAttribute("aria-valuetext", frameLabel(time));
  seekTimer = setTimeout(() => show(time), 100);
};
el("window").onchange = () => {
  saveDisplay();
  pause();
  const end = follow ? liveEnd() : timeline.at(-1);
  setWindow(end);
  if (!follow && !timeline.includes(selected)) show(timeline[0]);
  else show(selected);
};
el("latest").onclick = () => {
  pause();
  follow = true;
  selected = null;
  setWindow(liveEnd());
  show(null, true);
  checkScan();
};
archive.required = true;
el("apply-archive").onclick = () => {
  if (!archive.reportValidity()) return;
  pause();
  stopScan();
  follow = false;
  setWindow(Date.parse(archive.value + "Z"));
  archive.closest("details").open = false;
  show(timeline.at(-1));
};
function tick() {
  archive.max = new Date(rollingEnd(Date.now())).toISOString().slice(0, 16);
  if (follow && !lastScan) setWindow(liveEnd());
  status();
}
tick();
setInterval(tick, 15000);

function syncLayer() {
  const active = enabled("radar");
  el("playback").disabled = !weatherAvailable() || !active || satellite();
  el("playback").hidden = satellite();
  el("overlay-label").textContent = satellite() ? "Infrared" : "Radar";
  el("opacity").disabled = !active;
  el("opacity").value = Math.round(opacity[overlay] * 100);
  el("opacity-value").textContent = active ? el("opacity").value + "%" : "Off";
  el("radar-key").hidden = !active || satellite();
  el("palette-note").hidden = !enabled("palette");
  el("radar-key").classList.toggle("assist", enabled("palette"));
  el("source-info").textContent = !active ? "Weather overlays are off."
    : layers[overlay].attribution + (satellite() ? ". Latest available cloud imagery. No playback." : ". Five-minute radar frames.");
  for (const input of el("sources").querySelectorAll("input")) {
    input.checked = Number(input.value) === (active ? overlay : -1);
  }
  pool.setOpacity(opacity[overlay]);
}

function switchLayer(index) {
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
  opacity[overlay] = Number(el("opacity").value) / 100;
  syncLayer();
};
el("layers").onclick = () => {
  syncLayer();
  el("layer-sheet").showModal();
};
el("identify").onclick = () => identify(map.getCenter().wrap(), services, metric);

const currentConfig = () => encodeSettings(enabled("radar") ? overlay : -1, opacity, metric);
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
    const title = layers[preview.active]?.title ?? "Basemap only";
    el("config-note").textContent = title + " · " + (preview.metric ? "Metric" : "Imperial") +
      " · Opacity " + preview.opacity.map(value => Math.round(value * 100) + "%").join(" / ");
    el("apply-config").hidden = false;
  } catch {
    el("config-note").textContent = "Use PortableConfig v1 JSON up to 64 KiB with both built-in presets and no endpoints.";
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
el("layer-sheet").addEventListener("close", () => {
  resetPreview();
  pasted.value = file.value = "";
});
el("apply-config").onclick = () => {
  if (!preview) return;
  ({ metric, opacity } = preview);
  saveDisplay();
  document.querySelector(".unit-value").textContent = metric ? "km" : "mi";
  updateCenter();
  switchLayer(preview.active);
  pasted.value = file.value = "";
  resetPreview();
  el("config-note").textContent = "Settings applied.";
};

const search = el("collection-search");
const discoveryStatus = el("collection-status");
let collections = [];
let discovery;

function filterCollections() {
  const query = search.value.trim().toLowerCase();
  const matches = collections.filter(item => (item.title + " " + item.id).toLowerCase().includes(query));
  discoveryStatus.textContent = matches.length + " of " + collections.length + " collections";
  el("collection-list").replaceChildren(...matches.map(item => {
    const li = document.createElement("li");
    const link = document.createElement("a");
    link.textContent = item.title;
    link.href = item.href;
    link.target = "_blank";
    link.rel = "noopener noreferrer";
    li.append(link);
    return li;
  }));
}
search.oninput = filterCollections;
el("layer-sheet").addEventListener("close", () => discovery?.abort());
el("discover").onclick = async () => {
  discovery = new AbortController();
  const timeout = setTimeout(() => discovery.abort(), 15000);
  el("discover").disabled = true;
  discoveryStatus.textContent = "Loading GeoMet collections...";
  try {
    collections = await discoverCollections(discovery.signal);
    el("filter-collections").hidden = false;
    filterCollections();
    search.focus();
  } catch {
    discoveryStatus.textContent = "GeoMet index unavailable. Try again later.";
  } finally {
    clearTimeout(timeout);
    discovery = null;
    el("discover").disabled = false;
  }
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
wake.hidden = !navigator.wakeLock;
async function keepAwake() {
  if (wakeLock || wake.disabled || document.hidden || mode !== "car") return;
  wake.disabled = true;
  try {
    const lock = await navigator.wakeLock.request("screen");
    if (mode !== "car" || !enabled("wake")) {
      await lock.release();
      return;
    }
    wakeLock = lock;
    wake.textContent = "Awake";
    lock.addEventListener("release", () => {
      if (wakeLock !== lock) return;
      wakeLock = null;
      wake.textContent = "Stay Awake";
      if (!document.hidden) wake.setAttribute("aria-pressed", "false");
    });
  } catch {
    wake.setAttribute("aria-pressed", "false");
    wake.textContent = "Retry Wake";
  } finally {
    wake.disabled = false;
  }
}
wake.onclick = () => {
  wake.setAttribute("aria-pressed", String(!enabled("wake")));
  if (enabled("wake")) keepAwake();
  else wakeLock?.release();
};
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && enabled("wake")) keepAwake();
});

el("expand").onclick = () => {
  const wasWidget = mode === "widget";
  mode = "full";
  wake.setAttribute("aria-pressed", "false");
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
