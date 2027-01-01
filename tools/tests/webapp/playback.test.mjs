import assert from "node:assert/strict";
import test from "node:test";
import { frames, rollingEnd, FramePool, frameLabel } from "../../../site/app/playback.js";
import { localStamp } from "../../../site/app/local-time.js";

const end = Date.UTC(2026, 1, 2, 0, 0);
test("rolling radar subtracts three minutes and floors across UTC midnight", () => {
  assert.equal(rollingEnd(end + 179999), end - 300000);
  assert.equal(rollingEnd(end + 180000), end);
  assert.equal(frameLabel(end - 300000), localStamp(end - 300000));
  assert.equal(frameLabel(null), "Latest");
});

test("timeline matches Android's exclusive start and the archive lower bound", () => {
  assert.equal(frames(end, 30).length, 6);
  const window = frames(end, 360);
  assert.equal(window.length, 72);
  assert.equal(window[0], end - 71 * 300000);
  assert.equal(window.at(-1), end);
  const start = Date.UTC(2012, 0, 1);
  assert.deepEqual(frames(start, 30), [start]);
  assert.throws(() => frames(start - 300000, 30), RangeError);
  assert.throws(() => frames(end + 1, 30), RangeError);
  assert.throws(() => frames(end, 365), RangeError);
});

test("only ready replacements displace the displayed frame, with one preload at most", async () => {
  const sources = new Map();
  const layers = new Map();
  const events = new Map();
  const shown = [];
  const map = {
    on: (name, handler) => events.set(name, handler),
    off: name => events.delete(name),
    getLayer: id => layers.get(id),
    getSource: id => sources.get(id),
    removeLayer: id => layers.delete(id),
    removeSource: id => sources.delete(id),
    addSource: (id, source) => sources.set(id, source),
    addLayer: layer => layers.set(layer.id, layer),
    setPaintProperty: (id, key, value) => { layers.get(id).paint[key] = value; },
    isSourceLoaded: () => true
  };
  let failures = 0;
  const health = [];
  const pool = new FramePool(map, time => shown.push(time), () => failures++,
    (frame, state, duration) => health.push({ time: frame.time, state, duration }));
  const ready = id => events.get("sourcedata")({ sourceId: id, isSourceLoaded: true, sourceDataType: "content" });
  const flush = () => new Promise(resolve => setTimeout(resolve, 10));
  try {
    pool.show(null, false);
    ready(pool.pending.id);
    await flush();
    const live = pool.current.id;
    pool.show(end, false);
    const cancelled = pool.pending.id;
    ready(cancelled);
    pool.show(end - 300000, true);
    ready(cancelled);
    await flush();
    assert.equal(layers.size, 2);
    assert.equal(layers.get(live).paint["raster-opacity"], 0.72);
    assert.equal(sources.get(pool.pending.id).tiles[0], "assist://frame/" + (end - 300000) + "/{z}/{x}/{y}.png");
    assert.equal(sources.get(pool.pending.id).tileSize, 512, "radar requests one zoom level less detail per tile");
    assert.deepEqual(shown, [null]);
    events.get("error")({ sourceId: pool.pending.id });
    assert.equal(failures, 1);
    assert.equal(sources.size, 1);
    assert.equal(pool.current.id, live);
    pool.show(end, false);
    ready(pool.pending.id);
    await flush();
    assert.deepEqual(shown, [null, end]);
    assert.equal(sources.size, 1);
    assert.equal(layers.has(live), false);
    assert.deepEqual(health.map(sample => sample.state),
      ["loading", "ready", "loading", "cancelled", "loading", "gap", "loading", "ready"]);
    assert.equal(health.at(-1).time, end);
    assert.ok(health.at(-1).duration >= 0);
    events.get("error")({ sourceId: pool.current.id });
    assert.equal(health.at(-1).state, "ready", "a late tile error preserves the recorded load");
    pool.show(null, false, 0, false, true);
    assert.equal(sources.get(pool.pending.id).tileSize, 256, "satellite keeps its independent tile pyramid");
    ready(pool.pending.id);
    await flush();
    assert.equal(health.length, 8, "satellite does not contribute to radar health");
  } finally {
    pool.dispose();
  }
  assert.equal(sources.size + layers.size + events.size, 0);
});

test("a transient viewport load waits for the next settled event and repeated events do not reset pacing", async () => {
  const sources = new Map();
  const layers = new Map();
  const events = new Map();
  const shown = [];
  let loaded = false;
  const map = {
    on: (name, handler) => events.set(name, handler),
    off: name => events.delete(name),
    getLayer: id => layers.get(id),
    getSource: id => sources.get(id),
    removeLayer: id => layers.delete(id),
    removeSource: id => sources.delete(id),
    addSource: (id, source) => sources.set(id, source),
    addLayer: layer => layers.set(layer.id, layer),
    setPaintProperty: (id, key, value) => { layers.get(id).paint[key] = value; },
    isSourceLoaded: () => loaded
  };
  const pool = new FramePool(map, time => shown.push(time), () => {});
  const ready = id => events.get("sourcedata")({ sourceId: id, isSourceLoaded: true, sourceDataType: "content" });
  const flush = ms => new Promise(resolve => setTimeout(resolve, ms));
  try {
    pool.show(end, false);
    const id = pool.pending.id;
    loaded = false;
    ready(id);
    ready(id);
    await flush(10);
    assert.equal(pool.current, undefined, "do not promote while the viewport has outstanding requests");
    loaded = true;
    ready(id);
    ready(id);
    await flush(10);
    assert.deepEqual(shown, [end]);
    assert.equal(sources.size, 1);
  } finally {
    pool.dispose();
  }
  assert.equal(sources.size + layers.size + events.size, 0);
});
