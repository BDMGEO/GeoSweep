/* GeoSweep Offline-First Docs Service Worker (v4 — Zero Trackers) */
const CACHE_NAME = "geosweep-docs-v4";
const PRECACHE_URLS = [
  "./",
  "./styles.css",
  "./print-media.css",
  "./app.js",
  "./hero-map.js",
  "./print-media.js",
  "./assets/icons.svg",
  "./features.html",
  "./beta.html",
  "./catalog.html",
  "./status.html",
  "./compare.html",
  "./changelog.html",
  "./support.html",
  "./about.html",
  "./legal.html",
  "./privacy.html",
  "./terms.html",
  "./security.html",
  "./notices.html",
  "./press-kit.html",
  "./print-media.html",
  "./llms.txt",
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
            return response;
          }
          return cached || response;
        })
        .catch(() => cached || new Response("Offline", { status: 503, statusText: "Service Unavailable", headers: { "Content-Type": "text/plain; charset=utf-8" } }))
    )
  );
});
