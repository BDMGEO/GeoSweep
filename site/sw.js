/* GeoSweep Offline-First Docs Service Worker (v9 — Stale-While-Revalidate, Zero Trackers) */
const CACHE_NAME = "geosweep-docs-v10";
const CORE_PRECACHE_URLS = [
  "./",
  "./styles.css",
  "./app.js",
  "./assets/icons.svg",
  "./icon-192x192.png",
  "./favicon-32x32.png",
  "./docs/"
];
const PRECACHE_URLS = [
  "./",
  "./styles.css",
  "./print-media.css",
  "./app.js",
  "./hero-map.js",
  "./print-media.js",
  "./assets/icons.svg",
  "./icon-192x192.png",
  "./favicon-32x32.png",
  "./404.html",
  "./features.html",
  "./beta.html",
  "./catalog.html",
  "./status.html",
  "./status.js",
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
  "./docs/",
  "./docs/ogc-setup.html",
  "./docs/edr-telemetry.html",
  "./docs/radar-playback.html",
  "./docs/android-auto-and-offline.html",
  "./docs/widget-and-hud.html",
  "./docs/self-hosting.html",
  "./docs/diagnostics-and-recovery.html",
  "./docs/portable-config.html",
  "./docs/science-and-accuracy.html",
  "./docs/browser-app.html"
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then((cache) => Promise.allSettled(CORE_PRECACHE_URLS.map((u) => cache.add(u))))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k.startsWith("geosweep-docs-") && k !== CACHE_NAME).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

const CACHEABLE_URLS = new Set(PRECACHE_URLS.map((path) => new URL(path, self.registration.scope).href));

self.addEventListener("fetch", (event) => {
  const url = new URL(event.request.url);
  if (event.request.method !== "GET" || url.origin !== self.location.origin ||
      url.search || !CACHEABLE_URLS.has(url.href)) return;
  event.respondWith((async () => {
    const cache = await caches.open(CACHE_NAME);
    const cached = await cache.match(event.request);
    const networkPromise = fetch(event.request)
      .then((response) => {
        if (response.ok && !response.redirected && !/no-store|private/i.test(response.headers.get("Cache-Control") || "")) {
          cache.put(event.request, response.clone()).catch(() => {});
        }
        return response;
      })
      .catch(() => null);

    if (cached) {
      event.waitUntil(networkPromise);
      return cached;
    }
    const fresh = await networkPromise;
    return fresh || new Response("Offline", {
      status: 503, headers: { "Content-Type": "text/plain; charset=utf-8" }
    });
  })());
});
