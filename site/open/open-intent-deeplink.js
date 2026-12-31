import { buildAndroidIntentHref, parseWebDeepLink } from "../app/deep-links.js";

const target = parseWebDeepLink(window.location.href);
const openButton = document.getElementById("open-in-app-btn");
const status = document.getElementById("deep-link-status");
const isAndroid = /Android/i.test(navigator.userAgent || "");

if (target) document.getElementById("web-map").href = "../app/?" + target.query;

if (openButton && isAndroid && target) {
  openButton.href = buildAndroidIntentHref(window.location.href);
}

if (status) {
  const messages = [];
  if (target?.query) messages.push(`Validated deep-link parameters: ${target.query}.`);
  if (!target) messages.push("No valid location or preset parameters were found in this link.");
  if (!isAndroid) messages.push("Open this link on an Android device with GeoSweep installed.");
  status.textContent = messages.join(" ");
}
