import test from "node:test";
import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import { layers } from "../../../site/app/catalog.js";
import { loadCatalog } from "../../../site/app/catalog-repo.js";

const encoder = new TextEncoder();

async function signedCatalog(overrides = {}) {
  const pair = await webcrypto.subtle.generateKey("Ed25519", true, ["sign", "verify"]);
  const publicKey = new Uint8Array(await webcrypto.subtle.exportKey("raw", pair.publicKey));
  const catalog = {
    schemaVersion: 2,
    catalogVersion: "test-2026.12",
    basemaps: [{ attribution: "Example base map" }],
    edrEndpoints: [{ attribution: "Example EDR" }],
    layers: layers.map((preset, index) => ({
      id: preset.id,
      title: `Test layer ${index + 1}`,
      attribution: `Example layer ${index + 1}`,
      tileUrlTemplate: preset.template,
      protocol: "XYZ_TEMPORAL",
      tileMatrixSet: "WebMercatorQuad",
      tileIndexOrder: "ZXY",
      temporalCadenceMinutes: [5, 10][index],
      maxPlaybackHours: 6,
      offlineCacheable: false,
      defaultOpacity: 0.4 + index * 0.1
    }))
  };
  const data = encoder.encode(JSON.stringify({ ...catalog, ...overrides }));
  const signature = new Uint8Array(await webcrypto.subtle.sign("Ed25519", pair.privateKey, data));
  return {
    publicKey: [...publicKey].map(byte => byte.toString(16).padStart(2, "0")).join(""),
    data,
    signature: encoder.encode(Buffer.from(signature).toString("base64"))
  };
}

function mockResponses(t, data, signature) {
  return t.mock.method(globalThis, "fetch", async (path, options) => {
    assert.equal(options.credentials, "omit");
    assert.equal(options.redirect, "error");
    assert.equal(options.cache, "no-cache");
    if (path === "../catalog/v1.json") return new Response(data, { status: 200 });
    if (path === "../catalog/v1.json.sig") return new Response(signature, { status: 200 });
    throw new Error(`Unexpected catalog URL: ${path}`);
  });
}

test("loadCatalog verifies a signed feed and adapts only bundled layers", async t => {
  const signed = await signedCatalog();
  mockResponses(t, signed.data, signed.signature);
  const result = await loadCatalog(signed.publicKey);
  assert.equal(result.version, "test-2026.12");
  assert.equal(result.layers.length, layers.length);
  assert.deepEqual(result.layers.map(layer => layer.title), ["Test layer 1", "Test layer 2"]);
  assert.deepEqual(result.layers.map(layer => layer.opacity), [0.4, 0.5]);
  assert.ok(result.layers.every(layer => layer.attribution.startsWith("Example layer")));
  assert.equal(result.unavailable, undefined);
});

test("loadCatalog rejects catalog tampering and falls back to bundled layers", async t => {
  const signed = await signedCatalog();
  const tampered = signed.data.slice();
  // Keep JSON and schema valid so only signature verification can catch the change.
  tampered[Buffer.from(tampered).indexOf("Test layer")] = "B".charCodeAt(0);
  mockResponses(t, tampered, signed.signature);
  const result = await loadCatalog(signed.publicKey);
  assert.equal(result.version, null);
  assert.equal(result.unavailable, true);
  assert.deepEqual(result.layers, layers);
});

test("loadCatalog returns bundled catalog without fetching when no key is pinned", async t => {
  const fetch = t.mock.method(globalThis, "fetch", () => assert.fail("fetch should not run without a key"));
  const result = await loadCatalog("");
  assert.equal(result.version, null);
  assert.deepEqual(result.layers, layers);
  assert.equal(fetch.mock.callCount(), 0);
});

test("loadCatalog rejects an invalid pinned key without fetching", async t => {
  const fetch = t.mock.method(globalThis, "fetch", () => assert.fail("fetch should not run for an invalid key"));
  const result = await loadCatalog("not-a-public-key");
  assert.equal(result.unavailable, true);
  assert.deepEqual(result.layers, layers);
  assert.equal(fetch.mock.callCount(), 0);
});

