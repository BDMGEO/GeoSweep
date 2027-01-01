import { collections } from "./discovery.js";
import { credentialVault } from "./credential-vault.js";
import { validateEndpoint } from "./portable-config.js";
import { validateLayer } from "./catalog.js";
import { coveragePositionUrl } from "./coverage.js";

const storageKey = "geosweep.collections.v1";
const el = id => document.getElementById(id);
const value = id => el(id).value.trim();
const address = endpoint => endpoint.url.replace(/\/$/, "") + "/collections/" + endpoint.collectionId;

function normalize(items) {
  if (!Array.isArray(items) || items.length > 16) throw new Error();
  const endpoints = items.map(validateEndpoint);
  for (const endpoint of endpoints) coveragePositionUrl(address(endpoint), 0, 0);
  if (new Set(endpoints.map(address)).size !== endpoints.length) throw new Error();
  return endpoints;
}

export function setupServices(activate) {
  let endpoints = [];
  try { endpoints = normalize(JSON.parse(localStorage.getItem(storageKey) || "[]")); }
  catch { el("custom-note").textContent = "Stored collections unavailable. Save a valid collection to reset the list."; }
  const note = el("custom-note");
  const add = el("custom-add");
  const type = el("custom-type");
  const auth = el("auth-type");
  const persist = el("persist-key");
  const secret = el("secret");
  const resetSecret = () => {
    secret.value = "";
    persist.checked = false;
    auth.value = "";
    el("auth-fields").hidden = true;
  };
  function render() {
    el("saved-services").replaceChildren(...endpoints.map(endpoint => {
      const row = document.createElement("p");
      row.textContent = endpoint.name + " · " + address(endpoint);
      const remove = document.createElement("button");
      remove.textContent = "Remove Collection";
      remove.onclick = async () => {
        try {
          await credentialVault.delete(address(endpoint));
          replace(endpoints.filter(item => item !== endpoint));
        } catch { note.textContent = "Could not remove the credential. Check browser storage."; }
      };
      row.append(remove);
      return row;
    }));
  }
  function replace(items) {
    endpoints = normalize(items);
    render();
    try { localStorage.setItem(storageKey, JSON.stringify(endpoints)); }
    catch { note.textContent = "Collections are available only in this tab."; }
  }
  render();
  const browse = el("browse-edr");
  const results = el("edr-results");
  const status = el("browse-status");
  let request;
  function cancelDiscovery() {
    request?.abort();
    request = null;
    results.hidden = true;
    status.textContent = "";
    browse.disabled = false;
  }
  browse.onclick = async () => {
    cancelDiscovery();
    const controller = new AbortController();
    request = controller;
    browse.disabled = true;
    status.textContent = "Loading collections...";
    const timeout = setTimeout(() => controller.abort(), 15000);
    try {
      const items = await collections(value("edr-base"), controller.signal);
      if (request !== controller) return;
      results.replaceChildren(new Option("Choose a collection", ""),
        ...items.map(item => new Option(item.title + " (" + item.id + ")", item.id)));
      status.textContent = items.length ? "Choose from the first 300 valid collections." : "No collections found.";
      results.hidden = !items.length;
    } catch {
      if (request === controller) status.textContent = "Cannot load collections. Check the public HTTPS URL and CORS settings.";
    } finally {
      clearTimeout(timeout);
      if (request === controller) { browse.disabled = false; request = null; }
    }
  };
  results.onchange = () => {
    resetSecret();
    el("collection-id").value = results.value;
    if (!value("custom-name")) el("custom-name").value = results.value;
  };
  el("edr-base").addEventListener("input", cancelDiscovery);
  el("layer-sheet").addEventListener("close", cancelDiscovery);
  type.onchange = () => {
    cancelDiscovery();
    resetSecret();
    el("edr-fields").hidden = type.value !== "edr";
    el("tile-fields").hidden = type.value === "edr";
    el("vector-fields").hidden = type.value !== "vector";
    add.textContent = type.value === "edr" ? "Save Collection" : "Load Tiles";
    note.textContent = "";
  };
  auth.onchange = () => {
    secret.value = "";
    persist.checked = false;
    el("auth-fields").hidden = !auth.value;
  };
  el("layer-sheet").addEventListener("close", resetSecret);
  for (const id of ["edr-base", "collection-id"]) el(id).oninput = resetSecret;
  el("wipe-vault").onclick = async () => {
    resetSecret();
    try {
      await credentialVault.wipe();
      note.textContent = "Credentials cleared from this tab and local storage.";
    } catch { note.textContent = "Could not clear local credentials. Check browser storage."; }
  };
  add.onclick = async () => {
    const name = value("custom-name");
    if (!name) { note.textContent = "Enter a display name."; return; }
    if (type.value !== "edr") {
      const layer = {
        id: "user", title: name, attribution: value("tile-credit"), opacity: 0.75,
        tileMatrixSet: "WebMercatorQuad", template: value("tile-template"),
        vector: type.value === "vector", geometry: value("geometry"), sourceLayer: value("source-layer")
      };
      try {
        validateLayer(layer);
        const url = new URL(layer.template);
        validateEndpoint({ name, url: url.origin, collectionId: "tiles" });
        activate(layer);
        note.textContent = "Loading tiles. Choose a catalog layer or Basemap Only to remove them.";
      } catch { note.textContent = "Check the public HTTPS template, attribution and source layer. Use {z}/{y}/{x} order."; }
      return;
    }
    add.disabled = el("wipe-vault").disabled = true;
    try {
      const endpoint = validateEndpoint({ name, url: value("edr-base"), collectionId: value("collection-id") });
      const url = address(endpoint);
      const next = normalize([...endpoints.filter(item => address(item) !== url), endpoint]);
      if (auth.value) {
        await credentialVault.set(url, { type: auth.value, value: secret.value }, { persist: persist.checked });
      } else await credentialVault.delete(url);
      note.textContent = "Collection saved. Select it in Point Identify.";
      replace(next);
      resetSecret();
    } catch { note.textContent = "Check the public HTTPS base URL, collection ID and credential. Up to 16 collections are supported."; }
    finally { add.disabled = el("wipe-vault").disabled = false; }
  };
  return {
    normalize,
    async importEndpoints(items) {
      const next = normalize(items);
      const retained = new Set(next.map(address));
      for (const item of endpoints) {
        if (!retained.has(address(item))) await credentialVault.delete(address(item));
      }
      replace(next);
    },
    endpoints: () => endpoints,
    services: () => endpoints.map(endpoint => ({
      title: endpoint.name, url: address(endpoint), attribution: endpoint.name, custom: true
    }))
  };
}
