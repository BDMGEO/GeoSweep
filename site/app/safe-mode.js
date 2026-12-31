// Only map launches count. A visit to the consent screen never starts the clock.
const key = "geosweep.webapp.starts.v1";
const windowMs = 10000;

export function bootGuard(storage) {
  let starts = [];
  let timer;
  try {
    const previous = JSON.parse(storage?.getItem(key) ?? "[]");
    if (Array.isArray(previous)) starts = previous.filter(Number.isSafeInteger).slice(-3);
  } catch {
    // Storage can be unavailable in private browsing. Keep the in-page guard.
  }

  function clear() {
    clearTimeout(timer);
    starts = [];
    try { storage?.removeItem(key); } catch { /* Memory only. */ }
  }

  return {
    begin(now = Date.now()) {
      clearTimeout(timer);
      starts = starts.filter(t => t <= now && now - t <= windowMs);
      if (starts.length >= 3) return false;
      starts.push(now);
      try { storage?.setItem(key, JSON.stringify(starts)); } catch { /* Memory only. */ }
      return true;
    },
    healthy() {
      clearTimeout(timer);
      timer = setTimeout(clear, 5000);
    },
    failed() {
      clearTimeout(timer);
      return starts.length >= 3;
    },
    clear,
    count: () => starts.length
  };
}

// Fixed fields only. No URLs, raw exception messages, coordinates or device IDs.
export function recoveryReport(guard, gpu) {
  return JSON.stringify({
    application: "GeoSweep Web",
    reason: gpu ? "WebGL initialization failed" : "Repeated startup failures",
    recentStarts: guard.count(),
    generatedAtUtc: new Date().toISOString()
  }, null, 2);
}
