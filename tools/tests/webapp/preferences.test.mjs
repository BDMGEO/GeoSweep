import assert from "node:assert/strict";
import test from "node:test";
import { readPreferences, writePreferences } from "../../../site/app/preferences.js";

function storage(initial = null, fail = false) {
  return {
    value: initial,
    getItem() { if (fail) throw new Error("blocked"); return this.value; },
    setItem(_key, value) { if (fail) throw new Error("blocked"); this.value = value; }
  };
}

test("reads defaults and validates persisted display preferences", () => {
  globalThis.window = { localStorage: storage() };
  assert.deepEqual(readPreferences(), { minutes: 30, assist: false, metric: false });
  window.localStorage.value = JSON.stringify({ minutes: 120, assist: true, metric: false, secret: "ignored" });
  assert.deepEqual(readPreferences(), { minutes: 120, assist: true, metric: false });
  window.localStorage.value = JSON.stringify({ minutes: 31, assist: "yes", metric: true });
  assert.deepEqual(readPreferences(), { minutes: 30, assist: false, metric: true });
});

test("writes only supported preference fields", () => {
  globalThis.window = { localStorage: storage() };
  writePreferences({ minutes: 300, assist: true, metric: true, secret: "ignored" });
  assert.deepEqual(JSON.parse(window.localStorage.value), { minutes: 300, assist: true, metric: true });
});

test("storage read and write failures safely fall back", () => {
  globalThis.window = { localStorage: storage(null, true) };
  assert.deepEqual(readPreferences(), { minutes: 30, assist: false, metric: false });
  assert.doesNotThrow(() => writePreferences({ minutes: 60, assist: true, metric: false }));
  globalThis.window = {};
  assert.deepEqual(readPreferences(), { minutes: 30, assist: false, metric: false });
  assert.doesNotThrow(() => writePreferences({ minutes: 60, assist: true, metric: false }));
});
