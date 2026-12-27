/* GeoSweep Print Media Catalog Interactions — Strict CSP, Zero Dependencies */
(function () {
  "use strict";

  var PAGE_SIZE = 10;
  var currentFilter = "all";
  var currentPage = 1;

  var filterBtns = document.querySelectorAll(".filter-btn[data-filter]");
  var rows = Array.prototype.slice.call(document.querySelectorAll("#manifest-table tbody tr"));
  var filterStatus = document.getElementById("filter-status");
  var pageIndicators = document.querySelectorAll(".js-page-indicator");
  var prevBtns = document.querySelectorAll(".js-page-prev");
  var nextBtns = document.querySelectorAll(".js-page-next");

  function renderTable() {
    var matching = rows.filter(function (row) {
      return currentFilter === "all" || row.getAttribute("data-fmt") === currentFilter;
    });
    var total = matching.length;
    var totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));
    if (currentPage > totalPages) currentPage = totalPages;
    if (currentPage < 1) currentPage = 1;

    var start = (currentPage - 1) * PAGE_SIZE;
    var end = start + PAGE_SIZE;

    rows.forEach(function (row) {
      row.hidden = true;
    });
    matching.slice(start, end).forEach(function (row) {
      row.hidden = false;
    });

    if (filterStatus) {
      var label = currentFilter === "all" ? "verified assets." : currentFilter.toUpperCase() + " assets.";
      if (total === 0) {
        filterStatus.textContent = "Showing 0 " + label;
      } else {
        filterStatus.textContent =
          "Showing " + (start + 1) + "\u2013" + Math.min(end, total) + " of " + total + " " + label;
      }
    }
    pageIndicators.forEach(function (el) {
      el.textContent = "Page " + currentPage + " of " + totalPages;
    });
    prevBtns.forEach(function (btn) {
      btn.disabled = currentPage <= 1;
    });
    nextBtns.forEach(function (btn) {
      btn.disabled = currentPage >= totalPages;
    });
  }

  filterBtns.forEach(function (btn) {
    btn.addEventListener("click", function () {
      currentFilter = btn.getAttribute("data-filter") || "all";
      currentPage = 1;
      filterBtns.forEach(function (b) {
        b.setAttribute("aria-pressed", b === btn ? "true" : "false");
      });
      renderTable();
    });
  });

  prevBtns.forEach(function (btn) {
    btn.addEventListener("click", function () {
      if (currentPage > 1) {
        currentPage -= 1;
        renderTable();
      }
    });
  });

  nextBtns.forEach(function (btn) {
    btn.addEventListener("click", function () {
      currentPage += 1;
      renderTable();
    });
  });

  renderTable();

  var toast = document.getElementById("copy-toast");
  document.querySelectorAll("[data-copy]").forEach(function (el) {
    el.addEventListener("click", function () {
      var val = el.getAttribute("data-copy");
      if (!el.hasAttribute("data-orig-label")) el.setAttribute("data-orig-label", el.textContent);
      var orig = el.getAttribute("data-orig-label");
      var isBtn = el.classList.contains("copy-mini-btn") || el.classList.contains("code-copy-btn");
      function report(ok) {
        if (isBtn) {
          el.textContent = ok ? "Copied" : "Copy failed";
          if (el._copyTimer) clearTimeout(el._copyTimer);
          el._copyTimer = setTimeout(function () { el.textContent = orig; el._copyTimer = null; }, 1400);
        }
        if (toast) {
          toast.textContent = ok
            ? "Copied to clipboard: " + (val.length > 52 ? val.slice(0, 52) + "..." : val)
            : "Copy unavailable in this browser.";
        }
      }
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(val).then(function () { report(true); }, function () { report(false); });
      } else {
        report(false);
      }
    });
  });
})();
