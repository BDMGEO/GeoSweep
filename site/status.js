/* GeoSweep Live Upstream Feed Reachability Checker — Zero innerHTML */
(function () {
  "use strict";
  var btn = document.getElementById("run-status-btn");
  var live = document.getElementById("status-live-region");
  var probes = [
    { id: "status-ofm", url: "https://tiles.openfreemap.org/styles/dark" },
    { id: "status-versa", url: "https://tiles.versatiles.org/assets/styles/eclipse/style.json" },
    { id: "status-iem", url: "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/4/4/6.png" },
    { id: "status-satcorps", url: "https://satcorps.larc.nasa.gov/api/zarr/api/datastores/gcc_geo_leo/freshness" },
    { id: "status-nws", url: "https://api.weather.gov/points/39.0707,-75.5602" },
    { id: "status-edr", url: "https://edr.geosweep.app/collections/surface-weather" }
  ];
  if (!btn) return;

  function renderPill(cell, cls, text) {
    if (!cell) return;
    var span = document.createElement("span");
    span.className = "status-pill " + cls;
    span.textContent = text;
    cell.replaceChildren(span);
  }

  btn.addEventListener("click", async function () {
    btn.disabled = true;
    btn.textContent = "Checking Endpoints…";
    for (var i = 0; i < probes.length; i++) {
      var p = probes[i];
      var cell = document.getElementById(p.id);
      if (!cell) continue;
      var t0 = performance.now();
      var controller = new AbortController();
      var timer = setTimeout(function () { controller.abort(); }, 8000);
      try {
        var res = await fetch(p.url, { method: "GET", cache: "no-store", signal: controller.signal });
        clearTimeout(timer);
        var ms = Math.round(performance.now() - t0);
        renderPill(cell, res.ok ? "badge-verified" : "badge-roadmap", "HTTP " + res.status + " \u2022 " + ms + " ms");
      } catch (e) {
        clearTimeout(timer);
        renderPill(cell, "badge-blocked", "CORS / Timeout / Blocked");
      }
    }
    btn.disabled = false;
    btn.textContent = "Re-Run Endpoint Check";
    if (live) live.textContent = "Completed upstream feed reachability check across all probes.";
  });
})();
