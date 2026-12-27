/* Hardened Deep-Link Handler for site/open/index.html (Fixes TR-047) */
(function () {
  "use strict";
  var params = new URLSearchParams(window.location.search);
  var clean = new URLSearchParams();

  var rawLat = params.get("lat");
  var rawLon = params.get("lon");
  var rawZoom = params.get("zoom");
  var rawPreset = params.get("preset");

  if (rawLat !== null && /^-?\d+(\.\d+)?$/.test(rawLat)) {
    var latVal = Number(rawLat);
    if (Number.isFinite(latVal) && latVal >= -90 && latVal <= 90) {
      clean.set("lat", latVal.toFixed(5));
    }
  }
  if (rawLon !== null && /^-?\d+(\.\d+)?$/.test(rawLon)) {
    var lonVal = Number(rawLon);
    if (Number.isFinite(lonVal) && lonVal >= -180 && lonVal <= 180) {
      clean.set("lon", lonVal.toFixed(5));
    }
  }
  if (rawZoom !== null && /^\d+(\.\d+)?$/.test(rawZoom)) {
    var zoomVal = Number(rawZoom);
    if (Number.isFinite(zoomVal) && zoomVal >= 1 && zoomVal <= 20) {
      clean.set("zoom", zoomVal.toFixed(1));
    }
  }
  if (rawPreset !== null && /^[a-zA-Z0-9._-]{1,64}$/.test(rawPreset)) {
    clean.set("preset", rawPreset);
  }

  var qs = clean.toString();
  var fallback = encodeURIComponent("https://geosweep.app/beta.html");
  var intentUri =
    "intent://geosweep.app/open" +
    (qs ? "?" + qs : "") +
    "#Intent;scheme=https;package=app.geosweep;S.browser_fallback_url=" +
    fallback +
    ";end";

  var isAndroid = /Android/i.test(navigator.userAgent || "");
  var dropped = [];
  ["lat", "lon", "zoom", "preset"].forEach(function (k) {
    if (params.has(k) && !clean.has(k)) dropped.push(k);
  });
  params.forEach(function (_v, k) {
    if (["lat", "lon", "zoom", "preset"].indexOf(k) === -1 && dropped.indexOf(k) === -1) dropped.push(k);
  });

  var openBtn = document.getElementById("open-in-app-btn");
  var statusEl = document.getElementById("deep-link-status");
  if (openBtn && isAndroid) openBtn.setAttribute("href", intentUri);
  if (statusEl) {
    var msg = qs ? "Validated deep-link parameters: " + qs + ". " : "";
    if (dropped.length) msg += "Ignored invalid or unsupported parameters: " + dropped.join(", ") + ". ";
    if (!isAndroid) msg += "Open this link on an Android device with GeoSweep installed.";
    statusEl.textContent = msg.trim();
  }
})();