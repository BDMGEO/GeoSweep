import { rings } from "./rings.js";
import { scanTime, scanLabel } from "./radar.js";
import { radarTile } from "./tiles.js";

const el = id => document.getElementById(id);
const enabled = id => el(id).getAttribute("aria-pressed") === "true";
const day = () => document.documentElement.dataset.theme === "day";
const style = () => "https://tiles.openfreemap.org/styles/" + (day() ? "liberty" : "dark");
const controls = ["zoom-in", "zoom-out", "radar", "rings", "units"];
let map;
let metric = false;
let lastScan;
let scanUnavailable = false;
let mapError = false;
const statusCopy = document.querySelector(".status-copy");
let polling;
let request;
let radarError = false;
let styleReady = false;

function status() {
  if (!styleReady) return;
  statusCopy.textContent = mapError ? "Map incomplete"
    : !enabled("radar") ? "Radar off"
    : radarError ? "Radar incomplete"
    : scanUnavailable ? "Scan time unavailable"
    : lastScan ? scanLabel(lastScan) : "Checking radar...";
  el("status").dataset.state = statusCopy.textContent.includes("STALE") ? "stale" : "";
}

async function checkScan() {
  if (!styleReady || !enabled("radar") || document.hidden || request) return;
  const controller = new AbortController();
  request = controller;
  const timeout = setTimeout(() => controller.abort(), 10000);
  try {
    const scan = await scanTime(controller.signal);
    if (controller !== request) return;
    if ((lastScan && scan !== lastScan) || radarError || scanUnavailable) {
      radarError = false;
      map.refreshTiles("radar");
    }
    scanUnavailable = false;
    lastScan = scan;
  } catch {
    if (controller === request) scanUnavailable = true;
  } finally {
    clearTimeout(timeout);
    if (controller === request) request = null;
    status();
  }
}

function stopPolling() {
  clearInterval(polling);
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

function loadLayers() {
  map.addSource("radar", {
    type: "raster", tiles: ["iem://{z}/{x}/{y}.png"], tileSize: 256, maxzoom: 10
  });
  map.addLayer({
    id: "radar", source: "radar", type: "raster",
    layout: { visibility: enabled("radar") ? "visible" : "none" },
    paint: { "raster-opacity": 0.72 }
  });
  map.addSource("rings", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
  map.addLayer({
    id: "rings", source: "rings", type: "line",
    layout: { visibility: enabled("rings") ? "visible" : "none" },
    paint: { "line-color": day() ? "#0369a1" : "#38bdf8", "line-width": 2 }
  });
  updateCenter();
  styleReady = true;
  controls.forEach(id => { el(id).disabled = false; });
  status();
  checkScan();
  polling = setInterval(checkScan, 60000);
}

function loading() {
  stopPolling();
  styleReady = false;
  mapError = false;
  radarError = false;
  statusCopy.textContent = "Loading map…";
  controls.forEach(id => { el(id).disabled = true; });
}

function failed() {
  stopPolling();
  map?.remove();
  map = null;
  statusCopy.textContent = "Map unavailable. Check your connection and WebGL 2.";
  el("launch-title").textContent = "Map unavailable";
  el("start").textContent = "Try Again";
  el("map-launch").hidden = false;
  el("start").focus();
}

loading();
statusCopy.textContent = "Map preview";
el("start").addEventListener("click", async () => {
  el("map-launch").hidden = true;
  loading();
  try {
    const gl = await import("./vendor/maplibre-gl.mjs");
    gl.addProtocol("iem", radarTile);
    map = new gl.Map({
      container: "map", style: style(), center: [-98.5795, 39.8283], zoom: 4.5,
      attributionControl: false
    });
    map.on("style.load", loadLayers);
    map.on("move", () => { if (styleReady) updateCenter(); });
    map.on("error", event => {
      if (!styleReady) failed();
      else if (event.sourceId === "radar") {
        radarError = true;
        status();
      } else {
        mapError = true;
        status();
      }
    });
  } catch {
    failed();
  }
});

window.addEventListener("geosweep:theme-change", () => {
  if (!map) return;
  loading();
  map.setStyle(style(), { diff: false });
});
document.addEventListener("visibilitychange", checkScan);
el("zoom-in").onclick = () => map.zoomIn();
el("zoom-out").onclick = () => map.zoomOut();
el("units").onclick = () => {
  metric = !metric;
  document.querySelector(".unit-value").textContent = metric ? "km" : "mi";
  updateCenter();
};
for (const id of ["radar", "rings"]) {
  el(id).onclick = () => {
    el(id).setAttribute("aria-pressed", String(!enabled(id)));
    map.setLayoutProperty(id, "visibility", enabled(id) ? "visible" : "none");
    if (id === "radar") {
      if (enabled(id)) checkScan();
      else {
        request?.abort();
        request = null;
      }
    }
    updateCenter();
    status();
  };
}
