/**
 * GeoSweep OGC API - EDR 1.0 CoverageJSON Bridge (Cloudflare Worker — Tier 0 $0/mo)
 * Hardened for TR-002 / TR-008 / TR-016 / AUD-17 / AUD-18:
 * - Tightened US coverage checks (CONUS, AK incl. Eastern-Hemisphere Aleutians, HI, PR/USVI, Guam, American Samoa).
 * - Safe ISO-8601 timestamp normalization for Open-Meteo (prevents double :00Z).
 * - 12-second total request deadline (8-second per-upstream cap) and bounded JSON bodies.
 * - Handles NWS temperature unitCode (degC/degF), km/h, m/s, kt, and mph wind units + hourly fallback extraction.
 * - Filters -999 / -9999 / 9999 sentinel readings and supports optional `parameter-name` filtering.
 * - Validates OGC EDR `f` format parameter (json / CoverageJSON); point responses are not cached.
 */

const USER_AGENT = "GeoSweep-EDR-Bridge/1.0 (+https://geosweep.app; support@geosweep.app)";
const CACHE_TTL_SECONDS = 180;
const UPSTREAM_TIMEOUT_MS = 8000;
const TOTAL_DEADLINE_MS = 12000;
const MAX_UPSTREAM_BYTES = 512 * 1024;
const SUPPORTED_PARAMETERS = new Set([
  "air_temperature",
  "wind_speed",
  "relative_humidity",
  "surface_pressure",
]);

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
  "Access-Control-Allow-Headers": "Accept",
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
};

function jsonResponse(body, status = 200, contentType = "application/json; charset=utf-8", extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...CORS_HEADERS,
      "Content-Type": contentType,
      "Cache-Control": status === 200
        ? `public, max-age=${CACHE_TTL_SECONDS}, stale-while-revalidate=300`
        : "no-store",
      ...extraHeaders,
    },
  });
}

const POINT_WKT_RE = /^\s*POINT\s*\(\s*([+-]?\d+(?:\.\d+)?)\s+([+-]?\d+(?:\.\d+)?)\s*\)\s*$/i;
const ISO_MINUTE_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/;
const ISO_SECOND_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/;
const WIND_RANGE_RE = /(\d+(?:\.\d+)?)\s*(?:to|-|–)\s*(\d+(?:\.\d+)?)/;
const WIND_SINGLE_RE = /(\d+(?:\.\d+)?)/;

function parsePointWkt(coordsRaw) {
  if (!coordsRaw) return null;
  const match = POINT_WKT_RE.exec(coordsRaw);
  if (!match) return null;
  const lon = Number(match[1]);
  const lat = Number(match[2]);
  if (!Number.isFinite(lon) || !Number.isFinite(lat)) return null;
  if (lon < -180 || lon > 180 || lat < -90 || lat > 90) return null;
  return { lon, lat };
}

// Simplified CONUS polygon excluding Canada, Mexico, and the Bahamas.
const CONUS_POLYGON = [
  [-124.75, 48.99], [-122.9, 49.0], [-95.15, 49.0], [-94.8, 48.7],
  [-89.5, 48.0], [-83.5, 45.8], [-82.4, 42.3], [-79.0, 43.3],
  [-74.8, 45.0], [-71.5, 45.0], [-67.0, 47.4], [-66.9, 44.8],
  [-69.9, 41.2], [-73.9, 40.5], [-75.5, 35.1], [-80.0, 25.1],
  [-81.9, 24.5], [-82.9, 27.6], [-89.0, 29.0], [-97.1, 25.9],
  [-99.1, 26.4], [-101.4, 29.7], [-104.5, 29.5], [-106.5, 31.8],
  [-111.1, 31.3], [-114.7, 32.7], [-117.1, 32.5], [-120.7, 34.4],
  [-124.4, 40.4], [-124.75, 48.99],
];

function pointInPolygon(lat, lon, poly) {
  let inside = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const xi = poly[i][0], yi = poly[i][1];
    const xj = poly[j][0], yj = poly[j][1];
    const intersect = ((yi > lat) !== (yj > lat)) &&
      (lon < ((xj - xi) * (lat - yi)) / (yj - yi + 1e-12) + xi);
    if (intersect) inside = !inside;
  }
  return inside;
}

