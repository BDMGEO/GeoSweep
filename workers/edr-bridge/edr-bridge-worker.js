/**
 * GeoSweep OGC API - EDR 1.0 CoverageJSON Bridge (Cloudflare Worker — Tier 0 $0/mo)
 * Hardened for TR-002 / TR-008 / TR-016:
 * - Tightened US coverage boxes (CONUS, AK, HI, PR/USVI) so Canada/Mexico/Caribbean skip NWS 404 latency.
 * - Safe ISO-8601 timestamp normalization for Open-Meteo (prevents double :00Z).
 * - 8-second deadline for upstream headers and bounded JSON bodies.
 * - Handles NWS km/h, m/s, and kt wind units + hourly fallback wind/RH extraction.
 * - Validates OGC EDR `f` format parameter (json / CoverageJSON); point responses are not cached.
 */

const USER_AGENT = "GeoSweep-EDR-Bridge/1.0 (+https://geosweep.app; support@geosweep.app)";
const CACHE_TTL_SECONDS = 180;
const UPSTREAM_TIMEOUT_MS = 8000;
const MAX_UPSTREAM_BYTES = 512 * 1024;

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

function parsePointWkt(coordsRaw) {
  if (!coordsRaw) return null;
  const match = /^\s*POINT\s*\(\s*([+-]?\d+(?:\.\d+)?)\s+([+-]?\d+(?:\.\d+)?)\s*\)\s*$/i.exec(coordsRaw);
  if (!match) return null;
  const lon = Number(match[1]);
  const lat = Number(match[2]);
  if (!Number.isFinite(lon) || !Number.isFinite(lat)) return null;
  if (lon < -180 || lon > 180 || lat < -90 || lat > 90) return null;
  return { lon, lat };
}

function isInUsNwsCoverage(lat, lon) {
  const inConus = lat >= 24.3 && lat <= 49.4 && lon >= -125.0 && lon <= -66.8;
  const inAlaska = lat >= 51.2 && lat <= 71.5 && lon >= -179.2 && lon <= -129.9;
  const inHawaii = lat >= 18.8 && lat <= 22.3 && lon >= -160.3 && lon <= -154.7;
  const inPrUsvi = lat >= 17.6 && lat <= 18.6 && lon >= -67.3 && lon <= -64.5;
  return inConus || inAlaska || inHawaii || inPrUsvi;
}

function normalizeUtcIso(rawTime) {
  if (!rawTime || typeof rawTime !== "string") return null;
  let normalized = rawTime.trim();
  if (/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(normalized)) normalized += ":00Z";
  else if (/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(normalized)) normalized += "Z";
  const parsed = Date.parse(normalized);
  return Number.isFinite(parsed) ? new Date(parsed).toISOString() : null;
}

function toMetersPerSecond(value, unitCode) {
  if (typeof value !== "number" || !Number.isFinite(value)) return null;
  const u = (unitCode || "").trim().toLowerCase();
  if (u === "" || u.endsWith(":m_s-1") || u === "m/s" || u === "m s-1") return value;
  if (u.endsWith(":km_h-1") || u === "km/h" || u === "km_h-1" || u === "kph") return value / 3.6;
  if (u.endsWith(":kt") || u === "kt" || u === "kn" || u === "knots") return value * 0.514444;
  if (u.endsWith(":mi_h-1") || u === "mph" || u === "mi_h-1") return value * 0.44704;
  return null;
}

function toHectopascals(value, unitCode) {
  if (typeof value !== "number" || !Number.isFinite(value)) return null;
  const u = (unitCode || "").toLowerCase();
  if (u.includes("kpa")) return value * 10.0;
  if (u.includes("hpa") || u.includes("mbar") || u.includes("mb")) return value;
  if (u.includes("inhg")) return value * 33.8639;
  return value / 100.0; // Default WMO unit: Pa -> hPa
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

async function fetchJsonWithTimeout(url, headers) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), UPSTREAM_TIMEOUT_MS);
  let reader;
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
    return JSON.parse(text + decoder.decode());
  } finally {
    clearTimeout(timer);
    controller.abort();
    if (reader) await reader.cancel().catch(() => {});
  }
}

