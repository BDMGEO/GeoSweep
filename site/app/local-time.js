// Resolve the device zone again on the app clock tick, including after travel.
let minuteClock, secondClock;
export function refreshClock() {
  const options = { hour: "numeric", minute: "2-digit", timeZoneName: "short" };
  minuteClock = new Intl.DateTimeFormat(undefined, options);
  secondClock = new Intl.DateTimeFormat(undefined, { ...options, second: "2-digit" });
  return minuteClock.resolvedOptions().timeZone;
}
refreshClock();

export function localTime(ms, seconds = false) {
  return (seconds ? secondClock : minuteClock).format(ms);
}

// datetime-local expects wall time with no offset. Use the offset at the
// requested instant, which can differ from today's across a DST boundary.
export function localInput(ms) {
  const date = new Date(ms);
  return new Date(ms - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}

export function localStamp(ms, seconds = false) {
  return localInput(ms).slice(0, 10) + " " + localTime(ms, seconds);
}

export function archiveInstant(value) {
  const ms = Date.parse(value);
  // A skipped spring hour is silently advanced by Date.parse.
  return Number.isFinite(ms) && localInput(ms) === value ? ms : NaN;
}
