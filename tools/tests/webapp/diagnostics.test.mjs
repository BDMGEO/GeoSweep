import test from "node:test";
import assert from "node:assert/strict";
import { recordEvent, report } from "../../../site/app/diagnostics.js";
import { tileStats } from "../../../site/app/tiles.js";

test("diagnostics include aggregates without serializing untrusted text or extra fields", () => {
  const secret = "https://example.invalid/path?key=private";
  const stats = tileStats();
  stats.radar.lastStatus = secret;
  stats.satellite.url = secret;
  const state = { active: true, minutes: 30, online: true, coords: [40.12345, -100.12345] };
  recordEvent(secret);
  recordEvent("scan");
  recordEvent("scan");
  const summary = JSON.stringify(report(state, stats, { count: 2, bytes: 1048576, name: secret }));
  assert.doesNotMatch(summary, /example|private|12345/);
  assert.match(summary, /1\.00 MiB/);
  assert.match(summary, /Radar timestamp unavailable × 2/);
  assert.match(summary, /Device clock estimate/);
});

test("the report distinguishes a saved map from an active satellite feed", () => {
  const state = { active: true, satellite: true, saved: true };
  assert.equal(report(state, tileStats())[0][1][0][1], "Offline map");
  state.saved = false;
  assert.equal(report(state, tileStats())[0][1][0][1], "GOES-East");
});
