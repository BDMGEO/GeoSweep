import assert from "node:assert/strict";
import test from "node:test";
import { buildAndroidIntentHref, parseWebDeepLink } from "../../../site/app/deep-links.js";

test("parses a safe /open location and preset and builds the Android intent", () => {
  const target = parseWebDeepLink("https://geosweep.app/open?lat=40.25&lon=-105.5&zoom=8.25&preset=radar.v1");
  assert.deepEqual(target, {
    latitude: 40.25, longitude: -105.5, zoom: 8.25, presetId: "radar.v1",
    route: "open",
    query: "lat=40.25000&lon=-105.50000&zoom=8.3&preset=radar.v1"
  });
  assert.match(buildAndroidIntentHref("https://geosweep.app/open?lat=40.25&lon=-105.5&zoom=8.25&preset=radar.v1"), /^intent:\/\/geosweep\.app\/open\?/);
  assert.match(buildAndroidIntentHref("https://geosweep.app/open?lat=40.25&lon=-105.5"), /package=app\.geosweep/);
});

test("accepts preset-only links and the Android layer alias", () => {
  assert.deepEqual(parseWebDeepLink("https://geosweep.app/open/?layer=base_1"), {
    latitude: null, longitude: null, zoom: null, presetId: "base_1", route: "open", query: "preset=base_1"
  });
});

test("parses the web app URL with the same safe target fields", () => {
  const target = parseWebDeepLink("https://geosweep.app/app/?lat=40&lon=-105&preset=radar");
  assert.equal(target.route, "app");
  assert.equal(target.latitude, 40);
  assert.equal(target.longitude, -105);
  assert.equal(buildAndroidIntentHref("https://geosweep.app/app/?lat=40&lon=-105"), null);
});

test("rejects unsupported origins, paths, schemes, credentials, and invalid values", () => {
  for (const value of [
    "http://geosweep.app/open?lat=1&lon=2",
    "https://evil.example/open?lat=1&lon=2",
    "https://user@geosweep.app/open?lat=1&lon=2",
    "https://geosweep.app.evil.example/open?lat=1&lon=2",
    "https://geosweep.app/open/../beta.html?lat=1&lon=2",
    "https://geosweep.app/open?lat=91&lon=2",
    "https://geosweep.app/open?lat=1e2&lon=2",
    "https://geosweep.app/open?lat=1&lon=2&preset=bad%20id",
    "https://geosweep.app/open?lat=1"
  ]) assert.equal(parseWebDeepLink(value), null, value);
  assert.equal(parseWebDeepLink("x".repeat(2049)), null);
  assert.equal(buildAndroidIntentHref("https://evil.example/open?lat=1&lon=2"), null);
});