function isInUsNwsCoverage(lat, lon) {
  const inConusBox = lat >= 24.5 && lat <= 49.0 && lon >= -124.75 && lon <= -66.9;
  const inConus = inConusBox && pointInPolygon(lat, lon, CONUS_POLYGON);
  // Alaska mainland + Western-Hemisphere Aleutians + Eastern-Hemisphere Aleutians (Attu/Near Islands).
  const inAlaskaWest = lat >= 51.2 && lat <= 71.5 && lon >= -180.0 && lon <= -129.9;
  const inAlaskaEast = lat >= 51.2 && lat <= 55.5 && lon >= 172.0 && lon <= 180.0;
  const inHawaii = lat >= 18.8 && lat <= 22.3 && lon >= -160.3 && lon <= -154.7;
  const inPrUsvi = lat >= 17.6 && lat <= 18.6 && lon >= -67.3 && lon <= -64.5;
  const inGuamCnmi = lat >= 13.1 && lat <= 20.6 && lon >= 144.5 && lon <= 146.2;
  const inAmericanSamoa = lat >= -14.6 && lat <= -11.0 && lon >= -171.2 && lon <= -168.0;
  return inConus || inAlaskaWest || inAlaskaEast || inHawaii || inPrUsvi || inGuamCnmi || inAmericanSamoa;
}

function normalizeUtcIso(rawTime) {
  if (!rawTime || typeof rawTime !== "string") return null;
  let normalized = rawTime.trim();
  if (ISO_MINUTE_RE.test(normalized)) normalized += ":00Z";
  else if (ISO_SECOND_RE.test(normalized)) normalized += "Z";
  const parsed = Date.parse(normalized);
  return Number.isFinite(parsed) ? new Date(parsed).toISOString() : null;
}

function cleanNumber(value, min = -Infinity, max = Infinity) {
  if (typeof value !== "number" || !Number.isFinite(value)) return null;
  if (value === -999 || value === -9999 || value === 9999) return null;
  if (value < min || value > max) return null;
  return value;
}

function toCelsius(value, unitCode) {
  const n = cleanNumber(value);
  if (n === null) return null;
  const u = (unitCode || "").trim().toLowerCase();
  let c;
  if (u.endsWith(":degf") || u === "degf" || u === "f") c = (n - 32) * (5 / 9);
  else if (u.endsWith(":k") || u === "k") c = n - 273.15;
  else c = n;
  return c >= -90 && c <= 65 ? c : null;
}

function toMetersPerSecond(value, unitCode) {
  const n = cleanNumber(value);
  if (n === null) return null;
  const u = (unitCode || "").trim().toLowerCase();
  let mps = null;
  if (u === "" || u.endsWith(":m_s-1") || u === "m/s" || u === "m s-1") mps = n;
  else if (u.endsWith(":km_h-1") || u === "km/h" || u === "km_h-1" || u === "kph") mps = n / 3.6;
  else if (u.endsWith(":kt") || u === "kt" || u === "kn" || u === "knots") mps = n * 0.514444;
  else if (u.endsWith(":mi_h-1") || u === "mph" || u === "mi_h-1") mps = n * 0.44704;
  return mps !== null && mps >= 0 && mps <= 150 ? mps : null;
}

function toHectopascals(value, unitCode) {
  const n = cleanNumber(value);
  if (n === null) return null;
  const u = (unitCode || "").toLowerCase();
  let hpa;
  if (u.includes("kpa")) hpa = n * 10.0;
  else if (u.includes("hpa") || u.includes("mbar") || u.includes("mb")) hpa = n;
  else if (u.includes("inhg")) hpa = n * 33.8639;
  else hpa = n / 100.0; // Default WMO unit: Pa -> hPa
  return hpa >= 800 && hpa <= 1100 ? hpa : null;
}

function isTrustedNwsUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== "string") return false;
  try {
    const parsed = new URL(rawUrl);
    return parsed.protocol === "https:" && parsed.hostname.toLowerCase() === "api.weather.gov";
  } catch (_) {
    return false;
  }
}

