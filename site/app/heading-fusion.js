export const HEADING_FRESHNESS_MS = 3000;
export const GPS_ENGAGE_SPEED_MPS = 2.2;
export const GPS_DISENGAGE_SPEED_MPS = 1.2;
export const HEADING_SMOOTHING_ALPHA = 0.25;

export function normalizeHeading(degrees) {
  if (!Number.isFinite(degrees)) return null;
  return ((degrees % 360) + 360) % 360;
}

export function smoothHeading(previous, next, alpha = HEADING_SMOOTHING_ALPHA) {
  const target = normalizeHeading(next);
  if (target === null) return normalizeHeading(previous);
  const current = normalizeHeading(previous);
  // Antipodal vectors have no unique shortest turn. Avoid locking on the old course.
  if (current === null || Math.abs(target - current) === 180) return target;
  const amount = Math.min(1, Math.max(0, Number(alpha) || 0));
  const radians = Math.PI / 180;
  const x = (1 - amount) * Math.cos(current * radians) + amount * Math.cos(target * radians);
  const y = (1 - amount) * Math.sin(current * radians) + amount * Math.sin(target * radians);
  if (Math.hypot(x, y) < 1e-9) return target;
  return normalizeHeading(Math.atan2(y, x) / radians);
}

export function createHeadingFusion({ mode = "AUTO", now = () => Date.now(), alpha = HEADING_SMOOTHING_ALPHA } = {}) {
  let selectedMode = ["AUTO", "GPS_ONLY", "COMPASS_ONLY"].includes(mode) ? mode : "AUTO";
  let gps = null;
  let compass = null;
  let gpsEngaged = false;
  let smoothed = null;
  let smoothedSource = null;
  let smoothedTimestamp = null;

  function updateCompass(heading, timestamp = now()) {
    const value = normalizeHeading(heading);
    if (value !== null && Number.isFinite(timestamp)) compass = { value, timestamp };
  }

  function updateGps(heading, speedMps, timestamp = now()) {
    if (Number.isFinite(speedMps)) {
      if (speedMps >= GPS_ENGAGE_SPEED_MPS) gpsEngaged = true;
      else if (speedMps <= GPS_DISENGAGE_SPEED_MPS) gpsEngaged = false;
    }
    const value = normalizeHeading(heading);
    gps = value !== null && Number.isFinite(speedMps) && Number.isFinite(timestamp)
      ? { value, speedMps, timestamp } : null;
  }

  function setMode(value) {
    if (!["AUTO", "GPS_ONLY", "COMPASS_ONLY"].includes(value)) return false;
    selectedMode = value;
    return true;
  }

  function getHeading(timestamp = now()) {
    const gpsFresh = gps !== null && timestamp >= gps.timestamp && timestamp - gps.timestamp <= HEADING_FRESHNESS_MS;
    const compassFresh = compass !== null && timestamp >= compass.timestamp && timestamp - compass.timestamp <= HEADING_FRESHNESS_MS;
    let source = null;
    let value = null;
    if (selectedMode === "GPS_ONLY") {
      if (gpsFresh) [value, source] = [gps.value, "gps"];
    } else if (selectedMode === "COMPASS_ONLY") {
      if (compassFresh) [value, source] = [compass.value, "compass"];
    } else if (gpsFresh && gpsEngaged) {
      [value, source] = [gps.value, "gps"];
    } else if (compassFresh) {
      [value, source] = [compass.value, "compass"];
    }
    if (value === null) {
      smoothed = null;
      smoothedSource = null;
      smoothedTimestamp = null;
      return null;
    }
    const observation = source === "gps" ? gps : compass;
    if (source !== smoothedSource || observation.timestamp !== smoothedTimestamp) {
      smoothed = smoothHeading(smoothed, value, alpha);
      smoothedSource = source;
      smoothedTimestamp = observation.timestamp;
    }
    return { degrees: smoothed, source, timestamp: observation.timestamp };
  }

  return { updateCompass, updateGps, setMode, getHeading };
}

export function orientationHeading(event, screenAngle = globalThis.screen?.orientation?.angle ?? 0) {
  if (Number.isFinite(event?.webkitCompassHeading)) return normalizeHeading(event.webkitCompassHeading);
  if ((event?.absolute !== true && event?.type !== "deviceorientationabsolute") || !Number.isFinite(event.alpha)) return null;
  return normalizeHeading(360 - event.alpha + (Number.isFinite(screenAngle) ? screenAngle : 0));
}
