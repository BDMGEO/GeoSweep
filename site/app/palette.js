/**
 * Browser-side IEM radar recoloring.
 *
 * IEM tiles contain rendered RGB rather than reflectivity values, so this maps
 * each opaque pixel to its nearest Classic NEXRAD legend stop in RGB space,
 * then substitutes the matching CUD stop. Intermediate and unknown RGB values
 * are therefore approximated by the nearest stop; this is not a dBZ lookup.
 */
const CLASSIC = [
  [0x04, 0xe9, 0xe7],
  [0x01, 0x9f, 0xf4],
  [0x02, 0xfd, 0x02],
  [0xfd, 0xf8, 0x02],
  [0xfd, 0x00, 0x00],
  [0xf8, 0x00, 0xfd]
];

const CUD = [
  [0x56, 0xb4, 0xe9],
  [0x00, 0x72, 0xb2],
  [0xf0, 0xe4, 0x42],
  [0xe6, 0x9f, 0x00],
  [0xd5, 0x5e, 0x00],
  [0xcc, 0x79, 0xa7]
];

/** Return a new RGBA buffer, leaving transparent pixels and alpha untouched. */
export function remap(rgba) {
  if (!(rgba instanceof Uint8Array) && !(rgba instanceof Uint8ClampedArray)) {
    throw new TypeError("RGBA pixels must be a Uint8Array or Uint8ClampedArray");
  }
  if (rgba.length % 4 !== 0) throw new RangeError("RGBA pixel data length must be divisible by four");

  const output = new Uint8ClampedArray(rgba);
  for (let offset = 0; offset < rgba.length; offset += 4) {
    const red = rgba[offset];
    const green = rgba[offset + 1];
    const blue = rgba[offset + 2];
    const alpha = rgba[offset + 3];
    if (alpha === 0) continue;

    let closest = 0;
    let distance = Infinity;
    for (let i = 0; i < CLASSIC.length; i++) {
      const dr = red - CLASSIC[i][0];
      const dg = green - CLASSIC[i][1];
      const db = blue - CLASSIC[i][2];
      const candidate = dr * dr + dg * dg + db * db;
      if (candidate < distance) {
        distance = candidate;
        closest = i;
      }
    }
    output[offset] = CUD[closest][0];
    output[offset + 1] = CUD[closest][1];
    output[offset + 2] = CUD[closest][2];
    output[offset + 3] = alpha;
  }
  return output;
}

function canvasFor(width, height) {
  if (typeof OffscreenCanvas === "function") return new OffscreenCanvas(width, height);
  if (typeof document !== "undefined" && typeof document.createElement === "function") {
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    return canvas;
  }
  throw new Error("Canvas APIs are unavailable");
}

function canvasPng(canvas) {
  if (typeof canvas.convertToBlob === "function") return canvas.convertToBlob({ type: "image/png" });
  if (typeof canvas.toBlob === "function") {
    return new Promise((resolve, reject) => {
      canvas.toBlob(blob => blob ? resolve(blob) : reject(new Error("PNG encoding failed")), "image/png");
    });
  }
  throw new Error("Canvas PNG encoding is unavailable");
}

/** Decode an IEM PNG, replace radar colors, and encode a PNG ArrayBuffer. */
export async function recolor(buffer) {
  if (!(buffer instanceof ArrayBuffer) && !ArrayBuffer.isView(buffer)) {
    throw new TypeError("Radar image must be an ArrayBuffer or typed array");
  }
  if (typeof createImageBitmap !== "function") throw new Error("ImageBitmap decoding is unavailable");

  const source = ArrayBuffer.isView(buffer)
    ? buffer.buffer.slice(buffer.byteOffset, buffer.byteOffset + buffer.byteLength)
    : buffer;
  const bitmap = await createImageBitmap(new Blob([source], { type: "image/png" }));
  try {
    const canvas = canvasFor(bitmap.width, bitmap.height);
    const context = canvas.getContext("2d", { willReadFrequently: true });
    if (!context) throw new Error("Canvas 2D context is unavailable");
    context.drawImage(bitmap, 0, 0);
    const image = context.getImageData(0, 0, bitmap.width, bitmap.height);
    image.data.set(remap(image.data));
    context.putImageData(image, 0, 0);
    const blob = await canvasPng(canvas);
    return blob.arrayBuffer();
  } finally {
    if (typeof bitmap.close === "function") bitmap.close();
  }
}
