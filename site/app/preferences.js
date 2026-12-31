const STORAGE_KEY = "geosweep.preferences.v1";
const DEFAULTS = Object.freeze({ minutes: 30, assist: false, metric: false });
const VALID_MINUTES = new Set([30, 60, 120, 180, 240, 300, 360]);

function normalizePreferences(value) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return { ...DEFAULTS };
  return {
    minutes: VALID_MINUTES.has(value.minutes) ? value.minutes : DEFAULTS.minutes,
    assist: typeof value.assist === "boolean" ? value.assist : DEFAULTS.assist,
    metric: typeof value.metric === "boolean" ? value.metric : DEFAULTS.metric
  };
}

export function readPreferences() {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    return raw === null ? { ...DEFAULTS } : normalizePreferences(JSON.parse(raw));
  } catch {
    return { ...DEFAULTS };
  }
}

export function writePreferences({ minutes, assist, metric } = {}) {
  const preferences = normalizePreferences({ minutes, assist, metric });
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(preferences));
  } catch {
    // Preferences remain usable in memory when browser storage is unavailable.
  }
}
