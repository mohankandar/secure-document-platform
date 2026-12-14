import { strict as assert } from 'node:assert';
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { originalFile } from './originals.mjs';

function folderWith(...paths) {
  const root = mkdtempSync(join(tmpdir(), 'originals-'));
  for (const p of paths) { mkdirSync(join(root, p, '..'), { recursive: true }); writeFileSync(join(root, p), 'pdf'); }
  return root;
}

test('the folder of exactly the expected name wins', () => {
  const root = folderWith('v7-01-a/x.pdf', 'v7-01-a-2/x.pdf');
  assert.equal(originalFile(root, 'v7-01-a', 'x.pdf'), join(root, 'v7-01-a', 'x.pdf'));
});

test('a folder renamed by the drops ("-2" once or more) is found', () => {
  const root = folderWith('v6e-01-b-2-2-2/y.pdf');
  assert.equal(originalFile(root, 'v6e-01-b', 'y.pdf'), join(root, 'v6e-01-b-2-2-2', 'y.pdf'));
});

test('another case whose name only starts the same is not taken', () => {
  const root = folderWith('v7-01-a-other/x.pdf', 'v7-01-a-3/x.pdf');
  assert.equal(originalFile(root, 'v7-01-a', 'x.pdf'), null);
});

test('two renamed folders holding the file: none (ambiguous)', () => {
  const root = folderWith('v7-01-a-2/x.pdf', 'v7-01-a-2-2/x.pdf');
  assert.equal(originalFile(root, 'v7-01-a', 'x.pdf'), null);
});

test('no folder holds the file: none', () => {
  const root = folderWith('v7-01-a-2/z.pdf');
  assert.equal(originalFile(root, 'v7-01-a', 'x.pdf'), null);
  assert.equal(originalFile(join(root, 'missing'), 'v7-01-a', 'x.pdf'), null);
});

test('a field-check answer is found for a folder renamed by the drops', async () => {
  const { contractFor } = await import('./originals.mjs');
  const contracts = [{ folder: 'v6e-02-timeshare-haddad', field_check_expected: 'pass' },
    { folder: 'v6e-15-bank-kirkland', field_check_expected: 'pass' }];
  assert.equal(contractFor(contracts, 'v6e-02-timeshare-haddad').field_check_expected, 'pass');
  assert.equal(contractFor(contracts, 'v6e-02-timeshare-haddad-2-2-2-2-3-4'), contracts[0]);
  assert.equal(contractFor(contracts, 'v6e-02-timeshare-haddad-other'), null);
  assert.equal(contractFor(contracts, 'v6e-02-timeshare'), null);
  assert.equal(contractFor(contracts, undefined), null);
  assert.equal(contractFor([{ folder: 'v7-01-a' }, { folder: 'v7-01-a-2' }], 'v7-01-a-2-3'), null, 'two answers: none');
});
