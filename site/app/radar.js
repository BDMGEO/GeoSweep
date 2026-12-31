const METADATA_URL = "https://mesonet.agron.iastate.edu/data/gis/images/4326/USCOMP/n0q_0.json";
const ARCHIVE_START_MS = Date.UTC(2012, 0, 1);
const STALE_AFTER_MS = 10 * 60 * 1000;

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
  if (!Number.isFinite(timestamp) || timestamp < ARCHIVE_START_MS || timestamp > Date.now() ||
      timestamp % (5 * 60 * 1000) !== 0) {
    throw new Error("IEM radar scan time is invalid");
  }
  return timestamp;
}

/** Format an acquisition time in UTC and mark scans ten minutes old or older. */
export function scanLabel(ms, now = Date.now()) {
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
