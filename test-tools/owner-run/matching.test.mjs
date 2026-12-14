// Tests for the scorer's matching (node --test test-tools/owner-run/matching.test.mjs). Made-up values.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { occurrences, readable } from './matching.mjs';

const value = (v) => ({ value: v });

test('a space ends a number: the W-2 state id before the next box number is readable', () => {
  assert.equal(readable(value('96584557'), '15 State ID WI 96584557 16 State wages 78,379.00'), true);
  assert.equal(readable(value('287-59-9956'), 'SSN 287-59-9956 2 Federal tax'), true);
});

test('a number that runs into other digits is no reading of it', () => {
  assert.equal(readable(value('96584557'), 'ID 9658455716'), false, 'digits right after');
  assert.equal(readable(value('96584557'), 'ID 196584557'), false, 'a digit right before');
  assert.equal(readable(value('96584557'), 'ID 96584557-16'), false, 'only a mark between');
  assert.equal(readable(value('96584557'), 'ID 12/96584557'), false);
});

test('marks, spaces inside the value and case still do not matter', () => {
  assert.equal(readable(value('287-59-9956'), 'SSN 287 59 9956'), true);
  assert.equal(readable(value('287-59-9956'), 'SSN 287599956'), true);
  assert.equal(readable(value('A72556121'), 'Passport a72556121'), true);
  assert.equal(readable(value('curtis.rasmussen21@example.net'), 'Email: Curtis.Rasmussen21@example.net'), true);
});

test('each place counts once, on its own line', () => {
  assert.equal(occurrences(value('2151'), 'card 2151 and card 2151\nagain 2151'), 3);
  assert.equal(occurrences(value('2151'), 'card 21\n51'), 0, 'a value is not read across lines');
});

test('a label-bound short number and an inside value read as before', () => {
  assert.equal(readable({ value: '123', label: 'CVV' }, 'CVV: 123'), true);
  assert.equal(readable({ value: '123', label: 'CVV' }, 'Ref 123'), false);
  assert.equal(readable({ value: 'ab12', inside: true }, 'xxAB-12yy'), true);
});
