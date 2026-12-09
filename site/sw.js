/* GeoSweep Offline-First Docs Service Worker (Zero Trackers) */
const CACHE_NAME = "geosweep-docs-v2";
const PRECACHE_URLS = [
  "./",
  "./styles.css",
  "./app.js",
  "./assets/icons.svg",
  "./support.html",
  "./catalog.html",
  "./status.html",
  "./docs/index.html",
  "./docs/ogc-setup.html",
  "./docs/edr-telemetry.html",
  "./docs/radar-playback.html",
  "./docs/android-auto-and-offline.html",
  "./docs/widget-and-hud.html",
  "./docs/self-hosting.html",
  "./docs/diagnostics-and-recovery.html",
  "./docs/portable-config.html",
  "./docs/science-and-accuracy.html"
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(PRECACHE_URLS)).then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (event) => {
  if (event.request.method !== "GET" || !event.request.url.startsWith(self.location.origin)) return;
  event.respondWith(
    caches.match(event.request).then((cached) =>
      fetch(event.request)
        .then((response) => {
          if (response && response.status === 200) {
            const clone = response.clone();
            caches.open(CACHE_NAME).then((cache) => cache.put(event.request, clone));
          }
          return response;
        })
        .catch(() => cached)
    )
  );
});
