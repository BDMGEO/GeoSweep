import test from "node:test";
import assert from "node:assert/strict";
import {
  createHeadingFusion, normalizeHeading, orientationHeading, smoothHeading,
  HEADING_FRESHNESS_MS, GPS_ENGAGE_SPEED_MPS, GPS_DISENGAGE_SPEED_MPS
} from "../../../site/app/heading-fusion.js";

test("heading normalization and circular smoothing cross north correctly", () => {
  assert.equal(normalizeHeading(-1), 359);
  assert.equal(normalizeHeading(721), 1);
  assert.ok(smoothHeading(359, 1) < 1 || smoothHeading(359, 1) > 359);
  assert.ok(Math.abs(smoothHeading(90, 270) - 270) < 1e-8);
});

test("AUTO engages GPS at 2.2 m/s and returns to compass at 1.2 m/s", () => {
  let now = 1000;
  const fusion = createHeadingFusion({ now: () => now });
  fusion.updateCompass(10, now);
  fusion.updateGps(90, GPS_ENGAGE_SPEED_MPS, now);
  assert.equal(fusion.getHeading(now).source, "gps");
  fusion.updateGps(80, GPS_ENGAGE_SPEED_MPS - 0.2, now + 1);
  assert.equal(fusion.getHeading(now + 1).source, "gps", "hysteresis holds between thresholds");
  fusion.updateGps(null, GPS_DISENGAGE_SPEED_MPS, now + 2);
  assert.equal(fusion.getHeading(now + 2).source, "compass");
});

test("modes select one source and observations expire after three seconds", () => {
  let now = 500;
  const fusion = createHeadingFusion({ now: () => now });
  fusion.updateCompass(270, now);
  fusion.updateGps(40, 5, now);
  fusion.setMode("COMPASS_ONLY");
  assert.equal(fusion.getHeading(now).source, "compass");
  fusion.setMode("GPS_ONLY");
  assert.equal(fusion.getHeading(now).source, "gps");
  now += HEADING_FRESHNESS_MS + 1;
  assert.equal(fusion.getHeading(now), null);
});

test("orientation uses iOS compass heading or absolute alpha", () => {
  assert.equal(orientationHeading({ webkitCompassHeading: 42 }), 42);
  assert.equal(orientationHeading({ absolute: true, alpha: 90 }, 0), 270);
  assert.equal(orientationHeading({ type: "deviceorientationabsolute", absolute: false, alpha: 90 }, 0), 270);
  assert.equal(orientationHeading({ absolute: false, alpha: 90 }), null);
  assert.equal(orientationHeading({ absolute: true, alpha: 90 }, 90), 0);
});
