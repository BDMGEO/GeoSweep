import { layers } from "./catalog.js";

const invalid = () => { throw new Error("Invalid built-in layer settings."); };
function fields(value, expected) {
  if (!value || typeof value !== "object" || Array.isArray(value) ||
      Object.keys(value).length !== expected.length || !expected.every(k => Object.hasOwn(value, k))) invalid();
}

// The web preview has no configurable service endpoints. Only export public
// preset names, opacities and units. Never serialize arbitrary imported objects.
export function encodeSettings(active, opacity, metric) {
  const json = JSON.stringify({
    schemaVersion: 1, endpoints: [],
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
  if (config.schemaVersion !== 1 || !Array.isArray(config.endpoints) || config.endpoints.length ||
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
  return { active, opacity, metric: config.unitPreference === "METRIC" };
}
