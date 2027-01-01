import test from "node:test";
import assert from "node:assert/strict";
import { clearCustom, customTile, setCustomOpacity, showCustom } from "../../../site/app/custom-tiles.js";

const raster = {
  id: "roads", title: "Road tiles", opacity: 0.7, attribution: "Example data",
  tileMatrixSet: "WebMercatorQuad", template: "https://tiles.example.org/roads/{z}/{y}/{x}.png"
};

function mockMap() {
  const layers = new Map();
  const sources = new Map();
  const calls = [];
  return {
    layers, sources, calls,
    getLayer: id => layers.get(id),
    getSource: id => sources.get(id),
    addSource: (id, source) => { sources.set(id, source); calls.push(["addSource", id, source]); },
    removeSource: id => { sources.delete(id); calls.push(["removeSource", id]); },
    addLayer: (layer, before) => { layers.set(layer.id, layer); calls.push(["addLayer", layer, before]); },
    removeLayer: id => { layers.delete(id); calls.push(["removeLayer", id]); },
    setPaintProperty: (...args) => calls.push(["setPaintProperty", ...args])
  };
}

test("custom tile fetch uses OGC z/y/x and bounded, credential-free request options", async t => {
  const request = t.mock.method(globalThis, "fetch", async () => new Response(new Uint8Array([1, 2, 3]), {
    headers: { "content-type": "image/png" }
  }));
  const map = mockMap();
  showCustom(map, raster);
  const controller = new AbortController();
  const result = await customTile({ url: "customogc://roads/3/2/5" }, controller);
  const [url, options] = request.mock.calls[0].arguments;
  assert.equal(url, "https://tiles.example.org/roads/3/2/5.png");
  assert.equal(options.credentials, "omit");
  assert.equal(options.redirect, "error");
  assert.equal(options.cache, "no-store");
  assert.equal(options.signal, controller.signal);
  assert.deepEqual([...new Uint8Array(result.data)], [1, 2, 3]);
  clearCustom(map);
});

test("rejects invalid or out-of-matrix tile protocol URLs before fetching", async t => {
  const request = t.mock.method(globalThis, "fetch", async () => { throw new Error("fetch should not run"); });
  const map = mockMap();
  showCustom(map, raster);
  for (const url of ["customogc://roads/2/4/0", "customogc://roads/31/0/0", "customogc://roads/2/0/0?x=1", "customogc://evil/2/0/0", "customogc://roads/3/2/../2/5"]) {
    await assert.rejects(customTile({ url }, new AbortController()));
  }
  assert.equal(request.mock.callCount(), 0);
  clearCustom(map);
});

test("installs under rings-0, changes opacity, and clears the custom source", () => {
  const map = mockMap();
  map.layers.set("rings-0", { id: "rings-0" });
  assert.equal(showCustom(map, raster), "custom-ogc-roads");
  assert.equal(map.calls.find(call => call[0] === "addLayer")[2], "rings-0");
  setCustomOpacity(map, 0.25);
  assert.deepEqual(map.calls.find(call => call[0] === "setPaintProperty"), ["setPaintProperty", "custom-ogc-roads", "raster-opacity", 0.25]);
  clearCustom(map);
  assert.equal(map.getLayer("custom-ogc-roads"), undefined);
  assert.equal(map.getSource("custom-ogc-roads-source"), undefined);
});

test("vector layers use their validated source layer and geometry", () => {
  const map = mockMap();
  const vector = {
    ...raster, id: "boundaries", template: "https://tiles.example.org/boundaries/{z}/{y}/{x}.pbf",
    protocol: "OGC_API_TILES_VECTOR", sourceLayer: "admin", geometry: "line"
  };
  showCustom(map, vector);
  const layer = map.getLayer("custom-ogc-boundaries");
  assert.equal(layer.type, "line");
  assert.equal(layer["source-layer"], "admin");
  assert.equal(map.getSource("custom-ogc-boundaries-source").type, "vector");
  clearCustom(map);
});
