(function () {
  "use strict";
  var btn = document.getElementById("run-status-btn");
  var live = document.getElementById("status-live-region");
  var probes = [
    { id: "status-ofm", url: "https://tiles.openfreemap.org/styles/dark" },
    { id: "status-versa", url: "https://tiles.versatiles.org/assets/styles/eclipse/style.json" },
    { id: "status-satcorps", url: "https://satcorps.larc.nasa.gov/api/zarr/api/datastores/gcc_geo_leo/freshness" },
    { id: "status-nws", url: "https://api.weather.gov/points/39.0707,-75.5602" }
  ];
  if (!btn) return;
  btn.addEventListener("click", async function () {
    btn.disabled = true;
    btn.textContent = "Checking Endpoints…";
    for (var i = 0; i < probes.length; i++) {
      var p = probes[i];
      var cell = document.getElementById(p.id);
      var t0 = performance.now();
      try {
        var res = await fetch(p.url, { method: "GET", cache: "no-store" });
        var ms = Math.round(performance.now() - t0);
        cell.innerHTML = res.ok
          ? '<span class="status-pill badge-verified">HTTP ' + res.status + ' &bull; ' + ms + ' ms</span>'
          : '<span class="status-pill badge-roadmap">HTTP ' + res.status + ' &bull; ' + ms + ' ms</span>';
      } catch (e) {
        cell.innerHTML = '<span class="status-pill badge-blocked">CORS / Network Blocked</span>';
      }
    }
    btn.disabled = false;
    btn.textContent = "Re-Run Endpoint Check";
    if (live) live.textContent = "Completed upstream feed reachability check.";
  });
})();
