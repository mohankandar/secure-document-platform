import { test } from 'node:test';
import assert from 'node:assert/strict';
import { QUICK_SETS, minutes, refusedWithQuick, runFolderOf, setArgs } from './quick.mjs';

test('the quick check is the fixed set: v6d, then v6', () => {
  assert.deepEqual(QUICK_SETS, ['v6d', 'v6']);
});

test('each set runs with the same options, without --quick, with its --set', () => {
  assert.deepEqual(setArgs(['--quick', '--backend', 'C:\\wt\\backend'], 'v6d'),
    ['--backend', 'C:\\wt\\backend', '--set', 'v6d']);
});

test('options that are not one plain round are refused', () => {
  assert.equal(refusedWithQuick(['--quick', '--set', 'v6']), '--set');
  assert.equal(refusedWithQuick(['--quick', '--review']), '--review');
  assert.equal(refusedWithQuick(['--quick', '--only', 'drop-01']), '--only');
  assert.equal(refusedWithQuick(['--quick', '--backend', 'x', '--no-accept']), null);
});

test('the run folder is read from the round line; none is null', () => {
  const out = 'Starting\nRound 20261205-090000 (set v6d). Run folder: C:\\Temp\\lexavault-0106\\20261205-090000\r\nDropped 30\n';
  assert.equal(runFolderOf(out), 'C:\\Temp\\lexavault-0106\\20261205-090000');
  assert.equal(runFolderOf('STOPPED: unknown --set'), null);
});

test('times read as minutes and seconds', () => {
  assert.equal(minutes(0), '0 min 0 s');
  assert.equal(minutes(1_834_400), '30 min 34 s');
});
