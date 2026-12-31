import assert from "node:assert/strict";
import test from "node:test";
import { radarTile } from "../../../site/app/tiles.js";

const tile = "iem://4/4/6.png";

function mockResponse(status = 200, body = new Uint8Array([1, 2, 3]), headers = {}) {
  return {
    status,
    ok: status >= 200 && status < 300,
    headers: new Headers(headers),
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
