import { clearHistory, tileStats } from "./tiles.js";
import { listRegions } from "./region-store.js";
import { localStamp, localTime } from "./local-time.js";

const events = [];
const FRAME_SLOT_MS = 5 * 60_000;
const FRAME_HISTORY_SLOTS = 72;
const frameSlots = new Map();
let selectedFrameSlot = null;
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

// Session-only radar frame observations. Times are normalized to the published
// five-minute scan grid; cancelled loads do not count as failed scans.
export function recordFrame(frameTime, state, ms) {
  if (!Number.isFinite(frameTime)) return;
  const slot = Math.round(frameTime / FRAME_SLOT_MS) * FRAME_SLOT_MS;
  if (state === "cancelled") {
    if (frameSlots.get(slot)?.state === "loading") frameSlots.delete(slot);
    return;
  }
  if (!["loading", "ready", "gap"].includes(state)) return;
  const duration = Number.isFinite(ms) && ms >= 0 ? ms : null;
  // Evict by observation order so a newly selected archive can displace live samples.
  frameSlots.delete(slot);
  frameSlots.set(slot, { state, ms: duration });
  if (frameSlots.size > FRAME_HISTORY_SLOTS) frameSlots.delete(frameSlots.keys().next().value);
}

export function radarHealth(end, minutes = 30, selected = selectedFrameSlot) {
  const windowEnd = Number.isFinite(end) ? Math.floor(end / FRAME_SLOT_MS) * FRAME_SLOT_MS : null;
  const activeSlots = Math.max(1, Math.min(FRAME_HISTORY_SLOTS, Math.ceil((number(minutes) || 30) / 5)));
  const history = windowEnd === null ? [] : Array.from({ length: FRAME_HISTORY_SLOTS }, (_, index) => {
    const time = windowEnd - (FRAME_HISTORY_SLOTS - index - 1) * FRAME_SLOT_MS;
    return { time, ...(frameSlots.get(time) || { state: "unknown", ms: null }) };
  });
  const window = history.slice(-activeSlots);
  const ready = window.filter(item => item.state === "ready").length;
  const gaps = window.filter(item => item.state === "gap").length;
  const durations = window.filter(item => item.state === "ready" && Number.isFinite(item.ms)).map(item => item.ms);
  const target = Number.isFinite(selected) ? selected : windowEnd;
  const item = history.find(entry => entry.time === target) ?? history.at(-1) ?? null;
  return {
    end: windowEnd,
    activeSlots,
    history,
    window,
    ready,
    gaps,
    measured: ready + gaps,
    coverage: ready + gaps ? Math.round(ready * 100 / window.length) : null,
    averageMs: durations.length ? durations.reduce((sum, value) => sum + value, 0) / durations.length : null,
    selected: item
  };
}

const number = value => Number.isFinite(value) && value >= 0 ? value : 0;
const size = bytes => (number(bytes) / 1048576).toFixed(2) + " MiB";
const time = ms => Number.isFinite(ms) ? localStamp(ms, true) : "Unknown";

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
      [localTime(event.time, true), messages[event.code] + " × " + event.count]) : [["This session", "No events"]]]
  ];
  return cards;
}

