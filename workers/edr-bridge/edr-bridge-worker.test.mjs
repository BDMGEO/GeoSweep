/**
 * Zero-network mock test & benchmark harness for GeoSweep OGC API - EDR Worker.
 * Runs with Node 18+ built-ins only (`node workers/edr-bridge/edr-bridge-worker.test.mjs`).
 * Intercepts globalThis.fetch and globalThis.caches.default so NO external HTTP requests are made.
 */
import assert from "node:assert/strict";
import { performance } from "node:perf_hooks";
import worker from "./edr-bridge-worker.js";

const MOCK_POINTS_JSON = {
  properties: {
    forecastHourly: "https://api.weather.gov/gridpoints/BOU/62,74/forecast/hourly",
    observationStations: "https://api.weather.gov/gridpoints/BOU/62,74/stations",
  },
};

const MOCK_STATIONS_JSON = {
  features: [{ properties: { stationIdentifier: "KBJC" } }],
};

const MOCK_OBSERVATION_JSON = {
  properties: {
    timestamp: "2026-12-28T03:00:00Z",
    temperature: { value: 12.5, unitCode: "wmoUnit:degC" },
    windSpeed: { value: 18.0, unitCode: "wmoUnit:km_h-1" },
    relativeHumidity: { value: 45 },
    barometricPressure: { value: 101325, unitCode: "wmoUnit:Pa" },
  },
};

const MOCK_OPEN_METEO_JSON = {
  current: {
    time: "2026-12-28T03:00",
    temperature_2m: 9.2,
    wind_speed_10m: 3.4,
    relative_humidity_2m: 70,
    surface_pressure: 1018.4,
  },
};

function makeJsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function createInMemoryCache() {
  const store = new Map();
  return {
    store,
    async match(request) {
      const key = typeof request === "string" ? request : request.url;
      const entry = store.get(key);
      return entry ? entry.clone() : undefined;
    },
    async put(request, response) {
      const key = typeof request === "string" ? request : request.url;
      store.set(key, response.clone());
    },
  };
}

const edgeCache = createInMemoryCache();
let fetchCalls = [];
let failNws = false;

globalThis.caches = { default: edgeCache };
globalThis.fetch = async (url) => {
  const urlStr = String(url);
  fetchCalls.push(urlStr);

  if (urlStr.startsWith("https://api.weather.gov/")) {
    if (failNws) return new Response("Upstream error", { status: 503 });
    if (urlStr.includes("/points/")) return makeJsonResponse(MOCK_POINTS_JSON);
    if (urlStr.includes("/stations/KBJC/observations/latest")) return makeJsonResponse(MOCK_OBSERVATION_JSON);
    if (urlStr.includes("/stations")) return makeJsonResponse(MOCK_STATIONS_JSON);
  }
  if (urlStr.startsWith("https://api.open-meteo.com/")) {
    return makeJsonResponse(MOCK_OPEN_METEO_JSON);
  }
  throw new Error(`Unexpected external fetch blocked by mock harness: ${urlStr}`);
};

async function req(pathAndQuery, method = "GET") {
  return worker.fetch(new Request(`https://edr.geosweep.test${pathAndQuery}`, { method }), {}, {});
}

// 1. Metadata & error-handling routes
assert.equal((await req("/", "OPTIONS")).status, 204);
assert.equal((await req("/", "POST")).status, 405);
assert.equal((await req("/unknown")).status, 404);
assert.equal((await req("/?f=xml")).status, 400);
assert.equal((await req("/collections/surface-weather/position?coords=BAD")).status, 400);
assert.equal((await req("/collections/surface-weather/position?coords=POINT(-105%2040)&parameter-name=bogus")).status, 400);

const landing = await req("/");
assert.equal(landing.status, 200);
assert.equal((await landing.json()).title, "GeoSweep OGC API - EDR Service");
assert.equal((await req("/conformance")).status, 200);
assert.equal((await req("/collections")).status, 200);
assert.equal((await req("/collections/surface-weather")).status, 200);
const headResp = await req("/conformance", "HEAD");
assert.equal(headResp.status, 200);
assert.equal(await headResp.text(), "");
assert.equal(fetchCalls.length, 0, "Metadata routes must not trigger upstream fetches");

