// Android UsIdentifyBoundary, derived from U.S. Census 2024 cartographic state
// boundaries. Used for local routing only, not legal borders or marine coverage.
const RESOURCE = new URL("./data/us-identify-boundary.bin.gz", import.meta.url);
const SCALE = 1_000_000;
let polygonsPromise;

function parse(bytes) {
  const view = new DataView(bytes);
  let offset = 0;
  const int32 = () => {
    if (offset + 4 > view.byteLength) throw new Error("Truncated US boundary data");
    const value = view.getInt32(offset, false);
    offset += 4;
    return value;
  };
  if (int32() !== 1) throw new Error("Unsupported US boundary data version");
  const count = int32();
  if (count < 1 || count > 10_000) throw new Error("Invalid US boundary polygon count");
  const polygons = [];
  for (let p = 0; p < count; p++) {
    const ringCount = int32();
    if (ringCount < 1 || ringCount > 10_000) throw new Error("Invalid US boundary ring count");
    const rings = [];
    let minLon = Infinity, minLat = Infinity, maxLon = -Infinity, maxLat = -Infinity;
    for (let r = 0; r < ringCount; r++) {
      const pointCount = int32();
      if (pointCount < 4 || pointCount > 1_000_000) throw new Error("Invalid US boundary point count");
      const points = new Int32Array(pointCount * 2);
      for (let i = 0; i < points.length; i++) {
        points[i] = int32();
        if (r === 0) {
          const coord = points[i];
          if (i % 2 === 0) { minLon = Math.min(minLon, coord); maxLon = Math.max(maxLon, coord); }
          else { minLat = Math.min(minLat, coord); maxLat = Math.max(maxLat, coord); }
        }
      }
      rings.push(points);
    }
    polygons.push({ rings, minLon, minLat, maxLon, maxLat });
  }
  if (offset !== view.byteLength) throw new Error("Unexpected trailing US boundary data");
  return polygons;
}

function inside(points, x, y) {
  let previous = points.length - 2;
  let result = false;
  for (let i = 0; i < points.length; i += 2) {
    const xi = points[i], yi = points[i + 1];
    const xj = points[previous], yj = points[previous + 1];
    const cross = (x - xi) * (yj - yi) - (y - yi) * (xj - xi);
    if (Math.abs(cross) < 1e-6 && x >= Math.min(xi, xj) && x <= Math.max(xi, xj) &&
        y >= Math.min(yi, yj) && y <= Math.max(yi, yj)) return true;
    if ((yi > y) !== (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) result = !result;
    previous = i;
  }
  return result;
}

async function loadPolygons() {
  const response = await fetch(RESOURCE, { method: "GET", credentials: "same-origin" });
  if (!response.ok) throw new Error(`US boundary request failed (${response.status})`);
  if (typeof DecompressionStream !== "function") throw new Error("Gzip decompression is unavailable");
  const stream = response.body?.pipeThrough(new DecompressionStream("gzip"));
  if (!stream) throw new Error("US boundary response has no body");
  return parse(await new Response(stream).arrayBuffer());
}

export async function inCoverage(lat, lon) {
  if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) return false;
  polygonsPromise ??= loadPolygons().catch(error => { polygonsPromise = undefined; throw error; });
  const polygons = await polygonsPromise;
  const x = lon * SCALE, y = lat * SCALE;
  return polygons.some(({ rings, minLon, minLat, maxLon, maxLat }) =>
    x >= minLon && x <= maxLon && y >= minLat && y <= maxLat &&
    inside(rings[0], x, y) && !rings.slice(1).some(ring => inside(ring, x, y)));
}
