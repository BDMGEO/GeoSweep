import { trackFeature, serializeTracks } from "./drive-tracks.js";
import { appendTrack, countTracks, readTracks, clearTracks } from "./track-store.js";

export function setupLocation(getMap) {
  const el = id => document.getElementById(id);
  const panel = el("location-sheet");
  const record = el("record-track");
  const locate = el("locate");
  const note = el("location-note");
  const remove = el("delete-tracks");
  const download = el("export-tracks");
  let watch = null;
  let generation = 0;
  let saving = false;
  let busy = false;
  let count = 0;
  let storageAvailable = false;
  let locatePending = false;

  function render() {
    const active = watch !== null;
    record.textContent = active ? "Stop Recording" : "Start Recording";
    record.setAttribute("aria-pressed", String(active));
    record.disabled = busy || (!active && (!storageAvailable || saving || count >= 20000));
    locate.disabled = busy || active;
    remove.disabled = download.disabled = active || saving || busy || !count;
    el("recording").hidden = !active;
    el("location").setAttribute("aria-label", active ? "Recording drive track. Open to stop" : "Location and drive tracks");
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

  el("location").onclick = async () => {
    panel.showModal();
    if (watch !== null || saving || busy) return;
    busy = true;
    render();
    try { count = await countTracks(); storageAvailable = true; }
    catch { storageAvailable = false; note.textContent = "Track storage unavailable. You can still center the map."; }
    finally { busy = false; render(); }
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
}
