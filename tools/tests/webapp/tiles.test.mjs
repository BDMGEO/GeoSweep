import assert from "node:assert/strict";
import test from "node:test";
import { radarTile } from "../../../site/app/tiles.js";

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
    assert.equal(request.url, "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/4/4/6.png");
    assert.equal(request.options.cache, "no-store");
    assert.equal(request.options.credentials, "omit");
    assert.ok(data instanceof ArrayBuffer);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("builds IEM WMS 1.1.1 GetMap requests for strict UTC frame tiles", async () => {
  const originalFetch = globalThis.fetch;
  let request;
  globalThis.fetch = async url => {
    request = new URL(url);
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

test("rejects non-iem URLs and XYZ coordinates outside the zoom matrix", async () => {
  await assert.rejects(radarTile({ url: "https://example.com/4/4/6.png" }), TypeError);
  await assert.rejects(radarTile({ url: "iem://4/16/0.png" }), RangeError);
  await assert.rejects(radarTile({ url: "iem://4/3/16.png" }), RangeError);
  await assert.rejects(radarTile({ url: "iem://4/3/2.jpg" }), TypeError);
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