async function fetchJsonWithTimeout(url, headers, deadlineMs) {
  const remaining = deadlineMs - Date.now();
  if (remaining <= 50) return null;
  const timeoutMs = Math.min(UPSTREAM_TIMEOUT_MS, remaining);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  let reader;
  let completed = false;
  try {
    const response = await fetch(url, { headers, signal: controller.signal, redirect: "error" });
    if (!response.ok || !response.body) return null;
    if (Number(response.headers.get("Content-Length")) > MAX_UPSTREAM_BYTES) return null;
    reader = response.body.getReader();
    const decoder = new TextDecoder();
    let text = "";
    let size = 0;
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > MAX_UPSTREAM_BYTES) throw new Error("Upstream JSON exceeds limit");
      text += decoder.decode(value, { stream: true });
    }
    completed = true;
    return JSON.parse(text + decoder.decode());
  } finally {
    clearTimeout(timer);
    if (!completed) {
      controller.abort();
      if (reader) await reader.cancel().catch(() => {});
    }
  }
}

async function fetchJsonCached(cacheKeyUrl, upstreamUrl, headers, deadlineMs, ttlSeconds) {
  const edgeCache = typeof caches !== "undefined" ? caches.default : null;
  const cacheKey = edgeCache ? new Request(cacheKeyUrl) : null;
  if (edgeCache && cacheKey) {
    try {
      const cached = await edgeCache.match(cacheKey);
      if (cached) return await cached.json();
    } catch (_) {
      // Cache read failure is non-fatal; fall through to upstream lookup.
    }
  }
  const data = await fetchJsonWithTimeout(upstreamUrl, headers, deadlineMs);
  if (data && edgeCache && cacheKey) {
    try {
      await edgeCache.put(
        cacheKey,
        new Response(JSON.stringify(data), {
          headers: {
            "Content-Type": "application/json",
            "Cache-Control": `public, max-age=${ttlSeconds}`,
          },
        })
      );
    } catch (_) {
      // Cache write failure is non-fatal.
    }
  }
  return data;
}

const NWS_TOPOLOGY_CACHE_TTL_SECONDS = 86400;

async function resolveNwsTopology(lat, lon, hdrs, deadlineMs) {
  const gridLat = lat.toFixed(2);
  const gridLon = lon.toFixed(2);
  const cacheKey = new Request(`https://geosweep-internal.invalid/nws-topology/${gridLat}/${gridLon}`);
  const edgeCache = typeof caches !== "undefined" ? caches.default : null;

  if (edgeCache) {
    try {
      const cached = await edgeCache.match(cacheKey);
      if (cached) {
        const parsed = await cached.json();
        if (parsed && (parsed.firstStationId || parsed.hourlyUrl)) {
          return parsed;
        }
      }
    } catch (_) {
      // Cache read failure is non-fatal; fall through to upstream lookup.
    }
  }

  const pts = await fetchJsonWithTimeout(`https://api.weather.gov/points/${lat.toFixed(4)},${lon.toFixed(4)}`, hdrs, deadlineMs);
  if (!pts) return null;
  const hourlyUrl = isTrustedNwsUrl(pts?.properties?.forecastHourly) ? pts.properties.forecastHourly : null;
  const stationsUrl = isTrustedNwsUrl(pts?.properties?.observationStations) ? pts.properties.observationStations : null;

  let firstStationId = null;
  if (stationsUrl) {
    const stJson = await fetchJsonWithTimeout(stationsUrl, hdrs, deadlineMs);
    const candidate = stJson?.features?.[0]?.properties?.stationIdentifier;
    if (typeof candidate === "string" && candidate.length > 0 && candidate.length <= 32) {
      firstStationId = candidate;
    }
  }

  const topology = { hourlyUrl, firstStationId };
  if (edgeCache && (firstStationId || hourlyUrl)) {
    try {
      await edgeCache.put(
        cacheKey,
        new Response(JSON.stringify(topology), {
          headers: {
            "Content-Type": "application/json",
            "Cache-Control": `public, max-age=${NWS_TOPOLOGY_CACHE_TTL_SECONDS}`,
          },
        })
      );
    } catch (_) {
      // Cache write failure is non-fatal.
    }
  }
  return topology;
}

