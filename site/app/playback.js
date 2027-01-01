const STEP = 300000;
const START = Date.UTC(2012, 0, 1);

export function rollingEnd(now) {
  return Math.floor((now - 180000) / STEP) * STEP;
}

export function frames(end, minutes) {
  if (!Number.isSafeInteger(end) || end < START || end % STEP ||
      !Number.isInteger(minutes) || minutes < 5 || minutes > 360 || minutes % 5) {
    throw new RangeError("Invalid radar timeline");
  }
  const count = Math.min(minutes / 5, 1 + (end - START) / STEP);
  return Array.from({ length: count }, (_, i) => end - (count - 1 - i) * STEP);
}

export function frameLabel(ms) {
  return ms === null ? "Latest" : new Date(ms).toISOString().slice(0, 16).replace("T", " ") + " UTC";
}

// Keep the last complete frame visible while MapLibre loads one replacement.
// Each request has its own ID so late events cannot promote a cancelled frame.
export class FramePool {
  constructor(map, onDisplay, onFailure, onFrame = () => {}) {
    this.onFrame = onFrame;
    this.map = map;
    this.onDisplay = onDisplay;
    this.onFailure = onFailure;
    this.sequence = 0;
    this.opacity = 0.72;
    this.data = event => {
      const next = this.pending;
      if (next && event.sourceId === next.id && event.isSourceLoaded &&
          event.sourceDataType !== "metadata") this.promote(next);
    };
    this.error = event => {
      if (event.sourceId === this.pending?.id && this.pending) this.reject();
      else if (this.current && event.sourceId === this.current.id) this.onFailure();
    };
    map.on("sourcedata", this.data);
    map.on("error", this.error);
  }

  remove(frame) {
    if (!frame) return;
    if (this.map.getLayer(frame.id)) this.map.removeLayer(frame.id);
    if (this.map.getSource(frame.id)) this.map.removeSource(frame.id);
  }

  cancel(state = "cancelled") {
    clearTimeout(this.timer);
    clearTimeout(this.deadline);
    const pending = this.pending;
    this.pending = null;
    if (pending && !pending.satellite) this.onFrame(pending, state);
    this.remove(pending);
  }

  reject() {
    this.cancel("gap");
    this.onFailure();
  }

  setOpacity(value) {
    this.opacity = value;
    if (this.current) this.map.setPaintProperty(this.current.id, "raster-opacity", value);
  }

  show(time, assist, delay = 0, force = false, satellite = false) {
    this.cancel();
    if (!force && this.current?.time === time && this.current.assist === assist && this.current.satellite === satellite) {
      this.onDisplay(time);
      return;
    }
    const id = "radar-" + ++this.sequence;
    const prefix = satellite ? "goes://" : assist ? "assist://" : "iem://";
    const path = time === null ? "" : "frame/" + time + "/";
    const started = performance.now();
    this.pending = { id, time, assist, satellite, started, due: started + delay };
    if (!satellite) this.onFrame(this.pending, "loading");
    this.deadline = setTimeout(() => this.reject(), 60000);
    this.map.addSource(id, {
      type: "raster", tiles: [prefix + path + "{z}/{x}/{y}.png"], tileSize: 256, maxzoom: 10
    });
    this.map.addLayer({
      id, source: id, type: "raster",
      paint: { "raster-opacity": 0, "raster-opacity-transition": { duration: 0 }, "raster-fade-duration": 0 }
    }, "rings-0");
  }

  promote(next) {
    clearTimeout(this.timer);
    // Defer mutations until MapLibre has finished dispatching source events.
    const loaded = performance.now();
    this.timer = setTimeout(() => {
      if (this.pending !== next || !this.map.isSourceLoaded(next.id)) return;
      clearTimeout(this.deadline);
      this.pending = null;
      this.map.setPaintProperty(next.id, "raster-opacity", this.opacity);
      const old = this.current;
      this.current = next;
      this.remove(old);
      if (!next.satellite) this.onFrame(next, "ready", loaded - next.started);
      this.onDisplay(next.time);
    }, Math.max(0, next.due - performance.now()));
  }

  clear() {
    this.cancel();
    const current = this.current;
    this.current = null;
    this.remove(current);
  }

  dispose() {
    this.map.off("sourcedata", this.data);
    this.map.off("error", this.error);
    this.clear();
  }
}
