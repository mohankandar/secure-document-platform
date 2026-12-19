import { test } from 'node:test';
import assert from 'node:assert/strict';
import { heldBackRefusal } from './held-back.mjs';

const SETS = { ts1w: {}, ts1h: { heldBack: true }, v6d: {} };

test('a working set runs as before, without the flag', () => {
  assert.equal(heldBackRefusal(['ts1w'], SETS, false), null);
  assert.equal(heldBackRefusal(['v6d', 'ts1w'], SETS, false), null);
});

test('the held-back set is refused without --held-back', () => {
  assert.match(heldBackRefusal(['ts1h'], SETS, false), /ts1h is held back.*--held-back/);
});

test('the held-back set runs alone with --held-back', () => {
  assert.equal(heldBackRefusal(['ts1h'], SETS, true), null);
});

test('the held-back set is refused beside another set, even with the flag', () => {
  assert.match(heldBackRefusal(['ts1w', 'ts1h'], SETS, true), /run it alone, not with ts1w/);
});

test('the flag without a held-back set is refused (a typo would otherwise pass unnoticed)', () => {
  assert.match(heldBackRefusal(['ts1w'], SETS, true), /no held-back set was named/);
});

test('the real set list holds every held-back part back and no working part', async () => {
  const { readFile } = await import('node:fs/promises');
  const src = await readFile(new URL('./owner-run.mjs', import.meta.url), 'utf8');
  const held = [...src.matchAll(/^  (\w+): \{[^}]*?heldBack: true/gms)].map((m) => m[1]);
  assert.deepEqual(held.sort(), ['fs1h', 'fs1n', 'fs2h', 'fs2n', 'fs3n', 'fs4n', 'ts1h', 'ts1n', 'ts2h', 'ts2n', 'ts3n', 'ts4n']);
});
