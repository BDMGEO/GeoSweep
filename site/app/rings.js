// Match RangeRingGeometryBuilder. Changing units only changes the labels.
const miles = [1, 2.5, 5];
const radians = Math.PI / 180;
const steps = 72;

// Reserve space for the longest ring label and its halo in CSS pixels.
export function visibleRingLabels(points, center) {
  const visible = points.map(() => false);
  const accepted = [];
  for (let i = points.length - 1; i >= 0; i--) {
    const point = points[i];
    // Allow room for the reticle halo and the centered distance label.
    if (!point || Math.hypot(point.x - center.x, point.y - center.y) < 32) continue;
    if (accepted.some(other => Math.abs(point.x - other.x) < 80 && Math.abs(point.y - other.y) < 24)) continue;
    visible[i] = true;
    accepted.push(point);
  }
  return visible;
}

function destination(lon, lat, distance, bearing) {
  const angle = distance / 6371008.8;
  const sinLat = Math.sin(lat * radians);
  const cosLat = Math.cos(lat * radians);
  const sinY = sinLat * Math.cos(angle) + cosLat * Math.sin(angle) * Math.cos(bearing);
  const y = Math.asin(Math.max(-1, Math.min(1, sinY)));
  const dx = Math.atan2(
    Math.sin(bearing) * Math.sin(angle) * cosLat,
    Math.cos(angle) - sinLat * Math.sin(y)
  );
  return [((lon + dx / radians + 540) % 360) - 180, y / radians];
}

function circle(lon, lat, distance) {
  const points = Array.from({ length: steps }, (_, i) =>
    destination(lon, lat, distance, i * 2 * Math.PI / steps));
  points.push(points[0]);
  return points;
}

// Match Android's fixed angular dash count and duty cycle, including its midpoint.
function dashedCircle(lon, lat, distance, count, fraction) {
  const cycle = 2 * Math.PI / count;
  return Array.from({ length: count }, (_, i) => {
    const start = i * cycle;
    return [0, 0.5, 1].map(part =>
      destination(lon, lat, distance, start + cycle * fraction * part));
  }).flatMap(splitAtAntimeridian);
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

export function rings(lon, lat, metric = false, dashed = true) {
  if (!Number.isFinite(lon) || !Number.isFinite(lat) || Math.abs(lat) > 90) {
    throw new RangeError("Invalid range ring center");
  }
  // Panning across multiple world copies can yield unwrapped longitudes.
  const center = lon % 360;
  return {
    type: "FeatureCollection",
    features: miles.map((radius, index) => {
      const points = circle(center, lat, radius * 1609.344);
      return {
        type: "Feature",
        properties: {
          index,
          label: metric ? (radius * 1.609344).toFixed(1) + " km" : radius + " mi",
          labelPosition: points[60] // Android's 300-degree label bearing.
        },
        geometry: {
          type: "MultiLineString",
          coordinates: dashed && index > 0
            ? dashedCircle(center, lat, radius * 1609.344, index === 1 ? 32 : 60, index === 1 ? 0.45 : 0.35)
            : splitAtAntimeridian(points)
        }
      };
    })
  };
}
