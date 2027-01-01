let offset = 0;
export const radarNow = () => Date.now() + offset;
export const clockOffset = () => offset;

export function estimateOffset(header, start, end) {
  const server = Date.parse(header);
  const delta = server - Math.round((start + end) / 2);
  if (!Number.isFinite(delta) || Math.abs(delta) > 86400000 || end < start || end - start > 5000) return 0;
  return Math.abs(delta) < 2000 ? 0 : delta;
}

// The shell worker intentionally ignores this HEAD probe. No third-party clock inputs.
export async function syncClock() {
  const start = Date.now();
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 5000);
  try {
    const response = await fetch("./index.html", {
      method: "HEAD", cache: "no-store", credentials: "omit", redirect: "error", signal: controller.signal
    });
    if (response.ok && !Number(response.headers.get("age"))) {
      offset = estimateOffset(response.headers.get("date"), start, Date.now());
    }
  } catch { /* Continue using the device clock offline. */ }
  finally { clearTimeout(timeout); }
}

const METADATA_URL = "https://iem.weather.im/data/gis/images/4326/USCOMP/n0q_0.json";
const ARCHIVE_START_MS = Date.UTC(2012, 0, 1);
const STALE_AFTER_MS = 10 * 60 * 1000;

// Only describe the scan as live once its raster is on screen.
export function radarStatus({ current, pending, playing, lastScan, scanUnavailable }, now = radarNow()) {
  if (!current || (pending && !playing)) return { label: "Loading radar…", state: "" };
  if (current.time != null) {
    const time = new Date(current.time).toISOString().slice(11, 16);
    return { label: (playing ? "PLAY " : "PAUSED ") + time + " UTC", state: "history" };
  }
  if (playing && pending) return { label: "Buffering…", state: "" };
  if (!lastScan) return scanUnavailable
    ? { label: "Scan time unavailable", state: "stale" }
    : { label: "Checking radar…", state: "" };
  if (now - lastScan >= STALE_AFTER_MS) {
    return { label: "STALE -" + Math.floor((now - lastScan) / 60000) + "m", state: "stale" };
  }
  const time = new Date(lastScan).toISOString().slice(11, 16);
  return scanUnavailable
    ? { label: "Last known " + time + " UTC", state: "stale" }
    : { label: "LIVE " + time + " UTC", state: "live" };
}

/** Fetch the published IEM USCOMP N0Q acquisition time, in epoch milliseconds. */
export async function scanTime(signal) {
  const response = await fetch(METADATA_URL, {
    cache: "no-store",
    credentials: "omit",
    signal
  });
  if (!response.ok || response.url !== METADATA_URL) {
    throw new Error("IEM radar metadata request failed");
  }

  const document = await response.json();
  const meta = document?.meta;
  if (meta?.site !== "USCOMP" || meta?.product !== "N0Q" || typeof meta.valid !== "string") {
    throw new Error("IEM radar metadata is invalid");
  }

  const timestamp = Date.parse(meta.valid);
  if (!Number.isFinite(timestamp) || timestamp < ARCHIVE_START_MS || timestamp > radarNow() ||
      timestamp % (5 * 60 * 1000) !== 0) {
    throw new Error("IEM radar scan time is invalid");
  }
  return timestamp;
}

/** Format an acquisition time in UTC and mark scans ten minutes old or older. */
export function scanLabel(ms, now = radarNow()) {
  if (!Number.isFinite(ms) || !Number.isFinite(now)) throw new RangeError("Invalid radar scan time");
  const time = new Date(ms);
  if (!Number.isFinite(time.getTime())) throw new RangeError("Invalid radar scan time");
  const hhmm = new Intl.DateTimeFormat("en-GB", {
    timeZone: "UTC",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23"
  }).format(time);
  return `Scan ${hhmm} UTC${now - ms >= STALE_AFTER_MS ? " · STALE" : ""}`;
}
