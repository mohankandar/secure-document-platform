import { test } from 'node:test';
import assert from 'node:assert/strict';
import { QUICK_SETS, SCORING_STARTS, minutes, proofLinesOf, refusedWithQuick, reportPathOf, roundArgs, runFolderOf, setRunFoldersOf, trapsAiSettings, trapsLineOf, trapsVerdict } from './quick.mjs';
import { join } from 'node:path';

test('the quick check is the fixed set: v6d, then v6', () => {
  assert.deepEqual(QUICK_SETS, ['v6d', 'v6']);
});

test('one round of both sets, with the same options, the scorer cache by default (speed-ups 2 and 3)', () => {
  assert.deepEqual(roundArgs(['--quick', '--backend', 'C:\\wt\\backend']),
    ['--backend', 'C:\\wt\\backend', '--sets', 'v6d,v6', '--scorer-cache']);
  assert.deepEqual(roundArgs(['--quick', '--prove-scorer-cache']), ['--prove-scorer-cache', '--sets', 'v6d,v6']);
  assert.deepEqual(roundArgs(['--quick', '--old-scorer']), ['--sets', 'v6d,v6']);
});

test("each set's run folder is read from the round's lines", () => {
  const out = 'Round 20261205-090000 (sets v6d + v6, one app). Run folder: C:\\T\\r\r\n'
    + 'Set v6d run folder: C:\\T\\r\\sets\\v6d\r\nSet v6 run folder: C:\\T\\r\\sets\\v6\nDropping 60\n';
  assert.deepEqual(setRunFoldersOf(out), [{ set: 'v6d', run: 'C:\\T\\r\\sets\\v6d' }, { set: 'v6', run: 'C:\\T\\r\\sets\\v6' }]);
  assert.equal(runFolderOf(out), 'C:\\T\\r');
  assert.deepEqual(setRunFoldersOf('STOPPED'), []);
});

test("the scorer proof's lines are read; a DIFFERENT one shows", () => {
  const out = 'x\nScorer proof (before-review, set v6d): EQUAL; old way 300 s, new way 90 s\r\n'
    + 'Scorer proof (as-proposed, set v6d): DIFFERENT in 2 field(s); old way 1 s, new way 1 s\n';
  assert.deepEqual(proofLinesOf(out), ['Scorer proof (before-review, set v6d): EQUAL; old way 300 s, new way 90 s',
    'Scorer proof (as-proposed, set v6d): DIFFERENT in 2 field(s); old way 1 s, new way 1 s']);
});

test('options that are not one plain round are refused', () => {
  assert.equal(refusedWithQuick(['--quick', '--set', 'v6']), '--set');
  assert.equal(refusedWithQuick(['--quick', '--review']), '--review');
  assert.equal(refusedWithQuick(['--quick', '--only', 'drop-01']), '--only');
  assert.equal(refusedWithQuick(['--quick', '--sets', 'v6']), '--sets');
  assert.equal(refusedWithQuick(['--quick', '--old-scorer', '--prove-scorer-cache']), '--old-scorer');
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

test('task 0225: --traps-ai-settings goes to the traps only, never to the round', () => {
  const args = ['--quick', '--vision-model', 'v', '--traps-ai-settings', 'C:\s\ai.properties', '--reading', 'python'];
  assert.deepEqual(roundArgs(args), ['--vision-model', 'v', '--reading', 'python', '--sets', 'v6d,v6', '--scorer-cache']);
  assert.equal(trapsAiSettings(args, 'C:\repo'), 'C:\s\ai.properties');
  assert.equal(trapsAiSettings(['--quick'], 'C:\repo'), join('C:\repo', 'lexavault-ai.properties'), 'as before');
});
