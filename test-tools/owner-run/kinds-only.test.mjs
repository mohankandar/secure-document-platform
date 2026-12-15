import { test } from 'node:test';
import assert from 'node:assert/strict';
import { kindsOnlyLine, kindsOnlyMismatch, kindsOnlyOf, kindsOnlyPolicy } from './kinds-only.mjs';

const EXACT = { kinds: ['SSN', 'CREDIT_CARD_NUMBER'], keepDefaults: false };
const KEEP = { kinds: ['SSN', 'CREDIT_CARD_NUMBER'], keepDefaults: true };

test('the option is read as a list; unnamed kinds keep their default only when asked', () => {
  assert.equal(kindsOnlyOf(['--set', 'ts1w']), null);
  assert.deepEqual(kindsOnlyOf(['--kinds-only', 'SSN,CREDIT_CARD_NUMBER', '--trace']), EXACT);
  assert.deepEqual(kindsOnlyOf(['--kinds-only', 'SSN,CREDIT_CARD_NUMBER', '--unnamed-kinds-default']), KEEP);
  assert.deepEqual(kindsOnlyOf(['--kinds-only', ' SSN , SSN ']).kinds, ['SSN']);
});

test('an empty list is refused, since it would switch every kind off', () => {
  assert.throws(() => kindsOnlyOf(['--kinds-only']), /needs a list/);
  assert.throws(() => kindsOnlyOf(['--kinds-only', '--trace']), /needs a list/);
  assert.throws(() => kindsOnlyOf(['--kinds-only', ',']), /needs a list/);
});

test('by default exactly the named kinds are saved: CVV and PIN go off unless named', () => {
  const policy = { enabledEntityTypes: ['SSN', 'CVV', 'PIN', 'DATE_OF_BIRTH'], maskSsnLastFour: true, lockedItemsOn: ['X'] };
  assert.deepEqual(kindsOnlyPolicy(policy, EXACT), { enabledEntityTypes: ['SSN', 'CREDIT_CARD_NUMBER'], maskSsnLastFour: true });
  assert.deepEqual(kindsOnlyPolicy(policy, { kinds: ['SSN', 'CREDIT_CARD_NUMBER', 'CVV', 'PIN'], keepDefaults: false }).enabledEntityTypes,
    ['SSN', 'CREDIT_CARD_NUMBER', 'CVV', 'PIN']);
});

test('with --unnamed-kinds-default the entity default stays and the named kinds are added', () => {
  const policy = { enabledEntityTypes: ['SSN', 'CVV', 'PIN'] };
  assert.deepEqual(kindsOnlyPolicy(policy, KEEP).enabledEntityTypes, ['SSN', 'CVV', 'PIN', 'CREDIT_CARD_NUMBER']);
});

test('no kind is assumed on: any unnamed kind still on is a mismatch, as is a named kind still off', () => {
  assert.deepEqual(kindsOnlyMismatch(EXACT, ['CREDIT_CARD_NUMBER', 'SSN'], []), { missing: [], extra: [] });
  assert.deepEqual(kindsOnlyMismatch(EXACT, ['CREDIT_CARD_NUMBER', 'CVV'], ['CVV']), { missing: ['SSN'], extra: ['CVV'] });
  assert.deepEqual(kindsOnlyMismatch(KEEP, ['CREDIT_CARD_NUMBER', 'CVV', 'SSN'], ['CVV']), { missing: [], extra: [] });
  assert.deepEqual(kindsOnlyMismatch(KEEP, ['CREDIT_CARD_NUMBER', 'SSN', 'EIN'], ['CVV']), { missing: [], extra: ['EIN'] });
});

test("the round's line says what the catalog holds", () => {
  assert.equal(kindsOnlyLine(EXACT, ['CREDIT_CARD_NUMBER', 'SSN']),
    "Kinds on for the round's entity: exactly SSN, CREDIT_CARD_NUMBER; every other kind off (catalog: CREDIT_CARD_NUMBER, SSN).");
});
