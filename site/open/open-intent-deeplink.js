/* Wire into site/open/index.html — GSW-029 */
(function () {
  "use strict";
  var params = new URLSearchParams(window.location.search);
  var clean = new URLSearchParams();
  var lat = params.get("lat");
  var lon = params.get("lon");
  var preset = params.get("preset");

  if (lat && /^-?\d+(\.\d+)?$/.test(lat)) clean.set("lat", lat);
  if (lon && /^-?\d+(\.\d+)?$/.test(lon)) clean.set("lon", lon);
  if (preset && /^[a-z0-9_-]{1,64}$/i.test(preset)) clean.set("preset", preset);

  var qs = clean.toString();
  var fallback = encodeURIComponent("https://geosweep.app/beta.html");
  var intentUri = "intent://geosweep.app/open" + (qs ? "?" + qs : "") +
    "#Intent;scheme=https;package=app.geosweep;S.browser_fallback_url=" + fallback + ";end";

  var openBtn = document.getElementById("open-in-app-btn");
  var statusEl = document.getElementById("deep-link-status");
  if (openBtn) openBtn.setAttribute("href", intentUri);
  if (statusEl && qs) {
    statusEl.textContent = "Deep-link parameters verified: " + qs;
  }
})();
