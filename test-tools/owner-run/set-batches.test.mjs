import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { batchSets, inSet } from './set-batches.mjs';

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
