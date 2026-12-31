import assert from "node:assert/strict";
import test from "node:test";
import { collections } from "../../../site/app/discovery.js";

test("collections fetches only the requested public HTTPS index and returns clean entries", async t => {
  const payload = { collections: [
    { id: "weather:surface", title: " Surface weather " },
    { id: "fallback" },
    { id: "../private", title: "bad" },
    { id: "bad/name", title: "bad" },
    { id: "control", title: "bad\nname" }
  ] };
  t.mock.method(globalThis, "fetch", async (url, options) => {
    assert.equal(url, "https://ogc.example.org/edr/collections?f=json");
    assert.equal(options.credentials, "omit");
    assert.equal(options.redirect, "error");
    assert.equal(options.cache, "no-store");
    assert.ok(options.signal instanceof AbortSignal);
    return Response.json(payload);
  });
  assert.deepEqual(await collections("https://ogc.example.org/edr", new AbortController().signal), [
    { id: "weather:surface", title: "Surface weather" },
    { id: "fallback", title: "fallback" },
    { id: "control", title: "control" }
  ]);
});

test("collections rejects unsafe endpoint inputs before requesting", async t => {
  const fetch = t.mock.method(globalThis, "fetch", () => assert.fail("unsafe endpoint must not be fetched"));
  for (const value of [
    "http://ogc.example.org", "https://user:secret@ogc.example.org", "https://127.0.0.1/edr",
    "https://ogc.example.org/collections", "https://ogc.example.org/edr?token=secret"
  ]) {
    await assert.rejects(collections(value), error => {
      assert.equal(error.message.includes("secret"), false);
      assert.equal(error.message.includes(value), false);
      return error instanceof TypeError;
    });
  }
  assert.equal(fetch.mock.callCount(), 0);
});

test("collections uses generic errors and does not follow redirect responses", async t => {
  const fetch = t.mock.method(globalThis, "fetch", async () => new Response("", {
    status: 302, headers: { Location: "https://other.example/collections?token=secret" }
  }));
  await assert.rejects(collections("https://ogc.example.org/edr"), error => {
    assert.equal(error.message.includes("secret"), false);
    assert.equal(error.message.includes("ogc.example.org"), false);
    return error.message === "Collections index unavailable.";
  });
  assert.equal(fetch.mock.callCount(), 1);
  assert.equal(fetch.mock.calls[0].arguments[1].redirect, "error");
});

test("collections caps valid results at 300 and rejects malformed indexes", async t => {
  const payload = { collections: Array.from({ length: 350 }, (_, i) => ({ id: `id-${i}`, title: `Item ${i}` })) };
  t.mock.method(globalThis, "fetch", async () => Response.json(payload));
  const result = await collections("https://ogc.example.org/edr");
  assert.equal(result.length, 300);
  assert.deepEqual(result.at(-1), { id: "id-299", title: "Item 299" });
});

test("collections never exposes a fetch error containing endpoint details", async t => {
  t.mock.method(globalThis, "fetch", async () => { throw new Error("request https://ogc.example.org/edr?token=secret failed"); });
  await assert.rejects(collections("https://ogc.example.org/edr"), error => {
    assert.equal(error.message, "Collections index unavailable.");
    assert.equal(error.message.includes("secret"), false);
    return true;
  });
});
