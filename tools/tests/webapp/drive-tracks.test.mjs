import test from "node:test";
import assert from "node:assert/strict";
import { trackFeature, serializeTracks } from "../../../site/app/drive-tracks.js";

test("trackFeature emits only location and Android-compatible metadata", () => {
  const feature = trackFeature({ latitude: 40, longitude: -105, bearingDegrees: 12, speedMps: 3, timestampEpochMs: 1234, secret: "omit" });
  assert.deepEqual(feature, {
    type: "Feature", properties: { timestampEpochMs: 1234, bearingDegrees: 12, speedMps: 3 },
    geometry: { type: "Point", coordinates: [-105, 40] }
  });
});

test("trackFeature rejects invalid coordinates and supports browser positions", () => {
  assert.equal(trackFeature({ latitude: 91, longitude: 0 }), null);
  assert.equal(trackFeature({ coords: { latitude: 40, longitude: -105, heading: null, speed: 2 }, timestamp: 10 }).properties.speedMps, 2);
});

test("serializeTracks emits RFC 8142 records and rejects oversized collections", () => {
  const line = serializeTracks([trackFeature({ latitude: 1, longitude: 2, timestampEpochMs: 3 })]);
  assert.equal(line, '\u001e{"type":"Feature","properties":{"timestampEpochMs":3},"geometry":{"type":"Point","coordinates":[2,1]}}\n');
  assert.throws(() => serializeTracks(Array(20001).fill({})), RangeError);
  const full = serializeTracks(Array(20000).fill(trackFeature({ latitude: 1, longitude: 2, timestampEpochMs: 3 })));
  assert.equal(full.split("\u001e").length - 1, 20000);
  assert.ok(Buffer.byteLength(full) <= 8 * 1024 * 1024);
});
