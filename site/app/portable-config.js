import { layers } from "./catalog.js";

const invalid = () => { throw new Error("Invalid built-in layer settings."); };
const endpointInvalid = () => { throw new TypeError("Invalid portable endpoint."); };
const MAX_ENDPOINTS = 16;
const MAX_NAME_LENGTH = 128;
const MAX_URL_LENGTH = 2048;
function fields(value, expected) {
  if (!value || typeof value !== "object" || Array.isArray(value) ||
      Object.keys(value).length !== expected.length || !expected.every(k => Object.hasOwn(value, k))) invalid();
}

/** Validate and normalize a public OGC service endpoint for portable export. */
export function validateEndpoint(endpoint) {
  if (!endpoint || typeof endpoint !== "object" || Array.isArray(endpoint) ||
      Object.keys(endpoint).length !== 3 || !["name", "url", "collectionId"].every(k => Object.hasOwn(endpoint, k)) ||
      typeof endpoint.name !== "string" || typeof endpoint.url !== "string" || typeof endpoint.collectionId !== "string") endpointInvalid();
  if (Object.values(endpoint).some(field => /[\u0000-\u001f\u007f-\u009f]/u.test(field))) endpointInvalid();
  const name = endpoint.name.trim();
  const rawUrl = endpoint.url.trim();
  const collectionId = endpoint.collectionId.trim();
  if (!name || name.length > MAX_NAME_LENGTH || !/^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$/.test(collectionId) ||
      collectionId.includes("..")) endpointInvalid();
  // Check raw segments before URL normalization removes dot segments.
  const parsed = /^https:\/\/([a-z0-9.-]+)(?::\d+)?((?:\/[A-Za-z0-9_~-][A-Za-z0-9._~-]*)*)\/?$/i.exec(rawUrl);
  if (!parsed || rawUrl.length > MAX_URL_LENGTH || parsed[2].includes("..") ||
      parsed[2].split("/").some(segment => segment.toLowerCase() === "collections")) endpointInvalid();
  let url;
  try { url = new URL(rawUrl); } catch { endpointInvalid(); }
  const host = url.hostname.toLowerCase().replace(/\.$/, "");
  const reservedSuffix = /\.(?:localhost|local|internal|home\.arpa|test|example|invalid|onion|arpa)$/i;
  if (url.protocol !== "https:" || !host || url.username || url.password || url.search || url.hash ||
      !host.includes(".") || /^[0-9.]+$/.test(host) || host.includes(":") || reservedSuffix.test(host) ||
      host.split(".").some(label => !label || label.length > 63 || label.startsWith("-") || label.endsWith("-"))) endpointInvalid();
  return { name, url: url.toString().replace(/\/$/, ""), collectionId };
}

// Serialize only known presets and sanitized public endpoints.
export function encodeSettings(active, opacity, metric, endpoints = []) {
  if (!Array.isArray(endpoints) || endpoints.length > MAX_ENDPOINTS) endpointInvalid();
  const cleanEndpoints = endpoints.map(validateEndpoint);
  const json = JSON.stringify({
    schemaVersion: 1, endpoints: cleanEndpoints,
    layerPresets: layers.map(({ title }, i) => ({
      name: title, enabled: active === i, opacity: opacity[i]
    })),
    unitPreference: metric ? "METRIC" : "IMPERIAL"
  }, null, 2);
  decodeSettings(json);
  return json;
}

export function decodeSettings(json) {
  if (typeof json !== "string" || new TextEncoder().encode(json).length > 65536) invalid();
  const config = JSON.parse(json);
  fields(config, ["schemaVersion", "endpoints", "layerPresets", "unitPreference"]);
  if (config.schemaVersion !== 1 || !Array.isArray(config.endpoints) || config.endpoints.length > MAX_ENDPOINTS ||
      !["METRIC", "IMPERIAL"].includes(config.unitPreference) ||
      !Array.isArray(config.layerPresets) || config.layerPresets.length !== layers.length) invalid();
  const opacity = [];
  let active = -1;
  for (const preset of config.layerPresets) {
    fields(preset, ["name", "enabled", "opacity"]);
    const i = layers.findIndex(layer => layer.title === preset.name);
    if (i < 0 || opacity[i] !== undefined || typeof preset.enabled !== "boolean" ||
        !Number.isFinite(preset.opacity) || preset.opacity < 0 || preset.opacity > 1) invalid();
    if (preset.enabled) {
      if (active !== -1) invalid();
      active = i;
    }
    opacity[i] = preset.opacity;
  }
  const endpoints = config.endpoints.map(validateEndpoint);
  return {
    active, opacity, metric: config.unitPreference === "METRIC",
    ...(endpoints.length ? { endpoints } : {})
  };
}
