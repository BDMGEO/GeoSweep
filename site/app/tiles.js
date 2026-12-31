import { radarNow } from "./radar.js";
import { layers } from "./catalog.js";
const IEM_WMS_ENDPOINT = "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi";
const WEB_MERCATOR_HALF_WORLD = 20037508.342789244;
const RADAR_CADENCE_MS = 5 * 60 * 1000;
const RADAR_ARCHIVE_START_MS = Date.UTC(2012, 0, 1);
const MAX_CONCURRENT = 4;
const STARTS_PER_SECOND = 4;
const START_WINDOW_MS = 1000;
const DEFAULT_429_COOLDOWN_MS = 30_000;

let active = 0;
let cooldownUntil = 0;
const layerStats = {
  radar: { requests: 0, successes: 0, failures: 0, aborts: 0, hits: 0, bytes: 0, lastStatus: null, durationMs: 0 },
  satellite: { requests: 0, successes: 0, failures: 0, aborts: 0, hits: 0, bytes: 0, lastStatus: null, durationMs: 0 }
};
const starts = [];
const queue = [];
let pumpTimer;

function abortError() {
  return new DOMException("The operation was aborted", "AbortError");
}

function parseTileUrl(value) {
  let parsed;
  try {
    parsed = new URL(value);
  } catch {
    throw new TypeError("Invalid IEM tile URL");
  }
  const satellite = parsed.protocol === "goes:";
  if ((!satellite && parsed.protocol !== "iem:") || parsed.username || parsed.password || parsed.search || parsed.hash || parsed.port) {
    throw new TypeError("Expected an IEM tile URL");
  }
  const frameMatch = !satellite && parsed.hostname === "frame" && /^\/(\d+)\/(\d+)\/(\d+)\/(\d+)\.png$/.exec(parsed.pathname);
  if (frameMatch) {
    const timestamp = Number(frameMatch[1]);
    const z = Number(frameMatch[2]);
    const x = Number(frameMatch[3]);
    const y = Number(frameMatch[4]);
    if (![timestamp, z, x, y].every(Number.isSafeInteger)) throw new RangeError("IEM frame URL contains unsafe integers");
    if (timestamp < RADAR_ARCHIVE_START_MS || timestamp % RADAR_CADENCE_MS !== 0 || timestamp > radarNow()) {
      throw new RangeError("IEM frame timestamp must be a five-minute UTC frame since 2012 and not in the future");
    }
    if (z > 30 || x >= 2 ** z || y >= 2 ** z) throw new RangeError("IEM tile coordinates are outside the XYZ matrix");
    const span = (2 * WEB_MERCATOR_HALF_WORLD) / (2 ** z);
    const minX = -WEB_MERCATOR_HALF_WORLD + x * span;
    const maxX = minX + span;
    const maxY = WEB_MERCATOR_HALF_WORLD - y * span;
    const minY = maxY - span;
    const request = new URL(IEM_WMS_ENDPOINT);
    for (const [key, value] of Object.entries({
      SERVICE: "WMS", VERSION: "1.1.1", REQUEST: "GetMap", FORMAT: "image/png",
      TRANSPARENT: "true", LAYERS: "nexrad-n0q-wmst", SRS: "EPSG:3857",
      BBOX: `${minX},${minY},${maxX},${maxY}`, WIDTH: "256", HEIGHT: "256",
      TIME: new Date(timestamp).toISOString().replace(".000Z", "Z")
    })) request.searchParams.set(key, value);
    return request.toString();
  }
  const match = /^\/(\d+)\/(\d+)\.png$/.exec(parsed.pathname);
  if (!/^\d+$/.test(parsed.hostname) || !match) throw new TypeError("Expected iem://{z}/{x}/{y}.png or iem://frame/{epochMilliseconds}/{z}/{x}/{y}.png");
  const z = Number(parsed.hostname);
  const x = Number(match[1]);
  const y = Number(match[2]);
  if (![z, x, y].every(Number.isSafeInteger) || z > 30 || x >= 2 ** z || y >= 2 ** z) {
    throw new RangeError("IEM tile coordinates are outside the XYZ matrix");
  }
  return layers[satellite ? 1 : 0].template.replace("{z}", z).replace("{x}", x).replace("{y}", y);
}

async function readImage(response) {
  const contentType = response.headers.get("content-type")?.split(";", 1)[0].trim().toLowerCase();
  if (contentType !== "image/png") throw new Error("IEM tile response was not a PNG image");
  const data = await response.arrayBuffer();
  const bytes = new Uint8Array(data);
  const pngSignature = [137, 80, 78, 71, 13, 10, 26, 10];
  if (bytes.length < 8 || !pngSignature.every((byte, index) => bytes[index] === byte)) {
    throw new Error("IEM tile response did not contain a PNG image");
  }
  return data;
}

