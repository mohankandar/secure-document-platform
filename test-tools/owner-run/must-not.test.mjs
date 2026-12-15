// Task 0235: tests for the scorer's must-not judging (node --test test-tools/owner-run/must-not.test.mjs). Made-up values.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { foldLookAlikes, mustNotKeyPlaces, mustNotState, placeOfOccurrence, placeOfOccurrenceWithKey, placesOf, readableFolded } from './must-not.mjs';

const w = (text, l, t) => ({ text, box: [l, t, 0.01 * text.length, 0.012] });

test('look-alikes are folded for a must-not value: a VIN read with O for 0 and I for 1', () => {
  assert.equal(foldLookAlikes('0RD-GZ1S'), foldLookAlikes('ORDGZI5'));
  assert.ok(readableFolded('0RDGZR55XEPZ69DD1', 'VIN: ORDGZR55XEPZ69DDI'));
  assert.ok(!readableFolded('0RDGZR55XEPZ69DD1', 'VIN: ORDGZR55XEPZ69DD7'), 'another character is no look-alike');
  assert.ok(!readableFolded('O1S', 'ols'), 'short values are never matched loosely');
});

test('a value read with look-alikes is placed on its words', () => {
  const words = [w('VIN:', 0.10, 0.30), w('ORDGZR55XEPZ69DDI', 0.15, 0.30)];
  const place = placeOfOccurrence(words, '0RDGZR55XEPZ69DD1', 0);
  assert.ok(place && Math.abs(place[0] - 0.15) < 1e-9 && Math.abs(place[1] - 0.30) < 1e-9);
});

test('two must-not values with the same characters are each judged at their own place', () => {
  const words = [w('Date', 0.55, 0.18), w('09/12/2026', 0.68, 0.18), w('09/12/2026', 0.56, 0.62), w('09/12/2026', 0.56, 0.66)];
  const places = placesOf(words, '09/12/2026');
  assert.equal(places.length, 3);
  assert.deepEqual(places.map((p) => p[1]), [0.18, 0.62, 0.66], 'reading order, each word once');
  assert.notDeepEqual(placeOfOccurrence(words, '09/12/2026', 0), placeOfOccurrence(words, '09/12/2026', 1));
  assert.equal(placeOfOccurrence(words, '09/12/2026', 3), null, 'no fourth place');
});

test('the states: placed, read, neither, and "reading differs" only with nothing covering it', () => {
  assert.equal(mustNotState({ place: [0, 0, 1, 1], coveredThere: true }), 'wrongly covered');
  assert.equal(mustNotState({ place: [0, 0, 1, 1], coveredThere: false, there: true, still: false }), 'kept');
  assert.equal(mustNotState({ place: null, there: true, still: true }), 'kept');
  assert.equal(mustNotState({ place: null, there: false, still: false }), 'unknown');
  assert.equal(mustNotState({ place: null, there: true, still: false, finding: null }), 'reading differs');
  assert.equal(mustNotState({ place: null, there: true, still: false, finding: { kind: 'SSN' } }), 'wrongly covered');
});

test('a value OCR cannot place is judged at the answer key place (B, 14 Dec, NOW B4)', () => {
  const keyPlace = [0.2, 0.16, 0.12, 0.013];
  assert.equal(mustNotState({ place: null, there: false, still: false, keyPlace, coveredAtKey: true }), 'wrongly covered');
  assert.equal(mustNotState({ place: null, there: false, still: false, keyPlace, coveredAtKey: false }), 'kept');
  assert.equal(mustNotState({ place: null, there: true, still: false, finding: null, keyPlace, coveredAtKey: false }), 'kept', 'no longer "reading differs"');
  assert.equal(mustNotState({ place: null, there: true, still: false, finding: { kind: 'SSN' }, keyPlace, coveredAtKey: false }), 'wrongly covered', 'a finding read at the value still counts');
  assert.equal(mustNotState({ place: [0, 0, 1, 1], coveredThere: false, keyPlace, coveredAtKey: true }), 'kept', "OCR's place comes first");
  assert.equal(mustNotState({ place: null, there: false, still: true, keyPlace, coveredAtKey: true }), 'kept', 'read on the delivered page');
});

