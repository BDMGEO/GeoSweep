(function () {
  "use strict";
  var meta = document.querySelector('meta[http-equiv="refresh"]');
  if (!meta) return;
  var content = meta.getAttribute("content") || "";
  var match = content.match(/url\s*=\s*([^;]+)/i);
  if (match && match[1]) {
    window.location.replace(match[1].trim());
  }
})();