async function fetchNwsTelemetry(lat, lon, deadlineMs) {
  const hdrs = { "User-Agent": USER_AGENT, Accept: "application/geo+json" };
  const topology = await resolveNwsTopology(lat, lon, hdrs, deadlineMs);
  if (!topology) return null;
  const { hourlyUrl, firstStationId } = topology;

  let tempC = null;
  let windMps = null;
  let rhPct = null;
  let pressureHpa = null;
  let observedAt = null;
  let usedStationObservation = false;

  if (firstStationId) {
    const observation = await fetchJsonCached(
      `https://geosweep-internal.invalid/nws-obs/${encodeURIComponent(firstStationId)}`,
      `https://api.weather.gov/stations/${encodeURIComponent(firstStationId)}/observations/latest`,
      hdrs,
      deadlineMs,
      CACHE_TTL_SECONDS
    );
    if (observation) {
      const obs = observation.properties;
      const tVal = toCelsius(obs?.temperature?.value, obs?.temperature?.unitCode);
      if (tVal !== null) {
        tempC = tVal;
        usedStationObservation = true;
      }
      const wVal = toMetersPerSecond(obs?.windSpeed?.value, obs?.windSpeed?.unitCode);
      if (wVal !== null) {
        windMps = wVal;
        usedStationObservation = true;
      }
      const rVal = cleanNumber(obs?.relativeHumidity?.value, 0, 100);
      if (rVal !== null) {
        rhPct = rVal;
        usedStationObservation = true;
      }
      const pVal = toHectopascals(obs?.barometricPressure?.value, obs?.barometricPressure?.unitCode);
      if (pVal !== null) {
        pressureHpa = pVal;
        usedStationObservation = true;
      }
      if (usedStationObservation) observedAt = normalizeUtcIso(obs?.timestamp);
    }
  }

  if ((tempC === null || windMps === null || rhPct === null) && hourlyUrl) {
    const hourly = await fetchJsonCached(
      `https://geosweep-internal.invalid/nws-hourly/${encodeURIComponent(hourlyUrl)}`,
      hourlyUrl,
      hdrs,
      deadlineMs,
      CACHE_TTL_SECONDS
    );
    if (hourly) {
      const period = hourly.properties?.periods?.[0];
      if (period) {
        if (tempC === null && typeof period.temperature === "number") {
          const unitCode = String(period.temperatureUnit || "").toUpperCase() === "F" ? "degF" : "degC";
          tempC = toCelsius(period.temperature, unitCode);
        }
        if (windMps === null && typeof period.windSpeed === "string") {
          const speedText = period.windSpeed.trim().toLowerCase();
          const rangeMatch = WIND_RANGE_RE.exec(speedText);
          const singleMatch = WIND_SINGLE_RE.exec(speedText);
          let rawSpeed = null;
          if (rangeMatch) {
            rawSpeed = (Number(rangeMatch[1]) + Number(rangeMatch[2])) / 2;
          } else if (singleMatch) {
            rawSpeed = Number(singleMatch[1]);
          }
          if (rawSpeed !== null && Number.isFinite(rawSpeed)) {
            const unitHint = speedText.includes("km/h") || speedText.includes("kph")
              ? "km/h"
              : speedText.includes("kt") || speedText.includes("kn")
                ? "kt"
                : speedText.includes("m/s")
                  ? "m/s"
                  : "mph";
            windMps = toMetersPerSecond(rawSpeed, unitHint);
          }
        }
        if (rhPct === null) {
          rhPct = cleanNumber(period.relativeHumidity?.value, 0, 100);
        }
        if (!usedStationObservation && period.startTime) observedAt = normalizeUtcIso(period.startTime);
      }
    }
  }

  if (tempC === null && windMps === null && rhPct === null && pressureHpa === null) return null;
  return {
    upstreamKey: "noaa-nws",
    source: "NOAA / National Weather Service (api.weather.gov)",
    observedAt,
    tempC: tempC !== null ? Number(tempC.toFixed(1)) : null,
    windMps: windMps !== null ? Number(windMps.toFixed(1)) : null,
    rhPct: rhPct !== null ? Number(rhPct.toFixed(0)) : null,
    pressureHpa: pressureHpa !== null ? Number(pressureHpa.toFixed(1)) : null,
  };
}

