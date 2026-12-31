import assert from "node:assert/strict";
import test from "node:test";
import { decodeSettings, encodeSettings, validateEndpoint } from "../../../site/app/portable-config.js";

test("built-in settings round trip independently of preset order", () => {
  for (const active of [-1, 0, 1]) {
    const config = JSON.parse(encodeSettings(active, [0, 0.53], true));
    assert.deepEqual(config.endpoints, []);
    config.layerPresets.reverse();
    assert.deepEqual(decodeSettings(JSON.stringify(config)), { active, opacity: [0, 0.53], metric: true });
  }
});

test("rejects ambiguous or unsupported settings before applying any fields", () => {
  const valid = encodeSettings(0, [0.72, 0.55], false);
  for (const mutate of [
    x => x.schemaVersion++,
    x => x.endpoints.push({ url: "https://example.org/" }),
    x => x.layerPresets[1].enabled = true,
    x => x.layerPresets[0].opacity = 1.2,
    x => x.layerPresets[0].enabled = "true",
    x => x.layerPresets[0].name = x.layerPresets[1].name,
    x => x.layerPresets[0].token = "unexpected",
    x => x.unitPreference = "unknown",
    x => x.extra = 1
  ]) {
    const config = JSON.parse(valid);
    mutate(config);
    assert.throws(() => decodeSettings(JSON.stringify(config)));
  }
  assert.throws(() => decodeSettings(valid.padEnd(65537)));
});

test("endpoint settings round trip sanitized Android schema v1 endpoints", () => {
  const endpoint = { name: "  Weather  ", url: "https://ogc.example.org/v1", collectionId: "weather:surface" };
  assert.deepEqual(validateEndpoint(endpoint), {
    name: "Weather", url: "https://ogc.example.org/v1", collectionId: "weather:surface"
  });
  const decoded = decodeSettings(encodeSettings(1, [0.72, 0.55], false, [endpoint]));
  assert.deepEqual(decoded, {
    active: 1, opacity: [0.72, 0.55], metric: false,
    endpoints: [{ name: "Weather", url: "https://ogc.example.org/v1", collectionId: "weather:surface" }]
  });
  assert.equal(Object.hasOwn(decodeSettings(encodeSettings(0, [0.72, 0.55], true)), "endpoints"), false);
  assert.throws(() => encodeSettings(0, [0.72, 0.55], true, Array(17).fill(endpoint)));
});

test("rejects unsafe, private, malformed, and credential-bearing endpoints", () => {
  for (const endpoint of [
    { name: "x", url: "http://ogc.example.org", collectionId: "surface" },
    { name: "x", url: "https://user:pass@ogc.example.org", collectionId: "surface" },
    { name: "x", url: "https://ogc.example.org?token=x", collectionId: "surface" },
    { name: "x", url: "https://127.0.0.1/v1", collectionId: "surface" },
    { name: "x", url: "https://[::1]/v1", collectionId: "surface" },
    { name: "x", url: "https://printer.local/v1", collectionId: "surface" },
    { name: "x", url: "https://ogc.example.test/v1", collectionId: "surface" },
    { name: "x", url: "https://ogc.example.org/collections", collectionId: "surface" },
    { name: "x", url: "https://ogc.example.org/%2e%2e/private", collectionId: "surface" },
    { name: "x", url: "https://ogc.example.org/v1", collectionId: "../secret" },
    { name: "x\n", url: "https://ogc.example.org/v1", collectionId: "surface" },
    { name: "x", url: "https://ogc.example.org/v1", collectionId: "surface/a" }
  ]) assert.throws(() => validateEndpoint(endpoint));
});

test("rejects non-endpoint JSON fields and endpoint collections over the limit", () => {
  const config = JSON.parse(encodeSettings(0, [0.72, 0.55], true));
  config.endpoints = Array(17).fill({ name: "x", url: "https://ogc.example.org/", collectionId: "surface" });
  assert.throws(() => decodeSettings(JSON.stringify(config)));
  config.endpoints = [{ name: "x", url: "https://ogc.example.org/", collectionId: "surface", token: "nope" }];
  assert.throws(() => decodeSettings(JSON.stringify(config)));
});
