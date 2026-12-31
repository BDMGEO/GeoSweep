import assert from "node:assert/strict";
import test from "node:test";
import { bootGuard, recoveryReport } from "../../../site/app/safe-mode.js";

test("three unsuccessful starts within ten seconds stop the next launch across reloads", () => {
  const values = new Map();
  const storage = {
    getItem: key => values.get(key),
    setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key)
  };
  const guard = bootGuard(storage);
  assert.equal(guard.begin(1000), true);
  assert.equal(guard.failed(), false);
  assert.equal(guard.begin(3000), true);
  const reload = bootGuard(storage);
  assert.equal(reload.begin(11000), true);
  assert.equal(reload.failed(), true);
  assert.equal(bootGuard(storage).begin(11000), false);
  assert.equal(bootGuard(storage).begin(11001), true);
  reload.clear();
  assert.equal(bootGuard(storage).count(), 0);
});

test("storage refusal and untrusted data cannot break recovery or appear in reports", () => {
  const guard = bootGuard({
    getItem: () => '[123,"private URL",null]',
    setItem() { throw new Error("Storage denied"); },
    removeItem() { throw new Error("Storage denied"); }
  });
  assert.equal(guard.begin(124), true);
  const report = JSON.parse(recoveryReport(guard, true));
  assert.equal(report.recentStarts, 2);
  assert.deepEqual(Object.keys(report), ["application", "reason", "recentStarts", "generatedAtUtc"]);
  guard.clear();
  assert.equal(guard.count(), 0);
});
