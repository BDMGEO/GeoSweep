import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import test from "node:test";
import { createCredentialVault } from "../../../site/app/credential-vault.js";

function fakeIndexedDB() {
  const databases = new Map();
  return {
    open(name) {
      const request = {};
      queueMicrotask(() => {
        let data = databases.get(name);
        const fresh = !data;
        if (!data) databases.set(name, data = new Map());
        const db = {
          objectStoreNames: { contains: () => true },
          createObjectStore() {},
          transaction(_store, mode) {
            const tx = {};
            const store = {
              get(key) { return resultRequest(data.get(key)); },
              put(value, key) { assert.equal(mode, "readwrite"); data.set(key, value); return resultRequest(key); },
              delete(key) { assert.equal(mode, "readwrite"); data.delete(key); return resultRequest(undefined); },
              clear() { assert.equal(mode, "readwrite"); data.clear(); return resultRequest(undefined); }
            };
            tx.objectStore = () => store;
            setTimeout(() => tx.oncomplete?.(), 0);
            return tx;
          }
        };
        request.result = db;
        if (fresh) request.onupgradeneeded?.();
        request.onsuccess?.();
      });
      return request;
    },
    dataFor(name) { return databases.get(name); }
  };
}

function resultRequest(value) {
  const request = { result: value };
  return request;
}

const endpoint = "https://weather.example/collections/forecast";

test("defaults to tab memory and only issues auth for exact HTTPS position endpoint", async () => {
  const vault = createCredentialVault({ indexedDB: fakeIndexedDB(), crypto: webcrypto });
  await vault.set(endpoint, { type: "bearer", value: "private-token" });
  assert.deepEqual(await vault.get(endpoint), { type: "bearer", value: "private-token" });
  assert.deepEqual(await vault.authorizationHeaders(endpoint, `${endpoint}/position?coords=POINT(-75 39)`), {
    Authorization: "Bearer private-token"
  });
  for (const request of [
    "http://weather.example/collections/forecast/position",
    "https://evil.example/collections/forecast/position",
    "https://weather.example/collections/other/position",
    "https://weather.example/collections/forecast/items",
    "https://weather.example/collections/forecast/position#fragment"
  ]) assert.equal(await vault.authorizationHeaders(endpoint, request), null);
  await vault.wipe();
  assert.equal(await vault.get(endpoint), null);
});

test("opt-in persistence encrypts with a nonextractable AES-GCM key and wipe removes it", async () => {
  const idb = fakeIndexedDB();
  const vault = createCredentialVault({ indexedDB: idb, crypto: webcrypto, storageName: "persist-test" });
  await vault.set(endpoint, { type: "apiKey", value: "secret-api-key" }, { persist: true });
  const stored = idb.dataFor("persist-test");
  const encrypted = stored.get(endpoint);
  const key = stored.get("aes-gcm-key");
  assert.equal(key.extractable, false);
  assert.equal(encrypted.ciphertext instanceof ArrayBuffer, true);
  assert.equal(new TextDecoder().decode(encrypted.ciphertext).includes("secret-api-key"), false);
  assert.deepEqual(await vault.get(endpoint), { type: "apiKey", value: "secret-api-key" });
  assert.deepEqual(await vault.authorizationHeaders(endpoint, `${endpoint}/position?coords=POINT(1 2)`), {
    "X-API-Key": "secret-api-key"
  });
  await vault.wipe();
  assert.equal(await vault.get(endpoint), null);
});

test("session replacement clears any previously persisted credential", async () => {
  const idb = fakeIndexedDB();
  const vault = createCredentialVault({ indexedDB: idb, crypto: webcrypto, storageName: "replace-test" });
  await vault.set(endpoint, { type: "bearer", value: "old-persisted" }, { persist: true });
  await vault.set(endpoint, { type: "bearer", value: "new-session" });
  assert.deepEqual(await vault.get(endpoint), { type: "bearer", value: "new-session" });
  assert.equal(idb.dataFor("replace-test").has(endpoint), false);
  const freshTab = createCredentialVault({ indexedDB: idb, crypto: webcrypto, storageName: "replace-test" });
  assert.equal(await freshTab.get(endpoint), null);
});
