/* GeoSweep Static Site Interactions — Zero Dependencies */
(function () {
  "use strict";

  var root = document.documentElement;
  var reducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var themeMeta = document.querySelector('meta[name="theme-color"]');
  var themeToggle = document.getElementById("theme-toggle");
  var themeLabel = document.getElementById("theme-toggle-label");
  var themeScreenshots = Array.prototype.slice.call(
    document.querySelectorAll(".screenshot-img[data-night-src][data-day-src]")
  );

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
      if (nextSrc && img.getAttribute("src") !== nextSrc) {
        img.setAttribute("src", nextSrc);
        var pic = img.parentElement;
        if (pic && pic.tagName === "PICTURE") {
          var webpSource = pic.querySelector('source[type="image/webp"]');
          if (webpSource) webpSource.setAttribute("srcset", nextSrc.replace(/\.png$/i, ".webp"));
        }
      }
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

  /* Responsive Mobile Navigation Drawer */
  var navMenuBtn = document.getElementById("nav-menu-toggle");
  var primaryNav = document.getElementById("primary-nav");
  if (navMenuBtn && primaryNav) {
    function closeNav() {
      primaryNav.classList.remove("is-open");
      navMenuBtn.setAttribute("aria-expanded", "false");
    }
    navMenuBtn.addEventListener("click", function () {
      var open = primaryNav.classList.toggle("is-open");
      navMenuBtn.setAttribute("aria-expanded", String(open));
    });
    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape" && primaryNav.classList.contains("is-open")) {
        closeNav();
        navMenuBtn.focus();
      }
    });
    document.addEventListener("click", function (e) {
      if (
        primaryNav.classList.contains("is-open") &&
        !primaryNav.contains(e.target) &&
        !navMenuBtn.contains(e.target)
      ) {
        closeNav();
      }
    });
    primaryNav.querySelectorAll("a").forEach(function (link) {
      link.addEventListener("click", closeNav);
    });
    window.addEventListener("resize", function () {
      if (window.innerWidth > 880 && primaryNav.classList.contains("is-open")) {
        closeNav();
      }
    });
  }

  /* Collapsible Docs Sidebar on Mobile (<= 880px) */
  var docNav = document.querySelector(".doc-nav");
  if (docNav) {
    var activeDocLink = docNav.querySelector("a.is-active, a[aria-current='page']");
    var activeLabel = activeDocLink ? activeDocLink.textContent.trim() : "";
    var docToggle = document.createElement("button");
    docToggle.type = "button";
    docToggle.className = "doc-nav-toggle";
    var docToggleLabel = document.createElement("span");
    docToggleLabel.textContent = activeLabel ? "Docs: " + activeLabel : "Docs Navigation";
    var docToggleCaret = document.createElement("span");
    docToggleCaret.setAttribute("aria-hidden", "true");
    docToggleCaret.textContent = "\u25BE";
    docToggle.appendChild(docToggleLabel);
    docToggle.appendChild(docToggleCaret);
    docNav.insertBefore(docToggle, docNav.firstChild);

    function syncDocNavForViewport() {
      if (window.innerWidth <= 880) {
        if (!docToggle.dataset.userToggled) {
          docNav.classList.add("is-collapsed");
          docToggle.setAttribute("aria-expanded", "false");
        }
      } else {
        docNav.classList.remove("is-collapsed");
        docToggle.setAttribute("aria-expanded", "true");
        delete docToggle.dataset.userToggled;
      }
    }

    docToggle.addEventListener("click", function () {
      docToggle.dataset.userToggled = "true";
      var collapsed = docNav.classList.toggle("is-collapsed");
      docToggle.setAttribute("aria-expanded", String(!collapsed));
    });
    syncDocNavForViewport();
    window.addEventListener("resize", syncDocNavForViewport);
  }

  /* Mobile Back-to-Top Button */
  var topBtn = document.createElement("button");
  topBtn.type = "button";
  topBtn.className = "mobile-top-btn";
  topBtn.setAttribute("aria-label", "Scroll back to top");
  topBtn.innerHTML = '<span aria-hidden="true">&#8593;</span><span>Top</span>';
  document.body.appendChild(topBtn);
  topBtn.addEventListener("click", function () {
    window.scrollTo({ top: 0, behavior: reducedMotion ? "auto" : "smooth" });
  });
  window.addEventListener("scroll", function () {
    topBtn.classList.toggle("is-visible", window.scrollY > 420);
  }, { passive: true });

  /* Interactive 3-Surface HUD Switcher */
  var surfaceData = {
    phone: {
      chip: "Phone \u2022 Portrait & Landscape",
      meta: "MapLibre Native 11.8.0",
      rings: "Rings: 1 / 2.5 / 5 mi",
      coords: "39.0707\u00B0 N, 75.5602\u00B0 W",
      transport: "5G \u2022 Cached"
    },
    auto: {
      chip: "Android Auto \u2022 Coolwalk",
      meta: "Car App Library 1.7.0 \u2022 Day/Night",
      rings: "Rings: 1 / 2.5 / 5 mi",
      coords: "Coexists w/ Maps & Waze",
      transport: "Park-Gated Playback"
    },
    widget: {
      chip: "Glance Widget \u2022 4\u00D72 & 2\u00D72",
      meta: "Per-Widget Tile Composite",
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
  var hudSrAnnouncer = document.getElementById("hud-sr-announcer");

  function announceHud(msg) {
    if (hudSrAnnouncer && msg) {
      hudSrAnnouncer.textContent = msg;
    }
  }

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
    announceHud("Preview switched to " + d.chip + ". " + d.meta);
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

  /* Interactive 6-Hour Radar Timeline Scrubber (72 frames @ 5 min, 10-min STALE threshold) */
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
      statusPill.textContent = "";
      var dotSpan = document.createElement("span");
      dotSpan.setAttribute("aria-hidden", "true");
      if (minsAgo >= 10) {
        statusPill.className = "pill-live pill-stale";
        dotSpan.className = "stale-dot";
        statusPill.appendChild(dotSpan);
        statusPill.appendChild(document.createTextNode("STALE (-" + minsAgo + "m)"));
      } else {
        statusPill.className = "pill-live";
        dotSpan.className = "live-dot";
        statusPill.appendChild(dotSpan);
        statusPill.appendChild(document.createTextNode("LIVE"));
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
      if (frameReadout) announceHud(frameReadout.textContent);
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
  var ogcTabs = Array.prototype.slice.call(document.querySelectorAll(".ogc-tab[data-ogc-tab]"));
  var codeOutput = document.getElementById("ogc-code-output");
  var copyBtn = document.getElementById("ogc-copy-btn");
  var copyBtnDesktop = document.getElementById("ogc-copy-btn-desktop");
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

  function copyTextToClipboard(text, onSuccess, onFail) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(onSuccess).catch(onFail);
    } else {
      onFail();
    }
  }

  function setCopyFeedback(msg) {
    if (!copyFeedback) return;
    copyFeedback.textContent = msg;
    setTimeout(function () {
      if (copyFeedback.textContent === msg) copyFeedback.textContent = "";
    }, 2200);
  }

  var clipboardIconSvg =
    '<svg width="16" height="16" viewBox="0 0 16 16" fill="none" aria-hidden="true">' +
      '<rect x="5.5" y="4.5" width="8" height="9.5" rx="1.5" stroke="currentColor" stroke-width="1.4"/>' +
      '<path d="M10.5 4.5V3.5A1.5 1.5 0 0 0 9 2H4A1.5 1.5 0 0 0 2.5 3.5v7A1.5 1.5 0 0 0 4 12h1.5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/>' +
    '</svg>';
  var checkIconSvg =
    '<svg width="16" height="16" viewBox="0 0 16 16" fill="none" aria-hidden="true">' +
      '<path d="M3.5 8.5l3 3 6-6.5" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>' +
    '</svg>';

  function bindOgcCopyButton(btn) {
    if (!btn || !codeOutput) return;
    var revertTimer = null;
    btn.addEventListener("click", function () {
      copyTextToClipboard(
        codeOutput.textContent,
        function () {
          btn.innerHTML = checkIconSvg;
          btn.classList.add("is-copied");
          btn.setAttribute("aria-label", "Copied to clipboard");
          setCopyFeedback("Copied to clipboard");
          if (revertTimer) clearTimeout(revertTimer);
          revertTimer = setTimeout(function () {
            btn.innerHTML = clipboardIconSvg;
            btn.classList.remove("is-copied");
            btn.setAttribute("aria-label", "Copy snippet");
            revertTimer = null;
          }, 1800);
        },
        function () {
          setCopyFeedback("Copy unavailable");
        }
      );
    });
  }

  bindOgcCopyButton(copyBtn);
  bindOgcCopyButton(copyBtnDesktop);

  /* Auto-Add Copy Buttons to All Standalone Code Panels Across Docs & Subpages */
  var preBlocks = Array.prototype.slice.call(
    document.querySelectorAll("pre.code-panel, .doc-article pre")
  );
  preBlocks.forEach(function (pre) {
    if (pre.id === "ogc-code-output") return;
    if (pre.parentElement && pre.parentElement.classList.contains("code-block-wrap")) return;
    var wrap = document.createElement("div");
    wrap.className = "code-block-wrap";
    pre.parentNode.insertBefore(wrap, pre);
    wrap.appendChild(pre);

    var btn = document.createElement("button");
    btn.type = "button";
    btn.className = "code-copy-btn";
    btn.textContent = "Copy";
    btn.setAttribute("aria-label", "Copy code block to clipboard");
    btn.addEventListener("click", function () {
      copyTextToClipboard(
        pre.textContent,
        function () {
          btn.textContent = "Copied";
          setTimeout(function () { btn.textContent = "Copy"; }, 1800);
        },
        function () {
          btn.textContent = "Failed";
          setTimeout(function () { btn.textContent = "Copy"; }, 1800);
        }
      );
    });
    wrap.appendChild(btn);
  });

  /* Accessible Screenshot Lightbox (<dialog>) */
  var galleryImgs = Array.prototype.slice.call(document.querySelectorAll(".screenshot-card img"));
  if (galleryImgs.length > 0 && typeof HTMLDialogElement !== "undefined") {
    var dialog = document.createElement("dialog");
    dialog.className = "lightbox-dialog";
    dialog.setAttribute("aria-label", "Screenshot preview");
    dialog.innerHTML =
      '<div class="lightbox-header">' +
        '<span class="lightbox-title" id="lb-title"></span>' +
        '<button type="button" class="btn btn-secondary btn-sm" id="lb-close" aria-label="Close screenshot preview">Close</button>' +
      '</div>' +
      '<div class="lightbox-stage"><img id="lb-img" alt="" /></div>' +
      '<div class="lightbox-footer">' +
        '<span id="lb-caption"></span>' +
        '<div class="lightbox-nav">' +
          '<button type="button" class="btn btn-secondary btn-sm" id="lb-prev">Previous</button>' +
          '<button type="button" class="btn btn-secondary btn-sm" id="lb-next">Next</button>' +
        '</div>' +
      '</div>';
    document.body.appendChild(dialog);

    var lbImg = dialog.querySelector("#lb-img");
    var lbTitle = dialog.querySelector("#lb-title");
    var lbCaption = dialog.querySelector("#lb-caption");
    var lbClose = dialog.querySelector("#lb-close");
    var lbPrev = dialog.querySelector("#lb-prev");
    var lbNext = dialog.querySelector("#lb-next");
    var lbStage = dialog.querySelector(".lightbox-stage");
    var currentIdx = 0;
    var lastTrigger = null;

    function showLightbox(idx) {
      currentIdx = (idx + galleryImgs.length) % galleryImgs.length;
      var img = galleryImgs[currentIdx];
      lastTrigger = img;
      var card = img.closest(".screenshot-card");
      var strong = card ? card.querySelector("figcaption strong") : null;
      var cap = card ? card.querySelector("figcaption") : null;
      lbImg.src = img.getAttribute("src") || "";
      lbImg.alt = img.getAttribute("alt") || "";
      lbTitle.textContent = strong ? strong.textContent : "GeoSweep Screenshot";
      lbCaption.textContent = cap ? cap.textContent.replace(lbTitle.textContent, "").trim() : "";
      if (!dialog.open) dialog.showModal();
    }

    galleryImgs.forEach(function (img, idx) {
      img.setAttribute("tabindex", "0");
      img.setAttribute("role", "button");
      img.addEventListener("click", function () { showLightbox(idx); });
      img.addEventListener("keydown", function (e) {
        if (e.key === "Enter" || e.key === " ") {
          e.preventDefault();
          showLightbox(idx);
        }
      });
    });

    lbClose.addEventListener("click", function () { dialog.close(); });
    lbPrev.addEventListener("click", function () { showLightbox(currentIdx - 1); });
    lbNext.addEventListener("click", function () { showLightbox(currentIdx + 1); });
    dialog.addEventListener("close", function () {
      if (lastTrigger && typeof lastTrigger.focus === "function") {
        lastTrigger.focus();
      }
    });
    dialog.addEventListener("click", function (e) {
      if (e.target === dialog) dialog.close();
    });
    dialog.addEventListener("keydown", function (e) {
      if (e.key === "ArrowLeft") showLightbox(currentIdx - 1);
      else if (e.key === "ArrowRight") showLightbox(currentIdx + 1);
    });
    if (lbStage) {
      var touchStartX = 0;
      lbStage.addEventListener("touchstart", function (e) {
        if (e.changedTouches && e.changedTouches.length > 0) {
          touchStartX = e.changedTouches[0].clientX;
        }
      }, { passive: true });
      lbStage.addEventListener("touchend", function (e) {
        if (e.changedTouches && e.changedTouches.length > 0) {
          var dx = e.changedTouches[0].clientX - touchStartX;
          if (dx <= -48) showLightbox(currentIdx + 1);
          else if (dx >= 48) showLightbox(currentIdx - 1);
        }
      }, { passive: true });
    }
  }

  /* Interactive Public Feeds Directory Filter (catalog.html) */
  var filterBtns = Array.prototype.slice.call(document.querySelectorAll("[data-feed-filter]"));
  var feedCards = Array.prototype.slice.call(document.querySelectorAll("[data-feed-category]"));
  if (filterBtns.length > 0 && feedCards.length > 0) {
    filterBtns.forEach(function (btn) {
      btn.addEventListener("click", function () {
        var cat = btn.getAttribute("data-feed-filter");
        filterBtns.forEach(function (b) {
          var active = b === btn;
          b.classList.toggle("is-active", active);
          b.setAttribute("aria-pressed", String(active));
        });
        feedCards.forEach(function (card) {
          var cardCat = card.getAttribute("data-feed-category");
          card.hidden = !(cat === "all" || cardCat === cat);
        });
      });
    });
  }

  /* GSW-013: Interactive OGC / EDR Query Builder + PortableConfig Preview */
  var ogcBase = document.getElementById("ogc-builder-base");
  var ogcColl = document.getElementById("ogc-builder-collection");
  var ogcCoords = document.getElementById("ogc-builder-coords");
  var ogcQrBtn = document.getElementById("ogc-qr-btn");
  var ogcQrOut = document.getElementById("ogc-qr-output");
  function syncOgcBuilder() {
    if (!codeOutput || !ogcBase || !ogcColl || !ogcCoords) return;
    var base = (ogcBase.value || "https://your-ogc-server.example").trim().replace(/\/+$/, "");
    var coll = (ogcColl.value || "nexrad_n0q").trim() || "nexrad_n0q";
    var coords = (ogcCoords.value || "-75.5602 39.0707").trim() || "-75.5602 39.0707";
    ogcSnippets.both =
      "# OGC API - Tiles (WebMercatorQuad — tileMatrix / tileRow / tileCol)\n" +
      "GET " + base + "/collections/" + coll + "/tiles/WebMercatorQuad/{z}/{y}/{x}?datetime={isoTimestamp}\n\n" +
      "# OGC API - EDR Position Query (CRS84 — longitude first, f=json returning CoverageJSON)\n" +
      "GET " + base + "/collections/" + coll + "/position?coords=POINT(" + coords + ")&f=json";
    ogcSnippets.tiles =
      "# OGC API - Tiles (WebMercatorQuad — {z}/{y}/{x} order)\n" +
      "GET " + base + "/collections/" + coll + "/tiles/WebMercatorQuad/8/97/74?datetime={isoTimestamp}\n\n" +
      "# Collection Discovery\n" +
      "GET " + base + "/collections?f=json";
    ogcSnippets.edr =
      "# OGC API - EDR Position Query (CRS84 — POINT(lon lat), f=json)\n" +
      "GET " + base + "/collections/" + coll + "/position?coords=POINT(" + coords + ")&f=json\n\n" +
      "# Note: Requests f=json (never f=covjson) for CoverageJSON compatibility";
    var activeTab = document.querySelector(".ogc-tab[aria-selected='true']");
    var tabKey = activeTab ? activeTab.getAttribute("data-ogc-tab") : "both";
    codeOutput.textContent = ogcSnippets[tabKey] || ogcSnippets.both;
  }
  [ogcBase, ogcColl, ogcCoords].forEach(function (el) {
    if (el) el.addEventListener("input", syncOgcBuilder);
  });
  if (ogcQrBtn && ogcQrOut && ogcBase && ogcColl) {
    ogcQrBtn.addEventListener("click", function () {
      var base = (ogcBase.value || "https://your-ogc-server.example").trim().replace(/\/+$/, "");
      var coll = (ogcColl.value || "nexrad_n0q").trim() || "nexrad_n0q";
      var cfg = {
        schemaVersion: 1,
        endpoints: [{ name: "Custom OGC", url: base, collectionId: coll }],
        layerPresets: [{ name: "Custom OGC Layer", enabled: true, opacity: 0.75 }],
        unitPreference: "IMPERIAL"
      };
      ogcQrOut.hidden = false;
      ogcQrOut.textContent = JSON.stringify(cfg, null, 2);
      announceHud("Generated PortableConfig v1 JSON snippet.");
    });
  }

  /* GSW-015: Classic NEXRAD vs Colorblind (CUD) Comparator Toggle */
  var cudToggle = document.getElementById("cud-compare-toggle");
  var cudReadout = document.getElementById("cud-compare-readout");
  if (cudToggle && cudReadout) {
    cudToggle.addEventListener("click", function () {
      var isCud = cudToggle.getAttribute("aria-pressed") === "true";
      var next = !isCud;
      cudToggle.setAttribute("aria-pressed", String(next));
      cudToggle.textContent = next ? "Switch to Classic NEXRAD" : "Preview Colorblind (CUD) Mode";
      cudReadout.textContent = next
        ? "Active: Color Universal Design (Okabe-Ito sky-blue / yellow / orange / magenta) + solid/dashed/dotted range rings."
        : "Active: Classic NEXRAD reflectivity ramp (green / yellow / red / magenta) + concentric range rings.";
    });
  }

  /* GSW-047: Client-Side Redacted Log Inspector (support.html) */
  var scrubBtn = document.getElementById("scrub-log-btn");
  var scrubInput = document.getElementById("raw-log-input");
  var scrubStatus = document.getElementById("scrub-log-status");
  if (scrubBtn && scrubInput) {
    scrubBtn.addEventListener("click", function () {
      var cleaned = scrubInput.value
        .replace(/(Authorization\s*:\s*(?:Bearer|Basic)\s+)[^\s\r\n]+/gi, "$1[REDACTED]")
        .replace(/(X-API-Key\s*:\s*)[^\s\r\n]+/gi, "$1[REDACTED]")
        .replace(/([?&](?:api_?key|token|auth|key|secret)=)[^&\s\r\n]+/gi, "$1[REDACTED]");
      scrubInput.value = cleaned;
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(cleaned).then(function () {
          if (scrubStatus) scrubStatus.textContent = "Secrets scrubbed and clean log copied locally.";
        }).catch(function () {
          if (scrubStatus) scrubStatus.textContent = "Secrets scrubbed locally in text box.";
        });
      } else if (scrubStatus) {
        scrubStatus.textContent = "Secrets scrubbed locally in text box.";
      }
    });
  }

  /* GSW-014: Cmd+K Static Docs Quick Search */
  if (typeof HTMLDialogElement !== "undefined") {
    var docPrefix = window.location.pathname.indexOf("/docs/") !== -1 || window.location.pathname.indexOf("/open/") !== -1 ? "../docs/" : "./docs/";
    var docEntries = [
      { title: "Docs Overview", url: docPrefix + "index.html", tags: "overview architecture stack" },
      { title: "OGC Setup & Data Feeds", url: docPrefix + "ogc-setup.html", tags: "tiles zyx satcorps ed25519" },
      { title: "OGC API - EDR Telemetry", url: docPrefix + "edr-telemetry.html", tags: "edr crs84 point coveragejson noaa nws" },
      { title: "6-Hour Radar Playback", url: docPrefix + "radar-playback.html", tags: "playback nexrad iem n0q stale 10 min" },
      { title: "Android Auto & Offline Maps", url: docPrefix + "android-auto-and-offline.html", tags: "coolwalk car app weather quotas sideload" },
      { title: "Widget, Rings & HUD", url: docPrefix + "widget-and-hud.html", tags: "glance widget range rings cud ftue geojsonl" },
      { title: "Self-Hosting pygeoapi", url: docPrefix + "self-hosting.html", tags: "pygeoapi docker tailscale magicdns android 16" },
      { title: "Diagnostics & Safe Mode", url: docPrefix + "diagnostics-and-recovery.html", tags: "safe mode 3-strike backoff 429 503 diagnostics" },
      { title: "Portable Config & QR Auth", url: docPrefix + "portable-config.html", tags: "portableconfig qr camera keystore aes-gcm" },
      { title: "Science & Geodesic Accuracy", url: docPrefix + "science-and-accuracy.html", tags: "dbz satcorps antimeridian wgs84" }
    ];
    var searchDialog = null;
    function openDocsSearch() {
      if (!searchDialog) {
        searchDialog = document.createElement("dialog");
        searchDialog.className = "lightbox-dialog";
        searchDialog.setAttribute("aria-label", "Search GeoSweep documentation");
        searchDialog.innerHTML =
          '<div class="lightbox-header"><span class="lightbox-title">Search Documentation (Cmd/Ctrl + K)</span><button type="button" class="btn btn-secondary btn-sm" id="ds-close">Close</button></div>' +
          '<div style="padding:14px 16px;"><label for="ds-input" class="sr-only">Filter docs</label><input id="ds-input" type="search" placeholder="Search OGC, EDR, Safe Mode, STALE, Coolwalk..." style="width:100%;padding:10px;border-radius:8px;border:1px solid var(--border);background:var(--bg-hud-inner);color:var(--text-primary);" /><ul id="ds-results" style="list-style:none;padding:12px 0 0;margin:0;display:grid;gap:8px;"></ul></div>';
        document.body.appendChild(searchDialog);
        var dsClose = searchDialog.querySelector("#ds-close");
        var dsInput = searchDialog.querySelector("#ds-input");
        var dsResults = searchDialog.querySelector("#ds-results");
        function renderSearch(q) {
          var term = (q || "").toLowerCase().trim();
          dsResults.innerHTML = "";
          docEntries.filter(function (item) {
            return !term || item.title.toLowerCase().indexOf(term) !== -1 || item.tags.indexOf(term) !== -1;
          }).forEach(function (item) {
            var li = document.createElement("li");
            var a = document.createElement("a");
            a.href = item.url;
            a.textContent = item.title;
            a.style.display = "block";
            a.style.padding = "6px 8px";
            li.appendChild(a);
            dsResults.appendChild(li);
          });
        }
        dsInput.addEventListener("input", function () { renderSearch(dsInput.value); });
        dsClose.addEventListener("click", function () { searchDialog.close(); });
        searchDialog.addEventListener("click", function (e) { if (e.target === searchDialog) searchDialog.close(); });
        renderSearch("");
      }
      if (!searchDialog.open) {
        searchDialog.showModal();
        var inp = searchDialog.querySelector("#ds-input");
        if (inp) inp.focus();
      }
    }
    document.addEventListener("keydown", function (e) {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        openDocsSearch();
      }
    });
    var dsBtn = document.getElementById("docs-search-btn");
    if (dsBtn) dsBtn.addEventListener("click", openDocsSearch);
  }

  /* GSW-030: Offline-First Docs Service Worker Registration */
  if ("serviceWorker" in navigator) {
    var swPath = window.location.pathname.indexOf("/docs/") !== -1 || window.location.pathname.indexOf("/open/") !== -1 ? "../sw.js" : "./sw.js";
    window.addEventListener("load", function () {
      navigator.serviceWorker.register(swPath).catch(function () { /* non-blocking */ });
    });
  }
})();
