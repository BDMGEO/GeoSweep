import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { collections } from '../site/app/discovery.js';
import { queryCoverage } from '../site/app/coverage.js';
import { decodeSettings, encodeSettings } from '../site/app/portable-config.js';

const fixture = path => JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf8'));

test('web settings round-trip through the shared v1 example', () => {
  const config = fixture('./fixtures/portable-config-v1.json');
  const { active, opacity, metric, endpoints } = decodeSettings(JSON.stringify(config));
  assert.deepEqual(JSON.parse(encodeSettings(active, opacity, metric, endpoints)), config);
});

test('discovery and point identify consume the Pact V4 examples without network access', async t => {
  const pact = fixture('./pacts/geosweep-web-edr.json');
  assert.equal(pact.metadata.pactSpecification.version, '4.0');
  const pending = [...pact.interactions];
  const base = 'https://edr.example.org';
  const calls = [];
  t.mock.method(globalThis, 'fetch', async (input, options) => {
    const { request, response, type } = pending.shift();
    const url = new URL(input);
    calls.push({ url, options, request, type });
    return new Response(JSON.stringify({ ...response.body.content, extra: 'new provider field' }),
      { status: response.status, headers: response.headers });
  });
  const [layer] = await collections(base);
  assert.equal(layer.id, 'surface');
  const rows = await queryCoverage(base + '/collections/' + layer.id, -75.5602, 39.0707);
  assert.deepEqual(rows, [{ name: 'Air temperature', value: 293.15, unit: 'K', coverage: 0 }]);
  assert.equal(pending.length, 0);
  for (const { url, options, request, type } of calls) {
    assert.equal(type, 'Synchronous/HTTP');
    assert.equal(url.origin, base);
    assert.equal(url.pathname, request.path);
    assert.equal(options.method ?? 'GET', request.method);
    assert.deepEqual([options.headers.Accept], request.headers.Accept);
    assert.deepEqual(Object.fromEntries([...url.searchParams.keys()].map(key =>
      [key, url.searchParams.getAll(key)])), request.query);
  }
});
