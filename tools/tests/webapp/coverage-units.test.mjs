import assert from "node:assert/strict";
import test from "node:test";
import { formatReading } from "../../../site/app/coverage-units.js";

test("converts common temperature units", () => {
  assert.equal(formatReading(273.15, "K", true), "0 °C");
  assert.equal(formatReading(20, "°C", false), "68 °F");
  assert.equal(formatReading(32, "degF", true), "0 °C");
});

test("converts common wind and precipitation units", () => {
  assert.equal(formatReading(10, "m/s", false), "22.4 mph");
  assert.equal(formatReading(36, "km/h", true), "10 m/s");
  assert.equal(formatReading(25.4, "mm", false), "1 in");
  assert.equal(formatReading(1, "inches", true), "25.4 mm");
});

test("keeps missing values, text, and unknown units readable", () => {
  assert.equal(formatReading("--", "K", true), "--");
  assert.equal(formatReading("trace", "mm", true), "trace mm");
  assert.equal(formatReading("3.5", "widget", false), "3.5 widget");
  assert.equal(formatReading(12, "", true), "12");
});
