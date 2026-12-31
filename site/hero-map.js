/* GeoSweep Opt-In Lazy MapLibre GL JS Hero Instrument — Failover, Theme Sync & Antimeridian Split */
(function () {
  "use strict";

  var mountBtn = document.getElementById("launch-live-radar-btn");
  var container = document.getElementById("hero-maplibre-stage");
  var fallback = document.getElementById("hero-static-emblem");
  var unitToggle = document.getElementById("unit-toggle-btn");
  var ringsReadout = document.getElementById("hud-readout-rings");
  var coordsReadout = document.getElementById("hud-readout-coords");
  if (!mountBtn || !container) return;

  var CENTER = [-75.5602, 39.0707];
  var STYLES = {
    primary: {
      night: "https://tiles.openfreemap.org/styles/dark",
      day: "https://tiles.openfreemap.org/styles/liberty"
    },
    fallback: {
      night: "https://tiles.versatiles.org/assets/styles/colorful-dark/style.json",
      day: "https://tiles.versatiles.org/assets/styles/colorful/style.json"
    }
  };
  var mapInstance = null;
  var currentUnit = "imperial";
  var usingFallback = false;
  var tileErrors = 0;
  var radarErrors = 0;

  function loadAsset(tag, attrs) {
    if (tag === "link" && attrs.href && document.querySelector('link[href="' + attrs.href + '"]')) {
      return Promise.resolve();
    }
    if (tag === "script" && attrs.src && window.maplibregl && document.querySelector('script[src="' + attrs.src + '"]')) {
      return Promise.resolve();
    }
    if (tag === "script" && attrs.src) {
      var stale = document.querySelector('script[src="' + attrs.src + '"]');
      if (stale && stale.parentNode) stale.parentNode.removeChild(stale);
    }
    return new Promise(function (resolve, reject) {
      var el = document.createElement(tag);
      Object.keys(attrs).forEach(function (k) { el[k] = attrs[k]; });
      el.onload = resolve;
      el.onerror = function (err) {
        if (el.parentNode) el.parentNode.removeChild(el);
        reject(err);
      };
      document.head.appendChild(el);
    });
  }

  function splitAntimeridian(coords) {
    var segments = [];
    var current = [coords[0]];
    for (var i = 1; i < coords.length; i++) {
      var prev = coords[i - 1];
      var next = coords[i];
      if (Math.abs(next[0] - prev[0]) > 180) {
        segments.push(current);
        current = [next];
      } else {
        current.push(next);
      }
    }
    segments.push(current);
    return segments;
  }

  function makeGeodesicRing(lon, lat, radiusMeters, steps) {
    var coords = [];
    var R = 6371008.8;
    var latRad = (lat * Math.PI) / 180;
    var lonRad = (lon * Math.PI) / 180;
    var d = radiusMeters / R;
    for (var i = 0; i <= steps; i++) {
      var brng = (i / steps) * 2 * Math.PI;
      var pLat = Math.asin(Math.sin(latRad) * Math.cos(d) + Math.cos(latRad) * Math.sin(d) * Math.cos(brng));
      var pLon = lonRad + Math.atan2(Math.sin(brng) * Math.sin(d) * Math.cos(latRad), Math.cos(d) - Math.sin(latRad) * Math.sin(pLat));
      var degLon = (((pLon * 180) / Math.PI + 540) % 360) - 180;
      coords.push([degLon, (pLat * 180) / Math.PI]);
    }
    return { type: "Feature", geometry: { type: "MultiLineString", coordinates: splitAntimeridian(coords) } };
  }

  function buildRingsData(unit) {
    var radii = unit === "metric" ? [2000, 5000, 10000] : [1609.344, 4023.36, 8046.72];
    return { type: "FeatureCollection", features: radii.map(function (r) { return makeGeodesicRing(CENTER[0], CENTER[1], r, 72); }) };
  }

  function currentThemeKey() {
    return document.documentElement.getAttribute("data-theme") === "day" ? "day" : "night";
  }

  function currentStyleUrl() {
    var tier = usingFallback ? STYLES.fallback : STYLES.primary;
    return tier[currentThemeKey()];
  }

  function mountOverlays() {
    if (!mapInstance) return;
    var isDay = currentThemeKey() === "day";
    if (!mapInstance.getSource("iem-nexrad")) {
      mapInstance.addSource("iem-nexrad", {
        type: "raster",
        tiles: ["https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"],
        tileSize: 256,
        maxzoom: 10,
        attribution: "NOAA/NWS NEXRAD via IEM ISU"
      });
      mapInstance.addLayer({ id: "iem-nexrad-layer", type: "raster", source: "iem-nexrad", paint: { "raster-opacity": 0.72 } });
    }
    if (!mapInstance.getSource("range-rings")) {
      mapInstance.addSource("range-rings", { type: "geojson", data: buildRingsData(currentUnit) });
      mapInstance.addLayer({
        id: "range-rings-layer",
        type: "line",
        source: "range-rings",
        paint: { "line-color": isDay ? "#0369A1" : "#38BDF8", "line-width": 2, "line-dasharray": [4, 2] }
      });
    }
  }

  function syncUnitLabels() {
    if (ringsReadout) ringsReadout.textContent = currentUnit === "metric" ? "Rings: 2 / 5 / 10 km" : "Rings: 1 / 2.5 / 5 mi";
    if (unitToggle) unitToggle.textContent = currentUnit === "metric" ? "Metric (km)" : "Imperial (mi)";
    if (mapInstance && mapInstance.getSource("range-rings")) mapInstance.getSource("range-rings").setData(buildRingsData(currentUnit));
  }

  if (unitToggle) {
    unitToggle.addEventListener("click", function () {
      currentUnit = currentUnit === "imperial" ? "metric" : "imperial";
      document.documentElement.setAttribute("data-unit", currentUnit);
      syncUnitLabels();
      if (typeof window.CustomEvent === "function") {
        window.dispatchEvent(new CustomEvent("geosweep:unit-change", { detail: { unit: currentUnit } }));
      }
    });
  }

  window.addEventListener("geosweep:theme-change", function () {
    if (!mapInstance) return;
    try { mapInstance.setStyle(currentStyleUrl()); } catch (ignore) {}
  });

  mountBtn.addEventListener("click", async function () {
    mountBtn.disabled = true;
    mountBtn.textContent = "Loading Live Radar…";
    tileErrors = 0;
    radarErrors = 0;
    usingFallback = false;
    var loadTimer = null;

    function showFallbackState(msg) {
      clearTimeout(loadTimer);
      if (mapInstance) {
        try { mapInstance.remove(); } catch (ignore) {}
        mapInstance = null;
      }
      container.hidden = true;
      if (fallback) fallback.hidden = false;
      mountBtn.hidden = false;
      mountBtn.disabled = false;
      mountBtn.textContent = "Retry Live Radar Preview";
      var statusEl = document.getElementById("hero-map-status");
      if (!statusEl) {
        statusEl = document.createElement("p");
        statusEl.id = "hero-map-status";
        statusEl.setAttribute("role", "status");
        statusEl.setAttribute("aria-live", "polite");
        statusEl.className = "hero-map-status";
        mountBtn.insertAdjacentElement("afterend", statusEl);
      }
      statusEl.textContent = msg;
    }

    try {
      await Promise.all([
        loadAsset("link", {
          rel: "stylesheet",
          href: "https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.css",
          integrity: "sha384-MinO0mNliZ3vwppuPOUnGa+iq619pfMhLVUXfC4LHwSCvF9H+6P/KO4Q7qBOYV5V",
          crossOrigin: "anonymous"
        }),
        loadAsset("script", {
          src: "https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.js",
          integrity: "sha384-SYKAG6cglRMN0RVvhNeBY0r3FYKNOJtznwA0v7B5Vp9tr31xAHsZC0DqkQ/pZDmj",
          crossOrigin: "anonymous"
        })
      ]);
      if (!window.maplibregl || (typeof window.maplibregl.supported === "function" && !window.maplibregl.supported())) {
        showFallbackState("Interactive WebGL radar preview is unavailable in this browser; showing simulated radar instead.");
        return;
      }

      container.hidden = false;
      var styleLoaded = false;
      loadTimer = setTimeout(function () {
        if (!styleLoaded) {
          showFallbackState("Live radar timed out connecting to map tiles; showing simulated radar.");
        }
      }, 10000);

      mapInstance = new window.maplibregl.Map({
        container: container,
        style: currentStyleUrl(),
        center: CENTER,
        zoom: 9.0,
        attributionControl: true
      });
      mapInstance.on("style.load", function () {
        styleLoaded = true;
        clearTimeout(loadTimer);
        if (fallback) fallback.hidden = true;
        mountOverlays();
        mountBtn.hidden = true;
        var statusEl = document.getElementById("hero-map-status");
        if (statusEl) statusEl.textContent = "";
      });
      mapInstance.on("click", function (e) {
        if (coordsReadout) coordsReadout.textContent = "POINT(" + e.lngLat.lng.toFixed(4) + " " + e.lngLat.lat.toFixed(4) + ")";
      });
      mapInstance.on("error", function (e) {
        var srcId = e && e.sourceId ? String(e.sourceId) : "";
        var status = e && e.error && e.error.status ? e.error.status : 0;
        if (srcId === "iem-nexrad") {
          /* Radar overlay errors must not tear down a working basemap. */
          if (++radarErrors >= 5 || status === 429) {
            try {
              if (mapInstance.getLayer("iem-nexrad-layer")) mapInstance.removeLayer("iem-nexrad-layer");
              if (mapInstance.getSource("iem-nexrad")) mapInstance.removeSource("iem-nexrad");
            } catch (ignore) {}
            var radarStatus = document.getElementById("hero-map-status");
            if (radarStatus) radarStatus.textContent = status === 429
              ? "Radar overlay paused (upstream HTTP 429 rate limit)."
              : "Radar overlay paused after repeated tile errors.";
          }
          return;
        }
        if (!usingFallback) {
          usingFallback = true;
          try {
            mapInstance.setStyle(currentStyleUrl());
          } catch (styleErr) {
            showFallbackState("Live WebGL radar preview could not switch to fallback tiles; showing simulated radar.");
          }
          return;
        }
        if (status === 429 || ++tileErrors >= 5) {
          clearTimeout(loadTimer);
          var reason = status === 429
            ? "Live preview paused (upstream HTTP 429 rate limit)."
            : "Live preview paused after repeated upstream tile errors.";
          showFallbackState(reason);
        }
      });
    } catch (err) {
      showFallbackState("Live WebGL radar preview could not initialize on this device; showing simulated radar.");
    }
  });
})();
