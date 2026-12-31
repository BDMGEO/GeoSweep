// Match RangeRingGeometryBuilder. Changing units only changes the labels.
const miles = [1, 2.5, 5];
const radians = Math.PI / 180;
const steps = 72;

function circle(lon, lat, distance) {
  const angle = distance / 6371008.8;
  const sinLat = Math.sin(lat * radians);
  const cosLat = Math.cos(lat * radians);
  const points = [];
  for (let i = 0; i < steps; i++) {
    const bearing = i * 2 * Math.PI / steps;
    const sinY = sinLat * Math.cos(angle) + cosLat * Math.sin(angle) * Math.cos(bearing);
    const y = Math.asin(Math.max(-1, Math.min(1, sinY)));
    const dx = Math.atan2(
      Math.sin(bearing) * Math.sin(angle) * cosLat,
      Math.cos(angle) - sinLat * Math.sin(y)
    );
    points.push([((lon + dx / radians + 540) % 360) - 180, y / radians]);
  }
  points.push(points[0]);
  return points;
}

function splitAtAntimeridian(points) {
  const lines = [];
  let line = [points[0]];
  for (let i = 1; i < points.length; i++) {
    const [x, y] = points[i - 1];
    const [nextX, nextY] = points[i];
    const delta = nextX - x;
    if (Math.abs(delta) > 180) {
      // Interpolate in the adjacent world, then resume at the opposite edge.
      const edge = x > 0 ? 180 : -180;
      const fraction = (edge - x) / (delta + 2 * edge);
      const crossing = y + fraction * (nextY - y);
      if (x !== edge) line.push([edge, crossing]);
      if (line.length > 1) lines.push(line);
      line = [[-edge, crossing]];
      if (nextX === -edge) continue;
    }
    line.push(points[i]);
  }
  if (line.length > 1) lines.push(line);
  return lines;
}

export function rings(lon, lat, metric = false) {
  if (!Number.isFinite(lon) || !Number.isFinite(lat) || Math.abs(lat) > 90) {
    throw new RangeError("Invalid range ring center");
  }
  // Panning across multiple world copies can yield unwrapped longitudes.
  const center = lon % 360;
  return {
    type: "FeatureCollection",
    features: miles.map((radius, index) => ({
      type: "Feature",
      properties: {
        index,
        label: metric ? (radius * 1.609344).toFixed(1) + " km" : radius + " mi"
      },
      geometry: {
        type: "MultiLineString",
        coordinates: splitAtAntimeridian(circle(center, lat, radius * 1609.344))
      }
    }))
  };
}
