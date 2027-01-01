import assert from "node:assert/strict";
import test from "node:test";
import { planRegion } from "../../../site/app/region-plan.js";

const storage = { quota: 1024 ** 3, usage: 0 };

test("plans a single XYZ tile with half-open bounds and estimates 25 KiB", () => {
  const result = planRegion([-180, 0, 0, 85.0511287798066], 1, 1, [], storage);
  assert.deepEqual(result.tiles, ["1/0/0"]);
  assert.equal(result.bytes, 25 * 1024);
});

test("uses half-open edges so adjacent regions do not duplicate boundary tiles", () => {
  const west = planRegion([-180, 0, 0, 85.0511287798066], 1, 1, [], storage);
  const east = planRegion([0, 0, 180, 85.0511287798066], 1, 1, [], storage);
  assert.deepEqual(west.tiles, ["1/0/0"]);
  assert.deepEqual(east.tiles, ["1/1/0"]);
});

test("wraps antimeridian bounds and emits distinct edge tiles", () => {
  const result = planRegion([170, -5, -170, 5], 2, 2, [], storage);
  assert.deepEqual(result.tiles, ["2/0/1", "2/0/2", "2/3/1", "2/3/2"]);
});

test("deduplicates antimeridian ranges that collapse to one tile at zoom zero", () => {
  const result = planRegion([170, -5, -170, 5], 0, 0, [], storage);
  assert.deepEqual(result.tiles, ["0/0/0"]);
  assert.equal(result.bytes, 25 * 1024);
});

test("clamps polar bounds to the Web Mercator matrix", () => {
  const result = planRegion([-180, -90, 180, 90], 0, 0, [], storage);
  assert.deepEqual(result.tiles, ["0/0/0"]);
});

test("rejects invalid bounds, zooms, stored region counts, and missing quota", () => {
  assert.throws(() => planRegion([-181, 0, 1, 2], 0, 0, [], storage), RangeError);
  assert.throws(() => planRegion([0, 10, 1, 0], 0, 0, [], storage), RangeError);
  assert.throws(() => planRegion([0, 0, 0, 1], 0, 0, [], storage), RangeError);
  assert.throws(() => planRegion([0, 0, 1, 1], -1, 0, [], storage), RangeError);
  assert.throws(() => planRegion([0, 0, 1, 1], 0, 0, [], {}), RangeError);
  assert.throws(() => planRegion([0, 0, 1, 1], 0, 0, Array(8).fill({ count: 0, bytes: 0 }), storage), RangeError);
});

test("fails before enumerating requests that exceed cumulative caps or disk headroom", () => {
  assert.throws(() => planRegion([-180, -90, 180, 90], 0, 14, [], storage), /20,000 tile/);
  assert.throws(() => planRegion([-180, -90, 180, 90], 0, 0, [{ count: 20_000, bytes: 1 }], storage), /20,000 tile/);
  assert.throws(() => planRegion([-180, -90, 180, 90], 0, 0, [], { quota: 150 * 1024 ** 2, usage: 0 }), /headroom/);
  assert.throws(() => planRegion([-180, -90, 180, 90], 0, 0,
    [{ count: 1, bytes: 256 * 1024 ** 2 }], storage), /256 MiB/);
  assert.throws(() => planRegion([-180, -90, 180, 180], 0, 0, [], storage), RangeError);
});
