/**
 * GeoSweep OGC API - EDR 1.0 CoverageJSON Bridge (Cloudflare Worker — Tier 0 $0/mo)
 *
 * Solves TR-001 & TR-002:
 *   - Replaces failing demo.pygeoapi.io icoads-sst (HTTP 500 inland) and
 *     api.weather.gc.ca RDPA (OGC Coverages HTTP 400 on /position).
 *   - Implements strict OGC API - EDR CRS84 POINT(lon lat) & f=json returning
 *     valid CoverageJSON (application/prs.coverage+json).
 *   - Zero user logging, zero cookies, zero tracking; edge-cached for 180s.
 *
 * Routes:
 *   GET /
 *   GET /conformance
 *   GET /collections
 *   GET /collections/surface-weather
 *   GET /collections/surface-weather/position?coords=POINT(lon lat)&f=json
 */

const USER_AGENT = "GeoSweep-EDR-Bridge/1.0 (+https://geosweep.app; support@geosweep.app)";
const CACHE_TTL_SECONDS = 180;

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
  "Access-Control-Allow-Headers": "Accept, Authorization, X-API-Key",
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
};

function jsonResponse(body, status = 200, contentType = "application/json; charset=utf-8", extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...CORS_HEADERS,
      "Content-Type": contentType,
      "Cache-Control": status === 200 ? `public, max-age=${CACHE_TTL_SECONDS}` : "no-store",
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

async function fetchNwsTelemetry(lat, lon) {
  const ptsResp = await fetch(`https://api.weather.gov/points/${lat.toFixed(4)},${lon.toFixed(4)}`, {
    headers: { "User-Agent": USER_AGENT, Accept: "application/geo+json" },
  });
  if (!ptsResp.ok) return null;
  const pts = await ptsResp.json();
  const hourlyUrl = pts?.properties?.forecastHourly;
  const stationsUrl = pts?.properties?.observationStations;

  let tempC = null;
  let windMps = null;
  let rhPct = null;
  let pressureHpa = null;
  let observedAt = new Date().toISOString();

  if (stationsUrl) {
    const stResp = await fetch(stationsUrl, {
      headers: { "User-Agent": USER_AGENT, Accept: "application/geo+json" },
    });
    if (stResp.ok) {
      const stJson = await stResp.json();
      const firstId = stJson?.features?.[0]?.properties?.stationIdentifier;
      if (firstId) {
        const obsResp = await fetch(`https://api.weather.gov/stations/${encodeURIComponent(firstId)}/observations/latest`, {
          headers: { "User-Agent": USER_AGENT, Accept: "application/geo+json" },
        });
        if (obsResp.ok) {
          const obs = (await obsResp.json())?.properties;
          if (obs?.timestamp) observedAt = obs.timestamp;
          if (typeof obs?.temperature?.value === "number") tempC = obs.temperature.value;
          if (typeof obs?.windSpeed?.value === "number") {
            // NWS returns km/h or m/s depending on unitCode
            const unit = obs.windSpeed.unitCode || "";
            windMps = unit.includes("km_h") ? obs.windSpeed.value / 3.6 : obs.windSpeed.value;
          }
          if (typeof obs?.relativeHumidity?.value === "number") rhPct = obs.relativeHumidity.value;
          if (typeof obs?.barometricPressure?.value === "number") pressureHpa = obs.barometricPressure.value / 100.0;
        }
      }
    }
  }

  // Fallback to hourly forecast if latest station obs has nulls
  if (tempC === null && hourlyUrl) {
    const hResp = await fetch(hourlyUrl, {
      headers: { "User-Agent": USER_AGENT, Accept: "application/geo+json" },
    });
    if (hResp.ok) {
      const period = (await hResp.json())?.properties?.periods?.[0];
      if (period) {
        if (typeof period.temperature === "number") {
          tempC = period.temperatureUnit === "F" ? (period.temperature - 32) * (5 / 9) : period.temperature;
        }
        if (period.startTime) observedAt = period.startTime;
      }
    }
  }

  if (tempC === null && windMps === null && rhPct === null) return null;
  return {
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
  const resp = await fetch(url, { headers: { "User-Agent": USER_AGENT } });
  if (!resp.ok) return null;
  const data = await resp.json();
  const cur = data?.current;
  if (!cur) return null;
  return {
    source: "Open-Meteo Global Surface Model",
    observedAt: cur.time ? `${cur.time}:00Z` : new Date().toISOString(),
    tempC: typeof cur.temperature_2m === "number" ? Number(cur.temperature_2m.toFixed(1)) : null,
    windMps: typeof cur.wind_speed_10m === "number" ? Number(cur.wind_speed_10m.toFixed(1)) : null,
    rhPct: typeof cur.relative_humidity_2m === "number" ? Number(cur.relative_humidity_2m.toFixed(0)) : null,
    pressureHpa: typeof cur.surface_pressure === "number" ? Number(cur.surface_pressure.toFixed(1)) : null,
  };
}

function buildCoverageJson(lon, lat, sample) {
  return {
    type: "Coverage",
    domain: {
      type: "Domain",
      domainType: "Point",
      axes: {
        x: { values: [Number(lon.toFixed(5))] },
        y: { values: [Number(lat.toFixed(5))] },
        t: { values: [sample.observedAt] },
      },
      referencing: [
        {
          coordinates: ["x", "y"],
          system: { type: "GeographicCRS", id: "http://www.opengis.net/def/crs/OGC/1.3/CRS84" },
        },
        {
          coordinates: ["t"],
          system: { type: "TemporalRS", calendar: "Gregorian" },
        },
      ],
    },
    parameters: {
      air_temperature: {
        type: "Parameter",
        description: { en: "2 m Air Temperature" },
        unit: { symbol: "°C" },
        observedProperty: { id: "air_temperature", label: { en: "Air Temperature" } },
      },
      wind_speed: {
        type: "Parameter",
        description: { en: "10 m Wind Speed" },
        unit: { symbol: "m/s" },
        observedProperty: { id: "wind_speed", label: { en: "Wind Speed" } },
      },
      relative_humidity: {
        type: "Parameter",
        description: { en: "Relative Humidity" },
        unit: { symbol: "%" },
        observedProperty: { id: "relative_humidity", label: { en: "Relative Humidity" } },
      },
      surface_pressure: {
        type: "Parameter",
        description: { en: "Barometric Surface Pressure" },
        unit: { symbol: "hPa" },
        observedProperty: { id: "surface_pressure", label: { en: "Surface Pressure" } },
      },
    },
    ranges: {
      air_temperature: { type: "NdArray", dataType: "float", axisNames: ["t"], shape: [1], values: [sample.tempC] },
      wind_speed: { type: "NdArray", dataType: "float", axisNames: ["t"], shape: [1], values: [sample.windMps] },
      relative_humidity: { type: "NdArray", dataType: "float", axisNames: ["t"], shape: [1], values: [sample.rhPct] },
      surface_pressure: { type: "NdArray", dataType: "float", axisNames: ["t"], shape: [1], values: [sample.pressureHpa] },
    },
    geosweepMeta: {
      upstreamSource: sample.source,
      crs: "CRS84",
    },
  };
}

export default {
  async fetch(request, env, ctx) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }
    if (request.method !== "GET" && request.method !== "HEAD") {
      return jsonResponse({ code: "MethodNotAllowed", description: "Only GET/HEAD supported." }, 405);
    }

    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const base = `${url.protocol}//${url.host}`;

    if (path === "/") {
      return jsonResponse({
        title: "GeoSweep OGC API - EDR Service",
        description: "Open-standards OGC API - EDR 1.0 CoverageJSON surface weather bridge for GeoSweep.",
        links: [
          { href: `${base}/`, rel: "self", type: "application/json" },
          { href: `${base}/conformance`, rel: "conformance", type: "application/json" },
          { href: `${base}/collections`, rel: "data", type: "application/json" },
        ],
      });
    }

    if (path === "/conformance") {
      return jsonResponse({
        conformsTo: [
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/core",
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/position",
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/covjson",
          "http://www.opengis.net/spec/ogcapi-edr-1/1.0/conf/json",
        ],
      });
    }

    const collectionMeta = {
      id: "surface-weather",
      title: "Global Surface Weather Observations & Nowcast",
      description: "Point meteorological telemetry (NOAA/NWS in US; Open-Meteo globally) encoded as CoverageJSON.",
      crs: ["CRS84"],
      output_formats: ["CoverageJSON", "json"],
      data_queries: {
        position: {
          link: {
            href: `${base}/collections/surface-weather/position`,
            rel: "data",
            type: "application/prs.coverage+json",
          },
        },
      },
      parameter_names: {
        air_temperature: { type: "Parameter", unit: { symbol: "°C" } },
        wind_speed: { type: "Parameter", unit: { symbol: "m/s" } },
        relative_humidity: { type: "Parameter", unit: { symbol: "%" } },
        surface_pressure: { type: "Parameter", unit: { symbol: "hPa" } },
      },
    };

    if (path === "/collections") {
      return jsonResponse({ collections: [collectionMeta] });
    }
    if (path === "/collections/surface-weather") {
      return jsonResponse(collectionMeta);
    }

    if (path === "/collections/surface-weather/position") {
      const point = parsePointWkt(url.searchParams.get("coords"));
      if (!point) {
        return jsonResponse(
          { code: "InvalidParameterValue", description: "Expected coords=POINT(lon lat) in CRS84." },
          400
        );
      }

      const qLat = (Math.round(point.lat * 50) / 50).toFixed(2);
      const qLon = (Math.round(point.lon * 50) / 50).toFixed(2);
      const cacheKey = new Request(`https://edr.geosweep.app/__cache/surface-weather/${qLat}/${qLon}`, { method: "GET" });
      const cache = caches.default;
      const cached = await cache.match(cacheKey);
      if (cached) {
        const hitResp = new Response(cached.body, cached);
        hitResp.headers.set("X-GeoSweep-Cache", "HIT");
        return hitResp;
      }

      // Prefer NOAA/NWS inside approximate US bounding box, otherwise Open-Meteo global
      const inUsBounds = point.lat >= 17.5 && point.lat <= 72.0 && point.lon >= -180.0 && point.lon <= -64.0;
      let sample = null;
      if (inUsBounds) {
        try {
          sample = await fetchNwsTelemetry(point.lat, point.lon);
        } catch (_) {
          sample = null;
        }
      }
      if (!sample) {
        try {
          sample = await fetchOpenMeteoTelemetry(point.lat, point.lon);
        } catch (_) {
          sample = null;
        }
      }
      if (!sample) {
        return jsonResponse(
          { code: "UpstreamUnavailable", description: "Upstream weather telemetry providers are temporarily unreachable." },
          503,
          "application/json; charset=utf-8",
          { "Retry-After": "30" }
        );
      }

      const covJson = buildCoverageJson(point.lon, point.lat, sample);
      const resp = jsonResponse(covJson, 200, "application/prs.coverage+json; charset=utf-8", {
        "X-GeoSweep-Cache": "MISS",
      });
      if (ctx && typeof ctx.waitUntil === "function") {
        ctx.waitUntil(cache.put(cacheKey, resp.clone()));
      }
      return resp;
    }

    return jsonResponse({ code: "NotFound", description: `Unknown path: ${path}` }, 404);
  },
};
