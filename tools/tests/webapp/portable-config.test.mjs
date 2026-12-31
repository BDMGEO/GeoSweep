import assert from "node:assert/strict";
import test from "node:test";
import { decodeSettings, encodeSettings } from "../../../site/app/portable-config.js";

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
