// Task 0299: tests for the drop maker (node --test test-tools/night-kit/drop.test.mjs). Made-up files only.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, writeFileSync, readdirSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { parseArgs, planWaves, dropCase } from './drop.mjs';

test('the timeshare parts are refused, and the night name is checked', () => {
  assert.throws(() => parseArgs(['--set', 'C:/x/watched-drops-ts1h', '--watched', 'w', '--night', 'n1']), /never used/);
  assert.throws(() => parseArgs(['--set', 'C:/x/watched-drops-ts1w', '--watched', 'w', '--night', 'n1']), /never used/);
  assert.throws(() => parseArgs(['--set', 's', '--watched', 'w', '--night', '../x']), /letters, digits/);
  assert.throws(() => parseArgs(['--set', 's', '--watched', 'w', '--night', 'n1', '--trigger', 'csv']), /--trigger/);
  assert.equal(parseArgs(['--set', 'C:/x/migration-mig1', '--watched', 'w', '--night', 'n1']).trigger, 'lexavault');
});

test('waves: in order, cut by size, limited, each drop named with the night', () => {
  const w = planWaves(['c3', 'c1', 'c2', 'c4', 'c5'], 2, 4, 'n1');
  assert.deepEqual(w.map((x) => x.map((c) => c.drop)), [['c1~n1', 'c2~n1'], ['c3~n1', 'c4~n1']]);
});

test('a case is dropped PDFs first and the trigger file last, nothing else left behind', async () => {
  const root = mkdtempSync(join(tmpdir(), 'nightkit-drop-'));
  const set = join(root, 'migration-mig1'); const watched = join(root, 'watched'); const staging = join(root, 'staging');
  for (const d of [join(set, 'c1'), watched, staging]) mkdirSync(d, { recursive: true });
  for (const f of ['01-a.pdf', '02-b.pdf', 'manifest.json', 'manifest.xml']) writeFileSync(join(set, 'c1', f), 'made-up');
  const r = await dropCase(set, watched, staging, { case: 'c1', drop: 'c1~n1' }, 'manifest.xml', 'installed');
  assert.deepEqual(readdirSync(join(watched, 'c1~n1')).sort(), ['01-a.pdf', '02-b.pdf', 'manifest.xml']);
  assert.deepEqual(r.files, ['01-a.pdf', '02-b.pdf']);
  assert.match(r.reference, /^installed\/[0-9a-f]{12}$/);
  assert.deepEqual(readdirSync(staging), []);
  await assert.rejects(dropCase(set, watched, staging, { case: 'c1', drop: 'c1~n1' }, 'manifest.xml', 'installed'), /already in the watched folder/);
  await assert.rejects(dropCase(set, watched, staging, { case: 'c1', drop: 'c1~n2' }, 'manifest-customer.json', 'installed'), /has no manifest-customer.json/);
  assert.equal(existsSync(join(watched, 'c1~n2')), false, 'a case without its trigger file is not started');
});
