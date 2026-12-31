import { clearHistory, tileStats } from "./tiles.js";
import { listRegions } from "./region-store.js";

const events = [];
const messages = {
  frame: "Weather frame unavailable",
  scan: "Radar timestamp unavailable",
  map: "Basemap incomplete",
  offline: "Connection lost",
  online: "Connection restored",
  startup: "Map startup failed"
};

export function recordEvent(code) {
  if (!Object.hasOwn(messages, code)) return;
  if (events[0]?.code === code) {
    events[0].count++;
    events[0].time = Date.now();
  } else {
    events.unshift({ time: Date.now(), code, count: 1 });
    events.length = Math.min(events.length, 8);
  }
}

const number = value => Number.isFinite(value) && value >= 0 ? value : 0;
const size = bytes => (number(bytes) / 1048576).toFixed(2) + " MiB";
const time = ms => Number.isFinite(ms) ? new Date(ms).toISOString().slice(0, 19).replace("T", " ") + " UTC" : "Unknown";

function layerRows(layer) {
  return [
    ["Network requests", number(layer.requests)],
    ["Completed", number(layer.successes)],
    ["Failed", number(layer.failures)],
    ["Cancelled", number(layer.aborts)],
    ["Cache hits", number(layer.hits)],
    ["Tile data received", size(layer.bytes)],
    ["Mean response", Number.isFinite(layer.meanMs) ? Math.round(layer.meanMs) + " ms" : "No samples"],
    ["Last HTTP status", number(layer.lastStatus) || "No response"]
  ];
}

// The screen and the export use the same fixed field list. No exception text,
// region names, request URLs, coordinates or untrusted labels enter this report.
export function report(state, stats, stored) {
  const wait = Math.max(0, Math.ceil((number(stats.cooldownUntil) - Date.now()) / 1000));
  const cards = [
    ["Weather Frames", [
      ["Overlay", state.saved ? "Offline map" : state.custom ? "Custom tiles" : !state.active ? "Off" : state.satellite ? "GOES-East" : "NEXRAD"],
      ["Radar window", number(state.minutes) + " min"],
      ["Frame slots in use", number(state.mounted)],
      ["Loading replacement", state.pending ? "Yes" : "No"],
      ["Last confirmed radar scan", time(state.scan)],
      ["Radar timeline source", state.historical ? "Selected window" : state.scan ? "IEM metadata" : "Device clock estimate"]
    ]],
    ["Weather Network", [
      ["Clock adjustment", Number.isFinite(state.offset) && state.offset ? Math.round(state.offset / 1000) + " s" : "Device clock"],
      ["Browser connection", state.online ? "Online" : "Offline"],
      ["Active tile requests", number(stats.active)],
      ["Queued", number(stats.queued)],
      ["IEM rate limit", wait ? wait + " s remaining" : "No cooldown"]
    ]],
    ["Radar Tiles", layerRows(stats.radar)],
    ["Satellite Tiles", layerRows(stats.satellite)],
    ["Local Storage", [
      ["Radar history in memory", number(stats.historyTiles) + " tiles · " + size(stats.historyBytes)],
      ["Saved regions", stored ? number(stored.count) : "Unavailable"],
      ["Saved tile data", stored ? size(stored.bytes) : "Unavailable"]
    ]],
    ["Recent Events", events.length ? events.map(event =>
      [time(event.time).slice(11), messages[event.code] + " × " + event.count]) : [["This session", "No events"]]]
  ];
  return cards;
}

export function setupDiagnostics(snapshot) {
  const el = id => document.getElementById(id);
  const sheet = el("diagnostic-sheet");
  let stored, timer;
  const cards = () => report(snapshot(), tileStats(), stored);
  const text = () => ["GeoSweep Web · " + time(Date.now()), ...cards().map(([title, rows]) =>
    title + "\n" + rows.map(row => row.join("  ")).join("\n"))].join("\n\n");

  function draw() {
    el("diagnostic-cards").replaceChildren(...cards().map(([title, rows]) => {
      const section = document.createElement("section");
      const heading = document.createElement("h3");
      heading.textContent = title;
      const list = document.createElement("dl");
      for (const [label, value] of rows) {
        const term = document.createElement("dt");
        term.textContent = label;
        const detail = document.createElement("dd");
        detail.textContent = value;
        list.append(term, detail);
      }
      section.append(heading, list);
      return section;
    }));
  }

  el("status").onclick = async () => {
    stored = null;
    el("diagnostic-note").textContent = "";
    draw();
    sheet.showModal();
    timer = setInterval(draw, 2000);
    try {
      const regions = await listRegions();
      stored = { count: regions.length, bytes: regions.reduce((sum, r) => sum + r.bytes, 0) };
      draw();
    } catch { /* Storage is shown as unavailable. */ }
  };
  sheet.onclose = () => clearInterval(timer);
  el("clear-radar").onclick = () => {
    clearHistory();
    draw();
    el("diagnostic-note").textContent = "Radar history cleared. Saved maps are unchanged.";
  };
  el("clear-events").onclick = () => {
    events.length = 0;
    draw();
  };
  el("copy-diagnostics").onclick = async () => {
    try {
      await navigator.clipboard.writeText(text());
      el("diagnostic-note").textContent = "Diagnostics copied.";
    } catch {
      el("diagnostic-note").textContent = "Clipboard unavailable. Download the report instead.";
    }
  };
  el("save-diagnostics").onclick = () => {
    const a = document.createElement("a");
    a.download = "geosweep-diagnostics.txt";
    a.href = URL.createObjectURL(new Blob([text()], { type: "text/plain;charset=utf-8" }));
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
  };
}
