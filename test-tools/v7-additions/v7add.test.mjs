// Task 0166: tests for the v7 additions generator (node --test test-tools/v7-additions/v7add.test.mjs). No PDFs are made.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { aba, abaValid, icaoCheck, issuableSsn, mrz } from './values.mjs';
import { cases, documentEntry } from './v7add.mjs';

const source = (list) => { let i = 0; return (n) => { const s = list[i++ % list.length]; return s.slice(0, n).padEnd(n, '1'); }; };

test('an issuable SSN skips the ranges never issued and the two sample numbers', () => {
  assert.equal(issuableSsn(source(['000', '12', '3456', '412', '55', '7531'])), '412-55-7531');
  assert.equal(issuableSsn(source(['123', '45', '6789', '523', '00', '1111', '523', '61', '4410'])), '523-61-4410');
  assert.equal(issuableSsn(source(['912', '78', '1234', '666', '10', '1000', '401', '22', '0001'])), '401-22-0001');
});

test('a routing number passes the ABA check and starts in a bank range', () => {
  assert.equal(abaValid('021000021'), true);
  assert.equal(abaValid('021000022'), false);
  for (const head of ['05', '17', '99']) {
    const r = aba(source([head, '123456']));
    assert.equal(abaValid(r), true);
    const first = Number(r.slice(0, 2));
    assert.ok((first >= 1 && first <= 12) || (first >= 21 && first <= 32), `range ${first}`);
  }
});

test('MRZ check digits follow ICAO 9303 (the specimen passport L898902C3, born 690806)', () => {
  assert.equal(icaoCheck('L898902C3'), '6');
  assert.equal(icaoCheck('690806'), '1');
  assert.equal(icaoCheck('940623'), '6');
  const [l1, l2] = mrz('SAMPLE', 'DANA', 'C12345678', { y: 1969, m: 8, d: 6 });
  assert.equal(l1.length, 44);
  assert.equal(l2.length, 44);
  assert.equal(l2.slice(13, 19), '690806');
  assert.equal(l2[19], '1');
  const [, bad] = mrz('SAMPLE', 'DANA', 'C12345678', { y: 1969, m: 8, d: 6 }, false);
  assert.notEqual(bad[19], '1', 'a wrong date-of-birth check digit');
});

test('every case marks each expected value once, and its lines name the synthetic footer', () => {
  for (const c of cases()) {
    const ids = [...c.lines.join('\n').matchAll(/\{\{([A-Za-z0-9_-]+):/g)].map((m) => m[1]);
    assert.deepEqual([...ids].sort(), Object.keys(c.expect).sort(), c.folder);
    assert.ok(c.lines.some((l) => l.startsWith('SYNTHETIC TEST DOCUMENT')), c.folder);
  }
});

test('the expected entry: cover with its box, must-not, a person with the reason, last four by the setting', () => {
  const c = { folder: 'v7x-99-x', contract: '739900000000', type: 'paystub', rendering: 'typed', pageChecks: [],
    expect: { a: ['cover', 'SSN', '412-55-7531'], b: ['must', 'pay date', '11/06/2026'], c: ['person', 'SSN', '523-61-4410', 'STRONG_SHAPE_NO_LABEL'],
      d: ['last4', 'last four of SSN', '7531'] } };
  const marks = ['a', 'b', 'c', 'd'].map((id, i) => ({ id, page: 1, box: [0.1, 0.1 * (i + 1), 0.1, 0.02] }));
  const on = documentEntry(c, 'f.pdf', marks, true);
  assert.equal(on.expected.length, 3);
  assert.deepEqual(on.expected[0], ['SSN', '412-55-7531', 1, [0.1, 0.1, 0.1, 0.02]]);
  assert.deepEqual(on.person, [['SSN', '523-61-4410', 1, 'STRONG_SHAPE_NO_LABEL']]);
  assert.equal(on.must_not.length, 1);
  const off = documentEntry(c, 'f.pdf', marks, false);
  assert.equal(off.expected.length, 2);
  assert.deepEqual(off.must_not.map((m) => m[0]), ['pay date', 'last four of SSN']);
});
