import assert from "node:assert/strict";
import test from "node:test";
import { radarStatus, scanLabel, scanTime, estimateOffset } from "../../../site/app/radar.js";
import { localTime } from "../../../site/app/local-time.js";

test("the pill reports only displayed imagery and separates playback from live freshness", () => {
  const lastScan = Date.UTC(2026, 4, 1, 12, 30);
  const ready = { current: { time: null }, lastScan };
  assert.equal(radarStatus({ lastScan, pending: {} }, lastScan).state, "");
  assert.equal(radarStatus(ready, lastScan).label, "LIVE " + localTime(lastScan));
  assert.equal(radarStatus(ready, lastScan + 600000).label, "STALE -10m");
  assert.equal(radarStatus({ ...ready, scanUnavailable: true }, lastScan).state, "stale");
  const playing = { ...ready, pending: {}, playing: true };
  assert.equal(radarStatus(playing, lastScan).state, "");
  assert.equal(radarStatus({ ...playing, current: { time: lastScan - 300000 } }, lastScan).label, "PLAY " + localTime(lastScan - 300000));
});

const endpoint = "https://iem.weather.im/data/gis/images/4326/USCOMP/n0q_0.json";

test("scanTime requests uncached public N0Q metadata and returns the published timestamp", async () => {
  const originalFetch = globalThis.fetch;
  const now = Date.now();
  const scan = Math.floor(now / 300_000) * 300_000;
  const controller = new AbortController();
  let requested;
  globalThis.fetch = async (...args) => {
    requested = args;
    return { ok: true, url: endpoint, json: async () => ({ meta: {
      site: "USCOMP", product: "N0Q", valid: new Date(scan).toISOString()
    } }) };
  };
  try {
    assert.equal(await scanTime(controller.signal), scan);
    assert.equal(requested[0], endpoint);
    assert.equal(requested[1].cache, "no-store");
    assert.equal(requested[1].credentials, "omit");
    assert.equal(requested[1].signal, controller.signal);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("scanTime rejects unsuccessful, redirected, wrong-product, future, and off-grid metadata", async () => {
  const originalFetch = globalThis.fetch;
  const valid = Math.floor(Date.now() / 300_000) * 300_000;
  try {
    for (const response of [
      { ok: false, url: endpoint, json: async () => ({}) },
      { ok: true, url: "https://other.example/", json: async () => ({}) },
      { ok: true, url: endpoint, json: async () => ({ meta: { site: "OTHER", product: "N0Q", valid: new Date(valid).toISOString() } }) },
      { ok: true, url: endpoint, json: async () => ({ meta: { site: "USCOMP", product: "N0Q", valid: new Date(Date.now() + 300_000).toISOString() } }) },
      { ok: true, url: endpoint, json: async () => ({ meta: { site: "USCOMP", product: "N0Q", valid: new Date(valid - 1).toISOString() } }) }
    ]) {
      globalThis.fetch = async () => response;
      await assert.rejects(scanTime(), Error);
    }
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("scanLabel uses local time and marks exactly ten minutes as stale without LIVE wording", () => {
  const scan = Date.UTC(2026, 11, 31, 23, 55);
  assert.equal(scanLabel(scan, scan + 9 * 60_000), "Scan " + localTime(scan));
  assert.equal(scanLabel(scan, scan + 10 * 60_000), "Scan " + localTime(scan) + " · STALE");
  assert.equal(scanLabel(scan, scan + 10 * 60_000).includes("LIVE"), false);
});

test("clock estimate uses midpoint and rejects stale, delayed or implausible probes", () => {
  const now = Date.UTC(2026, 0, 1);
  const header = new Date(now + 30000).toUTCString();
  assert.equal(estimateOffset(header, now, now + 200), 29900);
  assert.equal(estimateOffset(null, now, now), 0);
  assert.equal(estimateOffset(header, now, now + 6000), 0);
  assert.equal(estimateOffset(header, now - 86400000, now - 86400000), 0);
});
