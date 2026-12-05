import { test } from 'node:test';
import assert from 'node:assert/strict';
import { QUICK_SETS, SCORING_STARTS, minutes, refusedWithQuick, reportPathOf, runFolderOf, setArgs, trapsLineOf, trapsVerdict } from './quick.mjs';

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

test("the trap runner's result line and exit code are read (A, 5 Dec 00:52)", () => {
  assert.equal(trapsLineOf('replaying 14\nLEAK_TRAPS held=14 of 14 kept=0 failed=0\r\n'), 'LEAK_TRAPS held=14 of 14 kept=0 failed=0');
  assert.equal(trapsLineOf('crashed'), null);
  assert.equal(trapsVerdict(0), 'all held');
  assert.equal(trapsVerdict(1), 'A LEAK');
  assert.equal(trapsVerdict(2), 'a replay failed');
  assert.equal(trapsVerdict(null), 'ended with code null');
});

test("the summary's report path is read from benchmark-summary's line, spaces and all", () => {
  assert.equal(reportPathOf('Benchmark report: C:\\My Dev\\results\\benchmark-20261205-010203.md\r\n'),
    'C:\\My Dev\\results\\benchmark-20261205-010203.md');
  assert.equal(reportPathOf('STOPPED: no score'), null);
});

test("the traps start on the line owner-run prints when a round's scoring starts", () => {
  assert.ok(SCORING_STARTS.test('cases still processing: 0\nScoring (text layer, OCR, and the vision model for image pages)...\n'));
  assert.ok(!SCORING_STARTS.test('Dropping 30 folders into the watched folder...\n'));
});
