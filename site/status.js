/* GeoSweep Live Upstream Feed Reachability Checker — Zero innerHTML */
(function () {
  "use strict";
  var btn = document.getElementById("run-status-btn");
  var live = document.getElementById("status-live-region");
  var probes = [
    { id: "status-ofm", url: "https://tiles.openfreemap.org/styles/dark" },
    { id: "status-versa", url: "https://tiles.versatiles.org/assets/styles/colorful-dark/style.json" },
    { id: "status-iem", url: "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/4/4/6.png" },
    { id: "status-nws", url: "https://api.weather.gov/points/39.0707,-75.5602", note: "Blocked by browser CORS (native app unaffected)" },
    { id: "status-geomet", url: "https://api.weather.gc.ca/collections?f=json" }
  ];
  if (!btn) return;

  function renderPill(cell, cls, text) {
    if (!cell) return;
    var span = document.createElement("span");
    span.className = "status-pill " + cls;
    span.textContent = text;
    cell.replaceChildren(span);
  }

  function probe(p) {
    var cell = document.getElementById(p.id);
    if (!cell) return Promise.resolve();
    var t0 = performance.now();
    var controller = new AbortController();
    var timer = setTimeout(function () { controller.abort(); }, 8000);
    return fetch(p.url, { method: "GET", cache: "no-store", signal: controller.signal })
      .then(function (res) {
        var ms = Math.round(performance.now() - t0);
        renderPill(cell, res.ok ? "badge-verified" : "badge-blocked", "HTTP " + res.status + " \u2022 " + ms + " ms");
      })
      .catch(function (e) {
        if (e && e.name === "AbortError") renderPill(cell, "badge-blocked", "Timed out after 8 s");
        else renderPill(cell, "badge-blocked", p.note || "CORS / Network / Blocked");
      })
      .then(function () { clearTimeout(timer); });
  }

  btn.addEventListener("click", function () {
    btn.disabled = true;
    btn.textContent = "Checking Live Endpoints\u2026";
    Promise.allSettled(probes.map(probe)).then(function () {
      btn.disabled = false;
      btn.textContent = "Re-Run Endpoint Check";
      if (live) live.textContent = "Completed upstream feed reachability check across all live public probes.";
    });
  });
})();