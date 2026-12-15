import { test } from 'node:test';
import assert from 'node:assert/strict';
import { kindsOnlyLine, kindsOnlyMismatch, kindsOnlyOf, kindsOnlyPolicy } from './kinds-only.mjs';

const LOCKED = ['CREDIT_CARD_NUMBER', 'CVV', 'PIN'];

test('the option is read as a list, and absent means no narrow list', () => {
  assert.equal(kindsOnlyOf(['--set', 'ts1w']), null);
  assert.deepEqual(kindsOnlyOf(['--kinds-only', 'SSN,CREDIT_CARD_NUMBER', '--trace']), ['SSN', 'CREDIT_CARD_NUMBER']);
  assert.deepEqual(kindsOnlyOf(['--kinds-only', ' SSN , SSN ']), ['SSN']);
});

test('an empty list is refused, since it would switch every kind off', () => {
  assert.throws(() => kindsOnlyOf(['--kinds-only']), /needs a list/);
  assert.throws(() => kindsOnlyOf(['--kinds-only', '--trace']), /needs a list/);
  assert.throws(() => kindsOnlyOf(['--kinds-only', ',']), /needs a list/);
});

test('the saved policy keeps the entity settings, enables only the kinds asked, and never sends the locked list', () => {
  const policy = { enabledEntityTypes: ['SSN', 'DATE_OF_BIRTH', 'BANK_ACCOUNT_NUMBER'], maskSsnLastFour: true, lockedItemsOn: LOCKED };
  assert.deepEqual(kindsOnlyPolicy(policy, ['SSN', 'CREDIT_CARD_NUMBER']),
    { enabledEntityTypes: ['SSN', 'CREDIT_CARD_NUMBER'], maskSsnLastFour: true });
});

test('locked kinds may stay on; any other extra kind or a missing one is a mismatch', () => {
  const asked = ['SSN', 'CREDIT_CARD_NUMBER'];
  assert.deepEqual(kindsOnlyMismatch(asked, ['CREDIT_CARD_NUMBER', 'CVV', 'PIN', 'SSN'], LOCKED), { missing: [], extra: [] });
  assert.deepEqual(kindsOnlyMismatch(asked, ['CREDIT_CARD_NUMBER', 'CVV', 'DATE_OF_BIRTH', 'PIN'], LOCKED),
    { missing: ['SSN'], extra: ['DATE_OF_BIRTH'] });
});

test("the round's line names the locked kinds that stay on", () => {
  assert.equal(kindsOnlyLine(['SSN', 'CREDIT_CARD_NUMBER'], LOCKED),
    "Kinds on for the round's entity: only SSN, CREDIT_CARD_NUMBER (and CVV, PIN, which the server keeps on); every other kind off.");
});
