/* GeoSweep Static Site Interactions — Zero Dependencies */
(function () {
  "use strict";

  var root = document.documentElement;
  var themeMeta = document.querySelector('meta[name="theme-color"]');
  var themeToggle = document.getElementById("theme-toggle");
  var themeLabel = document.getElementById("theme-toggle-label");
  var themeScreenshots = Array.prototype.slice.call(document.querySelectorAll(".screenshot-img[data-night-src][data-day-src]"));

  function applyTheme(theme) {
    var isDay = theme === "day";
    if (isDay) {
      root.setAttribute("data-theme", "day");
      if (themeMeta) themeMeta.setAttribute("content", "#F8FAFC");
      if (themeToggle) themeToggle.setAttribute("aria-pressed", "true");
      if (themeLabel) themeLabel.textContent = "Night";
    } else {
      root.removeAttribute("data-theme");
      if (themeMeta) themeMeta.setAttribute("content", "#090F1A");
      if (themeToggle) themeToggle.setAttribute("aria-pressed", "false");
      if (themeLabel) themeLabel.textContent = "Day";
    }
    themeScreenshots.forEach(function (img) {
      var nextSrc = isDay ? img.getAttribute("data-day-src") : img.getAttribute("data-night-src");
      var nextAlt = isDay ? img.getAttribute("data-day-alt") : img.getAttribute("data-night-alt");
      if (nextSrc && img.getAttribute("src") !== nextSrc) img.setAttribute("src", nextSrc);
      if (nextAlt) img.setAttribute("alt", nextAlt);
    });
  }

  try {
    var savedTheme = localStorage.getItem("geosweep-theme");
    if (savedTheme === "day" || savedTheme === "night") {
      applyTheme(savedTheme);
    }
  } catch (e) { /* storage unavailable */ }

  if (themeToggle) {
    themeToggle.addEventListener("click", function () {
      var next = root.getAttribute("data-theme") === "day" ? "night" : "day";
      applyTheme(next);
      try { localStorage.setItem("geosweep-theme", next); } catch (e) {}
    });
  }

  /* Interactive 3-Surface HUD Switcher */
  var surfaceData = {
    phone: {
      chip: "Phone \u2022 Portrait HUD",
      meta: "MapLibre Native 11.8.0",
      rings: "Rings: 1 / 2.5 / 5 mi",
      coords: "39.0707\u00B0 N, 75.5602\u00B0 W",
      transport: "5G \u2022 Cached"
    },
    auto: {
      chip: "Android Auto \u2022 Coolwalk",
      meta: "Passive Overlay \u2022 Day/Night",
      rings: "Rings: 1 / 2.5 / 5 mi",
      coords: "Coexists w/ Maps & Waze",
      transport: "Head Unit Safe"
    },
    widget: {
      chip: "Glance Widget \u2022 4\u00D72",
      meta: "Offscreen Tile Composite",
      rings: "1-Tap EDR Identify",
      coords: "GPS Follow: Active",
      transport: "Low Power"
    }
  };

  var surfaceTabs = Array.prototype.slice.call(document.querySelectorAll(".surface-tab"));
  var hudChip = document.getElementById("hud-surface-chip");
  var hudMeta = document.getElementById("hud-surface-meta");
  var hudRings = document.getElementById("hud-readout-rings");
  var hudCoords = document.getElementById("hud-readout-coords");
  var hudTransport = document.getElementById("hud-readout-transport");

  function selectSurface(key) {
    var d = surfaceData[key];
    if (!d) return;
    surfaceTabs.forEach(function (tab) {
      var active = tab.getAttribute("data-surface") === key;
      tab.setAttribute("aria-selected", String(active));
      tab.setAttribute("tabindex", active ? "0" : "-1");
    });
    if (hudChip) hudChip.textContent = d.chip;
    if (hudMeta) hudMeta.textContent = d.meta;
    if (hudRings) hudRings.textContent = d.rings;
    if (hudCoords) hudCoords.textContent = d.coords;
    if (hudTransport) hudTransport.textContent = d.transport;
  }

  surfaceTabs.forEach(function (tab, idx) {
    tab.addEventListener("click", function () {
      selectSurface(tab.getAttribute("data-surface"));
    });
    tab.addEventListener("keydown", function (e) {
      var nextIdx = null;
      if (e.key === "ArrowRight") nextIdx = (idx + 1) % surfaceTabs.length;
      else if (e.key === "ArrowLeft") nextIdx = (idx - 1 + surfaceTabs.length) % surfaceTabs.length;
      else if (e.key === "Home") nextIdx = 0;
      else if (e.key === "End") nextIdx = surfaceTabs.length - 1;
      if (nextIdx !== null) {
        e.preventDefault();
        surfaceTabs[nextIdx].focus();
        selectSurface(surfaceTabs[nextIdx].getAttribute("data-surface"));
      }
    });
  });

  /* Interactive 6-Hour Radar Timeline Scrubber (72 frames @ 5 min) */
  var slider = document.getElementById("radar-slider");
  var playBtn = document.getElementById("radar-play-btn");
  var speedBtn = document.getElementById("radar-speed-btn");
  var frameReadout = document.getElementById("radar-frame-readout");
  var statusPill = document.getElementById("radar-status-pill");
  var sweepGroup = document.getElementById("hero-sweep-arm");

  var playing = false;
  var speeds = [1, 2, 4];
  var speedIdx = 0;
  var timer = null;
  var reducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  function renderFrame(frameVal) {
    var frame = parseInt(frameVal, 10);
    if (isNaN(frame)) frame = 72;
    var minsAgo = (72 - frame) * 5;
    if (frameReadout) {
      if (minsAgo === 0) {
        frameReadout.textContent = "NOW \u2022 FRAME 72/72";
      } else {
        var h = Math.floor(minsAgo / 60);
        var m = minsAgo % 60;
        var offset = h > 0 ? "-" + h + "h " + (m < 10 ? "0" : "") + m + "m" : "-" + m + "m";
        frameReadout.textContent = offset + " \u2022 FRAME " + frame + "/72";
      }
    }
    if (statusPill) {
      if (minsAgo > 25) {
        statusPill.className = "pill-live pill-stale";
        statusPill.innerHTML = '<span class="stale-dot" aria-hidden="true"></span>STALE (-' + minsAgo + "m)";
      } else {
        statusPill.className = "pill-live";
        statusPill.innerHTML = '<span class="live-dot" aria-hidden="true"></span>LIVE';
      }
    }
    if (sweepGroup && !reducedMotion) {
      var deg = (frame * 5) % 360;
      sweepGroup.setAttribute("transform", "rotate(" + deg + " 256 256)");
    }
  }

  function stopPlayback() {
    playing = false;
    if (timer) { clearInterval(timer); timer = null; }
    if (playBtn) {
      playBtn.textContent = "Play";
      playBtn.setAttribute("aria-pressed", "false");
    }
  }

  function startPlayback() {
    if (!slider) return;
    playing = true;
    if (playBtn) {
      playBtn.textContent = "Pause";
      playBtn.setAttribute("aria-pressed", "true");
    }
    var intervalMs = Math.round(480 / speeds[speedIdx]);
    if (timer) clearInterval(timer);
    timer = setInterval(function () {
      var next = parseInt(slider.value, 10) + 1;
      if (next > 72) next = 0;
      slider.value = String(next);
      renderFrame(next);
    }, intervalMs);
  }

  if (slider) {
    renderFrame(slider.value);
    slider.addEventListener("input", function () {
      renderFrame(slider.value);
    });
  }
  if (playBtn) {
    playBtn.addEventListener("click", function () {
      if (playing) stopPlayback(); else startPlayback();
    });
  }
  if (speedBtn) {
    speedBtn.addEventListener("click", function () {
      speedIdx = (speedIdx + 1) % speeds.length;
      var label = speeds[speedIdx] + "x";
      speedBtn.textContent = label;
      speedBtn.setAttribute("aria-label", "Playback speed: " + label);
      if (playing) startPlayback();
    });
  }

  /* Interactive OGC Standards Example Switcher & Copy */
  var ogcTabs = Array.prototype.slice.call(document.querySelectorAll(".ogc-tab"));
  var codeOutput = document.getElementById("ogc-code-output");
  var copyBtn = document.getElementById("ogc-copy-btn");
  var copyFeedback = document.getElementById("ogc-copy-feedback");

  var ogcSnippets = {
    both:
      "# OGC API - Tiles (WebMercatorQuad \u2014 tileMatrix / tileRow / tileCol)\n" +
      "GET https://your-ogc-server.example/collections/nexrad_n0q/tiles/WebMercatorQuad/{z}/{y}/{x}?datetime={isoTimestamp}\n\n" +
      "# OGC API - EDR Position Query (CRS84 \u2014 longitude first, f=json returning CoverageJSON)\n" +
      "GET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602 39.0707)&f=json",
    tiles:
      "# OGC API - Tiles (WebMercatorQuad \u2014 {z}/{y}/{x} order)\n" +
      "GET https://your-ogc-server.example/collections/nexrad_n0q/tiles/WebMercatorQuad/8/97/74?datetime={isoTimestamp}\n\n" +
      "# Collection Discovery\n" +
      "GET https://your-ogc-server.example/collections?f=json",
    edr:
      "# OGC API - EDR Position Query (CRS84 \u2014 POINT(lon lat), f=json)\n" +
      "GET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602 39.0707)&f=json\n\n" +
      "# Expected Response: CoverageJSON surface observation payload"
  };

  function selectOgcTab(key) {
    if (!codeOutput || !ogcSnippets[key]) return;
    ogcTabs.forEach(function (t) {
      var sel = t.getAttribute("data-ogc-tab") === key;
      t.setAttribute("aria-selected", String(sel));
      t.setAttribute("tabindex", sel ? "0" : "-1");
    });
    codeOutput.textContent = ogcSnippets[key];
  }

  ogcTabs.forEach(function (tab, idx) {
    tab.addEventListener("click", function () {
      selectOgcTab(tab.getAttribute("data-ogc-tab"));
    });
    tab.addEventListener("keydown", function (e) {
      var nextIdx = null;
      if (e.key === "ArrowRight") nextIdx = (idx + 1) % ogcTabs.length;
      else if (e.key === "ArrowLeft") nextIdx = (idx - 1 + ogcTabs.length) % ogcTabs.length;
      else if (e.key === "Home") nextIdx = 0;
      else if (e.key === "End") nextIdx = ogcTabs.length - 1;
      if (nextIdx !== null) {
        e.preventDefault();
        ogcTabs[nextIdx].focus();
        selectOgcTab(ogcTabs[nextIdx].getAttribute("data-ogc-tab"));
      }
    });
  });

  function setCopyFeedback(msg) {
    if (!copyFeedback) return;
    copyFeedback.textContent = msg;
    setTimeout(function () {
      if (copyFeedback.textContent === msg) copyFeedback.textContent = "";
    }, 2200);
  }

  if (copyBtn && codeOutput) {
    copyBtn.addEventListener("click", function () {
      var text = codeOutput.textContent;
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(function () {
          setCopyFeedback("Copied to clipboard");
        }).catch(function () {
          setCopyFeedback("Copy unavailable");
        });
      } else {
        setCopyFeedback("Copy unavailable");
      }
    });
  }
})();
