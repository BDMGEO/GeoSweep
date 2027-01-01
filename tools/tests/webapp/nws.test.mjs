import assert from "node:assert/strict";
import test from "node:test";
import { weatherAt } from "../../../site/app/nws.js";

function response(status, body, headers = {}) {
  const bytes = new TextEncoder().encode(JSON.stringify(body));
  return { status, ok: status >= 200 && status < 300, headers: new Headers(headers), body: new ReadableStream({ start(c) { c.enqueue(bytes); c.close(); } }) };
}
function point(forecastHourly = "https://api.weather.gov/gridpoints/BOU/50,50/forecast/hourly") {
  return { properties: { forecastHourly, relativeLocation: { properties: { city: "Boulder", state: "CO" } } } };
}
function periods() {
  return { properties: { periods: [{ startTime: "2026-12-31T15:00:00-07:00", shortForecast: "Snow likely", temperature: 23, temperatureUnit: "F", windSpeed: "10 mph", windDirection: "NW" }] } };
}

test("fetches points and hourly forecast with strict request options and maps fields", async () => {
  const original = globalThis.fetch;
  const requests = [];
  globalThis.fetch = async (url, options) => {
    requests.push({ url, options });
    return response(200, requests.length === 1 ? point() : periods());
  };
  try {
    assert.deepEqual(await weatherAt(40.015, -105.27), {
      location: "Boulder, CO", summary: "Snow likely", time: "2026-12-31T22:00:00.000Z", temperatureC: -5, wind: "10 mph NW"
    });
    assert.equal(requests[0].url, "https://api.weather.gov/points/40.0150,-105.2700");
    for (const request of requests) {
      assert.equal(request.options.credentials, "omit");
      assert.equal(request.options.cache, "no-store");
      assert.equal(request.options.redirect, "error");
      assert.equal("user-agent" in request.options.headers, false);
    }
  } finally { globalThis.fetch = original; }
});

test("rejects malicious forecast origins without fetching them", async () => {
  const original = globalThis.fetch;
  let count = 0;
  globalThis.fetch = async () => { count++; return response(200, point("https://api.weather.gov.evil.test/x")); };
  try {
    await assert.rejects(weatherAt(40, -105), /unsupported link/);
    assert.equal(count, 1);
  } finally { globalThis.fetch = original; }
});

test("rejects redirects and caps streamed response size", async () => {
  const original = globalThis.fetch;
  globalThis.fetch = async () => { throw new TypeError("redirect URL with private data"); };
  try { await assert.rejects(weatherAt(40, -105), error => error.message === "Weather service request failed"); }
  finally { globalThis.fetch = original; }
  globalThis.fetch = async () => ({ status: 200, ok: true, headers: new Headers(), body: new ReadableStream({ start(c) { c.enqueue(new Uint8Array(512 * 1024 + 1)); c.close(); } }) });
  try { await assert.rejects(weatherAt(40, -105), /too large/); }
  finally { globalThis.fetch = original; }
});

test("returns safe 429 error and applies cooldown to subsequent requests", async () => {
  const original = globalThis.fetch;
  let count = 0;
  globalThis.fetch = async () => {
    count++;
    return count === 1 ? response(429, {}, { "retry-after": "0.04" }) : response(200, count === 2 ? point() : periods());
  };
  try {
    await assert.rejects(weatherAt(40, -105), error => error.message === "Weather service is cooling down (429)");
    const started = Date.now();
    await weatherAt(40, -105);
    assert.ok(Date.now() - started >= 30);
    assert.equal(count, 3);
  } finally { globalThis.fetch = original; }
});

test("validates coordinates and omits unknown temperature values", async () => {
  await assert.rejects(weatherAt(91, 0), TypeError);
  const original = globalThis.fetch;
  let count = 0;
  globalThis.fetch = async () => { count++; return response(200, count === 1 ? point() : { properties: { periods: [{ startTime: "2026-12-31T15:00:00Z", shortForecast: "Clear" }] } }); };
  try { assert.equal((await weatherAt(0, 0)).temperatureC, null); }
  finally { globalThis.fetch = original; }
});