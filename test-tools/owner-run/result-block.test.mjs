import { test } from 'node:test';
import assert from 'node:assert/strict';
import { finalCheckVisionOf, resultBlock, resultBlockLines } from './result-block.mjs';

const drop = (name, status, items, held = false) => ({ name, packageId: name, status,
  findings: { list: items.map((detector) => ({ toPerson: true, detector, reason: 'X' })) },
  fieldCheck: held ? { state: 'HELD' } : null });

const before = {
  set: 'v6d', totals: { leaks: 0 },
  v6: { covered: 183, values: 207, wronglyCovered: 0, mustNot: 440, reviewSplit: { systemReview: 3, trueReview: 0, stopped: 1 } },
  drops: [
    drop('a', 'COMPLETED', []),
    drop('b', 'PENDING_REVIEW', ['final-check']),
    drop('c', 'PENDING_REVIEW', ['final-check', 'ai:qwen']),
    drop('d', 'PENDING_REVIEW', [], true),
    drop('e', 'FAILED', ['final-check']),
  ],
};
const proposed = { set: 'v6d', totals: { leaks: 2 }, v6: { covered: 205, values: 207, wronglyCovered: 1, mustNot: 440 } };

test('first check and final check split the Review cases; stopped cases are apart', () => {
  const b = resultBlock(before, proposed, 'on');
  assert.equal(b.firstReview, 2); // c (another detector) and d (field check)
  assert.equal(b.finalOnlyReview, 1); // b
  assert.equal(b.finalItems, 2); // b and c, not the stopped e
  assert.equal(b.stopped, 1);
  assert.equal(b.misses, null);
  const lines = resultBlockLines(b).join('\n');
  assert.match(lines, /Leaks: +0 before review · 2 as proposed/);
  assert.match(lines, /Wrong covers \(over-redaction\): +0 before review · 1 as proposed \(of 440 must-not\)/);
  assert.match(lines, /Covered: +183 of 207 before review · 205 as proposed/);
  assert.match(lines, /Review: system \/ true: +3 \/ 0 of 5/);
  assert.match(lines, /Clerk and assistants alone \(first check\): +Review 2 · misses: measured only with the manager's vision off/);
  assert.match(lines, /With the manager \(second check\): +Review 3 · it caught 2 item\(s\), sending 1 case\(s\) to Review alone/);
});

test('with the vision re-read off, the misses are the leaks as scored (as proposed when there is a second pass)', () => {
  const b = resultBlock(before, proposed, 'off');
  assert.equal(b.misses, 2);
  const lines = resultBlockLines(b).join('\n');
  assert.match(lines, /manager's vision OFF \(test run\)/);
  assert.match(lines, /Clerk and assistants alone \(first check\): +Review 3 · misses 2/);
  assert.equal(resultBlock(before, null, 'off').misses, 0);
});

test('the Markdown form has one row per measure, in the owner\'s order', () => {
  const rows = resultBlockLines(resultBlock(before, proposed), true).filter((l) => l.startsWith('| ') && !l.startsWith('| Measure'));
  assert.deepEqual(rows.map((r) => r.split(' | ')[0].slice(2)),
    ['Leaks', 'Wrong covers (over-redaction)', 'Covered', 'Review: system / true', 'Stopped (IT)', 'Clerk and assistants alone (first check)', 'With the manager (second check)']);
});

test('the STARTUP_SETTINGS line names the final check vision setting, or not yet written', () => {
  assert.equal(finalCheckVisionOf('{"message":"started"}'), null);
  assert.deepEqual(finalCheckVisionOf('{"message":"STARTUP_SETTINGS aiProvider=x finalCheckVision=off-for-tests mrzCheck=on"}'), { finalCheckVision: 'off-for-tests' });
  assert.deepEqual(finalCheckVisionOf('{"message":"STARTUP_SETTINGS aiProvider=x mrzCheck=on"}'), { finalCheckVision: null });
});

test('a card from before the 0331 split still shows its stopped cases', () => {
  const b = resultBlock({ set: 'v6e', totals: { leaks: 0 }, v6: { reviewSplit: { systemReview: 1, trueReview: 0 } },
    drops: [{ packageId: 'a', status: 'FAILED' }, { packageId: 'b', status: 'EXPORTED' }] });
  assert.equal(b.stopped, 1);
});
