import { queryCoverage } from "./coverage.js";
import { formatReading } from "./coverage-units.js";
import { inCoverage } from "./boundary.js";
import { weatherAt } from "./nws.js";
import { localStamp } from "./local-time.js";

const el = id => document.getElementById(id);
const sheet = el("identify-sheet");
const note = el("identify-note");
const query = el("query");
let controller;
let center;

const service = el("service");
const readings = el("readings");
let options;
let metric;

export function identify(point, services = [], useMetric = false) {
  options = services;
  metric = useMetric;
  service.replaceChildren(new Option("National Weather Service", ""));
  services.forEach(({ title }, i) => service.add(new Option(title, String(i))));
  if (services.length) service.value = "0";
  el("service-label").hidden = !services.length;
  service.disabled = false;
  center = point;
  el("point").textContent = point.lat.toFixed(4) + "°, " + point.lng.toFixed(4) + "°";
  resetQuery();
  sheet.showModal();
  query.click();
}

function resetQuery() {
  readings.hidden = true;
  el("nws-credit").hidden = !!service.value;
  el("forecast").hidden = true;
  if (service.value) {
    const endpoint = options[service.value];
    note.textContent = "Requesting data sends these coordinates to " + new URL(endpoint.url).hostname +
      ". " + endpoint.attribution;
    query.textContent = "Request Data";
    query.disabled = false;
    return;
  }
  note.textContent = "Requesting a forecast sends these coordinates to the National Weather Service if the point is inside the U.S. coverage boundary.";
  query.textContent = "Request Forecast";
  query.disabled = false;
}
service.onchange = resetQuery;

sheet.addEventListener("close", () => {
  controller?.abort();
  controller = null;
});

query.onclick = async () => {
  const { lat, lng } = center;
  const current = new AbortController();
  controller = current;
  query.disabled = true;
  query.textContent = "Loading…";
  service.disabled = true;
  readings.hidden = true;
  el("forecast").hidden = true;
  note.textContent = "Checking coverage on this device…";
  const timeout = setTimeout(() => current.abort(), 20000);
  let checked = false;
  try {
    if (service.value) {
      const endpoint = options[service.value];
      note.textContent = "Requesting point data...";
      const rows = await queryCoverage(endpoint.url, lng, lat, current.signal, endpoint.custom);
      current.signal.throwIfAborted();
      readings.replaceChildren();
      for (const row of rows) {
        const line = document.createElement("p");
        line.textContent = row.name + "  " + formatReading(row.value, row.unit, metric);
        readings.append(line);
      }
      note.textContent = (rows.length ? "First sample per range. " : "No data for this point. ") + endpoint.attribution;
      readings.hidden = !rows.length;
      return;
    }
    const covered = await inCoverage(lat, lng);
    current.signal.throwIfAborted();
    if (!covered) {
      note.textContent = "Outside U.S. coverage. No coordinates were sent.";
      return;
    }
    checked = true;
    note.textContent = "Requesting hourly forecast…";
    const result = await weatherAt(lat, lng, current.signal);
    current.signal.throwIfAborted();
    const c = result.temperatureC;
    el("place").textContent = result.location;
    el("temperature").textContent = c === null ? "Temperature unavailable"
      : formatReading(c, "degC", metric);
    el("conditions").textContent = result.summary;
    const wind = metric && result.wind?.includes("mph")
      ? result.wind.replace(/[0-9]+(?:\.[0-9]+)?/g, n => String(Math.round(Number(n) * 1.609344))).replace("mph", "km/h")
      : result.wind;
    el("wind").textContent = wind ? "Wind " + wind : "Wind unavailable";
    el("valid").textContent = "From " + localStamp(Date.parse(result.time));
    note.textContent = "NWS hourly forecast";
    el("forecast").hidden = false;
  } catch (error) {
    if (controller !== current) return;
    if (service.value) {
      note.textContent = current.signal.aborted ? "Point request timed out." : "Point data unavailable. Try again later.";
      return;
    }
    note.textContent = !checked ? "Coverage check failed. No coordinates were sent."
      : current.signal.aborted ? "Forecast request timed out."
      : error.message.includes("429") ? "NWS rate limit reached. Wait before retrying."
      : "Forecast unavailable for this point. Try again later.";
  } finally {
    clearTimeout(timeout);
    if (controller === current) {
      controller = null;
      query.textContent = "Request Again";
      query.disabled = false;
      service.disabled = false;
    }
  }
};
