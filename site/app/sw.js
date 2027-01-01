const CACHE_PREFIX = "geosweep-app-shell-";
// Bump this version when releasing changed shell assets.
const CACHE_NAME = `${CACHE_PREFIX}v26`;
const SHELL_URLS = [
  "./",
  "./index.html",
  "./hud.css",
  "./controls.css",
  "./sheets.css",
  "./health.css",
  "./offline-view.css",
  "./main.js",
  "./local-time.js",
  "./map-labels.js",
  "./custom-services.js",
  "./credential-vault.js",
  "./custom-tiles.js",
  "./deep-links.js",
  "./discovery.js",
  "./heading-fusion.js",
  "./drive-tracks.js",
  "./track-store.js",
  "./location-panel.js",
  "./preferences.js",
  "./boundary.js",
  "./bounded-json.js",
  "./catalog.js",
  "./catalog-repo.js",
  "./coverage.js",
  "./coverage-units.js",
  "./diagnostics.js",
  "./identify.js",
  "./nws.js",
  "./offline.js",
  "./offline-panel.js",
  "./palette.js",
  "./playback.js",
  "./portable-config.js",
  "./radar.js",
  "./region-plan.js",
  "./region-store.js",
  "./rings.js",
  "./safe-mode.js",
  "./tiles.js",
  "./vendor/maplibre-gl.css",
  "./vendor/maplibre-gl.mjs",
  "./vendor/maplibre-gl-shared.mjs",
  "./vendor/maplibre-gl-worker.mjs?v=6.23.1",
  "./vendor/LICENSE.txt",
  "./data/us-identify-boundary.bin.gz",
  "../app.js",
  "../assets/icons.svg",
  "../favicon.ico",
  "../favicon-32x32.png",
  "../apple-touch-icon-180x180.png",
  "../icon-192x192.png",
  "../icon-512x512.png",
  "../icon-512x512-maskable.png",
  "./manifest.webmanifest"
];

const scopeUrl = new URL(self.registration.scope);
const shellUrls = new Set(SHELL_URLS.map(path => new URL(path, scopeUrl).href));

self.addEventListener("install", event => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_NAME);
    const shellRequests = [...shellUrls].map(url => new Request(url, { cache: "reload" }));
    await cache.addAll(shellRequests);
    await self.skipWaiting();
  })());
});

self.addEventListener("activate", event => {
  event.waitUntil((async () => {
    const cacheNames = await caches.keys();
    await Promise.all(cacheNames
      .filter(name => name.startsWith(CACHE_PREFIX) && name !== CACHE_NAME)
      .map(name => caches.delete(name)));
    await self.clients.claim();
  })());
});

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET") return;

  const requestUrl = new URL(request.url);
  if (requestUrl.origin !== scopeUrl.origin) return;

  // SVG external symbols can arrive with a fragment in the request URL.
  requestUrl.hash = "";
  if (request.mode === "navigate" && ["?mode=widget", "?mode=car", "?mode=full"].includes(requestUrl.search)) {
    requestUrl.search = "";
  }
  const cacheUrl = requestUrl.href;
  if (!shellUrls.has(cacheUrl)) return;

  event.respondWith((async () => {
    const cache = await caches.open(CACHE_NAME);
    const cached = await cache.match(cacheUrl);
    if (cached) return cached;
    return fetch(request);
  })());
});
