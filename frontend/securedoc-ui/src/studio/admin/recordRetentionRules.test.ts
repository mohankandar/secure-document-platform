import { test } from 'node:test';
import assert from 'node:assert/strict';
import { dueSentence, isRecordRetention, isRecordRetentionDue, needsDueCheck, saveBlocked, yearsError, yearsHint, yearsText } from './recordRetentionRules.ts';

const due = (years: number, cases: number, auditRows: number, intakeRows: number) => ({ years, cases, auditRows, intakeRows });

test('the years are a whole number from 1 to 30', () => {
  assert.equal(yearsError(1, 1, 30), null);
  assert.equal(yearsError(30, 1, 30), null);
  for (const bad of [0, 31, 2.5, Number.NaN]) assert.match(yearsError(bad, 1, 30) ?? '', /from 1 to 30/);
});

test('only fewer years are checked for what becomes due', () => {
  assert.equal(needsDueCheck(7, 3), true);
  assert.equal(needsDueCheck(7, 7), false);
  assert.equal(needsDueCheck(7, 10), false);
});

test('fewer years can be saved only after the check, and with records due only after a yes', () => {
  assert.equal(saveBlocked(7, 10, undefined, false), false, 'more years erase nothing earlier');
  assert.equal(saveBlocked(7, 3, undefined, false), true, 'waits for the check');
  assert.equal(saveBlocked(7, 3, due(4, 0, 0, 0), false), true, 'a check for other years does not count');
  assert.equal(saveBlocked(7, 3, due(3, 0, 0, 0), false), false, 'nothing due: no yes needed');
  assert.equal(saveBlocked(7, 3, due(3, 2, 0, 0), false), true);
  assert.equal(saveBlocked(7, 3, due(3, 2, 0, 0), true), false);
});

test('the warning names what the next clean-up erases, counts only', () => {
  assert.equal(dueSentence(due(3, 0, 0, 0)), 'With 3 years, nothing is old enough to be erased yet.');
  assert.equal(dueSentence(due(1, 1, 0, 0)), 'With 1 year, the next daily clean-up erases 1 case with all its records.');
  assert.equal(dueSentence(due(2, 12, 1340, 5)),
    'With 2 years, the next daily clean-up erases 12 cases with all their records, 1,340 audit entries and 5 intake records.');
  assert.equal(dueSentence(due(2, 0, 1, 1)), 'With 2 years, the next daily clean-up erases 1 audit entry and 1 intake record.');
});

test('the answers are read only when they have every number', () => {
  assert.equal(isRecordRetention({ years: 7, minYears: 1, maxYears: 30, defaultYears: 7 }), true);
  assert.equal(isRecordRetention({ years: '7', minYears: 1, maxYears: 30, defaultYears: 7 }), false);
  assert.equal(isRecordRetentionDue(due(3, 0, 0, 0)), true);
  assert.equal(isRecordRetentionDue({ years: 3 }), false);
  assert.equal(yearsText(1), '1 year');
  assert.equal(yearsHint({ years: 7, minYears: 1, maxYears: 30, defaultYears: 7 }), '1 to 30 years after a case ends. Default: 7 years.');
});
