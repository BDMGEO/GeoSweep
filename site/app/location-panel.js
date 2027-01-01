import { trackFeature, serializeTracks } from "./drive-tracks.js";
import { appendTrack, countTracks, readTracks, clearTracks } from "./track-store.js";
import { createHeadingFusion, orientationHeading } from "./heading-fusion.js";

export function setupLocation(getMap) {
  const el = id => document.getElementById(id);
  const panel = el("settings-sheet");
  const record = el("record-track");
  const locate = el("locate");
  const note = el("location-note");
  const remove = el("delete-tracks");
  const download = el("export-tracks");
  const headingButton = el("heading-enable");
  const headingStatus = el("heading-status");
  const headingIndicator = el("heading-indicator");
  const headingMode = el("heading-mode");
  let watch = null;
  let generation = 0;
  let saving = false;
  let busy = false;
  let count = 0;
  let storageAvailable = false;
  let locatePending = false;
  let headingWatch = null;
  let headingActive = false;
  let headingStarting = false;
  let headingGeneration = 0;
  let headingExpiry = null;
  let headingMap = null;
  let lastOrientation = null;
  let fusion = createHeadingFusion();

  function renderHeading() {
    if (!headingButton || !headingStatus || !headingIndicator) return;
    const result = headingActive ? fusion.getHeading() : null;
    headingButton.textContent = headingActive ? "Stop heading" : "Enable heading";
    headingButton.setAttribute("aria-pressed", String(headingActive));
    headingIndicator.hidden = !result;
    if (result) {
      const bearing = headingMap ? headingMap.getBearing() : 0;
      const relativeDegrees = result.degrees - (Number.isFinite(bearing) ? bearing : 0);
      headingIndicator.style.setProperty("--heading-deg", relativeDegrees.toFixed(1) + "deg");
      headingIndicator.setAttribute("aria-label", "Heading " + Math.round(result.degrees) + " degrees, " + result.source);
      headingStatus.textContent = "Heading " + Math.round(result.degrees) + "° from " + (result.source === "gps" ? "GPS course" : "compass") + ".";
      if (headingExpiry !== null) clearTimeout(headingExpiry);
      headingExpiry = setTimeout(() => {
        headingExpiry = null;
        renderHeading();
      }, Math.max(0, result.timestamp + 3000 - Date.now() + 1));
    } else {
      if (headingExpiry !== null) clearTimeout(headingExpiry);
      headingExpiry = null;
      headingIndicator.removeAttribute("aria-label");
      headingStatus.textContent = headingActive
        ? "Waiting for a fresh heading from the selected source."
        : "Heading sensors are off until you enable them.";
    }
  }

  function stopHeading(message = "Heading sensors stopped.") {
    headingGeneration++;
    headingStarting = false;
    if (!headingActive) return;
    headingActive = false;
    if (headingWatch !== null) navigator.geolocation.clearWatch(headingWatch);
    headingWatch = null;
    window.removeEventListener("deviceorientation", onOrientation);
    window.removeEventListener("deviceorientationabsolute", onOrientation);
    if (headingMap) headingMap.off("rotate", renderHeading);
    headingMap = null;
    renderHeading();
    if (headingStatus) headingStatus.textContent = message;
  }

  function onOrientation(event) {
    if (!headingActive || document.hidden) return;
    const degrees = orientationHeading(event);
    const eventTime = Number.isFinite(event.timeStamp) ? event.timeStamp : null;
    if (degrees !== null && !(eventTime !== null && lastOrientation?.time === eventTime && lastOrientation.degrees === degrees)) {
      fusion.updateCompass(degrees);
      lastOrientation = { time: eventTime, degrees };
    }
    renderHeading();
  }

  async function startHeading() {
    if (headingActive || headingStarting || document.hidden) return;
    headingStarting = true;
    const session = ++headingGeneration;
    const mode = headingMode?.value ?? "AUTO";
    const Orientation = window.DeviceOrientationEvent;
    const wantsCompass = mode !== "GPS_ONLY";
    const wantsGps = mode !== "COMPASS_ONLY";
    let compassAllowed = wantsCompass && Boolean(Orientation);
    if (wantsCompass && compassAllowed && typeof Orientation.requestPermission === "function") {
      try { compassAllowed = await Orientation.requestPermission() === "granted"; }
      catch { compassAllowed = false; }
    }
    if (session !== headingGeneration || document.hidden) {
      headingStarting = false;
      return;
    }
    headingStarting = false;
    if (!headingButton) return;
    fusion = createHeadingFusion({ mode });
    headingActive = true;
    if (compassAllowed) {
      window.addEventListener("deviceorientation", onOrientation);
      window.addEventListener("deviceorientationabsolute", onOrientation);
    }
    if (wantsGps && navigator.geolocation) {
      try {
        headingWatch = navigator.geolocation.watchPosition(position => {
          if (session !== headingGeneration || !headingActive || document.hidden) return;
          const coords = position.coords;
          fusion.updateGps(coords.heading, coords.speed, position.timestamp || Date.now());
          renderHeading();
        }, () => {
          if (session === headingGeneration && headingActive && !document.hidden) {
            renderHeading();
            if (headingIndicator.hidden) headingStatus.textContent = "GPS heading unavailable. Check location permission.";
          }
        }, { enableHighAccuracy: true, maximumAge: 1000, timeout: 15000 });
      } catch { /* A denied or unavailable GPS source must not disable compass heading. */ }
    }
    headingMap = getMap();
    headingMap?.on("rotate", renderHeading);
    renderHeading();
    if (wantsCompass && !compassAllowed) {
      headingStatus.textContent = Orientation ? "Compass permission denied. GPS course may still work while moving." : "Compass unavailable here. GPS course may still work while moving.";
    }
  }

  function render() {
    const active = watch !== null;
    record.textContent = active ? "Stop Recording" : "Start Recording";
    record.setAttribute("aria-pressed", String(active));
    record.disabled = busy || (!active && (!storageAvailable || saving || count >= 20000));
    locate.disabled = busy || active;
    remove.disabled = download.disabled = active || saving || busy || !count;
    el("recording").hidden = !active;
    el("track-count").textContent = storageAvailable ? count.toLocaleString() + " of 20,000 points saved on this device." : "";
  }

  function stop(message) {
    generation++;
    if (watch !== null) navigator.geolocation.clearWatch(watch);
    watch = null;
    busy = false;
    note.textContent = message;
    render();
  }

  function suspend() {
    stopHeading("Heading sensors stopped when this tab was hidden.");
    if (watch !== null || locatePending) {
      locatePending = false;
      stop("Location access stopped when this tab was hidden.");
    }
  }
  document.addEventListener("visibilitychange", () => { if (document.hidden) suspend(); });
  window.addEventListener("pagehide", suspend);
  panel.addEventListener("close", () => {
    if (locatePending) {
      locatePending = false;
      stop("Centering canceled.");
    }
  });

  el("open-settings").addEventListener("click", async () => {
    if (watch !== null || saving || busy) return;
    busy = true;
    render();
    try { count = await countTracks(); storageAvailable = true; }
    catch { storageAvailable = false; note.textContent = "Track storage unavailable. You can still center the map."; }
    finally { busy = false; render(); }
  });

  el("location").onclick = () => {
    if (document.hidden) return;
    const button = el("location");
    button.disabled = true;
    el("location-feedback").hidden = true;
    const finish = () => { button.disabled = false; };
    const fail = error => {
      finish();
      const feedback = el("location-feedback");
      feedback.textContent = error?.code === 1 ? "Location denied. Check site permissions."
        : "Location unavailable. Check your device settings and try again.";
      feedback.hidden = false;
    };
    try {
      navigator.geolocation.getCurrentPosition(position => {
        finish();
        if (document.hidden) return;
        const feature = trackFeature(position);
        if (!feature) return fail();
        const map = getMap();
        map.jumpTo({ center: feature.geometry.coordinates, zoom: Math.max(10, map.getZoom()) });
      }, fail, { enableHighAccuracy: true, maximumAge: 0, timeout: 15000 });
    } catch { fail(); }
  };

  function request(track) {
    if (document.hidden || busy) return;
    const session = ++generation;
    const fail = error => {
      if (session !== generation) return;
      locatePending = false;
      stop(error?.code === 1 ? "Location denied. Check site permissions or browse manually."
        : "Location unavailable. Check your device settings and try again.");
    };
    const fix = async position => {
      if (session !== generation || document.hidden || saving) return;
      const feature = trackFeature(position);
      if (!feature) return fail();
      if (!track) {
        locatePending = false;
        const map = getMap();
        map.jumpTo({ center: feature.geometry.coordinates, zoom: Math.max(10, map.getZoom()) });
        stop("Map centered. No track point saved.");
        panel.close();
        return;
      }
      saving = true;
      try {
        count = await appendTrack(feature);
        if (session === generation) {
          if (count >= 20000) stop("Storage limit reached. Export and delete your tracks to continue.");
          else note.textContent = "Recording on this device. Close this panel to view the map.";
        }
      } catch {
        if (session === generation) stop("Recording stopped. Check available browser storage.");
      } finally { saving = false; render(); }
    };
    note.textContent = "Waiting for your location…";
    const options = { enableHighAccuracy: true, maximumAge: 0, timeout: 15000 };
    try {
      if (track) watch = navigator.geolocation.watchPosition(fix, fail, options);
      else {
        busy = locatePending = true;
        navigator.geolocation.getCurrentPosition(fix, fail, options);
      }
      render();
    } catch { fail(); }
  }

  locate.onclick = () => request(false);
  record.onclick = () => watch !== null ? stop("Recording stopped.") : request(true);
  download.onclick = async () => {
    busy = true;
    render();
    try {
      const text = serializeTracks(await readTracks());
      const link = document.createElement("a");
      link.href = URL.createObjectURL(new Blob([text], { type: "application/geo+json-seq" }));
      link.download = "geosweep-tracks.geojsonl";
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 1000);
      note.textContent = "Track download requested.";
    } catch { note.textContent = "Could not export tracks."; }
    finally { busy = false; render(); }
  };
  remove.onclick = async () => {
    if (!window.confirm("Permanently delete all GeoSweep track points saved in this browser?")) return;
    busy = true;
    render();
    try {
      await clearTracks();
      count = 0;
      note.textContent = "All saved track points deleted.";
    } catch { note.textContent = "Could not delete tracks."; }
    finally { busy = false; render(); }
  };

  if (headingButton && headingStatus && headingIndicator) {
    headingButton.onclick = () => headingActive ? stopHeading() : startHeading();
    headingMode?.addEventListener("change", () => {
      const message = "Heading mode changed. Enable heading to start the selected source.";
      stopHeading(message);
      fusion.setMode(headingMode.value);
      renderHeading();
      headingStatus.textContent = message;
    });
    renderHeading();
  }
}
