// Task 0299: tests for the collector's own parts (node --test test-tools/night-kit/reconcile.test.mjs). Made-up only.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { auditCodes, parseArgs, readFolders } from './reconcile.mjs';

test('a protected container is refused, and the three settings are required', () => {
  assert.throws(() => parseArgs(['--drops', 'd.json', '--watched', 'w', '--container', 'securedoc-postgres']), /real development data/);
  assert.throws(() => parseArgs(['--drops', 'd.json', '--watched', 'w']), /--container is required/);
  assert.equal(parseArgs(['--drops', 'd.json', '--watched', 'w', '--container', 'lv-t-0299-pg']).container, 'lv-t-0299-pg');
});

test('the LV code and drop come from the intake audit detail', () => {
  const codes = auditCodes([
    'code=LV-INT-038, detail=UNLISTED_FILE, Intake status=REJECTED, reasonCode=UNLISTED_FILE, drop=installed/0123456789ab',
    'code=LV-INT-017, detail=DUPLICATE, Intake status=DUPLICATE, drop=folder-1/ba9876543210',
    'Intake status=ACCEPTED, drop=installed/ffffffffffff',
  ]);
  assert.equal(codes.get('installed/0123456789ab'), 'LV-INT-038');
  assert.equal(codes.get('folder-1/ba9876543210'), 'LV-INT-017');
  assert.equal(codes.has('installed/ffffffffffff'), false);
});

test('folders: claimed drops in _processing, waiting drops in the root, the service folders left out', () => {
  const w = mkdtempSync(join(tmpdir(), 'nightkit-'));
  for (const d of ['_processing/c1', '_archive/c2', '_problem', 'c3']) mkdirSync(join(w, d), { recursive: true });
  assert.deepEqual(readFolders(w), { processing: ['c1'], incoming: ['c3'] });
  assert.deepEqual(readFolders(join(w, 'none')), { processing: [], incoming: [] });
});
