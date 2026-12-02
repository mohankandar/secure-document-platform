// Task 0166: tests for the AI settings helpers (node --test test-tools/lib/ai-settings.test.mjs). No AI server is called.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { retrying } from './ai-settings.mjs';

const serverError = (status) => Object.assign(new Error(`AI server answered HTTP ${status}`), { status });
const noWait = { waitMs: 0, sleep: async () => {} };

test('a server error is tried again, and the answer after it is returned', async () => {
  let calls = 0;
  const told = [];
  const answer = await retrying(async () => { calls++; if (calls < 3) throw serverError(500); return 'read'; },
    { ...noWait, onRetry: (n) => told.push(n) });
  assert.equal(answer, 'read');
  assert.equal(calls, 3);
  assert.deepEqual(told, [1, 2]);
});

test('each try is told its number, so a retry may ask differently', async () => {
  const seen = [];
  await retrying(async (n) => { seen.push(n); if (n < 2) throw serverError(500); return 'read'; }, noWait);
  assert.deepEqual(seen, [1, 2]);
});

test('at most three tries; the last server error is thrown', async () => {
  let calls = 0;
  await assert.rejects(retrying(async () => { calls++; throw serverError(503); }, noWait), /HTTP 503/);
  assert.equal(calls, 3);
});

test('no retry for anything but a server error (a refused request, a lost connection)', async () => {
  for (const error of [serverError(400), serverError(401), new Error('fetch failed')]) {
    let calls = 0;
    await assert.rejects(retrying(async () => { calls++; throw error; }, noWait));
    assert.equal(calls, 1, error.message);
  }
});
