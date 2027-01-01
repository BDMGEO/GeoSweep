import assert from "node:assert/strict";
import test from "node:test";
import { rings, visibleRingLabels } from "../../../site/app/rings.js";

test("ring labels disappear when crowded and return as the map zooms in", () => {
  const center = { x: 0, y: 0 };
  assert.deepEqual(visibleRingLabels([{ x: 2, y: 2 }, { x: 5, y: 5 }, { x: 10, y: 10 }], center), [false, false, false]);
  assert.deepEqual(visibleRingLabels([{ x: 20, y: 20 }, { x: 35, y: 35 }, { x: 50, y: 50 }], center), [false, false, true]);
  assert.deepEqual(visibleRingLabels([{ x: 40, y: 40 }, { x: 100, y: 100 }, { x: 200, y: 200 }], center), [true, true, true]);
  assert.deepEqual(visibleRingLabels([{ x: 40, y: 40 }, null, { x: 50, y: 50 }], center), [false, false, true]);
});

test("72 geodesic steps close each ring and changing units preserves radii", () => {
  const { features } = rings(0, 0, false, false);
  const metric = rings(0, 0, true, false).features;
  assert.deepEqual(features.map(f => f.properties.label), ["1 mi", "2.5 mi", "5 mi"]);
  assert.deepEqual(metric.map(f => f.properties.label), ["1.6 km", "4.0 km", "8.0 km"]);
  features.forEach(({ properties, geometry }, i) => {
    assert.equal(properties.index, i);
    assert.deepEqual(geometry, metric[i].geometry);
    assert.equal(geometry.type, "MultiLineString");
    assert.equal(geometry.coordinates.length, 1);
    const [line] = geometry.coordinates;
    assert.equal(line.length, 73);
    assert.deepEqual(line[0], line.at(-1));
    for (const [x, y] of line) {
      const angle = Math.acos(Math.cos(x * Math.PI / 180) * Math.cos(y * Math.PI / 180));
      assert.ok(Math.abs(angle * 6371008.8 - [1, 2.5, 5][i] * 1609.344) < 0.001);
    }
  });
});

test("crossings meet at opposite map edges without drawing across the world", () => {
  for (const lon of [-180, -179.999, 179.999, 180, 539.999]) {
    for (const { geometry } of rings(lon, 40, false, false).features) {
      const lines = geometry.coordinates;
      assert.ok(lines.length >= 2);
      lines.forEach((line, i) => {
        assert.ok(line.length >= 2);
        if (i > 0) {
          const [x, y] = lines[i - 1].at(-1);
          assert.equal(Math.abs(x), 180);
          assert.deepEqual(line[0], [-x, y]);
        }
        for (let j = 1; j < line.length; j++) {
          assert.ok(Math.abs(line[j][0] - line[j - 1][0]) <= 180);
        }
      });
    }
  }
});

test("invalid centers cannot produce non-finite GeoJSON", () => {
  assert.throws(() => rings(NaN, 0), RangeError);
  assert.throws(() => rings(0, 91), RangeError);
});


test("dashed rings match Android segment counts and remain split at the antimeridian", () => {
  const features = rings(0, 0).features;
  assert.deepEqual(features.map(f => f.geometry.coordinates.length), [1, 32, 60]);
  for (const feature of features.slice(1)) {
    assert.ok(feature.geometry.coordinates.every(line => line.length === 3));
  }
  assert.deepEqual(rings(0, 0, true).features.map(f => f.geometry), features.map(f => f.geometry));
  for (const lon of [-180, -179.999, 179.999, 180, 539.999]) {
    for (const feature of rings(lon, 40).features) {
      for (const line of feature.geometry.coordinates) {
        assert.ok(line.length >= 2);
        for (let i = 1; i < line.length; i++) {
          assert.ok(Math.abs(line[i][0] - line[i - 1][0]) <= 180);
        }
      }
    }
  }
});