async function fetchOpenMeteoTelemetry(lat, lon, deadlineMs) {
  const gridLat = lat.toFixed(2);
  const gridLon = lon.toFixed(2);
  const url = `https://api.open-meteo.com/v1/forecast?latitude=${gridLat}&longitude=${gridLon}&current=temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m&wind_speed_unit=ms&timezone=UTC`;
  const data = await fetchJsonCached(
    `https://geosweep-internal.invalid/open-meteo/${gridLat}/${gridLon}`,
    url,
    { "User-Agent": USER_AGENT },
    deadlineMs,
    CACHE_TTL_SECONDS
  );
  if (!data) return null;
  const cur = data?.current;
  if (!cur) return null;
  const tempC = cleanNumber(cur.temperature_2m, -90, 65);
  const windMps = cleanNumber(cur.wind_speed_10m, 0, 150);
  const rhPct = cleanNumber(cur.relative_humidity_2m, 0, 100);
  const pressureHpa = cleanNumber(cur.surface_pressure, 800, 1100);
  return {
    upstreamKey: "open-meteo",
    source: "Open-Meteo Global Surface Model",
    observedAt: normalizeUtcIso(cur.time),
    tempC: tempC !== null ? Number(tempC.toFixed(1)) : null,
    windMps: windMps !== null ? Number(windMps.toFixed(1)) : null,
    rhPct: rhPct !== null ? Number(rhPct.toFixed(0)) : null,
    pressureHpa: pressureHpa !== null ? Number(pressureHpa.toFixed(1)) : null,
  };
}

function parseParameterFilter(rawParam) {
  if (!rawParam) return null;
  const names = rawParam.split(",").map((s) => s.trim()).filter(Boolean);
  if (names.length === 0) return null;
  for (const name of names) {
    if (!SUPPORTED_PARAMETERS.has(name)) return { error: name };
  }
  return { names: new Set(names) };
}

function buildCoverageJson(lon, lat, sample, requestedParams) {
  const axisNames = sample.observedAt ? ["t"] : ["x", "y"];
  const shape = sample.observedAt ? [1] : [1, 1];
  const allParams = {
    air_temperature: { type: "Parameter", description: { en: "2 m Air Temperature" }, unit: { symbol: "°C" }, observedProperty: { id: "air_temperature", label: { en: "Air Temperature" } } },
    wind_speed: { type: "Parameter", description: { en: "10 m Wind Speed" }, unit: { symbol: "m/s" }, observedProperty: { id: "wind_speed", label: { en: "Wind Speed" } } },
    relative_humidity: { type: "Parameter", description: { en: "Relative Humidity" }, unit: { symbol: "%" }, observedProperty: { id: "relative_humidity", label: { en: "Relative Humidity" } } },
    surface_pressure: { type: "Parameter", description: { en: "Barometric Surface Pressure" }, unit: { symbol: "hPa" }, observedProperty: { id: "surface_pressure", label: { en: "Surface Pressure" } } },
  };
  const allRanges = {
    air_temperature: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.tempC] },
    wind_speed: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.windMps] },
    relative_humidity: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.rhPct] },
    surface_pressure: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.pressureHpa] },
  };
  const parameters = {};
  const ranges = {};
  for (const key of Object.keys(allParams)) {
    if (!requestedParams || requestedParams.has(key)) {
      parameters[key] = allParams[key];
      ranges[key] = allRanges[key];
    }
  }
  return {
    type: "Coverage",
    domain: {
      type: "Domain",
      domainType: "Point",
      axes: {
        x: { values: [Number(lon.toFixed(5))] },
        y: { values: [Number(lat.toFixed(5))] },
        ...(sample.observedAt ? { t: { values: [sample.observedAt] } } : {}),
      },
      referencing: [
        { coordinates: ["x", "y"], system: { type: "GeographicCRS", id: "http://www.opengis.net/def/crs/OGC/1.3/CRS84" } },
        ...(sample.observedAt ? [{ coordinates: ["t"], system: { type: "TemporalRS", calendar: "Gregorian" } }] : []),
      ],
    },
    parameters,
    ranges,
    geosweepMeta: { upstreamSource: sample.source, crs: "CRS84" },
  };
}

function respond(request, response) {
  if (request.method === "HEAD") {
    return new Response(null, { status: response.status, statusText: response.statusText, headers: response.headers });
  }
  return response;
}

