import assert from "node:assert/strict";
import test from "node:test";
import { archiveInstant, localInput, localStamp, localTime, refreshClock } from "../../../site/app/local-time.js";

test("device zone changes update the clock without moving the radar instant", () => {
  const previous = process.env.TZ;
  try {
    const scan = Date.UTC(2026, 0, 1, 1, 30);
    process.env.TZ = "America/New_York";
    refreshClock();
    assert.equal(localInput(scan), "2025-12-31T20:30");
    assert.match(localStamp(scan), /^2025-12-31 /);
    assert.equal(archiveInstant("2025-12-31T20:30"), scan);
    assert.ok(Number.isNaN(archiveInstant("2026-03-08T02:30")));
    assert.equal(archiveInstant("2026-07-01T08:00"), Date.UTC(2026, 6, 1, 12));
    assert.notEqual(localTime(Date.UTC(2026, 10, 1, 5, 30)), localTime(Date.UTC(2026, 10, 1, 6, 30)));
    process.env.TZ = "Asia/Kathmandu";
    refreshClock();
    assert.equal(localInput(scan), "2026-01-01T07:15");
    assert.equal(archiveInstant("2026-01-01T07:15"), scan);
  } finally {
    if (previous === undefined) delete process.env.TZ;
    else process.env.TZ = previous;
    refreshClock();
  }
});