test('mustNotPlaces: the key place of each must-not value, by its index', () => {
  const d = { must_not: [['contract number', 'A', 1], ['signing date', 'B', 2]],
    places: [{ list: 'expected', i: 0, value_box: [9, 9, 9, 9] }, { list: 'must_not', i: 1, value_box: [0.5, 0.1, 0.1, 0.01] }] };
  assert.deepEqual(mustNotKeyPlaces(d), [null, [0.5, 0.1, 0.1, 0.01]]);
  assert.deepEqual(mustNotKeyPlaces({ must_not: [['x', 'y', 1]] }), [null], 'a key without places');
});

test('a near-match place that misses the key place is another value; the key place judges it (B, 15 Dec 00:17)', () => {
  const r4 = (b) => b.map((x) => Math.round(x * 1e4) / 1e4);
  // OCR skipped the expiry; the birth date one line up is one digit off it.
  const words = [{ text: 'DATE', box: [0.15, 0.50, 0.05, 0.01] }, { text: '10/15/1920', box: [0.22, 0.50, 0.07, 0.01] }];
  const key = [0.21, 0.56, 0.07, 0.015];
  assert.deepEqual(r4(placeOfOccurrence(words, '10/15/1982', 0)), [0.22, 0.50, 0.07, 0.01]);
  assert.equal(placeOfOccurrenceWithKey(words, '10/15/1982', 0, key), null);
  // no key place: the near match stays, as before
  assert.deepEqual(r4(placeOfOccurrenceWithKey(words, '10/15/1982', 0, null)), [0.22, 0.50, 0.07, 0.01]);
  // a near match on the key place stays
  assert.deepEqual(r4(placeOfOccurrenceWithKey(words, '10/15/1982', 0, [0.22, 0.50, 0.07, 0.01])), [0.22, 0.50, 0.07, 0.01]);
  // an exact read away from the key place stays (a skewed scan moves the words, not the value)
  const exact = [{ text: '10/15/1982', box: [0.22, 0.50, 0.07, 0.01] }];
  assert.deepEqual(r4(placeOfOccurrenceWithKey(exact, '10/15/1982', 0, key)), [0.22, 0.50, 0.07, 0.01]);
});

test('a masked must-not is placed only where its digits stand alone, never inside a longer card number (B, 15 Dec 09:02)', () => {
  // ts1w-36's NV disclosure: the full card printed sideways in the margin comes first in reading order, then the line
  // "Deposit paid by card **** **** **** 1111" (made-up digits). The masked copy's last four belong to that line only.
  const margin = [w('Dep.', 0.04, 0.70), w('card', 0.04, 0.68), w('4000123456781111', 0.04, 0.61)];
  const line = [w('Deposit', 0.10, 0.71), w('paid', 0.16, 0.71), w('by', 0.20, 0.71), w('card', 0.23, 0.71),
    w('****', 0.27, 0.71), w('****', 0.31, 0.71), w('****', 0.35, 0.71), w('1111', 0.39, 0.71)];
  const place = placeOfOccurrence([...margin, ...line], '**** **** **** 1111', 0);
  assert.ok(place && Math.abs(place[0] - 0.39) < 1e-9 && Math.abs(place[1] - 0.71) < 1e-9, 'on the masked line');
  // The full card read as four groups: its last group follows a run of digits, so it is no place for the masked copy.
  const groups = [w('4000', 0.04, 0.50), w('1234', 0.09, 0.50), w('5678', 0.14, 0.50), w('1111', 0.19, 0.50)];
  assert.deepEqual(placeOfOccurrence([...groups, ...line], '**** **** **** 1111', 0).slice(0, 2), [0.39, 0.71]);
  // With the masked line unread, the masked copy has no place (judged as before: by reading, or at the key's place).
  assert.equal(placeOfOccurrence(margin, '**** **** **** 1111', 0), null);
  assert.equal(placeOfOccurrence(groups, 'XXXX-XXXX-XXXX-1111', 0), null, 'X masks too');
  // A value with no mask is placed as before, inside a longer word too.
  assert.deepEqual(placeOfOccurrence(margin, '1111', 0)?.slice(1, 2), [0.61]);
});
