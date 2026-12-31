import assert from "node:assert/strict";
import { readFile, readdir } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { dirname, resolve, sep } from "node:path";
import test from "node:test";

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), "../../..");
const siteRoot = resolve(repoRoot, "site");
const appRoot = resolve(repoRoot, "site/app");
const swText = await readFile(resolve(appRoot, "sw.js"), "utf8");
const manifest = JSON.parse(await readFile(resolve(appRoot, "manifest.webmanifest"), "utf8"));

const listedUrls = [...swText.matchAll(/^\s*"([^"\n]+)"[,]?\r?$/gm)].map(match => match[1]);

test("app shell precache explicitly covers its app and shared shell assets", async () => {
  assert.ok(listedUrls.includes("./index.html"));
  assert.ok(listedUrls.includes("./hud.css"));
  assert.ok(listedUrls.includes("./main.js"));
  assert.ok(listedUrls.includes("../app.js"));
  assert.ok(listedUrls.includes("./vendor/maplibre-gl-worker.mjs?v=6.23.1"));
  assert.ok(listedUrls.includes("./data/us-identify-boundary.bin.gz"));
  for (const futureModule of ["./region-plan.js", "./region-store.js", "./offline.js", "./offline-panel.js"]) {
    assert.ok(listedUrls.includes(futureModule), `${futureModule} must be part of the app shell`);
  }
  const currentAppAssets = (await readdir(appRoot)).filter(name => /\.(?:html|css|js)$/i.test(name) && name !== "sw.js");
  for (const asset of currentAppAssets) {
    assert.ok(listedUrls.includes(`./${asset}`), `${asset} must be part of the app shell`);
  }
  for (const path of listedUrls) {
    const url = new URL(path, "https://geosweep.app/app/");
    assert.equal(url.origin, "https://geosweep.app", `${path} must stay same-origin`);
    const resourcePath = decodeURIComponent(url.pathname);
    const localPath = resolve(siteRoot, `.${resourcePath.endsWith("/") ? `${resourcePath}index.html` : resourcePath}`);
    assert.ok(localPath === siteRoot || localPath.startsWith(`${siteRoot}${sep}`), `${path} must resolve inside site`);
    await readFile(localPath);
  }
});

test("app manifest launches and stays inside its relative app scope", () => {
  assert.equal(manifest.start_url, "./");
  assert.equal(manifest.scope, "./");
  assert.equal(new URL(manifest.start_url, "https://geosweep.app/app/").pathname, "/app/");
  assert.equal(new URL(manifest.scope, "https://geosweep.app/app/").pathname, "/app/");
  for (const icon of manifest.icons) {
    assert.equal(new URL(icon.src, "https://geosweep.app/app/").origin, "https://geosweep.app");
  }
});

test("worker caches only same-origin shell GETs and prunes only its own cache family", () => {
  assert.match(swText, /request\.method\s*!==\s*"GET"/);
  assert.match(swText, /requestUrl\.origin\s*!==\s*scopeUrl\.origin/);
  assert.match(swText, /new URL\(path, scopeUrl\)/);
  assert.match(swText, /!shellUrls\.has\(cacheUrl\)/);
  assert.match(swText, /name\.startsWith\(CACHE_PREFIX\)/);
  assert.match(swText, /name !== CACHE_NAME/);
  assert.match(swText, /new Request\(url, \{ cache: "reload" \}\)/);
  assert.doesNotMatch(swText, /cloudflareinsights|telemetry|analytics/i);
});

test("offline navigation resolves only known display modes and never caches arbitrary query data", async () => {
  const { runInNewContext } = await import("node:vm");
  const handlers = {};
  const origin = "https://geosweep.app/app/";
  const worker = {
    registration: { scope: origin },
    addEventListener(name, handler) { handlers[name] = handler; }
  };
  const caches = { open: async () => ({ match: async url => url }) };
  runInNewContext(swText, { self: worker, caches, URL });
  async function navigate(path, mode = "navigate") {
    let response;
    handlers.fetch({
      request: { url: new URL(path, origin).href, method: "GET", mode },
      respondWith(result) { response = result; }
    });
    return response;
  }
  assert.equal(await navigate("./?mode=car"), origin);
  assert.equal(await navigate("./?mode=widget"), origin);
  assert.equal(await navigate("./?mode=widget&extra=test"), undefined);
  assert.equal(await navigate("./?mode=car", "cors"), undefined);
  assert.equal(await navigate("https://api.weather.gov/points/0,0"), undefined);
  assert.equal(await navigate("../assets/icons.svg#geosweep-mark-v2"), "https://geosweep.app/assets/icons.svg");
});

test("location permission stays scoped to the app on hosts supporting _headers", async () => {
  const headers = await readFile(resolve(siteRoot, "_headers"), "utf8");
  const policies = headers.split(/\r?\n\r?\n/).filter(block => block.includes("Permissions-Policy:"));
  assert.equal(policies.length, 2);
  assert.ok(policies[0].startsWith("/*\n") || policies[0].startsWith("/*\r\n"));
  assert.ok(policies[0].includes("geolocation=(), microphone=(), camera=(), payment=(), usb=()"));
  assert.ok(policies[1].startsWith("/app/*"));
  assert.ok(policies[1].includes("connect-src 'self' https://cloudflareinsights.com https:;"));
  assert.ok(!policies[0].includes(" https:;"));
  assert.match(policies[1], /! Permissions-Policy\s+Permissions-Policy: geolocation=\(self\), microphone=\(\), camera=\(\), payment=\(\), usb=\(\)/);
});