async function fetchNwsTelemetry(lat, lon) {
  const hdrs = { "User-Agent": USER_AGENT, Accept: "application/geo+json" };
  const pts = await fetchJsonWithTimeout(`https://api.weather.gov/points/${lat.toFixed(4)},${lon.toFixed(4)}`, hdrs);
  if (!pts) return null;
  const hourlyUrl = pts?.properties?.forecastHourly;
  const stationsUrl = pts?.properties?.observationStations;

  let tempC = null;
  let windMps = null;
  let rhPct = null;
  let pressureHpa = null;
  let observedAt = null;

  let usedStationObservation = false;

  if (isTrustedNwsUrl(stationsUrl)) {
    const stJson = await fetchJsonWithTimeout(stationsUrl, hdrs);
    if (stJson) {
      const firstId = stJson?.features?.[0]?.properties?.stationIdentifier;
      if (firstId) {
        const observation = await fetchJsonWithTimeout(
          `https://api.weather.gov/stations/${encodeURIComponent(firstId)}/observations/latest`,
          hdrs
        );
        if (observation) {
          const obs = observation.properties;
          if (typeof obs?.temperature?.value === "number") {
            tempC = obs.temperature.value;
            usedStationObservation = true;
          }
          if (typeof obs?.windSpeed?.value === "number") {
            const convertedWind = toMetersPerSecond(obs.windSpeed.value, obs.windSpeed.unitCode);
            if (convertedWind !== null) {
              windMps = convertedWind;
              usedStationObservation = true;
            }
          }
          if (typeof obs?.relativeHumidity?.value === "number") {
            rhPct = obs.relativeHumidity.value;
            usedStationObservation = true;
          }
          if (typeof obs?.barometricPressure?.value === "number") {
            pressureHpa = toHectopascals(obs.barometricPressure.value, obs.barometricPressure.unitCode);
            usedStationObservation = true;
          }
          if (usedStationObservation) observedAt = normalizeUtcIso(obs?.timestamp);
        }
      }
    }
  }

  if ((tempC === null || windMps === null || rhPct === null) && isTrustedNwsUrl(hourlyUrl)) {
    const hourly = await fetchJsonWithTimeout(hourlyUrl, hdrs);
    if (hourly) {
      const period = hourly.properties?.periods?.[0];
      if (period) {
        if (tempC === null && typeof period.temperature === "number") {
          const isF = String(period.temperatureUnit || "").toUpperCase() === "F";
          tempC = isF ? (period.temperature - 32) * (5 / 9) : period.temperature;
        }
        if (windMps === null && typeof period.windSpeed === "string") {
          const speedText = period.windSpeed.trim().toLowerCase();
          const rangeMatch = /(\d+(?:\.\d+)?)\s*(?:to|-|–)\s*(\d+(?:\.\d+)?)/.exec(speedText);
          const singleMatch = /(\d+(?:\.\d+)?)/.exec(speedText);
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
        if (rhPct === null && typeof period.relativeHumidity?.value === "number") {
          rhPct = period.relativeHumidity.value;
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

async function fetchOpenMeteoTelemetry(lat, lon) {
  const url = `https://api.open-meteo.com/v1/forecast?latitude=${lat.toFixed(4)}&longitude=${lon.toFixed(4)}&current=temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m&wind_speed_unit=ms&timezone=UTC`;
  const data = await fetchJsonWithTimeout(url, { "User-Agent": USER_AGENT });
  if (!data) return null;
  const cur = data?.current;
  if (!cur) return null;
  return {
    upstreamKey: "open-meteo",
    source: "Open-Meteo Global Surface Model",
    observedAt: normalizeUtcIso(cur.time),
    tempC: typeof cur.temperature_2m === "number" ? Number(cur.temperature_2m.toFixed(1)) : null,
    windMps: typeof cur.wind_speed_10m === "number" ? Number(cur.wind_speed_10m.toFixed(1)) : null,
    rhPct: typeof cur.relative_humidity_2m === "number" ? Number(cur.relative_humidity_2m.toFixed(0)) : null,
    pressureHpa: typeof cur.surface_pressure === "number" ? Number(cur.surface_pressure.toFixed(1)) : null,
  };
}

function buildCoverageJson(lon, lat, sample) {
  const axisNames = sample.observedAt ? ["t"] : ["x", "y"];
  const shape = sample.observedAt ? [1] : [1, 1];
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
    parameters: {
      air_temperature: { type: "Parameter", description: { en: "2 m Air Temperature" }, unit: { symbol: "°C" }, observedProperty: { id: "air_temperature", label: { en: "Air Temperature" } } },
      wind_speed: { type: "Parameter", description: { en: "10 m Wind Speed" }, unit: { symbol: "m/s" }, observedProperty: { id: "wind_speed", label: { en: "Wind Speed" } } },
      relative_humidity: { type: "Parameter", description: { en: "Relative Humidity" }, unit: { symbol: "%" }, observedProperty: { id: "relative_humidity", label: { en: "Relative Humidity" } } },
      surface_pressure: { type: "Parameter", description: { en: "Barometric Surface Pressure" }, unit: { symbol: "hPa" }, observedProperty: { id: "surface_pressure", label: { en: "Surface Pressure" } } },
    },
    ranges: {
      air_temperature: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.tempC] },
      wind_speed: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.windMps] },
      relative_humidity: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.rhPct] },
      surface_pressure: { type: "NdArray", dataType: "float", axisNames, shape, values: [sample.pressureHpa] },
    },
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
      const point = parsePointWkt(url.searchParams.get("coords"));
      if (!point) {
        return respond(request, jsonResponse({ code: "InvalidParameterValue", description: "Expected coords=POINT(lon lat) in CRS84." }, 400));
      }

      let sample = null;
      if (isInUsNwsCoverage(point.lat, point.lon)) {
        try { sample = await fetchNwsTelemetry(point.lat, point.lon); } catch (_) { sample = null; }
      }
      if (!sample) {
        try { sample = await fetchOpenMeteoTelemetry(point.lat, point.lon); } catch (_) { sample = null; }
      }
      if (!sample) {
        return respond(request, jsonResponse(
          { code: "UpstreamUnavailable", description: "Upstream weather telemetry providers are temporarily unreachable." },
          503,
          "application/json; charset=utf-8",
          { "Retry-After": "30" }
        ));
      }

      const covJson = buildCoverageJson(point.lon, point.lat, sample);
      const resp = jsonResponse(covJson, 200, "application/prs.coverage+json; charset=utf-8", {
        "Cache-Control": "no-store",
        "X-GeoSweep-Upstream": sample.upstreamKey,
      });
      return respond(request, resp);
    }

    return respond(request, jsonResponse({ code: "NotFound", description: `Unknown path: ${path}` }, 404));
  },
};
