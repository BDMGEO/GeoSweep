const unitAliases = new Map([
  ["k", { kind: "temperature", unit: "K" }],
  ["kelvin", { kind: "temperature", unit: "K" }],
  ["°c", { kind: "temperature", unit: "°C" }],
  ["c", { kind: "temperature", unit: "°C" }],
  ["degc", { kind: "temperature", unit: "°C" }],
  ["celsius", { kind: "temperature", unit: "°C" }],
  ["°f", { kind: "temperature", unit: "°F" }],
  ["f", { kind: "temperature", unit: "°F" }],
  ["degf", { kind: "temperature", unit: "°F" }],
  ["fahrenheit", { kind: "temperature", unit: "°F" }],
  ["m/s", { kind: "wind", unit: "m/s" }],
  ["m s-1", { kind: "wind", unit: "m/s" }],
  ["m s⁻¹", { kind: "wind", unit: "m/s" }],
  ["km/h", { kind: "wind", unit: "km/h" }],
  ["km h-1", { kind: "wind", unit: "km/h" }],
  ["mph", { kind: "wind", unit: "mph" }],
  ["mm", { kind: "precipitation", unit: "mm" }],
  ["millimeter", { kind: "precipitation", unit: "mm" }],
  ["millimeters", { kind: "precipitation", unit: "mm" }],
  ["in", { kind: "precipitation", unit: "in" }],
  ["inch", { kind: "precipitation", unit: "in" }],
  ["inches", { kind: "precipitation", unit: "in" }]
]);

function rounded(value) {
  const result = Math.round((value + Number.EPSILON) * 10) / 10;
  return String(result);
}

function converted(value, kind, source, metric) {
  if (kind === "temperature") {
    const celsius = source === "K" ? value - 273.15 : source === "°F" ? (value - 32) * 5 / 9 : value;
    if (metric) return [celsius, "°C"];
    return [celsius * 9 / 5 + 32, "°F"];
  }
  if (kind === "wind") {
    const metresPerSecond = source === "km/h" ? value / 3.6 : source === "mph" ? value / 2.2369362921 : value;
    return metric ? [metresPerSecond, "m/s"] : [metresPerSecond * 2.2369362921, "mph"];
  }
  const millimetres = source === "in" ? value * 25.4 : value;
  return metric ? [millimetres, "mm"] : [millimetres / 25.4, "in"];
}

export function formatReading(value, unit, metric) {
  if (value === "--" || value === null || value === undefined) return "--";
  const original = typeof value === "string" ? value.trim() : value;
  if (original === "--" || (typeof original !== "number" && (typeof original !== "string" || !original))) return "--";
  const numeric = typeof original === "number" ? original : Number(original);
  const unitText = typeof unit === "string" ? unit : "";
  const info = unitAliases.get(unitText.trim().toLowerCase());
  if (!Number.isFinite(numeric) || !info) return unitText ? `${original} ${unitText}` : String(original);
  const [result, outputUnit] = converted(numeric, info.kind, info.unit, Boolean(metric));
  return `${rounded(result)} ${outputUnit}`;
}
