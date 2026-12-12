// node --test score-rules.test.mjs (made-up values only)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { isTrue, kindOfWhat, kindsOff, trueValues } from './score-rules.mjs';

const account = ['Bank account number', '4120 5531 7788', 1];
const accountPlace = [0.5, 0.38, 0.1, 0.012];
const placesOf = (v) => (v === account[1] ? [accountPlace] : []);

test('a 4-digit piece of a longer true value printed elsewhere is not that value (v6d house number)', () => {
  assert.equal(isTrue('5531', [0.3, 0.49, 0.04, 0.014], [account], placesOf), false);
});

test('a 4-digit piece at the value\'s own place is that value', () => {
  assert.equal(isTrue('5531', [0.53, 0.38, 0.03, 0.012], [account], placesOf), true);
});

test('the whole value is a true value wherever it stands', () => {
  assert.equal(isTrue('412055317788', [0.1, 0.9, 0.1, 0.012], [account], placesOf), true);
});

test('nothing read is never a true value', () => {
  assert.equal(isTrue('', accountPlace, [account], placesOf), false);
});

test('a switched-off kind is no true value (v6: EIN, ITIN and passport off)', () => {
  const off = kindsOff({ settings: {} }, 'EIN,ITIN,PASSPORT_NUMBER');
  const values = [['EIN', '12-3456789', 1], ['Passport number (MRZ line)', 'X1234567', 1], ['SSN', '123-45-6789', 1]];
  assert.deepEqual(trueValues(values, off).map(([w]) => w), ['SSN']);
});

test('kinds off are read from the set\'s own settings too', () => {
  assert.deepEqual([...kindsOff({ settings: { kinds_off: ['EIN'] } })], ['EIN']);
  assert.equal(kindsOff({}).size, 0);
});

test('only the kinds a set can switch off are named', () => {
  assert.equal(kindOfWhat('EIN'), 'EIN');
  assert.equal(kindOfWhat('ITIN'), 'ITIN');
  assert.equal(kindOfWhat('Passport number (MRZ line)'), 'PASSPORT_NUMBER');
  assert.equal(kindOfWhat('SSN (labelled last four; cover)'), null);
  assert.equal(kindOfWhat('Date of birth'), null);
});
