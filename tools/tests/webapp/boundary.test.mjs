import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import { inCoverage } from "../../../site/app/boundary.js";

const asset = await readFile(new URL("../../../site/app/data/us-identify-boundary.bin.gz", import.meta.url));
const resourceFetch = async (url, options) => {
  assert.equal(new URL(url).origin, "null");
  assert.equal(options.credentials, "same-origin");
  return new Response(asset, { status: 200 });
};

test("uses the real Android boundary asset for representative points", async () => {
  const originalFetch = globalThis.fetch;
  try {
    globalThis.fetch = resourceFetch;
    const android = await readFile(new URL("../../../app/src/main/resources/us-identify-boundary.bin.gz", import.meta.url));
    assert.deepEqual(asset, android);
    assert.equal(await inCoverage(39, -98), true);
    assert.equal(await inCoverage(51.5, -0.1), false);
    assert.equal(await inCoverage(95, -98), false);
    assert.equal(await inCoverage(Number.NaN, -98), false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("throws on a bad resource and retries after the resource becomes available", async () => {
  const originalFetch = globalThis.fetch;
  const isolated = await import("../../../site/app/boundary.js?retry-test");
  try {
    globalThis.fetch = async () => new Response(new Uint8Array([1, 2, 3]));
    await assert.rejects(isolated.inCoverage(39, -98));
    globalThis.fetch = resourceFetch;
    assert.equal(await isolated.inCoverage(39, -98), true);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