export default {
  async fetch(request, env, ctx) {
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS_HEADERS });
    if (request.method !== "GET" && request.method !== "HEAD") {
      return jsonResponse({ code: "MethodNotAllowed", description: "Only GET/HEAD supported." }, 405);
    }

    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const base = `${url.protocol}//${url.host}`;

    const fmt = (url.searchParams.get("f") || "json").toLowerCase();
    if (fmt !== "json" && fmt !== "coveragejson") {
      return respond(request, jsonResponse({ code: "InvalidParameterValue", description: "Supported formats: f=json or f=CoverageJSON." }, 400));
    }

    if (path === "/") {
      return respond(request, jsonResponse({
        title: "GeoSweep OGC API - EDR Service",
        description: "Open-standards OGC API - EDR 1.0 CoverageJSON surface weather bridge for GeoSweep.",
        links: [
          { href: `${base}/`, rel: "self", type: "application/json" },
          { href: `${base}/conformance`, rel: "conformance", type: "application/json" },
          { href: `${base}/collections`, rel: "data", type: "application/json" },
        ],
      }));
    }

    if (path === "/conformance") {
      return respond(request, jsonResponse({
        conformsTo: [
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/core",
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/position",
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/covjson",
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/json",
        ],
      }));
    }

    const collectionMeta = {
      id: "surface-weather",
      title: "Global Surface Weather Observations & Nowcast",
      description: "Point meteorological telemetry (NOAA/NWS in US; Open-Meteo globally) encoded as CoverageJSON.",
      crs: ["CRS84"],
      output_formats: ["CoverageJSON", "json"],
      data_queries: {
        position: { link: { href: `${base}/collections/surface-weather/position`, rel: "data", type: "application/prs.coverage+json" } },
      },
      parameter_names: {
        air_temperature: { type: "Parameter", unit: { symbol: "°C" } },
        wind_speed: { type: "Parameter", unit: { symbol: "m/s" } },
        relative_humidity: { type: "Parameter", unit: { symbol: "%" } },
        surface_pressure: { type: "Parameter", unit: { symbol: "hPa" } },
      },
    };

    if (path === "/collections") return respond(request, jsonResponse({ collections: [collectionMeta] }));
    if (path === "/collections/surface-weather") return respond(request, jsonResponse(collectionMeta));

    if (path === "/collections/surface-weather/position") {
      if (env && env.RATE_LIMITER && typeof env.RATE_LIMITER.limit === "function") {
        const clientKey = request.headers.get("CF-Connecting-IP") || "anonymous";
        const { success } = await env.RATE_LIMITER.limit({ key: clientKey });
        if (!success) {
          return respond(request, jsonResponse(
            { code: "RateLimitExceeded", description: "Too many requests. Please retry shortly." },
            429,
            "application/json; charset=utf-8",
            { "Retry-After": "60" }
          ));
        }
      }

      const point = parsePointWkt(url.searchParams.get("coords"));
      if (!point) {
        return respond(request, jsonResponse({ code: "InvalidParameterValue", description: "Expected coords=POINT(lon lat) in CRS84." }, 400));
      }

      const paramFilter = parseParameterFilter(url.searchParams.get("parameter-name"));
      if (paramFilter && paramFilter.error) {
        return respond(request, jsonResponse({
          code: "InvalidParameterValue",
          description: `Unsupported parameter-name '${paramFilter.error}'. Supported: ${Array.from(SUPPORTED_PARAMETERS).join(", ")}.`,
        }, 400));
      }

      const deadlineMs = Date.now() + TOTAL_DEADLINE_MS;
      let sample = null;
      if (isInUsNwsCoverage(point.lat, point.lon)) {
        try { sample = await fetchNwsTelemetry(point.lat, point.lon, deadlineMs); } catch (_) { sample = null; }
      }
      if (!sample && Date.now() < deadlineMs - 200) {
        try { sample = await fetchOpenMeteoTelemetry(point.lat, point.lon, deadlineMs); } catch (_) { sample = null; }
      }
      if (!sample) {
        return respond(request, jsonResponse(
          { code: "UpstreamUnavailable", description: "Upstream weather telemetry providers are temporarily unreachable." },
          503,
          "application/json; charset=utf-8",
          { "Retry-After": "30" }
        ));
      }

      const covJson = buildCoverageJson(point.lon, point.lat, sample, paramFilter ? paramFilter.names : null);
      const resp = jsonResponse(covJson, 200, "application/prs.coverage+json; charset=utf-8", {
        "Cache-Control": "no-store",
        "X-GeoSweep-Upstream": sample.upstreamKey,
      });
      return respond(request, resp);
    }

    return respond(request, jsonResponse({ code: "NotFound", description: `Unknown path: ${path}` }, 404));
  },
};
