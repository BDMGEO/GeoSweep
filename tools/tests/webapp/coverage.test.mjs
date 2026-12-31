import assert from "node:assert/strict";
import test from "node:test";
import { coveragePositionUrl, parseCoverageResults, queryCoverage } from "../../../site/app/coverage.js";

function response(body, status = 200) {
  const bytes = new TextEncoder().encode(JSON.stringify(body));
  return { status, ok: status >= 200 && status < 300, headers: new Headers(), body: new ReadableStream({ start(controller) { controller.enqueue(bytes); controller.close(); } }) };
}

test("builds CRS84 position request and rejects unsafe collection URLs", () => {
  const url = new URL(coveragePositionUrl("https://edr.example/api/collections/temp", -105.25, 40.1));
  assert.equal(url.pathname, "/api/collections/temp/position");
  assert.equal(url.searchParams.get("coords"), "POINT(-105.25000 40.10000)");
  assert.equal(url.searchParams.has("crs"), false);
  assert.equal(url.searchParams.get("f"), "json");
  for (const value of ["http://edr.example/collections/x", "https://u:p@edr.example/collections/x", "https://edr.example.evil/collections/x?x=1", "https://edr.example/collections/x/position"]) {
    assert.throws(() => coveragePositionUrl(value, 0, 0), TypeError);
  }
  assert.throws(() => coveragePositionUrl("https://edr.example/collections/x", 181, 0), TypeError);
});

test("maps Coverage ranges to values and units, including missing sentinels", () => {
  assert.deepEqual(parseCoverageResults({ type: "Coverage", parameters: {
    temperature: { label: { en: "Air temperature" }, unit: { symbol: { en: "degC" } } }, humidity: { label: "Humidity", unit: { label: "%" } }
  }, ranges: { temperature: { values: [12.5] }, humidity: { values: [-999] } } }), [
    { name: "Air temperature", value: 12.5, unit: "degC", coverage: 0 },
    { name: "Humidity", value: "--", unit: "%", coverage: 0 }
  ]);
  assert.deepEqual(parseCoverageResults({ type: "Coverage", ranges: { a: { values: [-9999] }, b: { values: ["NaN"] }, c: { values: [NaN] } } }).map(row => row.value), ["--", "--", "--"]);
});

test("flattens CoverageCollection and sends bounded JSON request with required headers", async t => {
  const request = t.mock.method(globalThis, "fetch", async (_url, options) => {
    assert.equal(options.credentials, "omit");
    assert.equal(options.redirect, "error");
    assert.equal(options.cache, "no-store");
    assert.match(options.headers.Accept, /application\/prs\.coverage\+json/);
    return response({ type: "CoverageCollection", parameters: { wind: { label: "Wind speed", unit: { symbol: "m/s" } } }, coverages: [
      { type: "Coverage", ranges: { wind: { values: [3.2] } } },
      { type: "Coverage", ranges: { rain: { values: ["NaN"] } } }
    ] });
  });
  assert.deepEqual(await queryCoverage("https://edr.example/collections/weather", 10, 20), [
    { name: "Wind speed", value: 3.2, unit: "m/s", coverage: 0 },
    { name: "rain", value: "--", unit: "", coverage: 1 }
  ]);
  assert.equal(request.mock.calls.length, 1);
});

test("fails closed on invalid response and oversized JSON", async t => {
  t.mock.method(globalThis, "fetch", async () => response({ type: "Feature" }));
  await assert.rejects(queryCoverage("https://edr.example/collections/weather", 0, 0), /unsupported document/);
  t.mock.method(globalThis, "fetch", async () => ({ status: 200, ok: true, headers: new Headers(), body: new ReadableStream({ start(controller) { controller.enqueue(new Uint8Array(512 * 1024 + 1)); controller.close(); } }) }));
  await assert.rejects(queryCoverage("https://edr.example/collections/weather", 0, 0), /too large/);
});
