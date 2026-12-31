const MAX_ZOOM = 14;
const MAX_REGIONS = 8;
const MAX_TILES = 20_000;
const MAX_BYTES = 256 * 1024 * 1024;
const HEADROOM_BYTES = 150 * 1024 * 1024;
const TILE_ESTIMATE_BYTES = 25 * 1024;
const MAX_LATITUDE = 85.0511287798066;

function finiteNumber(value, name) {
  if (typeof value !== "number" || !Number.isFinite(value)) throw new TypeError(`${name} must be a finite number`);
  return value;
}

function latitudeY(latitude, n) {
  const radians = Math.max(-MAX_LATITUDE, Math.min(MAX_LATITUDE, latitude)) * Math.PI / 180;
  return (1 - Math.asinh(Math.tan(radians)) / Math.PI) / 2 * n;
}

function wrappedRanges(west, east) {
  if (west < east) return [[west, east]];
  if (west > east) return [[west, 180], [-180, east]];
  return [[west, east]];
}

function tileRanges(ranges, n) {
  const intervals = ranges.filter(([west, east]) => west < east).map(([west, east]) => [
    Math.max(0, Math.min(n - 1, Math.floor((west + 180) / 360 * n))),
    Math.max(0, Math.min(n - 1, Math.ceil((east + 180) / 360 * n) - 1))
  ]).filter(([start, end]) => start <= end).sort((a, b) => a[0] - b[0]);
  const merged = [];
  for (const interval of intervals) {
    const previous = merged[merged.length - 1];
    if (previous && interval[0] <= previous[1] + 1) previous[1] = Math.max(previous[1], interval[1]);
    else merged.push(interval.slice());
  }
  return merged;
}

export function planRegion(bounds, minZoom, maxZoom, regions, { quota, usage } = {}) {
  if (!Array.isArray(bounds) || bounds.length !== 4) throw new TypeError("bounds must be [west, south, east, north]");
  const [west, south, east, north] = bounds.map((value, index) => finiteNumber(value, `bounds[${index}]`));
  if (west < -180 || west > 180 || east < -180 || east > 180 || south < -90 || north > 90 || south > north) {
    throw new RangeError("bounds are outside longitude/latitude limits or have inverted latitudes");
  }
  if (west === east || (west === 180 && east === -180) || south === north || north <= -MAX_LATITUDE || south >= MAX_LATITUDE) throw new RangeError("bounds must have nonzero area");
  if (!Number.isInteger(minZoom) || !Number.isInteger(maxZoom) || minZoom < 0 || maxZoom > MAX_ZOOM || minZoom > maxZoom) {
    throw new RangeError(`zoom range must be integers from 0 through ${MAX_ZOOM}`);
  }
  if (!Array.isArray(regions)) throw new TypeError("regions must be an array");
  if (regions.length >= MAX_REGIONS) throw new RangeError(`at most ${MAX_REGIONS} regions are allowed`);
  if (typeof quota !== "number" || !Number.isFinite(quota) || quota < 0 || typeof usage !== "number" || !Number.isFinite(usage) || usage < 0 || usage > quota) {
    throw new RangeError("valid storage quota and usage are required");
  }

  let existingTiles = 0;
  let existingBytes = 0;
  for (const region of regions) {
    if (!region || !Number.isSafeInteger(region.count) || region.count < 0 || !Number.isFinite(region.bytes) || region.bytes < 0) {
      throw new TypeError("each stored region must have nonnegative count and bytes");
    }
    existingTiles += region.count;
    existingBytes += region.bytes;
  }
  if (existingTiles > MAX_TILES || existingBytes > MAX_BYTES) throw new RangeError("stored regions exceed offline limits");

  const ranges = wrappedRanges(west, east);
  const matrix = [];
  let estimatedCount = 0;
  for (let z = minZoom; z <= maxZoom; z++) {
    const n = 2 ** z;
    const y0 = Math.max(0, Math.min(n - 1, Math.floor(latitudeY(north, n))));
    const y1 = Math.max(0, Math.min(n - 1, Math.ceil(latitudeY(south, n)) - 1));
    const rows = Math.max(0, y1 - y0 + 1);
    const intervals = tileRanges(ranges, n);
    matrix.push({ z, y0, y1, intervals });
    const columns = intervals.reduce((total, [x0, x1]) => total + x1 - x0 + 1, 0);
    estimatedCount += rows * columns;
    if (estimatedCount + existingTiles > MAX_TILES) throw new RangeError("region exceeds the cumulative 20,000 tile limit");
  }
  const estimatedBytes = estimatedCount * TILE_ESTIMATE_BYTES;
  if (existingBytes + estimatedBytes > MAX_BYTES) throw new RangeError("regions exceed the cumulative 256 MiB limit");
  if (estimatedBytes + HEADROOM_BYTES > quota - usage) throw new RangeError("insufficient storage quota headroom");

  const tiles = [];
  for (const { z, y0, y1, intervals } of matrix) {
    for (const [x0, x1] of intervals) {
      for (let x = x0; x <= x1; x++) {
        for (let y = y0; y <= y1; y++) tiles.push([z, x, y].join("/"));
      }
    }
  }
  return { tiles, bytes: estimatedBytes };
}
