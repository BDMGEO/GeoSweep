(function () {
  "use strict";
  var root = document.documentElement;
  var saved = null;
  try { saved = localStorage.getItem("geosweep-theme"); } catch (e) {}
  if (saved === "day") root.setAttribute("data-theme", "day");

  var themeBtn = document.getElementById("theme-toggle");
  if (themeBtn && !themeBtn.dataset.bound) {
    themeBtn.dataset.bound = "1";
    themeBtn.addEventListener("click", function () {
      var isDay = root.getAttribute("data-theme") === "day";
      if (isDay) {
        root.removeAttribute("data-theme");
        try { localStorage.setItem("geosweep-theme", "night"); } catch (e) {}
      } else {
        root.setAttribute("data-theme", "day");
        try { localStorage.setItem("geosweep-theme", "day"); } catch (e) {}
      }
    });
  }

  var menuBtn = document.getElementById("mobile-menu-toggle");
  var nav = document.getElementById("primary-nav");
  if (menuBtn && nav) {
    menuBtn.addEventListener("click", function () {
      var open = nav.classList.toggle("open");
      menuBtn.setAttribute("aria-expanded", open ? "true" : "false");
    });
  }

  var filterBtns = document.querySelectorAll(".filter-btn");
  var rows = document.querySelectorAll("#manifest-table tbody tr");
  var filterStatus = document.getElementById("filter-status");
  filterBtns.forEach(function (btn) {
    btn.addEventListener("click", function () {
      var target = btn.getAttribute("data-filter");
      filterBtns.forEach(function (b) { b.setAttribute("aria-pressed", b === btn ? "true" : "false"); });
      var visible = 0;
      rows.forEach(function (row) {
        var show = target === "all" || row.getAttribute("data-fmt") === target;
        row.style.display = show ? "" : "none";
        if (show) visible += 1;
      });
      if (filterStatus) {
        filterStatus.textContent = "Showing " + visible + " " + (target === "all" ? "verified assets." : target.toUpperCase() + " assets.");
      }
    });
  });

  var toast = document.getElementById("copy-toast");
  document.querySelectorAll("[data-copy]").forEach(function (el) {
    el.addEventListener("click", function () {
      var val = el.getAttribute("data-copy");
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(val).catch(function () {});
      }
      var orig = el.textContent;
      if (el.classList.contains("copy-mini-btn") || el.classList.contains("code-copy-btn")) {
        el.textContent = "Copied";
        setTimeout(function () { el.textContent = orig; }, 1400);
      }
      if (toast) {
        toast.textContent = "Copied to clipboard: " + (val.length > 52 ? val.slice(0, 52) + "..." : val);
      }
    });
  });
})();
