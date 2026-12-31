import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { layers, validateLayer, discoverCollections } from "../../../site/app/catalog.js";

const catalog = JSON.parse(readFileSync("app/src/main/assets/default_ogc_catalog.json", "utf8"));

test("web layer list matches the Android catalog in order", () => {
  assert.deepEqual(layers, catalog.layers.map(layer => ({
    id: layer.id,
    title: layer.title,
    opacity: layer.defaultOpacity,
    attribution: layer.attribution,
    template: layer.tileUrlTemplate
  })));
});

test("custom public WebMercatorQuad OGC templates use z/y/x order", () => {
  const valid = {
    id: "roads", title: "Roads", opacity: 0.8, attribution: "Example data",
    tileMatrixSet: "WebMercatorQuad", template: "https://tiles.example.org/roads/{z}/{y}/{x}.pbf"
  };
  assert.equal(validateLayer(valid), true);
  for (const template of [
    "https://tiles.example.org/roads/{z}/{x}/{y}.pbf",
    "http://tiles.example.org/roads/{z}/{y}/{x}.pbf",
    "https://user:pass@tiles.example.org/roads/{z}/{y}/{x}.pbf",
    "https://tiles.example.org/roads/{z}/{y}/{x}.pbf?token=secret",
    "https://127.0.0.1/roads/{z}/{y}/{x}.pbf",
    "https://10.0.0.4/roads/{z}/{y}/{x}.pbf",
    "https://localhost./roads/{z}/{y}/{x}.pbf",
    "https://[::ffff:7f00:1]/roads/{z}/{y}/{x}.pbf",
    "https://tiles.example.org/roads/{Z}/{Y}/{X}.pbf",
    "https://localhost/roads/{z}/{y}/{x}.pbf"
  ]) assert.throws(() => validateLayer({ ...valid, template }), TypeError, template);
});

test("vector custom layers require sourceLayer and supported geometry", () => {
  const vector = {
    id: "boundaries", title: "Boundaries", opacity: 1, attribution: "Example data",
    tileMatrixSet: "WebMercatorQuad", template: "https://tiles.example.org/{z}/{y}/{x}.pbf",
    protocol: "OGC_API_TILES_VECTOR", sourceLayer: "admin", geometry: "line"
  };
  assert.equal(validateLayer(vector), true);
  for (const geometry of ["point", "symbol", "", null]) {
    assert.throws(() => validateLayer({ ...vector, geometry }), TypeError);
  }
  const { sourceLayer, ...missingSourceLayer } = vector;
  assert.throws(() => validateLayer(missingSourceLayer), TypeError);
});

test("GeoMet discovery only builds fixed-origin links from collection IDs", async t => {
  const request = t.mock.method(globalThis, "fetch", async () => Response.json({ collections: [
    { id: "weather:rdpa", title: "Precipitation", links: [{ href: "https://example.org" }] },
    { id: "../outside" }, { id: "a?key=1" }, null
  ] }));
  const entries = await discoverCollections();
  assert.deepEqual(entries, [{
    id: "weather:rdpa", title: "Precipitation",
    href: "https://api.weather.gc.ca/collections/weather%3Ardpa?f=json"
  }]);
  const [url, options] = request.mock.calls[0].arguments;
  assert.equal(url, "https://api.weather.gc.ca/collections?f=json");
  assert.equal(options.credentials, "omit");
  assert.equal(options.redirect, "error");
});
