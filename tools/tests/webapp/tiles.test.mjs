import assert from "node:assert/strict";
import test from "node:test";
import { radarTile, tileStats } from "../../../site/app/tiles.js";

const tile = "iem://4/4/6.png";

function mockResponse(status = 200, body = new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10]), headers = {}) {
  return {
    status,
    ok: status >= 200 && status < 300,
    headers: new Headers({ "content-type": "image/png", ...headers }),
    arrayBuffer: async () => body.buffer.slice(body.byteOffset, body.byteOffset + body.byteLength)
  };
}

test("fetches the current IEM N0Q tile without cache or credentials", async () => {
  const originalFetch = globalThis.fetch;
  let request;
  globalThis.fetch = async (url, options) => {
    request = { url, options };
    return mockResponse();
  };
  try {
    const { data } = await radarTile({ url: tile }, new AbortController());
    assert.equal(request.url, "https://iem.weather.im/cache/tile.py/1.0.0/nexrad-n0q-900913/4/4/6.png");
    assert.equal(request.options.cache, "no-store");
    assert.equal(request.options.credentials, "omit");
    assert.ok(data instanceof ArrayBuffer);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("falls back to the same UTC WMS frame on a mosaic transport failure", async () => {
  const originalFetch = globalThis.fetch;
  let request;
  globalThis.fetch = async url => {
    request = new URL(url);
    if (request.hostname === "iem.weather.im") throw new TypeError("network failure");
    return mockResponse();
  };
  try {
    const timestamp = Date.UTC(2020, 0, 1, 12, 30);
    await radarTile({ url: `iem://frame/${timestamp}/1/0/0.png` }, new AbortController());
    assert.equal(request.origin + request.pathname, "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi");
    for (const [key, value] of Object.entries({
      SERVICE: "WMS", VERSION: "1.1.1", REQUEST: "GetMap", FORMAT: "image/png",
      TRANSPARENT: "true", LAYERS: "nexrad-n0q-wmst", SRS: "EPSG:3857",
      BBOX: "-20037508.342789244,0,0,20037508.342789244", WIDTH: "256", HEIGHT: "256",
      TIME: "2020-01-01T12:30:00Z"
    })) assert.equal(request.searchParams.get(key), value);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("rejects unaligned, pre-archive, and future frame timestamps", async () => {
  await assert.rejects(radarTile({ url: "iem://frame/1577881800001/1/0/0.png" }), RangeError);
  await assert.rejects(radarTile({ url: "iem://frame/1325375999999/1/0/0.png" }), RangeError);
  await assert.rejects(radarTile({ url: `iem://frame/${Date.now() + 300000}/1/0/0.png` }), RangeError);
});

test("rejects XML and invalid image bodies returned with success", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => mockResponse(200, new TextEncoder().encode("<ServiceException>bad</ServiceException>"), { "content-type": "text/xml" });
  try {
    await assert.rejects(radarTile({ url: "iem://4/4/6.png" }), /not a PNG image/);
    globalThis.fetch = async () => mockResponse(200, new Uint8Array([1, 2, 3]));
    await assert.rejects(radarTile({ url: "iem://4/4/6.png" }), /did not contain a PNG/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("shares a UTC mosaic request while allowing independent cancellation and buffer transfer", async () => {
  const originalFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = async url => {
    calls++;
    assert.equal(url, "https://iem.weather.im/c/tile.py/1.0.0/ridge::USCOMP-N0Q-202001011235/1/0/0.png");
    return mockResponse();
  };
  try {
    const timestamp = Date.UTC(2020, 0, 1, 12, 35);
    const frame = { url: `iem://frame/${timestamp}/1/0/0.png` };
    const controller = new AbortController();
    const cancelled = radarTile(frame, controller);
    const pair = Promise.all([radarTile(frame), radarTile(frame)]);
    controller.abort();
    await assert.rejects(cancelled, { name: "AbortError" });
    const [first, second] = await pair;
    structuredClone(first.data, { transfer: [first.data] });
    assert.equal(calls, 1);
    assert.equal(second.data.byteLength, 8);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("rejects non-iem URLs and XYZ coordinates outside the zoom matrix", async () => {
  await assert.rejects(radarTile({ url: "https://example.com/4/4/6.png" }), TypeError);
  await assert.rejects(radarTile({ url: "iem://4/16/0.png" }), RangeError);
  await assert.rejects(radarTile({ url: "iem://4/3/16.png" }), RangeError);
  await assert.rejects(radarTile({ url: "iem://4/3/2.jpg" }), TypeError);
  await assert.rejects(radarTile({ url: "iem://4/a/../4/6.png" }), TypeError);
});

test("does not fetch when an enqueued request is aborted", async () => {
  const originalFetch = globalThis.fetch;
  const resolvers = [];
  const urls = [];
  globalThis.fetch = url => {
    urls.push(url);
    return new Promise(resolve => resolvers.push(resolve));
  };
  const controllers = Array.from({ length: 5 }, () => new AbortController());
  let pending;
  try {
    pending = controllers.map((controller, index) => radarTile({ url: `iem://4/${index}/1.png` }, controller));
    await new Promise(resolve => setImmediate(resolve));
    controllers[4].abort();
    await assert.rejects(pending[4], { name: "AbortError" });
    assert.ok(urls.length <= 4);
    assert.ok(urls.every(url => !url.endsWith("/4/1.png")));
  } finally {
    controllers.slice(0, 4).forEach(controller => controller.abort());
    for (const resolve of resolvers) resolve(mockResponse());
    if (pending) await Promise.allSettled(pending);
    globalThis.fetch = originalFetch;
  }
});

test("pauses new starts during the IEM 429 cooldown", async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async () => {
    calls.push(Date.now());
    return calls.length === 1 ? mockResponse(429, new Uint8Array(), { "retry-after": "0.05" }) : mockResponse();
  };
  try {
    await assert.rejects(radarTile({ url: "iem://4/1/1.png" }), /429/);
    const started = Date.now();
    await radarTile({ url: "iem://4/2/1.png" });
    assert.ok(Date.now() - started >= 40);
    assert.equal(calls.length, 2);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("replays a historical tile after buffer transfer and never reuses live tiles", async () => {
  const originalFetch = globalThis.fetch;
  let count = 0;
  globalThis.fetch = async () => {
    count++;
    return mockResponse();
  };
  try {
    const frame = { url: "iem://frame/1577881800000/3/1/1.png" };
    const { data } = await radarTile(frame);
    structuredClone(data, { transfer: [data] });
    assert.equal((await radarTile(frame)).data.byteLength, 8);
    assert.equal(count, 1);
    await radarTile({ url: tile });
    await radarTile({ url: tile });
    assert.equal(count, 3);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("reports in-memory network aggregates by radar and satellite layer", async () => {
  const originalFetch = globalThis.fetch;
  const before = tileStats();
  globalThis.fetch = async () => {
    await new Promise(resolve => setTimeout(resolve, 12));
    return mockResponse(200, new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10]));
  };
  try {
    await radarTile({ url: "iem://4/7/6.png" });
    await radarTile({ url: "goes://4/7/6.png" });
    const stats = tileStats();
    assert.deepEqual(Object.keys(stats), ["active", "queued", "cooldownUntil", "historyBytes", "historyTiles", "radar", "satellite"]);
    assert.equal(stats.active, 0);
    assert.equal(stats.queued, 0);
    for (const layer of ["radar", "satellite"]) {
      assert.equal(stats[layer].requests - before[layer].requests, 1);
      assert.equal(stats[layer].successes - before[layer].successes, 1);
      assert.equal(stats[layer].failures - before[layer].failures, 0);
      assert.equal(stats[layer].bytes - before[layer].bytes, 8);
      assert.equal(stats[layer].lastStatus, 200);
      assert.ok(stats[layer].meanMs >= 0);
    }
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("counts failed weather network responses without changing successful duration", async () => {
  const originalFetch = globalThis.fetch;
  const before = tileStats();
  globalThis.fetch = async () => mockResponse(503, new Uint8Array());
  try {
    await assert.rejects(radarTile({ url: "goes://4/8/6.png" }), /503/);
    const stats = tileStats().satellite;
    assert.equal(stats.requests - before.satellite.requests, 1);
    assert.equal(stats.failures - before.satellite.failures, 1);
    assert.equal(stats.lastStatus, 503);
    assert.equal(stats.meanMs, before.satellite.meanMs);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
