// node --test test-tools/web-scan/scan-parts.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, existsSync, mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { SCAN_RESULT_FILES, ZAP_STATE_HOOK, apiPart, clearEarlierResults, scanCompleteness, scansFor } from './scan-parts.mjs';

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

// The shapes ZAP 2.x saves through ZAP_STATE_HOOK (zap.ascan.scans and zap.ascan.scan_progress), as seen on the pinned
// image: a scan cut by scanner.maxScanDurationInMins still says FINISHED, but its progress is below 100 and the rules
// it never ran say Skipped.
const rule = (name, status) => ({ Plugin: [name, '1', 'release', status, '10', '10', '0'] });
const state = (progress, statuses) => [{
  scan: { reqCount: '100', alertCount: '0', progress: String(progress), newAlertCount: '0', id: '0', state: 'FINISHED' },
  progress: ['http://localhost:8080', { HostProcess: statuses.map((st, i) => rule(`Rule ${i}`, st)) }],
}];

test('a scan that ran every rule to the end is complete', () => {
  assert.deepEqual(scanCompleteness(state(100, ['Complete', 'Complete', 'Complete'])),
    { complete: true, progress: 100, rules: 3, notRun: 0 });
});

test('a scan cut at its time limit is not complete, though ZAP calls it finished', () => {
  assert.deepEqual(scanCompleteness(state(14, ['Complete', 'Complete', 'Complete', 'Skipped', 'Skipped'])),
    { complete: false, progress: 14, rules: 5, notRun: 2 });
});

test('a rule skipped at its own time limit makes the scan incomplete, even at 100', () => {
  assert.equal(scanCompleteness(state(100, ['Complete', 'Skipped'])).complete, false);
});

test('a rule still running or pending makes the scan incomplete', () => {
  assert.equal(scanCompleteness(state(100, ['Complete', 'Running'])).complete, false);
  assert.equal(scanCompleteness(state(100, ['Complete', 'Pending'])).complete, false);
});

test('no saved state, no active scan or no rules is refused: nothing proves the scan ran', () => {
  for (const bad of [undefined, null, [], {}, [{ scan: { progress: '100' }, progress: ['h', {}] }], state(100, []),
    [{ scan: { progress: 'x' }, progress: ['h', { HostProcess: [rule('A', 'Complete')] }] }]]) {
    assert.throws(() => scanCompleteness(bad), /active scan/);
  }
});

test('every scan in the state is judged', () => {
  const two = [...state(100, ['Complete']), ...state(50, ['Skipped'])];
  assert.deepEqual(scanCompleteness(two), { complete: false, progress: 50, rules: 2, notRun: 1 });
});

test('the hook saves the active scans and their rule progress into the mounted folder', () => {
  assert.match(ZAP_STATE_HOOK, /^def zap_pre_shutdown\(zap\):$/m);
  assert.match(ZAP_STATE_HOOK, /zap\.ascan\.scans/);
  assert.match(ZAP_STATE_HOOK, /zap\.ascan\.scan_progress/);
  assert.match(ZAP_STATE_HOOK, /\/zap\/wrk\/ascan-state\.json/);
});

test('an earlier run\'s results are cleared before a scan, so a rerun is never judged on them', () => {
  const dir = mkdtempSync(join(tmpdir(), 'scan-parts-'));
  try {
    for (const f of [...SCAN_RESULT_FILES, 'openapi.json', 'keep.txt']) writeFileSync(join(dir, f), '[]');
    clearEarlierResults(dir);
    for (const f of SCAN_RESULT_FILES) assert.equal(existsSync(join(dir, f)), false, f);
    assert.equal(existsSync(join(dir, 'keep.txt')), true);
    clearEarlierResults(dir); // nothing left to clear is fine
    assert.deepEqual([...SCAN_RESULT_FILES].sort(), ['api.json', 'ascan-state.json', 'baseline.json']);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});
