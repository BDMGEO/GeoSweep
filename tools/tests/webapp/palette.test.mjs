import assert from "node:assert/strict";
import test from "node:test";
import { remap, recolor } from "../../../site/app/palette.js";

test("remaps Classic NEXRAD stops to the Kotlin CUD stops and preserves alpha", () => {
  const source = new Uint8ClampedArray([
    0x04, 0xe9, 0xe7, 255,
    0x01, 0x9f, 0xf4, 128,
    0x02, 0xfd, 0x02, 255,
    0xfd, 0xf8, 0x02, 255,
    0xfd, 0x00, 0x00, 255,
    0xf8, 0x00, 0xfd, 255
  ]);
  assert.deepEqual([...remap(source)], [
    0x56, 0xb4, 0xe9, 255,
    0x00, 0x72, 0xb2, 128,
    0xf0, 0xe4, 0x42, 255,
    0xe6, 0x9f, 0x00, 255,
    0xd5, 0x5e, 0x00, 255,
    0xcc, 0x79, 0xa7, 255
  ]);
  assert.deepEqual([...source.slice(0, 4)], [0x04, 0xe9, 0xe7, 255]);
});

test("keeps transparent RGBA bytes untouched and approximates opaque unknown colors", () => {
  const transparent = [23, 45, 67, 0];
  const mapped = remap(new Uint8Array([...transparent, 4, 233, 231, 64]));
  assert.deepEqual([...mapped.slice(0, 4)], transparent);
  assert.deepEqual([...mapped.slice(4)], [0x56, 0xb4, 0xe9, 64]);
});

test("rejects malformed pixel buffers", () => {
  assert.throws(() => remap([1, 2, 3, 4]), TypeError);
  assert.throws(() => remap(new Uint8Array([1, 2, 3])), RangeError);
});

test("recolors a decoded PNG and releases its bitmap", async () => {
  const originals = {
    createImageBitmap: globalThis.createImageBitmap,
    OffscreenCanvas: globalThis.OffscreenCanvas
  };
  let closed = false;
  const pixels = new Uint8ClampedArray([4, 233, 231, 0, 4, 233, 231, 255]);
  class MockCanvas {
    constructor(width, height) { this.width = width; this.height = height; }
    getContext() {
      return {
        drawImage() {},
        getImageData() { return { data: pixels }; },
        putImageData() {}
      };
    }
    async convertToBlob() { return new Blob([Uint8Array.of(137, 80, 78, 71)]); }
  }
  globalThis.createImageBitmap = async () => ({ width: 2, height: 1, close() { closed = true; } });
  globalThis.OffscreenCanvas = MockCanvas;
  try {
    const png = await recolor(new ArrayBuffer(1));
    assert.ok(png instanceof ArrayBuffer);
    assert.deepEqual([...new Uint8Array(png)], [137, 80, 78, 71]);
    assert.deepEqual([...pixels], [4, 233, 231, 0, 0x56, 0xb4, 0xe9, 255]);
    assert.equal(closed, true);
  } finally {
    if (originals.createImageBitmap === undefined) delete globalThis.createImageBitmap;
    else globalThis.createImageBitmap = originals.createImageBitmap;
    if (originals.OffscreenCanvas === undefined) delete globalThis.OffscreenCanvas;
    else globalThis.OffscreenCanvas = originals.OffscreenCanvas;
  }
});
