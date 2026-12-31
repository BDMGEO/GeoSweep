const DECIMAL = /^-?(?:\d+)(?:\.\d+)?$/;
const POSITIVE_DECIMAL = /^(?:\d+)(?:\.\d+)?$/;
const PRESET_ID = /^[A-Za-z0-9._-]{1,64}$/;

function numberParameter(value, expression, minimum, maximum) {
  if (typeof value !== "string" || !expression.test(value)) return null;
  const number = Number(value);
  return Number.isFinite(number) && number >= minimum && number <= maximum ? number : null;
}

/** Parse only the public GeoSweep HTTPS /open and web app link contracts. */
export function parseWebDeepLink(rawUrl) {
  if (typeof rawUrl !== "string" || rawUrl.length > 2048) return null;
  let url;
  try { url = new URL(rawUrl); } catch { return null; }
  const path = url.pathname;
  const route = /^\/open(?:\/)?$/.test(path) ? "open"
    : /^\/app(?:\/)?$/.test(path) ? "app" : null;
  if (url.protocol !== "https:" || url.hostname.toLowerCase() !== "geosweep.app" ||
      url.port || url.username || url.password || route === null) return null;

  const params = url.searchParams;
  if (["lat", "lon", "zoom", "preset", "layer"].some(key => params.getAll(key).length > 1) ||
      (params.has("preset") && params.has("layer"))) return null;
  const latitude = numberParameter(params.get("lat"), DECIMAL, -90, 90);
  const longitude = numberParameter(params.get("lon"), DECIMAL, -180, 180);
  const zoom = numberParameter(params.get("zoom"), POSITIVE_DECIMAL, 1, 20);
  const presetValue = params.get("preset") ?? params.get("layer");
  const presetId = presetValue && PRESET_ID.test(presetValue) ? presetValue : null;
  const hasCoordinates = latitude !== null && longitude !== null;
  if ((presetValue !== null && !presetId) || (params.has("zoom") && zoom === null) ||
      ((params.has("lat") || params.has("lon")) && !hasCoordinates) || (!hasCoordinates && !presetId)) return null;

  const clean = new URLSearchParams();
  if (hasCoordinates) {
    clean.set("lat", latitude.toFixed(5));
    clean.set("lon", longitude.toFixed(5));
  }
  if (zoom !== null) clean.set("zoom", zoom.toFixed(1));
  if (presetId !== null) clean.set("preset", presetId);
  return Object.freeze({
    latitude: hasCoordinates ? latitude : null,
    longitude: hasCoordinates ? longitude : null,
    zoom,
    presetId,
    route,
    query: clean.toString()
  });
}

/** Build the Android package intent used by the /open fallback page. */
export function buildAndroidIntentHref(rawUrl) {
  const target = parseWebDeepLink(rawUrl);
  if (!target || target.route !== "open" || typeof target.query !== "string") return null;
  const query = target.query ? `?${target.query}` : "";
  return `intent://geosweep.app/open${query}#Intent;scheme=https;package=app.geosweep;S.browser_fallback_url=${encodeURIComponent("https://geosweep.app/beta.html")};end`;
}
