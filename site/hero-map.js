/* GeoSweep Opt-In Lazy MapLibre GL JS Hero Instrument + 429 Circuit Breaker */
(function () {
  "use strict";

  const mountBtn = document.getElementById("launch-live-radar-btn");
  const container = document.getElementById("hero-maplibre-stage");
  const fallback = document.getElementById("hero-static-emblem");
  const unitToggle = document.getElementById("unit-toggle-btn");
  const ringsReadout = document.getElementById("hud-readout-rings");
  const coordsReadout = document.getElementById("hud-readout-coords");
  if (!mountBtn || !container) return;

  const CENTER = [-75.5602, 39.0707];
  let mapInstance = null;
  let currentUnit = "imperial";
  let tileErrors = 0;

  function loadAsset(tag, attrs) {
    return new Promise((resolve, reject) => {
      const el = document.createElement(tag);
      Object.keys(attrs).forEach((k) => { el[k] = attrs[k]; });
      el.onload = resolve;
      el.onerror = reject;
      document.head.appendChild(el);
    });
  }

  function makeGeodesicRing(lon, lat, radiusMeters, steps) {
    const coords = [];
    const R = 6371008.8;
    const latRad = (lat * Math.PI) / 180;
    const lonRad = (lon * Math.PI) / 180;
    const d = radiusMeters / R;
    for (let i = 0; i <= steps; i++) {
      const brng = (i / steps) * 2 * Math.PI;
      const pLat = Math.asin(Math.sin(latRad) * Math.cos(d) + Math.cos(latRad) * Math.sin(d) * Math.cos(brng));
      const pLon = lonRad + Math.atan2(Math.sin(brng) * Math.sin(d) * Math.cos(latRad), Math.cos(d) - Math.sin(latRad) * Math.sin(pLat));
      coords.push([(pLon * 180) / Math.PI, (pLat * 180) / Math.PI]);
    }
    return { type: "Feature", geometry: { type: "LineString", coordinates: coords } };
  }

  function buildRingsData(unit) {
    const radii = unit === "metric" ? [2000, 5000, 10000] : [1609.344, 4023.36, 8046.72];
    return { type: "FeatureCollection", features: radii.map((r) => makeGeodesicRing(CENTER[0], CENTER[1], r, 72)) };
  }

  function syncUnitLabels() {
    if (ringsReadout) {
      ringsReadout.textContent = currentUnit === "metric" ? "Rings: 2 / 5 / 10 km" : "Rings: 1 / 2.5 / 5 mi";
    }
    if (unitToggle) {
      unitToggle.textContent = currentUnit === "metric" ? "Metric (km)" : "Imperial (mi)";
    }
    if (mapInstance && mapInstance.getSource("range-rings")) {
      mapInstance.getSource("range-rings").setData(buildRingsData(currentUnit));
    }
  }

  if (unitToggle) {
    unitToggle.addEventListener("click", () => {
      currentUnit = currentUnit === "imperial" ? "metric" : "imperial";
      document.documentElement.setAttribute("data-unit", currentUnit);
      syncUnitLabels();
    });
  }

  mountBtn.addEventListener("click", async () => {
    mountBtn.disabled = true;
    mountBtn.textContent = "Loading Live Radar…";
    try {
      await loadAsset("link", {
        rel: "stylesheet",
        href: "https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.css",
        integrity: "sha384-MinO0mNliZ3vwppuPOUnGa+iq619pfMhLVUXfC4LHwSCvF9H+6P/KO4Q7qBOYV5V",
        crossOrigin: "anonymous"
      });
      await loadAsset("script", {
        src: "https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.js",
        integrity: "sha384-SYKAG6cglRMN0RVvhNeBY0r3FYKNOJtznwA0v7B5Vp9tr31xAHsZC0DqkQ/pZDmj",
        crossOrigin: "anonymous"
      });

      if (fallback) fallback.hidden = true;
      container.hidden = false;

      const isDay = document.documentElement.getAttribute("data-theme") === "day";
      mapInstance = new window.maplibregl.Map({
        container,
        style: isDay ? "https://tiles.openfreemap.org/styles/liberty" : "https://tiles.openfreemap.org/styles/dark",
        center: CENTER,
        zoom: 9.0,
        attributionControl: true
      });

      mapInstance.on("load", () => {
        mapInstance.addSource("iem-nexrad", {
          type: "raster",
          tiles: ["https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"],
          tileSize: 256,
          maxzoom: 10,
          attribution: "NOAA/NWS NEXRAD via IEM ISU"
        });
        mapInstance.addLayer({
          id: "iem-nexrad-layer",
          type: "raster",
          source: "iem-nexrad",
          paint: { "raster-opacity": 0.72 }
        });
        mapInstance.addSource("range-rings", {
          type: "geojson",
          data: buildRingsData(currentUnit)
        });
        mapInstance.addLayer({
          id: "range-rings-layer",
          type: "line",
          source: "range-rings",
          paint: {
            "line-color": isDay ? "#0369A1" : "#38BDF8",
            "line-width": 2,
            "line-dasharray": [4, 2]
          }
        });
        mountBtn.hidden = true;
      });

      mapInstance.on("click", (e) => {
        if (coordsReadout) {
          coordsReadout.textContent = "POINT(" + e.lngLat.lng.toFixed(4) + " " + e.lngLat.lat.toFixed(4) + ")";
        }
      });

      mapInstance.on("error", (e) => {
        if ((e && e.error && e.error.status === 429) || ++tileErrors >= 5) {
          mapInstance.remove();
          mapInstance = null;
          container.hidden = true;
          if (fallback) fallback.hidden = false;
          mountBtn.hidden = false;
          mountBtn.textContent = "Live Preview Paused (Upstream Rate Limit)";
        }
      });
    } catch (err) {
      mountBtn.textContent = "Live Preview Unavailable";
    }
  });
})();
