import { viewport, estimate, download, outline } from "./offline.js";
import { listRegions, deleteRegion } from "./region-store.js";

const el = id => document.getElementById(id);
const sheet = el("offline-sheet");
const note = el("download-note");
const start = el("download");
const progress = el("download-progress");
const overview = el("offline-overview");
const mib = bytes => (bytes / 1048576).toFixed(2) + " MiB";
let controller;
let area;
let revision = 0;
let previewMap;
let previewListener;

function stopMapPreview() {
  if (previewMap && previewListener) previewMap.off("render", previewListener);
  previewMap = null;
  previewListener = null;
}

function prepareOverview() {
  if (!overview || overview.childElementCount) return;
  const frame = document.createElement("div");
  frame.className = "offline-map-preview-frame";
  const canvas = document.createElement("canvas");
  canvas.className = "offline-map-preview-canvas";
  canvas.setAttribute("role", "img");
  canvas.setAttribute("aria-label", "Current map preview");
  canvas.hidden = true;
  frame.append(canvas);
  const status = document.createElement("p");
  status.className = "offline-map-preview-status";
  status.textContent = "Map preview unavailable.";
  const metrics = document.createElement("div");
  metrics.className = "offline-storage-metrics";
  const saved = document.createElement("p");
  saved.dataset.offlineSaved = "";
  const free = document.createElement("p");
  free.dataset.offlineFree = "";
  metrics.append(saved, free);
  overview.append(frame, status, metrics);
}

function updateMapPreview(map) {
  if (!overview) return;
  const canvas = overview.querySelector("canvas");
  const status = overview.querySelector(".offline-map-preview-status");
  if (!canvas || !status) return;
  if (!sheet.open) {
    stopMapPreview();
    return;
  }
  const source = map?.getCanvas?.();
  if (!source || !source.width || !source.height) {
    status.textContent = "Map preview unavailable.";
    canvas.hidden = true;
    return;
  }
  try {
    const ratio = Math.min(1, 640 / source.width, 360 / source.height);
    canvas.width = Math.max(1, Math.round(source.width * ratio));
    canvas.height = Math.max(1, Math.round(source.height * ratio));
    const context = canvas.getContext("2d");
    if (!context) throw new Error("Canvas unavailable");
    context.clearRect(0, 0, canvas.width, canvas.height);
    context.drawImage(source, 0, 0, canvas.width, canvas.height);
    canvas.hidden = false;
    status.textContent = "Current map view";
  } catch {
    canvas.hidden = true;
    status.textContent = "Map preview unavailable.";
  }
}

async function updateStorageOverview(regions) {
  if (!overview) return;
  const savedBytes = regions.reduce((total, region) => total + (Number(region.bytes) || 0), 0);
  const saved = overview.querySelector("[data-offline-saved]");
  const free = overview.querySelector("[data-offline-free]");
  if (saved) saved.textContent = mib(savedBytes) + " saved by GeoSweep";
  if (!free) return;
  try {
    if (!navigator.storage?.estimate) throw new Error("Storage estimate unavailable");
    const { quota, usage } = await navigator.storage.estimate();
    if (!Number.isFinite(quota) || !Number.isFinite(usage)) throw new Error("Storage estimate unavailable");
    free.textContent = mib(Math.max(0, quota - usage)) + " available in this browser";
  } catch {
    free.textContent = "Free browser storage unavailable";
  }
}

function draft() {
  return {
    ...area, name: el("region-name").value.trim(),
    minZoom: el("min-zoom").valueAsNumber, maxZoom: el("max-zoom").valueAsNumber
  };
}

async function preview() {
  start.disabled = true;
  const ticket = ++revision;
  if (!area || controller) return;
  const region = draft();
  const result = el("estimate");
  try {
    if (!region.name) throw new Error("Enter a region name.");
    if (!navigator.storage?.estimate) throw new Error("Storage estimates are unavailable in this browser.");
    const plan = await estimate(region);
    if (ticket !== revision) return;
    result.textContent = plan.tiles.length.toLocaleString() + " tiles · " + mib(plan.bytes) + " at 25 KiB per tile. Actual sizes vary.";
    start.disabled = !navigator.onLine;
  } catch (error) {
    if (ticket === revision) result.textContent = error.message + " Try a smaller area or lower max zoom.";
  }
}

function button(label, action) {
  const control = document.createElement("button");
  control.type = "button";
  control.textContent = label;
  control.disabled = !!controller;
  control.onclick = action;
  return control;
}

