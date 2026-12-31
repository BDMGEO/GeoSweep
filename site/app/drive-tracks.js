const MAX_TRACK_FEATURES = 20000;
const MAX_TRACK_BYTES = 8 * 1024 * 1024;
const encoder = new TextEncoder();

export function trackFeature(position) {
  if (!position || typeof position !== "object") return null;
  const coords = position.coords && typeof position.coords === "object" ? position.coords : position;
  const { latitude, longitude } = coords;
  if (!Number.isFinite(latitude) || latitude < -90 || latitude > 90 ||
      !Number.isFinite(longitude) || longitude < -180 || longitude > 180) return null;
  const time = position.timestampEpochMs ?? position.timestamp ?? Date.now();
  if (!Number.isFinite(time) || time < 0) return null;
  const properties = { timestampEpochMs: Math.trunc(time) };
  const bearing = coords.bearingDegrees ?? coords.heading;
  const speed = coords.speedMps ?? coords.speed;
  if (Number.isFinite(bearing)) properties.bearingDegrees = bearing;
  if (Number.isFinite(speed)) properties.speedMps = speed;
  return { type: "Feature", properties, geometry: { type: "Point", coordinates: [longitude, latitude] } };
}

export function serializeTracks(features) {
  if (!Array.isArray(features) || features.length > MAX_TRACK_FEATURES) throw new RangeError("Track export exceeds the 20,000 feature limit.");
  let output = "";
  let bytes = 0;
  for (const item of features) {
    const feature = normalize(item);
    const record = `\u001e${JSON.stringify(feature)}\n`;
    bytes += encoder.encode(record).byteLength;
    if (bytes > MAX_TRACK_BYTES) throw new RangeError("Track export exceeds the 8 MiB limit.");
    output += record;
  }
  return output;
}

function normalize(feature) {
  if (feature?.type !== "Feature" || feature.geometry?.type !== "Point" ||
      !Array.isArray(feature.geometry.coordinates) || feature.geometry.coordinates.length !== 2) throw new TypeError("Invalid track Feature.");
  const [longitude, latitude] = feature.geometry.coordinates;
  const { timestampEpochMs, bearingDegrees, speedMps } = feature.properties ?? {};
  if (!Number.isFinite(longitude) || longitude < -180 || longitude > 180 ||
      !Number.isFinite(latitude) || latitude < -90 || latitude > 90 ||
      !Number.isFinite(timestampEpochMs) || timestampEpochMs < 0 ||
      (bearingDegrees !== undefined && !Number.isFinite(bearingDegrees)) ||
      (speedMps !== undefined && !Number.isFinite(speedMps))) throw new TypeError("Invalid track properties.");
  const properties = { timestampEpochMs: Math.trunc(timestampEpochMs) };
  if (bearingDegrees !== undefined) properties.bearingDegrees = bearingDegrees;
  if (speedMps !== undefined) properties.speedMps = speedMps;
  return { type: "Feature", properties, geometry: { type: "Point", coordinates: [longitude, latitude] } };
}