export function setupDiagnostics(snapshot) {
  const el = id => document.getElementById(id);
  const sheet = el("diagnostic-sheet");
  const container = el("diagnostic-cards");
  const groups = document.createElement("div");
  groups.className = "diagnostic-groups";
  const icons = [
    "M3 7l9-4 9 4-9 4zM3 12l9 4 9-4M3 17l9 4 9-4",
    "M2 8q10-9 20 0M5 12q7-6 14 0M8 16q4-4 8 0M12 20h.01",
    "M12 12l7-7M12 3a9 9 0 1 0 9 9M12 7a5 5 0 1 0 5 5",
    "M4 8l12 12A12 12 0 0 1 4 8zM10 14l4-4M14 3a7 7 0 0 1 7 7M14 6a4 4 0 0 1 4 4",
    "M3 6a9 3 0 1 0 18 0 9 3 0 1 0-18 0v12a9 3 0 0 0 18 0V6M3 12a9 3 0 0 0 18 0",
    "M3 12h4l3-8 4 16 3-8h4"
  ];
  // Keep the native disclosures mounted so refreshes preserve focus and open rows.
  function addGroup(title, index) {
    const group = document.createElement("details");
    const heading = document.createElement("summary");
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("aria-hidden", "true");
    const path = document.createElementNS(svg.namespaceURI, "path");
    path.setAttribute("d", icons[index]);
    svg.append(path);
    heading.append(svg, title, document.createElement("span"));
    group.append(heading, document.createElement("dl"));
    groups.append(group);
    return group;
  }
  let stored, timer;
  const cards = () => report(snapshot(), tileStats(), stored);
  const text = () => ["GeoSweep Web · " + time(Date.now()), ...cards().map(([title, rows]) =>
    title + "\n" + rows.map(row => row.join("  ")).join("\n"))].join("\n\n");

  function draw() {
    const state = snapshot();
    const stats = tileStats();
    const connection = el("diagnostic-connection");
    connection.textContent = state.online ? "Online" : "Offline";
    connection.dataset.online = String(state.online);
    const focused = container.contains(document.activeElement) ? {
      step: document.activeElement.dataset.step,
      time: document.activeElement.dataset.frameTime,
      chart: document.activeElement.dataset.chart
    } : null;
    const active = container.querySelector(".radar-health-chart");
    const scroll = active?.scrollLeft;
    const health = makeRadarHealth(state);
    if (active) container.firstElementChild.replaceWith(health);
    else container.append(health, groups);
    const counts = [
      state.minutes + " min", stats.active + " active", stats.radar.successes + " loaded",
      stats.satellite.successes + " loaded", stored ? size(stored.bytes + stats.historyBytes) : "—",
      String(events.reduce((sum, event) => sum + event.count, 0))
    ];
    report(state, stats, stored).forEach(([title, rows], index) => {
      const group = groups.children[index] ?? addGroup(title, index);
      group.querySelector("summary span").textContent = counts[index];
      const list = document.createElement("dl");
      for (const [label, value] of rows) {
        const term = document.createElement("dt");
        term.textContent = label;
        const detail = document.createElement("dd");
        detail.textContent = value;
        list.append(term, detail);
      }
      group.querySelector("dl").replaceWith(list);
    });
    const next = container.querySelector(".radar-health-chart");
    next.scrollLeft = scroll ?? next.scrollWidth;
    if (focused?.step) container.querySelector('[data-step="' + focused.step + '"]')?.focus({ preventScroll: true });
    if (focused?.time) container.querySelector(`[data-frame-time="${focused.time}"][data-chart="${focused.chart}"]`)?.focus({ preventScroll: true });
  }

  function makeRadarHealth(state) {
    const section = document.createElement("section");
    section.className = "radar-health";
    section.setAttribute("aria-labelledby", "radar-health-title");
    const title = document.createElement("h3");
    title.id = "radar-health-title";
    title.textContent = "Radar Health";
    const sub = document.createElement("p");
    sub.className = "radar-health-subtitle";
    sub.textContent = "NEXRAD Base Reflectivity · 5 min scans";
    const health = radarHealth(state.end, state.minutes);
    const summary = document.createElement("div");
    summary.className = "radar-health-summary";
    summary.setAttribute("aria-label", health.measured ? "Measured active window summary" : "No frame measurements in this session");
    const metric = (label, value) => {
      const block = document.createElement("div");
      const name = document.createElement("span"); name.textContent = label;
      const number = document.createElement("strong"); number.textContent = value;
      block.append(name, number); summary.append(block);
    };
    metric("Coverage", health.coverage === null ? "—" : `${health.coverage}%`);
    metric("Ready / Gaps", health.measured ? `${health.ready} / ${health.gaps}` : "— / —");
    metric("Avg Load", health.averageMs === null ? "—" : `${(health.averageMs / 1000).toFixed(2)} s`);
    const windowLabel = document.createElement("h4"); windowLabel.textContent = `${state.historical ? "Selected" : "Active"} Window · ${state.minutes || 30} min`;
    const chart = makeFrameChart(health.window, health.selected?.time, "Active radar window", false, "active");
    const historyLabel = document.createElement("h4"); historyLabel.textContent = "Scan History · 6 hours";
    const history = makeFrameChart(health.history, health.selected?.time, "Six hour radar scan history", true, "history");
    const detail = document.createElement("p");
    detail.className = "radar-health-detail";
    if (health.selected) {
      const selectedTime = health.selected.time;
      const stateLabel = health.selected.state === "unknown" ? "No measurement" : health.selected.state[0].toUpperCase() + health.selected.state.slice(1);
      const stamp = document.createElement("strong");
      stamp.textContent = localTime(selectedTime);
      detail.append(stamp, stateLabel + (Number.isFinite(health.selected.ms) ? ` · ${(health.selected.ms / 1000).toFixed(2)} s` : ""));
    } else detail.textContent = "No radar time window available.";
    const legend = document.createElement("p");
    legend.className = "radar-health-legend";
    for (const [key, label] of Object.entries({ ready: "Ready", loading: "Loading", gap: "Gap", unknown: "Unmeasured" })) {
      const item = document.createElement("span");
      item.className = "is-" + key;
      item.textContent = label;
      legend.append(item);
    }
    const pager = document.createElement("div");
    pager.className = "slice-pager";
    for (const step of [-1, 1]) {
      const control = document.createElement("button");
      control.type = "button";
      control.dataset.step = String(step);
      control.setAttribute("aria-label", step < 0 ? "Earlier scan" : "Later scan");
      const index = health.history.indexOf(health.selected);
      const target = health.history[index + step];
      control.disabled = !target;
      control.onclick = () => {
        selectedFrameSlot = target.time;
        draw();
        const controls = el("diagnostic-cards");
        const next = controls.querySelector('[data-step="' + step + '"]');
        (next.disabled ? controls.querySelector(".slice-pager button:enabled") : next)?.focus();
      };
      if (step === 1) pager.append(detail);
      pager.append(control);
    }
    section.append(title, sub, summary, windowLabel, chart, historyLabel, history, legend, pager);
    return section;
  }

  function makeFrameChart(items, selected, label, compact = false, chartId = "active") {
    const chart = document.createElement("div");
    chart.className = `radar-health-chart${compact ? " is-history" : ""}`;
    chart.style.setProperty("--slice-count", String(Math.max(items.length, 1)));
    chart.setAttribute("role", "group"); chart.setAttribute("aria-label", label);
    const selectedIndex = items.findIndex(item => item.time === selected);
    for (const [index, item] of items.entries()) {
      const button = document.createElement("button");
      button.type = "button"; button.className = `radar-slice is-${item.state}`;
      button.dataset.frameTime = String(item.time); button.dataset.chart = chartId;
      const caption = `${localTime(item.time)}, ${item.state === "unknown" ? "no measurement" : item.state}`;
      button.setAttribute("aria-label", caption);
      if (selected === item.time) { button.setAttribute("aria-pressed", "true"); button.classList.add("is-selected"); }
      button.tabIndex = index === Math.max(0, selectedIndex) ? 0 : -1;
      button.title = caption;
      button.addEventListener("click", () => { selectedFrameSlot = item.time; draw(); });
      button.addEventListener("keydown", event => {
        const delta = event.key === "ArrowRight" || event.key === "ArrowDown" ? 1 :
          event.key === "ArrowLeft" || event.key === "ArrowUp" ? -1 : 0;
        if (!delta) return;
        event.preventDefault();
        const next = items[(index + delta + items.length) % items.length];
        selectedFrameSlot = next.time;
        draw();
        el("diagnostic-cards").querySelector(`[data-frame-time="${next.time}"][data-chart="${chartId}"]`)?.focus();
      });
      chart.append(button);
    }
    return chart;
  }

  el("status").onclick = async () => {
    stored = null;
    el("diagnostic-note").textContent = "";
    draw();
    sheet.showModal();
    sheet.scrollTop = 0;
    timer = setInterval(draw, 2000);
    try {
      const regions = await listRegions();
      stored = { count: regions.length, bytes: regions.reduce((sum, r) => sum + r.bytes, 0) };
      draw();
    } catch { /* Storage is shown as unavailable. */ }
  };
  sheet.onclose = () => clearInterval(timer);
  function feedback(message) {
    const note = el("diagnostic-note");
    note.textContent = message;
    if (sheet.open) note.scrollIntoView({ block: "nearest" });
  }
  el("clear-radar").onclick = () => {
    clearHistory();
    draw();
    feedback("Radar history cleared. Saved maps are unchanged.");
  };
  el("clear-events").onclick = () => {
    events.length = 0;
    draw();
    feedback("Events dismissed.");
  };
  el("copy-diagnostics").onclick = async () => {
    try {
      await navigator.clipboard.writeText(text());
      feedback("Diagnostics copied.");
    } catch {
      feedback("Clipboard unavailable. Download the report instead.");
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
