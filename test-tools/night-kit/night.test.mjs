// Task 0299: tests for the night runner's settings (node --test test-tools/night-kit/night.test.mjs).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseArgs, appEnv } from './night.mjs';

test('a night has its own throwaway database name; bad names and settings are refused', () => {
  const a = parseArgs(['--set', 's', '--night', 'n1', '--stops', '2', '--keep']);
  assert.equal(a.container, 'lv-night-n1-pg');
  assert.equal(a.keep, true);
  assert.equal(a.coordination, 'on', 'the installed setting by default');
  assert.equal(a.ai, 'mock', 'no GPU by default');
  assert.throws(() => parseArgs(['--set', 's', '--night', 'N 1']), /small letters/);
  assert.throws(() => parseArgs(['--set', 's', '--night', 'n1', '--coordination', 'maybe']), /on or off/);
  assert.throws(() => parseArgs(['--night', 'n1']), /--set is required/);
});

test('the app gets the watched folder, local delivery and staged jobs; coordination is passed through', () => {
  const e = appEnv({ password: 'p', dbPort: 1, appPort: 2, run: 'R', coordination: 'off', ai: { baseUrl: 'http://x', model: 'm' } });
  assert.equal(e.SECUREDOC_WATCHED_FOLDER_ENABLED, 'true');
  assert.match(e.SECUREDOC_WATCHED_FOLDER_ROOT_PATH, /watched$/);
  assert.match(e.SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH, /export$/);
  assert.equal(e.SECUREDOC_PROCESSING_PIPELINE_MODE, 'staged');
  assert.equal(e.SECUREDOC_AI_VISION_BASE_URL, 'http://x');
  assert.equal(e.COORDINATION, 'off');
  assert.equal('SECUREDOC_AI_API_KEY' in e, false);
});
