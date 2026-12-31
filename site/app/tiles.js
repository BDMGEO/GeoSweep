const IEM_TILE_TEMPLATE = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913";
const MAX_CONCURRENT = 4;
const STARTS_PER_SECOND = 4;
const START_WINDOW_MS = 1000;
const DEFAULT_429_COOLDOWN_MS = 30_000;

let active = 0;
let cooldownUntil = 0;
const starts = [];
const queue = [];
let pumpTimer;

function abortError() {
  return new DOMException("The operation was aborted", "AbortError");
}

function parseTileUrl(value) {
  let parsed;
  try {
    parsed = new URL(value);
  } catch {
    throw new TypeError("Invalid IEM tile URL");
  }
  const match = /^\/(\d+)\/(\d+)\.png$/.exec(parsed.pathname);
  if (parsed.protocol !== "iem:" || parsed.username || parsed.password || parsed.search || parsed.hash ||
      !/^\d+$/.test(parsed.hostname) || !match || parsed.port) {
    throw new TypeError("Expected iem://{z}/{x}/{y}.png");
  }
  const z = Number(parsed.hostname);
  const x = Number(match[1]);
  const y = Number(match[2]);
  if (![z, x, y].every(Number.isSafeInteger) || z > 30 || x >= 2 ** z || y >= 2 ** z) {
    throw new RangeError("IEM tile coordinates are outside the XYZ matrix");
  }
  return `${IEM_TILE_TEMPLATE}/${z}/${x}/${y}.png`;
}

function schedulePump(delay) {
  if (pumpTimer !== undefined) clearTimeout(pumpTimer);
  pumpTimer = setTimeout(() => {
    pumpTimer = undefined;
    pump();
  }, Math.max(0, delay));
}

function pump() {
  const now = Date.now();
  while (starts.length && now - starts[0] >= START_WINDOW_MS) starts.shift();
  while (queue.length && active < MAX_CONCURRENT && starts.length < STARTS_PER_SECOND && now >= cooldownUntil) {
    const item = queue.shift();
    item.signal?.removeEventListener("abort", item.onAbort);
    if (item.signal?.aborted) {
      item.reject(abortError());
      continue;
    }
    active++;
    starts.push(now);
    item.resolve(() => {
      active--;
      pump();
    });
  }
  if (queue.length && active < MAX_CONCURRENT) {
    const startWait = starts.length >= STARTS_PER_SECOND ? START_WINDOW_MS - (now - starts[0]) : 0;
    schedulePump(Math.max(startWait, cooldownUntil - now, 0));
  }
}

function acquire(signal) {
  if (signal?.aborted) return Promise.reject(abortError());
  return new Promise((resolve, reject) => {
    const item = { signal, resolve, reject };
    item.onAbort = () => {
      const index = queue.indexOf(item);
      if (index !== -1) queue.splice(index, 1);
      reject(abortError());
      pump();
    };
    signal?.addEventListener("abort", item.onAbort, { once: true });
    queue.push(item);
    pump();
  });
}

function cooldownFrom(response) {
  const retryAfter = response.headers.get("retry-after");
  const seconds = retryAfter?.trim() ? Number(retryAfter) : NaN;
  const retryDate = retryAfter?.trim() ? Date.parse(retryAfter) : NaN;
  const delay = Number.isFinite(seconds) && seconds >= 0
    ? seconds * 1000
    : Number.isFinite(retryDate) ? Math.max(0, retryDate - Date.now()) : DEFAULT_429_COOLDOWN_MS;
  cooldownUntil = Math.max(cooldownUntil, Date.now() + delay);
}

export async function radarTile({ url }, abortController) {
  const requestUrl = parseTileUrl(url);
  const signal = abortController?.signal;
  const release = await acquire(signal);
  const timeout = setTimeout(() => abortController?.abort(), 15000);
  try {
    const response = await fetch(requestUrl, {
      cache: "no-store",
      credentials: "omit",
      signal
    });
    if (response.status === 429) cooldownFrom(response);
    if (!response.ok) throw new Error(`IEM tile request failed (${response.status})`);
    return { data: await response.arrayBuffer() };
  } finally {
    clearTimeout(timeout);
    release();
  }
}