function schedulePump(delay) {
  if (pumpTimer !== undefined) clearTimeout(pumpTimer);
  pumpTimer = setTimeout(() => {
    pumpTimer = undefined;
    pump();
  }, Math.max(0, delay));
}

function pump() {
  const now = Date.now();
  while (starts.length && now - starts[0] >= START_WINDOW_MS) starts.shift();
  while (queue.length && active < MAX_CONCURRENT && starts.length < STARTS_PER_SECOND && now >= cooldownUntil) {
    const item = queue.shift();
    item.signal?.removeEventListener("abort", item.onAbort);
    if (item.signal?.aborted) {
      item.reject(abortError());
      continue;
    }
    active++;
    starts.push(now);
    item.resolve(() => {
      active--;
      pump();
    });
  }
  if (queue.length && active < MAX_CONCURRENT) {
    const startWait = starts.length >= STARTS_PER_SECOND ? START_WINDOW_MS - (now - starts[0]) : 0;
    schedulePump(Math.max(startWait, cooldownUntil - now, 0));
  }
}

function acquire(signal) {
  if (signal?.aborted) return Promise.reject(abortError());
  return new Promise((resolve, reject) => {
    const item = { signal, resolve, reject };
    item.onAbort = () => {
      const index = queue.indexOf(item);
      if (index !== -1) queue.splice(index, 1);
      reject(abortError());
      pump();
    };
    signal?.addEventListener("abort", item.onAbort, { once: true });
    queue.push(item);
    pump();
  });
}

function cooldownFrom(response) {
  const retryAfter = response.headers.get("retry-after");
  const seconds = retryAfter?.trim() ? Number(retryAfter) : NaN;
  const retryDate = retryAfter?.trim() ? Date.parse(retryAfter) : NaN;
  const delay = Number.isFinite(seconds) && seconds >= 0
    ? seconds * 1000
    : Number.isFinite(retryDate) ? Math.max(0, retryDate - Date.now()) : DEFAULT_429_COOLDOWN_MS;
  cooldownUntil = Math.max(cooldownUntil, Date.now() + delay);
}

// Reuse only timestamped imagery during this tab's playback session.
// MapLibre may transfer (detach) a returned buffer, so retain a separate copy.
const history = new Map();
const MAX_BYTES = 24 * 1024 * 1024;
const MAX_TILES = 2048;
let historyBytes = 0;

export function clearHistory() {
  history.clear();
  historyBytes = 0;
}

export function tileStats() {
  const snapshot = stats => ({
    requests: stats.requests,
    successes: stats.successes,
    failures: stats.failures,
    aborts: stats.aborts,
    hits: stats.hits,
    bytes: stats.bytes,
    lastStatus: stats.lastStatus,
    meanMs: stats.successes ? stats.durationMs / stats.successes : null
  });
  return {
    active,
    queued: queue.length,
    cooldownUntil,
    historyBytes,
    historyTiles: history.size,
    radar: snapshot(layerStats.radar),
    satellite: snapshot(layerStats.satellite)
  };
}

function remember(key, data) {
  if (data.byteLength > MAX_BYTES || history.has(key)) return;
  while (history.size >= MAX_TILES || historyBytes + data.byteLength > MAX_BYTES) {
    const oldest = history.keys().next().value;
    historyBytes -= history.get(oldest).byteLength;
    history.delete(oldest);
  }
  history.set(key, data.slice(0));
  historyBytes += data.byteLength;
}

export async function radarTile({ url }, abortController) {
  const requestUrl = parseTileUrl(url);
  const stats = url.startsWith("goes:") ? layerStats.satellite : layerStats.radar;
  const signal = abortController?.signal;
  if (signal?.aborted) {
    stats.aborts++;
    throw abortError();
  }
  const historical = url.startsWith("iem://frame/");
  if (historical && history.has(url)) {
    stats.hits++;
    const saved = history.get(url);
    history.delete(url);
    history.set(url, saved);
    return { data: saved.slice(0) };
  }
  let release;
  try {
    release = await acquire(signal);
  } catch (error) {
    if (error?.name === "AbortError") stats.aborts++;
    throw error;
  }
  const timeout = setTimeout(() => abortController?.abort(), 15000);
  const startedAt = Date.now();
  stats.requests++;
  try {
    const response = await fetch(requestUrl, {
      cache: "no-store",
      credentials: "omit",
      signal
    });
    stats.lastStatus = response.status;
    if (response.status === 429) cooldownFrom(response);
    if (!response.ok) throw new Error(`IEM tile request failed (${response.status})`);
    const data = await readImage(response);
    stats.successes++;
    stats.bytes += data.byteLength;
    stats.durationMs += Date.now() - startedAt;
    if (historical && !/no-store|private/i.test(response.headers.get("cache-control") ?? "")) {
      remember(url, data);
    }
    return { data };
  } catch (error) {
    if (error?.name === "AbortError") stats.aborts++;
    else stats.failures++;
    throw error;
  } finally {
    clearTimeout(timeout);
    release();
  }
}