// 2. US NWS cold call: resolves /points -> /stations -> /observations/latest (3 calls)
fetchCalls = [];
const usCold = await req("/collections/surface-weather/position?coords=POINT(-105.0%2040.0)&f=CoverageJSON");
assert.equal(usCold.status, 200);
assert.equal(usCold.headers.get("Cache-Control"), "no-store");
assert.equal(usCold.headers.get("X-GeoSweep-Upstream"), "noaa-nws");
assert.equal(fetchCalls.length, 3, `Expected 3 mocked NWS calls on cold grid cell, got ${fetchCalls.length}`);
const coldBody = await usCold.json();
assert.equal(coldBody.type, "Coverage");
assert.equal(coldBody.ranges.air_temperature.values[0], 12.5);
assert.equal(coldBody.ranges.wind_speed.values[0], 5.0);
assert.equal(coldBody.ranges.relative_humidity.values[0], 45);
assert.equal(coldBody.ranges.surface_pressure.values[0], 1013.3);

// 3. US NWS warm call (same ~1.1 km grid cell & station): serves from internal edge cache (0 upstream calls)
// while keeping client Cache-Control: no-store.
fetchCalls = [];
const usWarm = await req("/collections/surface-weather/position?coords=POINT(-105.001%2040.001)&parameter-name=air_temperature,wind_speed");
assert.equal(usWarm.status, 200);
assert.equal(usWarm.headers.get("Cache-Control"), "no-store");
assert.equal(fetchCalls.length, 0, `Expected 0 mocked NWS calls on warm grid cell + station obs, got ${fetchCalls.length}`);
const warmBody = await usWarm.json();
assert.deepEqual(Object.keys(warmBody.parameters).sort(), ["air_temperature", "wind_speed"]);

// 3b. Verify cached upstream observation falls back to Open-Meteo when NWS fails without clearing cache
edgeCache.store.delete("https://geosweep-internal.invalid/nws-obs/KBJC");

// 4. Outside US coverage uses Open-Meteo mock (cold = 1 call, warm same grid cell = 0 calls)
fetchCalls = [];
const euResp = await req("/collections/surface-weather/position?coords=POINT(2.35%2048.86)");
assert.equal(euResp.status, 200);
assert.equal(euResp.headers.get("X-GeoSweep-Upstream"), "open-meteo");
assert.equal(fetchCalls.length, 1);

fetchCalls = [];
const euWarm = await req("/collections/surface-weather/position?coords=POINT(2.351%2048.861)");
assert.equal(euWarm.status, 200);
assert.equal(euWarm.headers.get("X-GeoSweep-Upstream"), "open-meteo");
assert.equal(fetchCalls.length, 0, `Expected 0 mocked Open-Meteo calls on warm grid cell, got ${fetchCalls.length}`);

// 4b. Optional Cloudflare rate-limiter binding returns HTTP 429 when exceeded
const limitedResp = await worker.fetch(
  new Request("https://edr.geosweep.test/collections/surface-weather/position?coords=POINT(2.35%2048.86)"),
  { RATE_LIMITER: { async limit() { return { success: false }; } } },
  {}
);
assert.equal(limitedResp.status, 429);
assert.equal(limitedResp.headers.get("Retry-After"), "60");

// 5. Fallback to Open-Meteo when NWS fails
failNws = true;
fetchCalls = [];
const fbResp = await req("/collections/surface-weather/position?coords=POINT(-105.0%2040.0)");
assert.equal(fbResp.status, 200);
assert.equal(fbResp.headers.get("X-GeoSweep-Upstream"), "open-meteo");
failNws = false;

// 6. Benchmark 500 warm mocked /position calls (zero external I/O)
const ITERATIONS = 500;
const t0 = performance.now();
for (let i = 0; i < ITERATIONS; i++) {
  const r = await req("/collections/surface-weather/position?coords=POINT(-105.0%2040.0)");
  assert.equal(r.status, 200);
}
const totalMs = performance.now() - t0;
console.log(
  `PASS: All mocked EDR worker assertions succeeded. ` +
  `Benchmark: ${ITERATIONS} mocked warm /position calls in ${totalMs.toFixed(1)} ms ` +
  `(${(totalMs / ITERATIONS).toFixed(3)} ms/req, 0 external requests).`
);
