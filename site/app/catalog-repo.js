import { boundedBytes } from "./bounded-json.js";
import { coveragePositionUrl } from "./coverage.js";
import { layers } from "./catalog.js";

// Pin the release public key here at deployment. Never accept keys from the feed.
const PUBLIC_KEY_HEX = "";

function label(value) {
  return typeof value === "string" && value.trim() && value.length <= 240 && !/[\x00-\x1f]/.test(value);
}

function adaptCatalog(data) {
  if (data?.schemaVersion !== 2 || !label(data.catalogVersion) ||
      !["basemaps", "layers", "edrEndpoints"].every(key =>
        Array.isArray(data[key]) && data[key].every(item => label(item?.attribution)))) {
    throw new Error("Invalid catalog");
  }
  // Only the two bundled renderers are supported. A feed cannot grant network access.
  const updates = layers.map((preset, index) => {
    const matches = data.layers.filter(item => item.id === preset.id);
    const item = matches[0];
    if (matches.length !== 1 || !label(item.title) ||
        item.tileUrlTemplate !== preset.template || item.protocol !== "XYZ_TEMPORAL" ||
        item.tileMatrixSet !== "WebMercatorQuad" || item.tileIndexOrder !== "ZXY" ||
        item.temporalCadenceMinutes !== [5, 10][index] || item.maxPlaybackHours !== 6 ||
        item.offlineCacheable !== false || !Number.isFinite(item.defaultOpacity) ||
        item.defaultOpacity < 0 || item.defaultOpacity > 1) throw new Error("Unsupported layer");
    return { ...preset, title: item.title, attribution: item.attribution, opacity: item.defaultOpacity };
  });
  const services = [];
  for (const endpoint of data.edrEndpoints) {
    if (endpoint.id === "noaa-nws-point-direct") continue;
    if (endpoint.crs !== "CRS84" || endpoint.format !== "json" || !label(endpoint.title)) continue;
    // Only offer collections on weather hosts already permitted by the app CSP.
    const url = new URL(endpoint.baseCollectionUrl);
    if (!["https://api.weather.gc.ca", "https://api.weather.gov"].includes(url.origin)) continue;
    coveragePositionUrl(url.href, 0, 0);
    services.push({ title: endpoint.title, url: url.href, attribution: endpoint.attribution });
    if (services.length === 20) break;
  }
  return { version: data.catalogVersion, layers: updates, services };
}

export async function loadCatalog(publicKey = PUBLIC_KEY_HEX) {
  const fallback = { version: null, layers, services: [] };
  if (!publicKey) return fallback;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 8000);
  try {
    if (!/^[0-9a-f]{64}$/i.test(publicKey)) throw new Error("Invalid key");
    const raw = Uint8Array.from(publicKey.match(/../g), hex => parseInt(hex, 16));
    const key = await crypto.subtle.importKey("raw", raw, "Ed25519", false, ["verify"]);
    async function read(path, limit) {
      // Let the HTTP cache revalidate stored ETags and merge 304 responses.
      const response = await fetch(path, {
        signal: controller.signal, cache: "no-cache", credentials: "omit", redirect: "error"
      });
      if (response.status !== 200) throw new Error("Catalog unavailable");
      return boundedBytes(response, limit);
    }
    const [bytes, signature] = await Promise.all([
      read("../catalog/v1.json"), read("../catalog/v1.json.sig", 4096)
    ]);
    const decoder = new TextDecoder("utf-8", { fatal: true, ignoreBOM: true });
    const encoded = decoder.decode(signature).trim();
    if (!/^[A-Za-z0-9+/]{86}==$/.test(encoded)) throw new Error("Invalid signature");
    const sig = Uint8Array.from(atob(encoded), ch => ch.charCodeAt(0));
    if (!await crypto.subtle.verify("Ed25519", key, sig, bytes)) throw new Error("Unverified catalog");
    return adaptCatalog(JSON.parse(decoder.decode(bytes)));
  } catch {
    return { ...fallback, unavailable: true };
  } finally {
    clearTimeout(timer);
    controller.abort();
  }
}
