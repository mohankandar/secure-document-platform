// node --test test-tools/web-scan/scan-parts.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { apiPart, scansFor } from './scan-parts.mjs';

const description = {
  openapi: '3.0.1',
  info: { title: 'LexaVault' },
  components: { schemas: { A: { type: 'object' } } },
  paths: Object.fromEntries(['/b', '/a', '/d', '/c', '/e'].map((p) => [p, { get: { responses: { 200: {} } } }])),
};

test('no part named runs both scans over the whole description, as before', () => {
  assert.deepEqual(scansFor(undefined), { baseline: true, api: { index: 1, of: 1 } });
  assert.deepEqual(scansFor('all'), { baseline: true, api: { index: 1, of: 1 } });
});

test('the baseline part runs the baseline scan only', () => {
  assert.deepEqual(scansFor('baseline'), { baseline: true, api: null });
});

test('an api part runs its share of the API scan only', () => {
  assert.deepEqual(scansFor('api-1of2'), { baseline: false, api: { index: 1, of: 2 } });
  assert.deepEqual(scansFor('api-2of2'), { baseline: false, api: { index: 2, of: 2 } });
});

test('an unknown part is refused, so a typo never scans nothing and passes', () => {
  for (const part of ['', 'api', 'api-0of2', 'api-3of2', 'api-1of0', 'baseline2', 'API-1of2']) {
    assert.throws(() => scansFor(part), /WEB_SCAN_PART/, part);
  }
});

test('the api parts together hold every path exactly once, and keep the rest of the description', () => {
  const one = apiPart(description, { index: 1, of: 2 });
  const two = apiPart(description, { index: 2, of: 2 });
  assert.deepEqual(Object.keys(one.paths), ['/a', '/c', '/e']);
  assert.deepEqual(Object.keys(two.paths), ['/b', '/d']);
  assert.deepEqual([...Object.keys(one.paths), ...Object.keys(two.paths)].sort(), Object.keys(description.paths).sort());
  assert.deepEqual(one.components, description.components);
  assert.equal(one.info.title, 'LexaVault');
});

test('the whole description is one part with every path', () => {
  assert.deepEqual(Object.keys(apiPart(description, { index: 1, of: 1 }).paths), ['/a', '/b', '/c', '/d', '/e']);
});

test('a description with no paths is refused: an empty scan would pass', () => {
  assert.throws(() => apiPart({ openapi: '3.0.1', paths: {} }, { index: 1, of: 2 }), /no paths/);
});
