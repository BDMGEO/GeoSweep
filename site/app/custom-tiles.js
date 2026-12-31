import { validateLayer } from "./catalog.js";
import { boundedBytes } from "./bounded-json.js";

const MAX_TILE_BYTES = 8 * 1024 * 1024;
const layersById = new Map();
const maps = new WeakMap();

function customUrl(layer) {
  return `customogc://${layer.id}/{z}/{y}/{x}`;
}

function tileRequest(url) {
  let parsed;
  try { parsed = new URL(url); } catch { throw new TypeError("Invalid custom tile URL"); }
  if (parsed.protocol !== "customogc:" || parsed.username || parsed.password || parsed.port || parsed.search || parsed.hash) {
    throw new TypeError("Invalid custom tile URL");
  }
  const match = /^\/(\d+)\/(\d+)\/(\d+)$/.exec(parsed.pathname);
  const z = Number(match?.[1]);
  const y = Number(match?.[2]);
  const x = Number(match?.[3]);
  if (!/^[a-z0-9][a-z0-9-]{0,63}$/.test(parsed.hostname) || !match || !Number.isSafeInteger(z) || !Number.isSafeInteger(x) || !Number.isSafeInteger(y) || z > 22 || x >= 2 ** z || y >= 2 ** z) {
    throw new RangeError("Custom tile coordinates are outside the WebMercatorQuad matrix");
  }
  return { id: parsed.hostname, z, y, x };
}

export async function customTile(params, controller) {
  const { id, z, y, x } = tileRequest(params?.url);
  const layer = layersById.get(id);
  if (!layer) throw new Error("Custom tile layer is unavailable");
  const url = layer.template.replace("{z}", String(z)).replace("{y}", String(y)).replace("{x}", String(x));
  const response = await fetch(url, {
    signal: controller?.signal ?? controller,
    credentials: "omit",
    redirect: "error",
    cache: "no-store"
  });
  if (response.status !== 200) throw new Error("Custom tile request failed");
  const contentType = response.headers.get("content-type")?.split(";", 1)[0].trim().toLowerCase();
  const vector = layer.protocol === "OGC_API_TILES_VECTOR" || layer.vector === true;
  const accepted = vector ? ["application/vnd.mapbox-vector-tile", "application/x-protobuf", "application/octet-stream"] : ["image/png", "image/jpeg", "image/webp"];
  if (!accepted.includes(contentType)) throw new Error("Custom tile response has an unsupported media type");
  const bytes = await boundedBytes(response, MAX_TILE_BYTES);
  return { data: bytes.buffer };
}

export function showCustom(map, layer) {
  validateLayer(layer);
  const layerId = `custom-ogc-${layer.id}`;
  const sourceId = `${layerId}-source`;
  layersById.set(layer.id, layer);
  let state = maps.get(map);
  if (!state) { state = new Set(); maps.set(map, state); }
  if (map.getLayer(layerId)) map.removeLayer(layerId);
  if (map.getSource(sourceId)) map.removeSource(sourceId);
  map.addSource(sourceId, {
    type: layer.protocol === "OGC_API_TILES_VECTOR" || layer.vector === true ? "vector" : "raster",
    tiles: [customUrl(layer)],
    minzoom: 0,
    maxzoom: 22,
    ...(layer.protocol === "OGC_API_TILES_VECTOR" || layer.vector === true ? {} : { tileSize: 256 })
  });
  const vector = layer.protocol === "OGC_API_TILES_VECTOR" || layer.vector === true;
  const paint = vector
    ? layer.geometry === "line" ? { "line-color": "#1f78b4", "line-width": 2, "line-opacity": layer.opacity }
      : layer.geometry === "fill" ? { "fill-color": "#1f78b4", "fill-opacity": layer.opacity }
        : { "circle-color": "#1f78b4", "circle-radius": 3, "circle-opacity": layer.opacity }
    : { "raster-opacity": layer.opacity };
  map.addLayer({
    id: layerId,
    type: vector ? layer.geometry : "raster",
    source: sourceId,
    ...(vector ? { "source-layer": layer.sourceLayer } : {}),
    paint
  }, map.getLayer("rings-0") ? "rings-0" : undefined);
  state.add(layer.id);
  return layerId;
}

export function clearCustom(map) {
  const state = maps.get(map);
  if (!state) return;
  for (const id of state) {
    const layerId = `custom-ogc-${id}`;
    const sourceId = `${layerId}-source`;
    if (map.getLayer(layerId)) map.removeLayer(layerId);
    if (map.getSource(sourceId)) map.removeSource(sourceId);
    layersById.delete(id);
  }
  state.clear();
}

export function setCustomOpacity(map, opacity) {
  if (typeof opacity !== "number" || !Number.isFinite(opacity) || opacity < 0 || opacity > 1) throw new TypeError("Opacity must be between 0 and 1");
  for (const id of maps.get(map) ?? []) {
    const layerId = `custom-ogc-${id}`;
    if (!map.getLayer(layerId)) continue;
    const layer = layersById.get(id);
    const property = layer.protocol === "OGC_API_TILES_VECTOR" || layer.vector === true
      ? ({ line: "line-opacity", fill: "fill-opacity", circle: "circle-opacity" })[layer.geometry]
      : "raster-opacity";
    map.setPaintProperty(layerId, property, opacity);
  }
}
