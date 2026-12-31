import { inCoverage } from "./boundary.js";
import { weatherAt } from "./nws.js";

const el = id => document.getElementById(id);
const sheet = el("identify-sheet");
const note = el("identify-note");
const query = el("query");
let controller;
let center;

export function identify(point) {
  center = point;
  el("point").textContent = point.lat.toFixed(4) + "°, " + point.lng.toFixed(4) + "°";
  el("forecast").hidden = true;
  note.textContent = "Requesting a forecast sends these coordinates to the National Weather Service if the point is inside the U.S. coverage boundary.";
  query.textContent = "Request Forecast";
  query.disabled = false;
  sheet.showModal();
}

sheet.addEventListener("close", () => {
  controller?.abort();
  controller = null;
});

query.onclick = async () => {
  const { lat, lng } = center;
  const current = new AbortController();
  controller = current;
  query.disabled = true;
  el("forecast").hidden = true;
  note.textContent = "Checking coverage on this device…";
  const timeout = setTimeout(() => current.abort(), 20000);
  let checked = false;
  try {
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
      : Math.round(c * 1.8 + 32) + " °F · " + c.toFixed(1) + " °C";
    el("conditions").textContent = result.summary;
    el("wind").textContent = result.wind ? "Wind " + result.wind : "Wind unavailable";
    el("valid").textContent = "From " + result.time.slice(0, 16).replace("T", " ") + " UTC";
    note.textContent = "NWS hourly forecast";
    el("forecast").hidden = false;
  } catch (error) {
    if (controller !== current) return;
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
    }
  }
};