export function setupOffline(getMap, current, select) {
  const ready = el("offline-ready");
  prepareOverview();
  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js", { scope: "./", updateViaCache: "none" })
      .then(registration => {
        const worker = registration.installing || registration.waiting || registration.active;
        const report = () => {
          ready.textContent = registration.active ? "Ready for offline launch."
            : worker?.state === "redundant" ? "Offline launch unavailable. Reopen online to retry."
            : "Preparing offline launch…";
        };
        report();
        worker?.addEventListener("statechange", report);
      }).catch(() => { ready.textContent = "Offline launch unavailable. Reopen online to retry."; });
  } else ready.textContent = "Offline launch requires service worker support.";

  async function refresh() {
    const list = el("region-list");
    start.disabled = true;
    el("return-online").hidden = !current();
    el("return-online").disabled = !navigator.onLine || !!controller;
    list.replaceChildren();
    try {
      const regions = await listRegions();
      await updateStorageOverview(regions);
      if (!regions.length) list.textContent = "No saved maps. Start the online map and frame an area to save.";
      for (const region of regions) {
        const row = document.createElement("article");
        const title = document.createElement("strong");
        const detail = document.createElement("p");
        const active = region.id === current()?.id;
        if (active) row.setAttribute("aria-current", "true");
        title.textContent = region.name;
        detail.textContent = "Zoom " + region.minZoom + "–" + region.maxZoom +
          " · " + region.saved + "/" + region.count + " tiles · " + mib(region.bytes);
        row.append(title, detail);
        if (active) row.append("Viewing ");
        else if (region.saved === region.count) {
          row.append(button("Open", () => { sheet.close(); select(region); }));
        } else {
          const resume = button("Resume", () => run(region));
          resume.disabled ||= !navigator.onLine;
          row.append(resume);
        }
        if (!active) {
          const remove = button("Delete", async () => {
            if (!confirm("Delete the saved map “" + region.name + "” from this browser?")) return;
            try {
              await deleteRegion(region.id);
              await refresh();
            } catch { note.textContent = "Unable to delete the saved map."; }
          });
          remove.className = "delete-region";
          row.append(remove);
        }
        list.append(row);
      }
      await preview();
    } catch {
      list.textContent = "Browser storage unavailable. Check site permissions.";
      start.disabled = true;
    }
  }

  async function run(region) {
    if (controller) return;
    controller = new AbortController();
    progress.hidden = el("pause-download").hidden = false;
    progress.removeAttribute("value");
    note.textContent = "Preparing download…";
    el("new-region").hidden = true;
    await refresh();
    try {
      await download(region, controller.signal, saved => {
        progress.max = saved.count;
        progress.value = saved.saved;
        note.textContent = saved.name + " · " + saved.saved + "/" + saved.count + " tiles · " + mib(saved.bytes) + " saved";
      });
      note.textContent = "Saved “" + region.name + "” for offline use.";
    } catch (error) {
      note.textContent = controller.signal.aborted ? "Download paused. Saved tiles are retained."
        : "Download stopped. " + error.message;
    } finally {
      controller = null;
      progress.hidden = el("pause-download").hidden = true;
      el("new-region").hidden = !area;
      await refresh();
    }
  }

  function open() {
    const map = getMap();
    area = map && !current() && navigator.onLine ? viewport(map) : null;
    el("new-region").hidden = !area || !!controller;
    if (area) {
      const level = Math.min(14, Math.floor(area.zoom));
      el("min-zoom").value = Math.max(0, level - 1);
      el("max-zoom").value = Math.min(14, level + 1);
      el("area").textContent = "Center " + area.center.slice().reverse().map(x => x.toFixed(3) + "°").join(", ");
      el("region-name").value = "Map " + area.center.slice().reverse().map(x => x.toFixed(2)).join(", ");
    }
    sheet.showModal();
    sheet.scrollTop = 0;
    if (map) {
      stopMapPreview();
      previewMap = map;
      previewListener = () => updateMapPreview(map);
      map.on("render", previewListener);
      map.triggerRepaint();
    } else updateMapPreview(null);
    refresh();
  }
  sheet.addEventListener("close", stopMapPreview);
  el("preview-area").onclick = () => {
    const map = getMap();
    if (!area || !map) return;
    const [west, south, east, north] = area.bounds;
    const camera = {
      center: map.getCenter(), zoom: map.getZoom(), pitch: map.getPitch(), bearing: map.getBearing()
    };
    sheet.close();
    const panel = el("area-preview");
    panel.showModal();
    map.addSource("preview", { type: "geojson", data: outline(area.bounds) });
    map.addLayer({ id: "preview-fill", type: "fill", source: "preview",
      paint: { "fill-color": "#38bdf8", "fill-opacity": 0.14 } });
    map.addLayer({ id: "preview-edge", type: "line", source: "preview",
      paint: { "line-color": "#38bdf8", "line-width": 3 } });
    map.fitBounds([[west, south], [east < west ? east + 360 : east, north]], {
      padding: { top: 30, left: 24, right: 24, bottom: 130 }, duration: 0, retainPadding: false
    });
    panel.onclose = () => {
      map.removeLayer("preview-edge");
      map.removeLayer("preview-fill");
      map.removeSource("preview");
      map.jumpTo(camera);
      sheet.showModal();
      el("preview-area").focus();
    };
  };
  el("regions").onclick = el("saved").onclick = open;
  el("new-region").oninput = preview;
  start.onclick = () => run(draft());
  el("pause-download").onclick = () => controller?.abort();
  el("return-online").onclick = () => { sheet.close(); select(null); };
  el("persist").onclick = async () => {
    try {
      const granted = await navigator.storage.persist();
      el("persistence").textContent = granted ? "Persistent storage granted." : "Browser did not grant persistence.";
    } catch { el("persistence").textContent = "Persistence requests unavailable."; }
  };
  window.addEventListener("offline", () => {
    controller?.abort();
    if (sheet.open) refresh();
  });
  window.addEventListener("online", () => { if (sheet.open) refresh(); });
}
