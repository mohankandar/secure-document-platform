import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { batchSets, inSet } from './set-batches.mjs';
import { heldBackRefusal } from './held-back.mjs';

const base = { folder: 'watched-drops-x', expected: 'x.json', traps: ['x-02', 'x-15'] };
const file = { set: 'x', batches: { 'x-b1': ['x-01-a', 'x-02-b'], 'x-b2': ['x-03-c'], 'x-b3': ['x-15-d'] } };

test('each batch is the base set limited to its folders, with its own traps only', () => {
  const sets = batchSets('x', base, file);
  assert.deepEqual(sets['x-b1'].only, ['x-01-a', 'x-02-b']);
  assert.deepEqual(sets['x-b1'].traps, ['x-02']);
  assert.deepEqual(sets['x-b2'].traps, []);
  assert.equal(sets['x-b3'].expected, 'x.json');
});

test('each batch runs on its own: no set of several batches', () => {
  assert.deepEqual(Object.keys(batchSets('x', base, file)), ['x-b1', 'x-b2', 'x-b3']);
});

test('a folder in two batches, or a file for another set, is refused', () => {
  assert.throws(() => batchSets('x', base, { set: 'x', batches: { a: ['x-01'], b: ['x-01'] } }), /two batches/);
  assert.throws(() => batchSets('y', base, file), /not y/);
});

test('inSet: every folder without a list, only the listed ones with one', () => {
  assert.equal(inSet({}, 'x-09'), true);
  assert.equal(inSet({ only: ['x-01-a'] }, 'x-01-a'), true);
  assert.equal(inSet({ only: ['x-01-a'] }, 'x-01'), false);
});

test('the ts1w batches: 6 of 10, all 60 folders once, each with every era', () => {
  const f = JSON.parse(readFileSync(new URL('./sets/ts1w-batches.json', import.meta.url), 'utf8'));
  const lists = Object.values(f.batches);
  assert.equal(lists.length, 6);
  for (const l of lists) assert.equal(l.length, 10);
  const all = lists.flat();
  assert.equal(new Set(all).size, 60);
  for (let n = 1; n <= 60; n++) assert.ok(all.some((x) => x.startsWith(`ts1w-${String(n).padStart(2, '0')}-`)), `ts1w-${n}`);
});

test('the working set is a name for one batch: the same folders and traps, never a batch of its own (owner 14 Dec)', () => {
  const sets = batchSets('x', base, { ...file, working: { 'x-work10': 'x-b1' } });
  assert.deepEqual(sets['x-work10'].only, sets['x-b1'].only);
  assert.deepEqual(sets['x-work10'].traps, ['x-02']);
  assert.equal(sets['x-work10'].workingOf, 'x-b1');
  assert.throws(() => batchSets('x', base, { ...file, working: { 'x-work10': 'x-b9' } }), /not a batch/);
  assert.throws(() => batchSets('x', base, { ...file, working: { 'x-b2': 'x-b1' } }), /batch's name/);
});

test('ts1w-work10 is ts1w-b1 in the real batch file', () => {
  const real = JSON.parse(readFileSync(new URL('./sets/ts1w-batches.json', import.meta.url), 'utf8'));
  assert.equal(real.working['ts1w-work10'], 'ts1w-b1');
});

test('a held-out set: its own 10 folders, none of its working batch, marked held out (NOW B5, 14 Dec)', () => {
  const f = { ...file, working: { 'x-work10': 'x-b1' }, held_out: { 'x-work10b': { of: 'x-work10', only: ['x-03-c', 'x-15-d'] } } };
  const sets = batchSets('x', base, f);
  assert.deepEqual(sets['x-work10b'].only, ['x-03-c', 'x-15-d']);
  assert.deepEqual(sets['x-work10b'].traps, ['x-15']);
  assert.equal(sets['x-work10b'].heldBack, true);
  assert.match(heldBackRefusal(['x-work10b'], sets, false), /held back/, 'owner-run refuses it without --held-back');
  assert.equal(heldBackRefusal(['x-work10b'], sets, true), null);
  // Design chat 14 Dec 22:50: a held-out 10 runs with the earlier sets replayed beside it, with the flag only.
  assert.equal(heldBackRefusal(['x-work10b', 'x-work10'], sets, true), null);
  assert.match(heldBackRefusal(['x-work10b', 'x-work10'], sets, false), /held back/);
  assert.match(heldBackRefusal(['x-work10b', 'ts1h'], { ...sets, ts1h: { heldBack: true } }, true), /ts1h is held back: run it alone, not with x-work10b/);
  assert.equal(sets['x-b2'].heldBack, undefined);
  assert.equal(sets['x-work10'].heldBack, undefined);
  assert.throws(() => batchSets('x', base, { ...f, held_out: { 'x-work10b': { of: 'x-work10', only: ['x-01-a'] } } }), /in x-work10/);
  assert.throws(() => batchSets('x', base, { ...f, held_out: { 'x-work10b': { of: 'x-work10', only: ['x-99-z'] } } }), /in no batch/);
  assert.throws(() => batchSets('x', base, { ...f, held_out: { 'x-work10b': { of: 'x-nope', only: ['x-03-c'] } } }), /not a working set/);
  assert.throws(() => batchSets('x', base, { ...f, held_out: { 'x-b2': { of: 'x-work10', only: ['x-03-c'] } } }), /taken/);
});

test('ts1w-work10b in the real batch file: 10 folders outside ts1w-b1, the same eras, modes and foreign IDs', () => {
  const real = JSON.parse(readFileSync(new URL('./sets/ts1w-batches.json', import.meta.url), 'utf8'));
  const held = real.held_out['ts1w-work10b'];
  assert.equal(held.of, 'ts1w-work10');
  assert.equal(held.only.length, 10);
  assert.equal(new Set(held.only).size, 10);
  for (const f of held.only) assert.ok(!real.batches['ts1w-b1'].includes(f), f);
});
