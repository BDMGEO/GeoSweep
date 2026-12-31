import { boundedJson } from "./bounded-json.js";

export const layers = [
  {
    id: "iem-nexrad-n0q",
    title: "NEXRAD Base Reflectivity (Live & 6h)",
    opacity: 0.72,
    attribution: "NOAA / NWS • Iowa Environmental Mesonet (IEM)",
    template: "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"
  },
  {
    id: "iem-goes-east-ir",
    title: "GOES-East Band 13 Clean IR Cloud Imagery",
    opacity: 0.55,
    attribution: "NOAA GOES-East • Iowa Environmental Mesonet (IEM)",
    template: "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/goes_east_conus_ch13/{z}/{x}/{y}.png"
  }
];

// Validate syntax only. Requests are still restricted by the page CSP.
// Exclude literal addresses and single-label or reserved local names.
function isPrivateHost(hostname) {
  const host = hostname.toLowerCase().replace(/\.$/, "");
  return !host.includes(".") || host.includes(":") || /^[0-9.]+$/.test(host) ||
    /\.(?:localhost|local|internal|home\.arpa)$/.test(host);
}

/** Validate a custom OGC WebMercatorQuad tile layer. Returns true or throws TypeError. */
export function validateLayer(layer) {
  if (!layer || typeof layer !== "object" || Array.isArray(layer)) throw new TypeError("Layer must be an object");
  if (typeof layer.id !== "string" || !/^[a-z0-9][a-z0-9-]{0,63}$/.test(layer.id)) throw new TypeError("Invalid layer id");
  if (typeof layer.title !== "string" || !layer.title.trim()) throw new TypeError("Layer title is required");
  if (typeof layer.attribution !== "string" || !layer.attribution.trim()) throw new TypeError("Layer attribution is required");
  if (typeof layer.opacity !== "number" || !Number.isFinite(layer.opacity) || layer.opacity < 0 || layer.opacity > 1) throw new TypeError("Opacity must be between 0 and 1");
  if (layer.tileMatrixSet !== "WebMercatorQuad") throw new TypeError("Only WebMercatorQuad is supported");
  if (typeof layer.template !== "string" || !/^https:\/\/[^{}]+\/\{z\}\/\{y\}\/\{x\}(?:\.[a-z0-9]+)?$/.test(layer.template)) {
    throw new TypeError("Template must use the OGC {z}/{y}/{x} order");
  }
  let url;
  try { url = new URL(layer.template.replace("{z}/{y}/{x}", "0/0/0")); }
  catch { throw new TypeError("Invalid tile template URL"); }
  if (url.protocol !== "https:" || url.username || url.password || url.search || url.hash || isPrivateHost(url.hostname)) {
    throw new TypeError("Tile template must use a public HTTPS URL without credentials, query, or fragment");
  }
  if (layer.protocol === "OGC_API_TILES_VECTOR" || layer.vector === true) {
    if (typeof layer.sourceLayer !== "string" || !layer.sourceLayer.trim()) throw new TypeError("Vector layers need a sourceLayer");
    if (!["line", "fill", "circle"].includes(layer.geometry)) throw new TypeError("Vector geometry must be line, fill, or circle");
  }
  return true;
}

// The directory is reference-only. Never follow links supplied by collection metadata.
export async function discoverCollections(signal) {
  const response = await fetch("https://api.weather.gc.ca/collections?f=json", {
    signal, credentials: "omit", redirect: "error", cache: "no-store"
  });
  if (response.status !== 200) throw new Error("GeoMet index unavailable");
  const { collections } = await boundedJson(response);
  if (!Array.isArray(collections)) throw new Error("Invalid GeoMet index");
  return collections.filter(item => typeof item?.id === "string" &&
    /^[A-Za-z0-9_:-][A-Za-z0-9_.:-]{0,255}$/.test(item.id)).map(({ id, title }) => ({
    id,
    title: typeof title === "string" && title.trim() ? title.trim().slice(0, 240) : id,
    href: "https://api.weather.gc.ca/collections/" + encodeURIComponent(id) + "?f=json"
  }));
}
