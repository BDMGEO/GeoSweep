import test from "node:test";
import assert from "node:assert/strict";
import { recordEvent, recordFrame, radarHealth, report } from "../../../site/app/diagnostics.js";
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

test("radar health rounds frame times, computes window coverage, and keeps a 72-slot session history", () => {
  const end = Date.UTC(2026, 11, 31, 23, 55);
  recordFrame(end - 1, "ready", 540);
  recordFrame(end - 5 * 60_000 + 10, "gap");
  recordFrame(end - 10 * 60_000, "loading");
  const health = radarHealth(end, 15);
  assert.equal(health.history.length, 72);
  assert.equal(health.window.length, 3);
  assert.equal(health.ready, 1);
  assert.equal(health.gaps, 1);
  assert.equal(health.coverage, 33);
  assert.equal(health.averageMs, 540);
  assert.equal(health.selected.state, "ready");
});

test("coverage uses the full selected window, including unobserved slices", () => {
  const end = Date.UTC(2027, 0, 3, 0, 5);
  recordFrame(end, "ready", 500);
  const health = radarHealth(end, 30);
  assert.equal(health.window.length, 6);
  assert.equal(health.coverage, 17);
  assert.equal(health.ready, 1);
  assert.equal(health.gaps, 0);
});

test("cancelled radar loads are removed without creating a gap or a measurement", () => {
  const end = Date.UTC(2027, 0, 1, 0, 0);
  recordFrame(end, "loading");
  recordFrame(end, "cancelled");
  const health = radarHealth(end, 5);
  assert.equal(health.selected.state, "unknown");
  assert.equal(health.measured, 0);
  assert.equal(health.coverage, null);
  assert.equal(health.averageMs, null);
});

test("historical frames can displace a full live window", () => {
  const now = Date.UTC(2027, 1, 1);
  for (let i = 0; i < 72; i++) recordFrame(now - i * 300000, "ready", 10);
  const archive = Date.UTC(2018, 1, 1);
  recordFrame(archive, "ready", 42);
  assert.equal(radarHealth(archive, 30, now).selected.ms, 42);
  assert.equal(radarHealth(now, 30).selected.state, "unknown");
});
