/* GeoSweep Static Site Interactions — Zero Dependencies, Zero innerHTML, Strict CSP */
(function () {
  "use strict";

  var SVG_NS = "http://www.w3.org/2000/svg";
  var root = document.documentElement;
  var reducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  /* Safe storage wrapper for private browsing / quota / disabled storage */
  var safeStorage = {
    get: function (key) {
      try { return window.localStorage.getItem(key); } catch (e) { return null; }
    },
    set: function (key, value) {
      try { window.localStorage.setItem(key, value); return true; } catch (e) { return false; }
    },
    remove: function (key) {
      try { window.localStorage.removeItem(key); return true; } catch (e) { return false; }
    }
  };

  /* Fetch JSON helper with AbortController timeout and explicit errors */
  async function fetchJson(url, opts) {
    var options = Object.assign({}, opts);
    var timeoutMs = typeof options.timeoutMs === "number" ? options.timeoutMs : 8000;
    delete options.timeoutMs;
    var controller = new AbortController();
    var timedOut = false;
    var externalSignal = options.signal;
    var onExternalAbort = null;
    if (externalSignal) {
      if (externalSignal.aborted) controller.abort(externalSignal.reason);
      else {
        onExternalAbort = function () { controller.abort(externalSignal.reason); };
        externalSignal.addEventListener("abort", onExternalAbort, { once: true });
      }
    }
    var timer = setTimeout(function () { timedOut = true; controller.abort(); }, timeoutMs);
    options.signal = controller.signal;
    try {
      var res = await fetch(url, options);
      if (!res.ok) throw new Error("HTTP " + res.status + " fetching " + url);
      return await res.json();
    } catch (err) {
      if (timedOut && err && err.name === "AbortError") {
        throw new Error("Request timed out after " + timeoutMs + " ms: " + url);
      }
      throw err;
    } finally {
      clearTimeout(timer);
      if (externalSignal && onExternalAbort) externalSignal.removeEventListener("abort", onExternalAbort);
    }
  }

  /* View Transition helper with reduced-motion and unsupported fallback */
  function runViewTransition(fn) {
    var prefersReduced = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (typeof document.startViewTransition === "function" && !prefersReduced) {
      return document.startViewTransition(fn);
    }
    fn();
    return null;
  }

  window.GeoSweepSite = {
    safeStorage: safeStorage,
    fetchJson: fetchJson,
    runViewTransition: runViewTransition
  };

  var themeMeta = document.querySelector('meta[name="theme-color"]');
  var themeToggle = document.getElementById("theme-toggle");
  var themeLabel = document.getElementById("theme-toggle-label");

  function createSvgIcon(kind) {
    var svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("width", "16");
    svg.setAttribute("height", "16");
    svg.setAttribute("viewBox", "0 0 16 16");
    svg.setAttribute("fill", "none");
    svg.setAttribute("aria-hidden", "true");
    if (kind === "check") {
      var p = document.createElementNS(SVG_NS, "path");
      p.setAttribute("d", "M3.5 8.5l3 3 6-6.5");
      p.setAttribute("stroke", "currentColor");
      p.setAttribute("stroke-width", "1.6");
      p.setAttribute("stroke-linecap", "round");
      p.setAttribute("stroke-linejoin", "round");
      svg.appendChild(p);
    } else {
      var r = document.createElementNS(SVG_NS, "rect");
      r.setAttribute("x", "5.5");
      r.setAttribute("y", "4.5");
      r.setAttribute("width", "8");
      r.setAttribute("height", "9.5");
      r.setAttribute("rx", "1.5");
      r.setAttribute("stroke", "currentColor");
      r.setAttribute("stroke-width", "1.4");
      var p2 = document.createElementNS(SVG_NS, "path");
      p2.setAttribute("d", "M10.5 4.5V3.5A1.5 1.5 0 0 0 9 2H4A1.5 1.5 0 0 0 2.5 3.5v7A1.5 1.5 0 0 0 4 12h1.5");
      p2.setAttribute("stroke", "currentColor");
      p2.setAttribute("stroke-width", "1.4");
      p2.setAttribute("stroke-linecap", "round");
      svg.appendChild(r);
      svg.appendChild(p2);
    }
    return svg;
  }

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
    var themeImgs = document.querySelectorAll("img[data-night-src][data-day-src]");
    themeImgs.forEach(function (img) {
      var nextSrc = isDay ? img.getAttribute("data-day-src") : img.getAttribute("data-night-src");
      var nextAlt = isDay ? img.getAttribute("data-day-alt") : img.getAttribute("data-night-alt");
      if (nextSrc) {
        var pic = img.parentElement;
        if (pic && pic.tagName === "PICTURE") {
          pic.querySelectorAll("source").forEach(function (srcEl) {
            var explicitSet = isDay ? srcEl.getAttribute("data-day-srcset") : srcEl.getAttribute("data-night-srcset");
            if (explicitSet) {
              srcEl.setAttribute("srcset", explicitSet);
              return;
            }
            var mime = (srcEl.getAttribute("type") || "").toLowerCase();
            if (mime === "image/avif" || /\.avif(\s|$)/i.test(srcEl.getAttribute("srcset") || "")) {
              srcEl.setAttribute("srcset", nextSrc.replace(/\.(png|jpe?g|webp)$/i, ".avif"));
            } else if (mime === "image/webp" || /\.webp(\s|$)/i.test(srcEl.getAttribute("srcset") || "")) {
              srcEl.setAttribute("srcset", nextSrc.replace(/\.(png|jpe?g)$/i, ".webp"));
            } else {
              srcEl.setAttribute("srcset", nextSrc);
            }
          });
        }
        if (img.getAttribute("src") !== nextSrc) {
          img.setAttribute("src", nextSrc);
        }
      }
      if (nextAlt) img.setAttribute("alt", nextAlt);
    });
    if (typeof window.CustomEvent === "function") {
      window.dispatchEvent(new CustomEvent("geosweep:theme-change", { detail: { theme: isDay ? "day" : "night" } }));
    }
  }

  var savedTheme = safeStorage.get("geosweep-theme");
  if (savedTheme === "day") applyTheme("day");

  if (themeToggle) {
    themeToggle.addEventListener("click", function () {
      var next = root.getAttribute("data-theme") === "day" ? "night" : "day";
      runViewTransition(function () { applyTheme(next); });
      safeStorage.set("geosweep-theme", next);
    });
  }

  /* Mobile Nav Drawer */
  var navMenuBtn = document.getElementById("nav-menu-toggle");
  var primaryNav = document.getElementById("primary-nav");
  var mainEl = document.querySelector("main");
  var footerEl = document.querySelector("footer");
  var mobileMq = window.matchMedia("(max-width: 880px)");
  function setDrawerBackgroundInert(isOpen) {
    [mainEl, footerEl].forEach(function (el) {
      if (!el) return;
      el.toggleAttribute("inert", isOpen);
    });
  }
  if (navMenuBtn && primaryNav) {
    function closeNav() {
      primaryNav.classList.remove("is-open");
      navMenuBtn.setAttribute("aria-expanded", "false");
      setDrawerBackgroundInert(false);
    }
    navMenuBtn.addEventListener("click", function () {
      var open = primaryNav.classList.toggle("is-open");
      navMenuBtn.setAttribute("aria-expanded", String(open));
      setDrawerBackgroundInert(open);
      if (open) {
        var firstLink = primaryNav.querySelector("a");
        if (firstLink) firstLink.focus();
      }
    });
    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape" && primaryNav.classList.contains("is-open")) {
        closeNav();
        navMenuBtn.focus();
      }
    });
    document.addEventListener("click", function (e) {
      if (primaryNav.classList.contains("is-open") && !primaryNav.contains(e.target) && !navMenuBtn.contains(e.target)) {
        closeNav();
      }
    });
    primaryNav.querySelectorAll("a").forEach(function (link) { link.addEventListener("click", closeNav); });
    var onMobileNavBp = function (ev) {
      if (!ev.matches && primaryNav.classList.contains("is-open")) closeNav();
    };
    if (mobileMq.addEventListener) mobileMq.addEventListener("change", onMobileNavBp);
    else if (mobileMq.addListener) mobileMq.addListener(onMobileNavBp);
  }

  /* Collapsible Docs Sidebar */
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
      if (mobileMq.matches) {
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
    if (mobileMq.addEventListener) mobileMq.addEventListener("change", syncDocNavForViewport);
    else if (mobileMq.addListener) mobileMq.addListener(syncDocNavForViewport);
  }

  /* Mobile Back-to-Top Button (pure DOM, zero innerHTML) */
  var topBtn = document.createElement("button");
  topBtn.type = "button";
  topBtn.className = "mobile-top-btn";
  topBtn.setAttribute("aria-label", "Scroll back to top");
  var topArrow = document.createElement("span");
  topArrow.setAttribute("aria-hidden", "true");
  topArrow.textContent = "\u2191";
  var topText = document.createElement("span");
  topText.textContent = "Top";
  topBtn.appendChild(topArrow);
  topBtn.appendChild(topText);
  document.body.appendChild(topBtn);
  topBtn.addEventListener("click", function () {
    window.scrollTo({ top: 0, behavior: reducedMotion ? "auto" : "smooth" });
  });
  var lastTopVisible = false;
  window.addEventListener("scroll", function () {
    var shouldShow = window.scrollY > 420;
    if (shouldShow !== lastTopVisible) {
      lastTopVisible = shouldShow;
      topBtn.classList.toggle("is-visible", shouldShow);
    }
  }, { passive: true });

  /* 3-Surface HUD Switcher */
  var surfaceData = {
    phone: { chip: "Phone \u2022 Portrait & Landscape", meta: "MapLibre Native 13.8.1", rings: "Rings: 1 / 2.5 / 5 mi", coords: "39.0707\u00B0 N, 75.5602\u00B0 W", transport: "5G \u2022 Cached" },
    auto: { chip: "Android Auto \u2022 Coolwalk", meta: "Car App Library 1.7.0 \u2022 Day/Night", rings: "Rings: 1 / 2.5 / 5 mi", coords: "Coexists w/ Maps & Waze", transport: "Play / Sideload Gating" },
    widget: { chip: "Glance Widget \u2022 Responsive", meta: "110\u00D7110 to 250\u00D7220 dp", rings: "Status Pill: Live / Paused", coords: "GPS Follow / Pinned", transport: "Low Power" }
  };
  var surfaceTabs = document.querySelectorAll(".surface-tab");
  var hudCard = document.querySelector(".hud-card");
  var hudViewport = document.querySelector(".hud-viewport");
  var hudChip = document.getElementById("hud-surface-chip");
  var hudMeta = document.getElementById("hud-surface-meta");
  var hudRings = document.getElementById("hud-readout-rings");
  var hudCoords = document.getElementById("hud-readout-coords");
  var hudTransport = document.getElementById("hud-readout-transport");
  var hudSrAnnouncer = document.getElementById("hud-sr-announcer");
  var activeSurfaceKey = "phone";

  function announceHud(msg) { if (hudSrAnnouncer && msg) hudSrAnnouncer.textContent = msg; }
  function currentRingsLabelForSurface(key) {
    if (key === "widget") return surfaceData.widget.rings;
    return root.getAttribute("data-unit") === "metric" ? "Rings: 1.6 / 4.0 / 8.0 km" : "Rings: 1 / 2.5 / 5 mi";
  }
  function selectSurface(key) {
    var d = surfaceData[key];
    if (!d) return;
    activeSurfaceKey = key;
    surfaceTabs.forEach(function (tab) {
      var active = tab.getAttribute("data-surface") === key;
      tab.setAttribute("aria-selected", String(active));
      tab.setAttribute("tabindex", active ? "0" : "-1");
    });
    if (hudCard) hudCard.setAttribute("data-active-surface", key);
    if (hudViewport) hudViewport.setAttribute("data-active-surface", key);
    if (hudChip) hudChip.textContent = d.chip;
    if (hudMeta) hudMeta.textContent = d.meta;
    if (hudRings) hudRings.textContent = currentRingsLabelForSurface(key);
    if (hudCoords) hudCoords.textContent = d.coords;
    if (hudTransport) hudTransport.textContent = d.transport;
    announceHud("Preview switched to " + d.chip + ". " + d.meta);
  }
  window.addEventListener("geosweep:unit-change", function () {
    if (hudRings) hudRings.textContent = currentRingsLabelForSurface(activeSurfaceKey);
  });
  surfaceTabs.forEach(function (tab, idx) {
    tab.addEventListener("click", function () { selectSurface(tab.getAttribute("data-surface")); });
    tab.addEventListener("keydown", function (e) {
      var nextIdx = null;
      if (e.key === "ArrowRight") nextIdx = (idx + 1) % surfaceTabs.length;
      else if (e.key === "ArrowLeft") nextIdx = (idx - 1 + surfaceTabs.length) % surfaceTabs.length;
      else if (e.key === "Home") nextIdx = 0;
      else if (e.key === "End") nextIdx = surfaceTabs.length - 1;
      if (nextIdx !== null) { e.preventDefault(); surfaceTabs[nextIdx].focus(); selectSurface(surfaceTabs[nextIdx].getAttribute("data-surface")); }
    });
  });

  /* 6-Hour Radar Timeline Scrubber */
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
      if (minsAgo === 0) frameReadout.textContent = "NOW \u2022 FRAME 72/72";
      else {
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
      sweepGroup.setAttribute("transform", "rotate(" + ((frame * 5) % 360) + " 256 256)");
    }
  }
  function stopPlayback() {
    playing = false;
    if (timer) { clearInterval(timer); timer = null; }
    if (playBtn) { playBtn.textContent = "Play"; playBtn.setAttribute("aria-pressed", "false"); }
  }
  function startPlayback() {
    if (!slider) return;
    playing = true;
    if (playBtn) { playBtn.textContent = "Pause"; playBtn.setAttribute("aria-pressed", "true"); }
    if (timer) clearInterval(timer);
    timer = setInterval(function () {
      var next = parseInt(slider.value, 10) + 1;
      if (next > 72) next = 0;
      slider.value = String(next);
      renderFrame(next);
    }, Math.round(480 / speeds[speedIdx]));
  }
  if (slider) {
    renderFrame(slider.value);
    slider.addEventListener("input", function () { renderFrame(slider.value); if (frameReadout) announceHud(frameReadout.textContent); });
  }
  if (playBtn) playBtn.addEventListener("click", function () { if (playing) stopPlayback(); else startPlayback(); });
  if (speedBtn) speedBtn.addEventListener("click", function () {
    speedIdx = (speedIdx + 1) % speeds.length;
    var label = speeds[speedIdx] + "x";
    speedBtn.textContent = label;
    speedBtn.setAttribute("aria-label", "Playback speed: " + label);
    if (playing) startPlayback();
  });
  document.addEventListener("visibilitychange", function () { if (document.hidden && playing) stopPlayback(); });

  /* OGC Copy Helpers (pure DOM, zero innerHTML) */
  var ogcTabs = document.querySelectorAll(".ogc-tab[data-ogc-tab]");
  var codeOutput = document.getElementById("ogc-code-output");
  var copyBtn = document.getElementById("ogc-copy-btn");
  var copyBtnDesktop = document.getElementById("ogc-copy-btn-desktop");
  var copyFeedback = document.getElementById("ogc-copy-feedback");
  var ogcSnippets = {
    both: "# OGC API - Tiles (WebMercatorQuad — tileMatrix / tileRow / tileCol)\nGET https://your-ogc-server.example/collections/nexrad_n0q/tiles/WebMercatorQuad/{z}/{y}/{x}?datetime={isoTimestamp}\n\n# OGC API - EDR Position Query (CRS84 — longitude first, f=json returning CoverageJSON)\nGET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602%2039.0707)&f=json",
    tiles: "# OGC API - Tiles (WebMercatorQuad — {z}/{y}/{x} order)\nGET https://your-ogc-server.example/collections/nexrad_n0q/tiles/WebMercatorQuad/8/97/74?datetime={isoTimestamp}\n\n# Collection Discovery\nGET https://your-ogc-server.example/collections?f=json",
    edr: "# OGC API - EDR Position Query (CRS84 — POINT(lon lat), f=json)\nGET https://your-ogc-server.example/collections/surface_obs/position?coords=POINT(-75.5602%2039.0707)&f=json\n\n# Expected Response: CoverageJSON surface observation payload"
  };

  function copyTextToClipboard(text, onSuccess, onFail) {
    if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(text).then(onSuccess, onFail);
    else onFail();
  }
  function setCopyFeedback(msg) {
    if (!copyFeedback) return;
    copyFeedback.textContent = msg;
    setTimeout(function () { if (copyFeedback.textContent === msg) copyFeedback.textContent = ""; }, 2200);
  }
  function setOgcCopyButtonContent(btn, kind, labelText) {
    var lbl = document.createElement("span");
    lbl.textContent = labelText;
    btn.replaceChildren(createSvgIcon(kind), lbl);
  }
  function bindOgcCopyButton(btn) {
    if (!btn || !codeOutput) return;
    var revertTimer = null;
    btn.addEventListener("click", function () {
      copyTextToClipboard(codeOutput.textContent, function () {
        setOgcCopyButtonContent(btn, "check", "Copied");
        btn.classList.add("is-copied");
        btn.setAttribute("aria-label", "Copied to clipboard");
        setCopyFeedback("Copied to clipboard");
        if (revertTimer) clearTimeout(revertTimer);
        revertTimer = setTimeout(function () {
          setOgcCopyButtonContent(btn, "copy", "Copy");
          btn.classList.remove("is-copied");
          btn.setAttribute("aria-label", "Copy snippet");
          revertTimer = null;
        }, 1800);
      }, function () { setCopyFeedback("Copy unavailable"); });
    });
  }
  bindOgcCopyButton(copyBtn);
  bindOgcCopyButton(copyBtnDesktop);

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
    tab.addEventListener("click", function () { selectOgcTab(tab.getAttribute("data-ogc-tab")); });
    tab.addEventListener("keydown", function (e) {
      var nextIdx = null;
      if (e.key === "ArrowRight") nextIdx = (idx + 1) % ogcTabs.length;
      else if (e.key === "ArrowLeft") nextIdx = (idx - 1 + ogcTabs.length) % ogcTabs.length;
      else if (e.key === "Home") nextIdx = 0;
      else if (e.key === "End") nextIdx = ogcTabs.length - 1;
      if (nextIdx !== null) { e.preventDefault(); ogcTabs[nextIdx].focus(); selectOgcTab(ogcTabs[nextIdx].getAttribute("data-ogc-tab")); }
    });
  });

  /* Copy Buttons on Standalone Pre Blocks */
  document.querySelectorAll("pre.code-panel, .doc-article pre").forEach(function (pre) {
    if (pre.id === "ogc-code-output") return;
    if (pre.parentElement && pre.parentElement.classList.contains("code-block-wrap")) return;
    pre.classList.add("has-copy-btn");
    if (!pre.hasAttribute("tabindex")) pre.setAttribute("tabindex", "0");
    var wrap = document.createElement("div");
    wrap.className = "code-block-wrap";
    if (pre.hidden) wrap.hidden = true;
    pre.parentNode.insertBefore(wrap, pre);
    wrap.appendChild(pre);
    var btn = document.createElement("button");
    btn.type = "button";
    btn.className = "code-copy-btn";
    btn.textContent = "Copy";
    btn.setAttribute("aria-label", "Copy code block to clipboard");
    var preTimer = null;
    function flashCopyLabel(label) {
      btn.textContent = label;
      if (preTimer) clearTimeout(preTimer);
      preTimer = setTimeout(function () { btn.textContent = "Copy"; preTimer = null; }, 1800);
    }
    btn.addEventListener("click", function () {
      copyTextToClipboard(pre.textContent, function () { flashCopyLabel("Copied"); }, function () { flashCopyLabel("Failed"); });
    });
    wrap.appendChild(btn);
  });

  /* Accessible Screenshot Lightbox (pure DOM, zero innerHTML) */
  var galleryImgs = document.querySelectorAll(".screenshot-card img");
  if (galleryImgs.length > 0 && typeof HTMLDialogElement !== "undefined") {
    var dialog = document.createElement("dialog");
    dialog.className = "lightbox-dialog";
    dialog.setAttribute("aria-label", "Screenshot preview");
    var lbHeader = document.createElement("div");
    lbHeader.className = "lightbox-header";
    var lbTitle = document.createElement("span");
    lbTitle.className = "lightbox-title";
    var lbClose = document.createElement("button");
    lbClose.type = "button";
    lbClose.className = "btn btn-secondary btn-sm";
    lbClose.setAttribute("aria-label", "Close screenshot preview");
    lbClose.textContent = "Close";
    lbHeader.appendChild(lbTitle);
    lbHeader.appendChild(lbClose);
    var lbStage = document.createElement("div");
    lbStage.className = "lightbox-stage";
    var lbImg = document.createElement("img");
    lbImg.alt = "";
    lbStage.appendChild(lbImg);
    var lbFooter = document.createElement("div");
    lbFooter.className = "lightbox-footer";
    var lbCaption = document.createElement("span");
    var lbNav = document.createElement("div");
    lbNav.className = "lightbox-nav";
    var lbPrev = document.createElement("button");
    lbPrev.type = "button";
    lbPrev.className = "btn btn-secondary btn-sm";
    lbPrev.textContent = "Previous";
    var lbNext = document.createElement("button");
    lbNext.type = "button";
    lbNext.className = "btn btn-secondary btn-sm";
    lbNext.textContent = "Next";
    lbNav.appendChild(lbPrev);
    lbNav.appendChild(lbNext);
    lbFooter.appendChild(lbCaption);
    lbFooter.appendChild(lbNav);
    dialog.appendChild(lbHeader);
    dialog.appendChild(lbStage);
    dialog.appendChild(lbFooter);
    document.body.appendChild(dialog);

    var currentIdx = 0;
    var lastTrigger = null;
    var lbReqId = 0;
    function showLightbox(idx) {
      currentIdx = (idx + galleryImgs.length) % galleryImgs.length;
      var img = galleryImgs[currentIdx];
      if (!dialog.open) lastTrigger = img;
      var card = img.closest(".screenshot-card");
      var strong = card ? card.querySelector("figcaption strong") : null;
      var cap = card ? card.querySelector("figcaption") : null;
      var nextSrc = img.currentSrc || img.getAttribute("src") || "";
      var nextAlt = img.getAttribute("alt") || "";
      var nextTitle = strong ? strong.textContent : "GeoSweep Screenshot";
      var nextCaption = cap ? cap.textContent.replace(nextTitle, "").trim() : "";
      var req = ++lbReqId;

      lbImg.classList.add("is-loading");
      lbImg.removeAttribute("src");
      lbTitle.textContent = nextTitle;
      lbCaption.textContent = nextCaption;
      if (!dialog.open) dialog.showModal();

      var preload = new Image();
      function commitFrame() {
        if (req !== lbReqId) return;
        lbImg.src = nextSrc;
        lbImg.alt = nextAlt;
        lbTitle.textContent = nextTitle;
        lbCaption.textContent = nextCaption;
        lbImg.classList.remove("is-loading");
      }
      preload.onload = commitFrame;
      preload.onerror = commitFrame;
      preload.src = nextSrc;
    }
    galleryImgs.forEach(function (img, idx) {
      img.setAttribute("tabindex", "0");
      img.setAttribute("role", "button");
      img.addEventListener("click", function () { lastTrigger = img; showLightbox(idx); });
      img.addEventListener("keydown", function (e) { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); lastTrigger = img; showLightbox(idx); } });
    });
    lbClose.addEventListener("click", function () { dialog.close(); });
    lbPrev.addEventListener("click", function () { showLightbox(currentIdx - 1); });
    lbNext.addEventListener("click", function () { showLightbox(currentIdx + 1); });
    dialog.addEventListener("close", function () { if (lastTrigger && typeof lastTrigger.focus === "function") lastTrigger.focus(); });
    dialog.addEventListener("click", function (e) { if (e.target === dialog) dialog.close(); });
    dialog.addEventListener("keydown", function (e) {
      if (e.key === "ArrowLeft") {
        e.preventDefault();
        showLightbox(currentIdx - 1);
      } else if (e.key === "ArrowRight") {
        e.preventDefault();
        showLightbox(currentIdx + 1);
      }
    });
    window.addEventListener("geosweep:theme-change", function () {
      if (dialog.open) showLightbox(currentIdx);
    });
  }

  /* Feeds Directory Filter */
  var filterBtns = document.querySelectorAll("[data-feed-filter]");
  var feedCards = document.querySelectorAll("[data-feed-category]");
  if (filterBtns.length > 0 && feedCards.length > 0) {
    filterBtns.forEach(function (btn) {
      btn.addEventListener("click", function () {
        var cat = btn.getAttribute("data-feed-filter");
        filterBtns.forEach(function (b) { var active = b === btn; b.classList.toggle("is-active", active); b.setAttribute("aria-pressed", String(active)); });
        feedCards.forEach(function (card) { card.hidden = !(cat === "all" || card.getAttribute("data-feed-category") === cat); });
      });
    });
  }

  /* OGC Query Builder */
  var ogcBase = document.getElementById("ogc-builder-base");
  var ogcColl = document.getElementById("ogc-builder-collection");
  var ogcCoords = document.getElementById("ogc-builder-coords");
  var ogcQrBtn = document.getElementById("ogc-qr-btn");
  var ogcQrOut = document.getElementById("ogc-qr-output");
  function parseSafeOgcUrl(raw) {
    var candidate = (raw || "").trim().replace(/\/+$/, "");
    if (!candidate) return { ok: true, value: "https://your-ogc-server.example", defaulted: true };
    try {
      var parsed = new URL(candidate);
      if (parsed.protocol !== "https:") return { ok: false, error: "URL must use https://." };
      if (parsed.username || parsed.password) return { ok: false, error: "URL must not include embedded credentials (user:pass@)." };
      return { ok: true, value: parsed.origin + parsed.pathname.replace(/\/+$/, ""), defaulted: false };
    } catch (e) {
      return { ok: false, error: "Enter a valid https:// server URL." };
    }
  }
  function parseSafeCoords(raw) {
    var text = (raw || "").trim();
    if (!text) return { ok: true, value: "-75.5602 39.0707" };
    var parts = text.split(/\s+/);
    if (parts.length !== 2) return { ok: false, error: "Enter 'lon lat' (e.g. -75.5602 39.0707)." };
    var lon = Number(parts[0]);
    var lat = Number(parts[1]);
    if (!isFinite(lon) || !isFinite(lat) || lon < -180 || lon > 180 || lat < -90 || lat > 90) {
      return { ok: false, error: "Longitude must be -180..180 and latitude -90..90." };
    }
    return { ok: true, value: lon + " " + lat };
  }
  function syncOgcBuilder() {
    if (!codeOutput || !ogcBase || !ogcColl || !ogcCoords) return;
    var urlRes = parseSafeOgcUrl(ogcBase.value);
    var coordRes = parseSafeCoords(ogcCoords.value);
    ogcBase.setAttribute("aria-invalid", String(!urlRes.ok));
    ogcCoords.setAttribute("aria-invalid", String(!coordRes.ok));
    var base = urlRes.ok ? urlRes.value : "https://your-ogc-server.example";
    var rawColl = (ogcColl.value || "nexrad_n0q").trim() || "nexrad_n0q";
    var coll = encodeURIComponent(rawColl);
    var coords = coordRes.ok ? coordRes.value : "-75.5602 39.0707";
    // Display readable WKT and literal tile placeholders in these copyable examples.
    var collectionUrl = base + "/collections/" + coll;
    var tilesUrl = collectionUrl + "/tiles/WebMercatorQuad/";
    var positionUrl = collectionUrl + "/position?coords=POINT(" + encodeURIComponent(coords).replace(/%20/g, " ") + ")&f=json";
    ogcSnippets.both = "# OGC API - Tiles (WebMercatorQuad \u2014 tileMatrix / tileRow / tileCol)\nGET " + tilesUrl + "{z}/{y}/{x}?datetime={isoTimestamp}\n\n# OGC API - EDR Position Query (CRS84 \u2014 longitude first, f=json returning CoverageJSON)\nGET " + positionUrl;
    ogcSnippets.tiles = "# OGC API - Tiles (WebMercatorQuad \u2014 {z}/{y}/{x} order)\nGET " + tilesUrl + "8/97/74?datetime={isoTimestamp}\n\n# Collection Discovery\nGET " + base + "/collections?f=json";
    ogcSnippets.edr = "# OGC API - EDR Position Query (CRS84 \u2014 POINT(lon lat), f=json)\nGET " + positionUrl;
    var activeTab = document.querySelector(".ogc-tab[aria-selected='true']");
    codeOutput.textContent = ogcSnippets[activeTab ? activeTab.getAttribute("data-ogc-tab") : "both"] || ogcSnippets.both;
  }
  var ogcForm = document.getElementById("ogc-builder-form");
  if (ogcForm) ogcForm.addEventListener("submit", function (e) { e.preventDefault(); });
  function parseSafeCollectionId(raw) {
    var val = (raw || "").trim() || "nexrad_n0q";
    if (val.length > 128) return { ok: false, error: "Collection ID must be 128 characters or fewer." };
    return { ok: true, value: val };
  }
  [ogcBase, ogcColl, ogcCoords].forEach(function (el) { if (el) el.addEventListener("input", syncOgcBuilder); });
  if (ogcQrBtn && ogcQrOut && ogcBase && ogcColl) {
    ogcQrBtn.addEventListener("click", function () {
      var urlRes = parseSafeOgcUrl(ogcBase.value);
      var collRes = parseSafeCollectionId(ogcColl.value);
      var coordRes = ogcCoords ? parseSafeCoords(ogcCoords.value) : { ok: true, value: "-75.5602 39.0707" };
      ogcBase.setAttribute("aria-invalid", String(!urlRes.ok));
      ogcColl.setAttribute("aria-invalid", String(!collRes.ok));
      if (ogcCoords) ogcCoords.setAttribute("aria-invalid", String(!coordRes.ok));
      ogcQrOut.hidden = false;
      if (ogcQrOut.parentElement && ogcQrOut.parentElement.classList.contains("code-block-wrap")) {
        ogcQrOut.parentElement.hidden = false;
      }
      if (!urlRes.ok || !collRes.ok || !coordRes.ok) {
        ogcQrOut.textContent = "// Fix invalid input: " + (!urlRes.ok ? urlRes.error : (!collRes.ok ? collRes.error : coordRes.error));
        announceHud("Cannot generate PortableConfig JSON: invalid input.");
        return;
      }
      var coll = collRes.value;
      var activeUnit = (document.documentElement.getAttribute("data-unit") || "imperial").toUpperCase();
      ogcQrOut.textContent = JSON.stringify({
        schemaVersion: 1,
        endpoints: [{ name: "Custom OGC", url: urlRes.value, collectionId: coll }],
        layerPresets: [{ name: "Custom OGC Layer", enabled: true, opacity: 0.75 }],
        unitPreference: activeUnit === "METRIC" ? "METRIC" : "IMPERIAL"
      }, null, 2);
      announceHud("Generated PortableConfig v1 JSON snippet.");
    });
  }

  /* Classic NEXRAD vs CUD Toggle */
  var cudToggle = document.getElementById("cud-compare-toggle");
  var cudReadout = document.getElementById("cud-compare-readout");
  var cudSwatchPreview = document.getElementById("cud-swatch-preview");
  if (cudToggle && cudReadout) {
    cudToggle.addEventListener("click", function () {
      var next = cudToggle.getAttribute("aria-pressed") !== "true";
      cudToggle.setAttribute("aria-pressed", String(next));
      cudToggle.textContent = next ? "Switch to Classic NEXRAD" : "Preview Colorblind (CUD) Mode";
      if (cudSwatchPreview) cudSwatchPreview.setAttribute("data-active-palette", next ? "cud" : "classic");
      cudReadout.textContent = next
        ? "Active: Color Universal Design (Okabe-Ito sky-blue, ocean-blue, yellow, orange, reddish-purple, and crimson) + solid, dashed, and dotted range rings."
        : "Active: Classic 6-band NEXRAD reflectivity ramp (light green, radar green, yellow, orange, red, and crimson) + concentric range rings.";
    });
  }

  /* Redacted Log Scrubber (support.html) */
  var scrubBtn = document.getElementById("scrub-log-btn");
  var scrubInput = document.getElementById("raw-log-input");
  var scrubStatus = document.getElementById("scrub-log-status");
  if (scrubBtn && scrubInput) {
    scrubBtn.addEventListener("click", function () {
      var raw = scrubInput.value;
      if (!raw || !raw.trim()) {
        if (scrubStatus) scrubStatus.textContent = "Paste a diagnostic log before scrubbing.";
        scrubInput.focus();
        return;
      }
      var keepLoopback = function (m) { return (m === "127.0.0.1" || m === "::1" || m === "[::1]") ? m : "[REDACTED_IP]"; };
      var cleaned = raw
        .replace(/((?:Proxy-)?Authorization\s*:\s*(?:Bearer|Basic|Token|Digest|ApiKey)\s+)[^\r\n]+/gi, "$1[REDACTED]")
        .replace(/((?:X-API-Key|X-Auth-Token|Api-Key|Ocp-Apim-Subscription-Key|X-Access-Token|X-Token|Cookie|Set-Cookie)\s*:\s*)[^\r\n]+/gi, "$1[REDACTED]")
        .replace(/((?:[?&]|\b)(?:api[-_]?key|key|access_token|refresh_token|id_token|client_secret|token|auth|authorization|password|passwd|sig|signature|secret|credential)\s*=\s*)[^&\s\r\n"']+/gi, "$1[REDACTED]")
        .replace(/("(?:(?:proxy-)?authorization|x-api-key|x-auth-token|x-access-token|api[-_]?key|key|access_token|refresh_token|id_token|client_secret|token|password|passwd|secret|credential|cookie|set-cookie)"\s*:\s*")[^"]*/gi, "$1[REDACTED]")
        .replace(/\beyJ[\w-]{5,}\.[\w-]{5,}\.[\w-]*/g, "[REDACTED_JWT]")
        .replace(/(https?:\/\/)([^@\s/]+@)/gi, "$1[REDACTED]@")
        .replace(/\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b/gi, "[REDACTED_EMAIL]")
        .replace(/\b(?:\d{1,3}\.){3}\d{1,3}\b/g, keepLoopback)
        .replace(/POINT(?:\s|%20)*(?:\(|%28)(?:\s|%20)*[+-]?\d+(?:\.\d+)?(?:\s|%20|\+)+[+-]?\d+(?:\.\d+)?(?:\s|%20)*(?:\)|%29)/gi, "POINT([REDACTED])")
        .replace(/("coordinates"\s*:\s*)\[[\s\d.,+\-eE[\]]*\]/gi, "$1[REDACTED_GPS]")
        .replace(/("(?:lat(?:itude)?|lon(?:gitude)?|lng)"\s*:\s*)[+-]?\d+(?:\.\d+)?/gi, "$1\"[REDACTED_GPS]\"")
        .replace(/[+-]?\d{1,3}(?:\.\d+)?\s*°\s*[NS]\s*,?\s*[+-]?\d{1,3}(?:\.\d+)?\s*°\s*[EW]/gi, "[REDACTED_GPS]")
        .replace(/(\b(?:lat|lon|lng|gps|coords?)\s*[:=]\s*)-?\d{1,3}\.\d+\s*,\s*-?\d{1,3}\.\d+/gi, "$1[REDACTED_GPS]")
        .replace(/\b(?:lat(?:itude)?|lon(?:gitude)?|lng)\s*[:=]\s*[+-]?\d+(?:\.\d+)?/gi, "[REDACTED_GPS]")
        .replace(/(\/points\/)[+-]?\d+(?:\.\d+)?(?:,|%2c)[+-]?\d+(?:\.\d+)?/gi, "$1[REDACTED_GPS]")
        .replace(/([?&](?:coords?|latitude|longitude|lat|lon|lng)=)[^&\s]+/gi, "$1[REDACTED_GPS]")
        .replace(/\[[0-9a-f:.]*:[0-9a-f:.]*(?:%[\w.-]+)?\]/gi, keepLoopback)
        .replace(/(?<![\w:.])(?:(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}|(?:[0-9a-f]{1,4}:){1,7}:(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?|::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?)(?![\w:])/gi, keepLoopback);
      scrubInput.value = cleaned;
      var scrubCta = document.getElementById("scrub-issue-cta");
      if (scrubCta) scrubCta.hidden = false;
      copyTextToClipboard(cleaned, function () {
        if (scrubStatus) scrubStatus.textContent = "Secrets, IPs, emails, and GPS coordinates scrubbed and copied locally.";
      }, function () {
        if (scrubStatus) scrubStatus.textContent = "Secrets, IPs, emails, and GPS coordinates scrubbed locally in text box.";
      });
    });
  }

  /* Cmd+K Docs Quick Search (pure DOM, zero innerHTML, zero inline styles) */
  if (typeof HTMLDialogElement !== "undefined") {
    var docPrefix = "/docs/";
    var docEntries = [
      { title: "Docs Overview", url: docPrefix, tags: "overview architecture stack" },
      { title: "OGC Setup & Data Feeds", url: docPrefix + "ogc-setup.html", tags: "tiles zyx ed25519" },
      { title: "OGC API - EDR Telemetry", url: docPrefix + "edr-telemetry.html", tags: "edr crs84 point coveragejson noaa nws" },
      { title: "6-Hour Radar Playback", url: docPrefix + "radar-playback.html", tags: "playback nexrad iem n0q stale 10 min" },
      { title: "Android Auto & Offline Maps", url: docPrefix + "android-auto-and-offline.html", tags: "coolwalk car app weather quotas sideload" },
      { title: "Widget, Rings & HUD", url: docPrefix + "widget-and-hud.html", tags: "glance widget range rings cud ftue geojsonl" },
      { title: "Self-Hosting pygeoapi", url: docPrefix + "self-hosting.html", tags: "pygeoapi docker tailscale magicdns android 16" },
      { title: "Diagnostics & Safe Mode", url: docPrefix + "diagnostics-and-recovery.html", tags: "safe mode 3-strike backoff 429 503 diagnostics" },
      { title: "Portable Config & QR Auth", url: docPrefix + "portable-config.html", tags: "portableconfig qr camera keystore aes-gcm" },
      { title: "Science & Geodesic Accuracy", url: docPrefix + "science-and-accuracy.html", tags: "dbz antimeridian wgs84" },
      { title: "Features & Capability Matrix", url: "/features.html", tags: "features roadmap matrix" },
      { title: "Public Data Feeds Catalog", url: "/catalog.html", tags: "feeds catalog nexrad goes geomet" },
      { title: "Compare GeoSweep", url: "/compare.html", tags: "compare alternatives privacy" },
      { title: "Install & Verify APK", url: "/beta.html", tags: "install sideload sha256 apksigner" },
      { title: "Live Feed Status", url: "/status.html", tags: "status probe uptime cors" },
      { title: "Changelog", url: "/changelog.html", tags: "changelog release history" },
      { title: "Support & Log Scrubber", url: "/support.html", tags: "support scrubber diagnostics help" },
      { title: "Security Architecture", url: "/security.html", tags: "security keystore ed25519 disclosure" },
      { title: "Privacy Policy", url: "/privacy.html", tags: "privacy zero cookies" },
      { title: "Terms & Driving Safety", url: "/terms.html", tags: "terms safety license" },
      { title: "Open-Source & Data Notices", url: "/notices.html", tags: "notices licenses attribution" }
    ];
    var searchDialog = null;
    function openDocsSearch() {
      if (!searchDialog) {
        searchDialog = document.createElement("dialog");
        searchDialog.className = "lightbox-dialog docs-search-dialog";
        searchDialog.setAttribute("aria-label", "Search GeoSweep documentation");
        var hdr = document.createElement("div");
        hdr.className = "lightbox-header";
        var ttl = document.createElement("span");
        ttl.className = "lightbox-title";
        ttl.textContent = "Search Documentation (Cmd/Ctrl + K)";
        var dsClose = document.createElement("button");
        dsClose.type = "button";
        dsClose.className = "btn btn-secondary btn-sm";
        dsClose.textContent = "Close";
        hdr.appendChild(ttl);
        hdr.appendChild(dsClose);
        var body = document.createElement("div");
        body.className = "docs-search-body";
        var lbl = document.createElement("label");
        lbl.setAttribute("for", "ds-input");
        lbl.className = "sr-only";
        lbl.textContent = "Filter docs";
        var dsInput = document.createElement("input");
        dsInput.id = "ds-input";
        dsInput.type = "search";
        dsInput.className = "docs-search-input";
        dsInput.placeholder = "Search OGC, EDR, Safe Mode, STALE, Coolwalk...";
        var dsResults = document.createElement("ul");
        dsResults.className = "docs-search-results";
        body.appendChild(lbl);
        body.appendChild(dsInput);
        body.appendChild(dsResults);
        searchDialog.appendChild(hdr);
        searchDialog.appendChild(body);
        document.body.appendChild(searchDialog);

        function renderSearch(q) {
          var term = (q || "").toLowerCase().trim();
          var nodes = [];
          docEntries.filter(function (item) {
            return !term || item.title.toLowerCase().includes(term) || item.tags.includes(term);
          }).forEach(function (item) {
            var li = document.createElement("li");
            var a = document.createElement("a");
            a.href = item.url;
            a.className = "docs-search-link";
            a.textContent = item.title;
            li.appendChild(a);
            nodes.push(li);
          });
          dsResults.replaceChildren.apply(dsResults, nodes);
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
    document.addEventListener("keydown", function (e) { if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") { e.preventDefault(); openDocsSearch(); } });
    var dsBtn = document.getElementById("docs-search-btn");
    if (dsBtn) dsBtn.addEventListener("click", openDocsSearch);
  }

  /* Offline-First Docs Service Worker Registration */
  if ("serviceWorker" in navigator) {
    window.addEventListener("load", function () { navigator.serviceWorker.register("/sw.js").catch(function () {}); });
  }
})();
