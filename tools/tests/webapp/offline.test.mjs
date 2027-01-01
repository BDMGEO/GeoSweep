import assert from "node:assert/strict";
import test from "node:test";
import { outline, regionStyle, tileUrl, viewport } from "../../../site/app/offline.js";

test("saved tile templates cannot select arbitrary endpoints or paths", () => {
  const source = "https://tiles.openfreemap.org/planet/20261227_080001_pt/{z}/{x}/{y}.pbf";
  assert.equal(tileUrl(source, "3/4/5"), "https://tiles.openfreemap.org/planet/20261227_080001_pt/3/4/5.pbf");
  for (const invalid of [
    source.replace("https:", "http:"), source + "?token=bad", source.replace(".org", ".org.example"),
    source.replace("20261227_080001_pt", ".."), source.replace("{z}/{x}", "{x}/{z}")
  ]) assert.throws(() => tileUrl(invalid, "3/4/5"));
  assert.throws(() => tileUrl(source, "../path"));
});

test("a wrapped map view keeps the short footprint on both sides of the dateline", () => {
  const map = {
    getZoom: () => 5,
    getCenter: () => ({ wrap: () => ({ lng: -180, lat: 0 }) }),
    getBounds: () => ({ getWest: () => 170, getEast: () => 190, getSouth: () => -4, getNorth: () => 4 })
  };
  const region = viewport(map);
  assert.deepEqual(region.bounds, [170, -4, -170, 4]);
  const shape = outline(region.bounds);
  assert.equal(shape.type, "MultiPolygon");
  assert.equal(shape.coordinates.length, 2);
  for (const [ring] of shape.coordinates) {
    assert.deepEqual(ring[0], ring.at(-1));
    assert.equal(ring[1][0] - ring[0][0], 10);
  }
});

test("both offline styles use only the local region protocol with no remote assets", () => {
  const region = { id: "abc", minZoom: 4, maxZoom: 8 };
  for (const day of [false, true]) {
    const style = regionStyle(region, day);
    assert.deepEqual(style.sources.saved.tiles, ["geosweep-offline://abc/{z}/{x}/{y}.pbf"]);
    assert.equal(style.sources.saved.maxzoom, 8);
    const labels = style.layers.find(layer => layer.id === "places");
    assert.equal(labels.layout["text-allow-overlap"], false);
    assert.equal(labels.layout["text-ignore-placement"], false);
    assert.doesNotMatch(JSON.stringify(style), /https?:|glyphs|sprite|mesonet|weather\.gov/);
  }
});