test("loadCatalog enforces catalog and signature response size limits", async t => {
  const signed = await signedCatalog();
  const oversizedCatalog = t.mock.method(globalThis, "fetch", async path => path.endsWith(".sig")
    ? new Response(signed.signature, { status: 200 })
    : new Response("{}", { status: 200, headers: { "content-length": String(512 * 1024 + 1) } }));
  let result = await loadCatalog(signed.publicKey);
  assert.equal(result.unavailable, true);
  assert.equal(oversizedCatalog.mock.callCount(), 2);
  t.mock.restoreAll();

  const oversizedSignature = t.mock.method(globalThis, "fetch", async path => path.endsWith(".sig")
    ? new Response("x", { status: 200, headers: { "content-length": "4097" } })
    : new Response(signed.data, { status: 200 }));
  result = await loadCatalog(signed.publicKey);
  assert.equal(result.unavailable, true);
  assert.equal(oversizedSignature.mock.callCount(), 2);
});

test("loadCatalog rejects invalid schema and missing attribution after signature verification", async t => {
  for (const overrides of [
    { schemaVersion: 1 },
    { catalogVersion: "" },
    { basemaps: [{ attribution: "" }] },
    { edrEndpoints: [{ attribution: "bad\nvalue" }] },
    { layers: layers.map((preset, index) => ({
      id: preset.id, title: `Layer ${index}`, attribution: index ? "ok" : "", tileUrlTemplate: preset.template,
      protocol: "XYZ_TEMPORAL", tileMatrixSet: "WebMercatorQuad", tileIndexOrder: "ZXY",
      temporalCadenceMinutes: [5, 10][index], maxPlaybackHours: 6, offlineCacheable: false, defaultOpacity: 0.5
    })) }
  ]) {
    const signed = await signedCatalog(overrides);
    mockResponses(t, signed.data, signed.signature);
    const result = await loadCatalog(signed.publicKey);
    assert.equal(result.unavailable, true);
    assert.deepEqual(result.layers, layers);
    t.mock.restoreAll();
  }
});

test("loadCatalog rejects layers that do not match the supported renderer contract", async t => {
  const mutations = [
    item => { item.id = "unbundled-layer"; },
    item => { item.tileUrlTemplate = "https://attacker.example/{z}/{x}/{y}.png"; },
    item => { item.protocol = "OTHER"; },
    item => { item.tileMatrixSet = "WorldCRS84Quad"; },
    item => { item.tileIndexOrder = "ZYX"; },
    item => { item.temporalCadenceMinutes = 60; },
    item => { item.maxPlaybackHours = 24; },
    item => { item.offlineCacheable = true; },
    item => { item.defaultOpacity = 1.1; }
  ];
  for (const mutate of mutations) {
    const base = JSON.parse(new TextDecoder().decode((await signedCatalog()).data));
    mutate(base.layers[0]);
    const signed = await signedCatalog(base);
    mockResponses(t, signed.data, signed.signature);
    const result = await loadCatalog(signed.publicKey);
    assert.equal(result.unavailable, true);
    assert.deepEqual(result.layers, layers);
    t.mock.restoreAll();
  }
});

test("only approved weather origins can receive point queries from signed feeds", async t => {
  const endpoint = {
    id: "demo", title: "Air", attribution: "Test provider", crs: "CRS84", format: "json",
    baseCollectionUrl: "https://api.weather.gc.ca/collections/air"
  };
  const signed = await signedCatalog({ edrEndpoints: [
    endpoint, { ...endpoint, baseCollectionUrl: "https://api.weather.gc.ca.example/collections/air" }
  ] });
  const fetch = mockResponses(t, signed.data, signed.signature);
  const result = await loadCatalog(signed.publicKey);
  assert.deepEqual(result.services, [{ title: "Air", attribution: "Test provider", url: endpoint.baseCollectionUrl }]);
  assert.equal(fetch.mock.callCount(), 2);
});
