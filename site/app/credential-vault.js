function availableStorage() {
  try { return globalThis.indexedDB; } catch { return null; }
}

const DATABASE_NAME = "geosweep-credential-vault-v1";
const DATABASE_VERSION = 1;
const STORE_NAME = "credentials";
const KEY_RECORD = "aes-gcm-key";

function endpointUrl(value) {
  let url;
  try { url = new URL(value); } catch { throw new TypeError("Invalid credential endpoint"); }
  if (url.protocol !== "https:" || url.username || url.password || url.hash || url.search ||
      url.pathname === "/" || url.pathname.endsWith("/")) {
    throw new TypeError("Credential endpoints must be exact HTTPS collection URLs");
  }
  return url;
}

function normalizedCredential(credential) {
  if (!credential || typeof credential !== "object" ||
      !["bearer", "apiKey"].includes(credential.type) ||
      typeof credential.value !== "string" || credential.value.length < 1 ||
      credential.value.length > 8192 || /[\r\n\0]/.test(credential.value)) {
    throw new TypeError("Invalid credential");
  }
  return { type: credential.type, value: credential.value };
}

function openDatabase(indexedDB, name) {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(name, DATABASE_VERSION);
    request.onupgradeneeded = () => {
      if (!request.result.objectStoreNames.contains(STORE_NAME)) {
        request.result.createObjectStore(STORE_NAME);
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error || new Error("Credential storage unavailable"));
    request.onblocked = () => reject(new Error("Credential storage is busy"));
  });
}

function transact(db, mode, operation) {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, mode);
    const store = tx.objectStore(STORE_NAME);
    let result;
    try { result = operation(store); } catch (error) { reject(error); return; }
    tx.oncomplete = () => resolve(result?.result);
    tx.onerror = () => reject(tx.error || new Error("Credential storage failed"));
    tx.onabort = () => reject(tx.error || new Error("Credential storage failed"));
  });
}

/** A tab-memory credential store with optional encrypted IndexedDB persistence. */
export function createCredentialVault({
  indexedDB: idb = availableStorage(),
  crypto: webCrypto = globalThis.crypto,
  storageName = DATABASE_NAME
} = {}) {
  const session = new Map();
  let dbPromise;
  const database = () => {
    if (!idb) return Promise.reject(new Error("IndexedDB unavailable"));
    return dbPromise ||= openDatabase(idb, storageName).catch(error => { dbPromise = null; throw error; });
  };

  async function persistentKey(db, create) {
    let key = await transact(db, "readonly", store => store.get(KEY_RECORD));
    if (!key && create) {
      key = await webCrypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
      await transact(db, "readwrite", store => store.put(key, KEY_RECORD));
    }
    return key;
  }

  async function removePersisted(endpoint) {
    if (!idb) return;
    const db = await database();
    await transact(db, "readwrite", store => store.delete(endpoint));
  }

  async function set(endpoint, credential, { persist = false } = {}) {
    const address = endpointUrl(endpoint).href;
    const secret = normalizedCredential(credential);
    if (persist) {
      if (!webCrypto?.subtle || !webCrypto.getRandomValues) throw new Error("Web Crypto unavailable");
      const db = await database();
      const key = await persistentKey(db, true);
      const iv = webCrypto.getRandomValues(new Uint8Array(12));
      const plaintext = new TextEncoder().encode(JSON.stringify(secret));
      const ciphertext = await webCrypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: new TextEncoder().encode(address) }, key, plaintext);
      await transact(db, "readwrite", store => store.put({ iv, ciphertext }, address));
      session.delete(address);
      return;
    }
    // A session-only replacement must never leave an older disk copy available.
    await removePersisted(address);
    session.set(address, secret);
  }

  async function get(endpoint) {
    const address = endpointUrl(endpoint).href;
    const inMemory = session.get(address);
    if (inMemory) return { ...inMemory };
    if (!idb) return null;
    const db = await database();
    const record = await transact(db, "readonly", store => store.get(address));
    if (!record) return null;
    try {
      const key = await persistentKey(db, false);
      if (!key) throw new Error("Vault key unavailable");
      const plaintext = await webCrypto.subtle.decrypt({ name: "AES-GCM", iv: record.iv, additionalData: new TextEncoder().encode(address) }, key, record.ciphertext);
      return normalizedCredential(JSON.parse(new TextDecoder().decode(plaintext)));
    } catch {
      await removePersisted(address);
      return null;
    }
  }

  async function deleteCredential(endpoint) {
    const address = endpointUrl(endpoint).href;
    session.delete(address);
    if (!idb) return;
    await removePersisted(address);
  }

  async function wipe() {
    session.clear();
    if (!idb) return;
    const db = await database();
    await transact(db, "readwrite", store => store.clear());
  }

  async function authorizationHeaders(endpoint, requestUrl) {
    const target = endpointUrl(endpoint);
    let request;
    try { request = new URL(requestUrl); } catch { return null; }
    // Auth is restricted to this collection's EDR position resource on its exact HTTPS origin.
    if (request.protocol !== "https:" || request.origin !== target.origin || request.username ||
        request.password || request.hash || request.pathname !== `${target.pathname}/position`) return null;
    const credential = await get(target.href);
    if (!credential) return null;
    return credential.type === "bearer"
      ? { Authorization: `Bearer ${credential.value}` }
      : { "X-API-Key": credential.value };
  }

  return Object.freeze({ set, get, delete: deleteCredential, wipe, authorizationHeaders });
}

export const credentialVault = createCredentialVault();
