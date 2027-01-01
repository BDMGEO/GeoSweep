import { planRegion } from "./region-plan.js";
import { createRegion, listRegions, readTile, saveTile } from "./region-store.js";
import { boundedJson } from "./bounded-json.js";

const origin = "https://tiles.openfreemap.org";
const headroom = 150 * 1024 * 1024;
const requestOptions = { credentials: "omit", cache: "no-store", redirect: "error" };

export function viewport(map) {
  const box = map.getBounds();
  const wrap = x => ((x + 180) % 360 + 360) % 360 - 180;
  const world = box.getEast() - box.getWest() >= 360;
  const center = map.getCenter().wrap();
  return {
    bounds: [world ? -180 : wrap(box.getWest()), box.getSouth(),
      world ? 180 : wrap(box.getEast()), box.getNorth()],
    center: [center.lng, center.lat], zoom: map.getZoom()
  };
}

export function outline([west, south, east, north]) {
  const spans = west > east ? [[west, 180], [-180, east]] : [[west, east]];
  return {
    type: "MultiPolygon",
    coordinates: spans.filter(([left, right]) => left < right).map(([left, right]) => [[
      [left, south], [right, south], [right, north], [left, north], [left, south]
    ]])
  };
}

export async function estimate(region) {
  const regions = await listRegions();
  const storage = await navigator.storage.estimate();
  const others = regions.filter(r => r.id !== region.id).map(r => ({
    count: r.count,
    bytes: r.saved === r.count ? r.bytes : Math.max(r.estimatedBytes, r.bytes)
  }));
  // A resumed region already accounts for some of the origin's usage.
  storage.usage = Math.max(0, storage.usage - (region.bytes || 0));
  return planRegion(region.bounds, region.minZoom, region.maxZoom, others, storage);
}

export function tileUrl(template, key) {
  if (typeof template !== "string" ||
      !/^https:\/\/tiles\.openfreemap\.org\/planet\/[A-Za-z0-9_-]+\/\{z\}\/\{x\}\/\{y\}\.pbf$/.test(template) ||
      !/^\d+\/\d+\/\d+$/.test(key)) throw new Error("Unsupported OpenFreeMap source.");
  return template.replace("{z}/{x}/{y}", key);
}

async function fetchResource(url, signal) {
  const timeout = AbortSignal.timeout(20000);
  const response = await fetch(url, { ...requestOptions, signal: AbortSignal.any([signal, timeout]) });
  if (!response.ok || /no-store|private/i.test(response.headers.get("cache-control") || "")) {
    throw new Error("Map provider declined the download (" + response.status + ").");
  }
  return response;
}

async function fetchTile(url, signal) {
  const response = await fetchResource(url, signal);
  const type = response.headers.get("content-type") || "";
  if (response.status !== 204 && !/protobuf|vector-tile|octet-stream/i.test(type)) {
    throw new Error("Expected a vector tile from OpenFreeMap.");
  }
  if (response.status === 204) return new ArrayBuffer(0);
  const reader = response.body.getReader();
  const parts = [];
  let size = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > 8 * 1024 * 1024) {
        await reader.cancel();
        throw new Error("Tile exceeds the size limit.");
      }
      parts.push(value);
    }
  } finally { reader.releaseLock(); }
  return new Blob(parts).arrayBuffer();
}

// Store a versioned template with each region. A resumed download must not
// silently mix data from different weekly planet snapshots.
export async function download(region, signal, progress) {
  const { tiles, bytes } = await estimate(region);
  if (!region.id) {
    const response = await fetchResource(origin + "/planet", signal);
    const source = await boundedJson(response);
    const template = source.tiles?.[0];
    tileUrl(template, tiles[0]);
    signal.throwIfAborted();
    region = await createRegion({
      ...region, id: crypto.randomUUID(), template, count: tiles.length, estimatedBytes: bytes
    });
  }
  if (tiles.length !== region.count) throw new Error("Region changed. Create a new download.");
  progress(region);
  const resuming = region.saved > 0;
  let available = 0;
  let fetched = 0;
  for (const key of tiles) {
    signal.throwIfAborted();
    if (resuming && await readTile(region.id, key) !== undefined) continue;
    if (fetched % 10 === 0) {
      const { quota, usage } = await navigator.storage.estimate();
      available = quota - usage - headroom;
    }
    const data = await fetchTile(tileUrl(region.template, key), signal);
    signal.throwIfAborted();
    if (!(available >= data.byteLength)) throw new Error("Keep at least 150 MiB of storage free.");
    available -= data.byteLength;
    region = await saveTile(region.id, key, data);
    progress(region);
    fetched++;
  }
}

export async function offlineTile({ url }, controller) {
  const match = /^geosweep-offline:\/\/([a-f0-9-]{36})\/(\d+\/\d+\/\d+)\.pbf$/.exec(url);
  if (!match) throw new Error("Invalid offline tile.");
  const data = await readTile(match[1], match[2]);
  controller.signal.throwIfAborted();
  // Outside the saved viewport, return an empty vector tile and never go online.
  return { data: data ?? new ArrayBuffer(0) };
}

// A sprite-free OpenMapTiles style. MapLibre renders labels with local fonts.
export function regionStyle(region, day) {
  const color = (light, dark) => day ? light : dark;
  const line = (source, paint, extra = {}) => ({
    id: source, source: "saved", "source-layer": source, type: "line", paint, ...extra
  });
  const fill = (source, value) => ({
    id: source, source: "saved", "source-layer": source, type: "fill", paint: { "fill-color": value }
  });
  const water = color("#9acfe9", "#0b324e");
  return {
    version: 8,
    sources: { saved: {
      type: "vector", minzoom: region.minZoom, maxzoom: region.maxZoom,
      tiles: ["geosweep-offline://" + region.id + "/{z}/{x}/{y}.pbf"]
    } },
    layers: [
      { id: "land", type: "background", paint: { "background-color": color("#f1eee7", "#141e2c") } },
      fill("landcover", color("#d9e6cd", "#20352e")),
      fill("park", color("#c2dfc0", "#214538")),
      fill("water", water),
      line("waterway", { "line-color": water, "line-width": 1.4 }),
      fill("building", color("#d6d1c8", "#304054")),
      line("transportation", {
        "line-color": ["match", ["get", "class"], ["motorway", "trunk", "primary"],
          color("#d79d40", "#e6ac54"), color("#a2a5ac", "#62788d")],
        "line-width": ["interpolate", ["linear"], ["zoom"], 4, 0.6, 14, 2.2]
      }),
      line("boundary", { "line-color": color("#736884", "#9a9cb8"), "line-dasharray": [4, 3] }),
      { id: "places", source: "saved", "source-layer": "place", type: "symbol",
        layout: {
          "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
          "text-font": ["Inter", "Roboto"], "text-size": 13, "text-padding": 5,
          "text-allow-overlap": false, "text-ignore-placement": false
        },
        paint: { "text-color": color("#182335", "#f8fafc"), "text-halo-color": color("#fff", "#0f172a"), "text-halo-width": 1.5 }
      }
    ]
  };
}
