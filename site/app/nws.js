const API_ORIGIN = "https://api.weather.gov";
const MAX_BYTES = 512 * 1024;
const DEFAULT_429_COOLDOWN_MS = 30_000;
let cooldownUntil = 0;

function safeError(message) { return new Error(message); }
function validateCoordinate(lat, lon) {
  if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
    throw new TypeError("Weather coordinates are invalid");
  }
}
function checkedUrl(value) {
  let url;
  try { url = new URL(value); } catch { throw safeError("Weather service returned an invalid link"); }
  if (url.origin !== API_ORIGIN || url.protocol !== "https:" || url.username || url.password || url.port || url.hash || url.search) {
    throw safeError("Weather service returned an unsupported link");
  }
  return url.toString();
}
function applyCooldown(response) {
  const raw = response.headers.get("retry-after");
  const seconds = raw?.trim() ? Number(raw) : NaN;
  const date = raw?.trim() ? Date.parse(raw) : NaN;
  const delay = Number.isFinite(seconds) && seconds >= 0 ? seconds * 1000
    : Number.isFinite(date) ? Math.max(0, date - Date.now()) : DEFAULT_429_COOLDOWN_MS;
  cooldownUntil = Math.max(cooldownUntil, Date.now() + delay);
}
async function waitForCooldown(signal) {
  while (Date.now() < cooldownUntil) {
    signal?.throwIfAborted();
    await new Promise((resolve, reject) => {
      const timer = setTimeout(done, Math.min(cooldownUntil - Date.now(), 250));
      function done() { signal?.removeEventListener("abort", abort); resolve(); }
      function abort() { clearTimeout(timer); reject(new DOMException("The operation was aborted", "AbortError")); }
      signal?.addEventListener("abort", abort, { once: true });
    });
  }
}
async function requestJson(url, signal) {
  await waitForCooldown(signal);
  let response;
  try {
    response = await fetch(checkedUrl(url), {
      method: "GET", mode: "cors", redirect: "error", credentials: "omit", cache: "no-store", signal,
      headers: { Accept: "application/geo+json, application/json" }
    });
  } catch (error) {
    if (error?.name === "AbortError") throw error;
    throw safeError("Weather service request failed");
  }
  if (response.status === 429) { applyCooldown(response); throw safeError("Weather service is cooling down (429)"); }
  if (!response.ok) throw safeError(`Weather service request failed (${response.status})`);
  const length = Number(response.headers.get("content-length"));
  if (Number.isFinite(length) && length > MAX_BYTES) throw safeError("Weather service response is too large");
  if (!response.body?.getReader) throw safeError("Weather service response is unavailable");
  const reader = response.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > MAX_BYTES) { await reader.cancel(); throw safeError("Weather service response is too large"); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  try {
    const bytes = new Uint8Array(total);
    let offset = 0;
    for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch { throw safeError("Weather service returned invalid data"); }
}
function text(value) { return typeof value === "string" && value.trim() ? value.trim() : null; }
function celsius(period) {
  if (!Number.isFinite(period?.temperature)) return null;
  if (period.temperatureUnit === "C") return period.temperature;
  if (period.temperatureUnit === "F") return Math.round((period.temperature - 32) * 5 / 9 * 10) / 10;
  return null;
}
function wind(period) {
  const speed = text(period?.windSpeed);
  const direction = text(period?.windDirection);
  if (!speed && !direction) return null;
  return [speed, direction].filter(Boolean).join(" ");
}

export async function weatherAt(lat, lon, signal) {
  validateCoordinate(lat, lon);
  signal?.throwIfAborted();
  const pointUrl = `${API_ORIGIN}/points/${lat.toFixed(4)},${lon.toFixed(4)}`;
  const point = await requestJson(pointUrl, signal);
  const properties = point?.properties;
  const hourly = checkedUrl(properties?.forecastHourly);
  const forecast = await requestJson(hourly, signal);
  const period = forecast?.properties?.periods?.[0];
  if (!period) throw safeError("Weather forecast is unavailable");
  const relative = properties?.relativeLocation?.properties;
  const location = [text(relative?.city), text(relative?.state)].filter(Boolean).join(", ") || "Map center";
  const time = text(period.startTime);
  if (!time || !Number.isFinite(Date.parse(time))) throw safeError("Weather forecast time is invalid");
  return {
    location,
    summary: text(period.shortForecast) || "Forecast unavailable",
    time: new Date(time).toISOString(),
    temperatureC: celsius(period),
    wind: wind(period)
  };
}