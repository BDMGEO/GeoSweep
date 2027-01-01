import assert from "node:assert/strict";
import test from "node:test";
import { configureMapLabels } from "../../../site/app/map-labels.js";

test("map labels stay hidden below zoom 6 and reserve padded collision space", () => {
  const updates = [];
  const ranges = [];
  const map = {
    getStyle: () => ({ layers: [
      { id: "place-label", type: "symbol", minzoom: 2, maxzoom: 14,
        layout: { "text-field": ["get", "name"] } },
      { id: "country-label", type: "symbol", maxzoom: 5,
        layout: { "text-field": ["get", "name"] } },
      { id: "road", type: "line", layout: {} },
      { id: "road-shield", type: "symbol", layout: { "icon-image": "shield" } }
    ] }),
    setLayoutProperty: (...args) => updates.push(args),
    setLayerZoomRange: (...args) => ranges.push(args)
  };

  configureMapLabels(map);

  assert.deepEqual(updates, [
    ["place-label", "text-allow-overlap", false],
    ["place-label", "text-ignore-placement", false],
    ["place-label", "text-padding", 5],
    ["country-label", "text-allow-overlap", false],
    ["country-label", "text-ignore-placement", false],
    ["country-label", "text-padding", 5],
    ["country-label", "visibility", "none"]
  ]);
  assert.deepEqual(ranges, [["place-label", 6, 14]]);
});
