import { credentialVault } from "./credential-vault.js";
import { boundedJson } from "./bounded-json.js";

function validateCollectionUrl(value) {
  let url;
  try { url = new URL(value); } catch { throw new TypeError("Collection URL is invalid"); }
  const collection = /^(?:\/[A-Za-z0-9_~-][A-Za-z0-9._~-]*)*\/collections\/[A-Za-z0-9_~-][A-Za-z0-9._:~-]*\/?$/;
  if (url.protocol !== "https:" || !url.hostname || url.username || url.password || url.search || url.hash || !collection.test(url.pathname)) {
    throw new TypeError("Collection URL must be an HTTPS OGC collection URL");
  }
  if (url.pathname.endsWith("/")) url.pathname = url.pathname.slice(0, -1);
  return url;
}

function validateCoordinate(lon, lat) {
  if (!Number.isFinite(lon) || !Number.isFinite(lat) || lon < -180 || lon > 180 || lat < -90 || lat > 90) {
    throw new TypeError("Coverage coordinates are invalid");
  }
}

export function coveragePositionUrl(collectionUrl, lon, lat) {
  const url = validateCollectionUrl(collectionUrl);
  validateCoordinate(lon, lat);
  url.pathname += "/position";
  url.searchParams.set("coords", `POINT(${lon.toFixed(5)} ${lat.toFixed(5)})`);
  url.searchParams.set("f", "json");
  return url.toString();
}

function printableValue(value) {
  if (typeof value === "number") return Number.isFinite(value) && value !== -999 && value !== -9999 ? value : "--";
  if (typeof value === "string" && value.trim()) {
    const number = Number(value);
    if (value.trim().toLowerCase() === "nan") return "--";
    return Number.isFinite(number) && (number === -999 || number === -9999) ? "--" : value.trim().slice(0, 160);
  }
  return "--";
}

function firstValue(range) {
  let value = range?.values;
  for (let depth = 0; Array.isArray(value) && depth < 4; depth++) value = value[0];
  return printableValue(value);
}

function localized(value) {
  if (typeof value === "string") return value.slice(0, 160);
  if (value && typeof value === "object") {
    if (typeof value.en === "string") return value.en.slice(0, 160);
    const first = Object.values(value).find(item => typeof item === "string");
    return first ? first.slice(0, 160) : "";
  }
  return "";
}

function rowsForCoverage(coverage, index, sharedParameters = {}) {
  if (!coverage || typeof coverage !== "object" || !coverage.ranges || typeof coverage.ranges !== "object") return [];
  const parameters = coverage.parameters && typeof coverage.parameters === "object" ? coverage.parameters : {};
  return Object.entries(coverage.ranges).slice(0, 50).map(([key, range]) => {
    const parameter = parameters[key] ?? parameters[range?.parameter] ?? sharedParameters[key] ?? sharedParameters[range?.parameter] ?? {};
    const unit = localized(parameter?.unit?.symbol) || localized(parameter?.unit?.label);
    return {
      name: localized(parameter?.label) || localized(parameter?.description) || key.slice(0, 160),
      value: firstValue(range),
      unit,
      coverage: index
    };
  });
}

export function parseCoverageResults(document) {
  if (document?.type === "Coverage" || document?.type === "Coverage1.0") return rowsForCoverage(document, 0);
  if (document?.type === "CoverageCollection" || document?.type === "CoverageCollection1.0") {
    if (!Array.isArray(document.coverages)) throw new Error("Coverage service returned an invalid collection");
    const shared = document.parameters && typeof document.parameters === "object" ? document.parameters : {};
    const rows = [];
    for (let index = 0; index < document.coverages.length && rows.length < 50; index++) {
      rows.push(...rowsForCoverage(document.coverages[index], index, shared).slice(0, 50 - rows.length));
    }
    return rows;
  }
  throw new Error("Coverage service returned an unsupported document");
}

export async function queryCoverage(collectionUrl, lon, lat, signal, authenticated = false) {
  const url = coveragePositionUrl(collectionUrl, lon, lat);
  signal?.throwIfAborted();
  let response;
  try {
    const headers = authenticated ? await credentialVault.authorizationHeaders(collectionUrl, url) : null;
    signal?.throwIfAborted();
    response = await fetch(url, {
      method: "GET", mode: "cors", redirect: "error", credentials: "omit", cache: "no-store", signal,
      headers: { ...headers, Accept: "application/prs.coverage+json, application/json" }
    });
  } catch (error) {
    if (error?.name === "AbortError") throw error;
    throw new Error("Coverage service request failed");
  }
  if (!response.ok) throw new Error(`Coverage service request failed (${response.status})`);
  return parseCoverageResults(await boundedJson(response));
}
