import { boundedJson } from "./bounded-json.js";
import { validateEndpoint } from "./portable-config.js";

const MAX_COLLECTIONS = 300;
const COLLECTION_ID = /^[A-Za-z0-9](?:[A-Za-z0-9._:-]{0,127})$/;

/** Read a public OGC API - EDR collections index without following metadata links. */
export async function collections(baseUrl, signal) {
  let endpoint;
  try {
    endpoint = validateEndpoint({ name: "Discovery", url: baseUrl, collectionId: "placeholder" });
  } catch {
    throw new TypeError("Invalid public HTTPS endpoint.");
  }

  const url = `${endpoint.url}/collections?f=json`;
  let response;
  try {
    response = await fetch(url, {
      signal,
      credentials: "omit",
      redirect: "error",
      cache: "no-store",
      headers: { Accept: "application/json" }
    });
  } catch {
    throw new Error("Collections index unavailable.");
  }
  if (response.status !== 200) throw new Error("Collections index unavailable.");

  let payload;
  try { payload = await boundedJson(response); }
  catch { throw new Error("Collections index is invalid or too large."); }
  if (!Array.isArray(payload?.collections)) throw new Error("Collections index is invalid.");

  const result = [];
  for (const item of payload.collections) {
    if (typeof item?.id !== "string" || !COLLECTION_ID.test(item.id) || item.id.includes("..")) continue;
    const title = typeof item.title === "string" && item.title.trim() &&
      !/[\u0000-\u001f\u007f-\u009f]/u.test(item.title)
      ? item.title.trim().slice(0, 240) : item.id;
    result.push({ id: item.id, title });
    if (result.length === MAX_COLLECTIONS) break;
  }
  return result;
}
