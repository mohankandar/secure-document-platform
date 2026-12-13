import { test } from 'node:test';
import assert from 'node:assert/strict';
import { askedLine, askedMarkdown, askedOnPage, foundButAsked, truthOf } from './found-but-asked.mjs';

const VALUE = [0.30, 0.40, 0.20, 0.02];
const MUST = [0.60, 0.10, 0.15, 0.02];

test('the truth of a box: on a value to cover, on a must-not, or on neither', () => {
  assert.equal(truthOf([0.31, 0.40, 0.10, 0.02], [VALUE], [MUST]), 'TRUE_VALUE');
  assert.equal(truthOf([0.61, 0.10, 0.05, 0.02], [VALUE], [MUST]), 'MUST_NOT');
  assert.equal(truthOf([0.05, 0.90, 0.05, 0.02], [VALUE], [MUST]), 'NEITHER');
  assert.equal(truthOf([0.31, 0.40, 0.10, 0.02], [null], []), 'NEITHER', 'a value the reader placed nowhere is no place');
});

test('a value to cover wins over a must-not at the same place (when in doubt, it is a value)', () => {
  assert.equal(truthOf([0.31, 0.40, 0.10, 0.02], [VALUE], [VALUE]), 'TRUE_VALUE');
});

test('asked on a page: only waiting findings with a box, on that file and page; a page to check is not a value', () => {
  const f = [
    { toPerson: true, box: VALUE, file: 'a.pdf', page: 1, kind: 'SSN' },
    { toPerson: true, file: 'a.pdf', page: 1, kind: 'SSN' },                       // no place: not "found and placed"
    { toPerson: false, box: VALUE, file: 'a.pdf', page: 1, kind: 'SSN' },          // decided automatically
    { toPerson: true, box: VALUE, file: 'a.pdf', page: 2, kind: 'SSN' },           // another page
    { toPerson: true, box: VALUE, file: 'b.pdf', page: 1, kind: 'SSN' },           // another file
    { toPerson: true, box: VALUE, file: 'a.pdf', page: 1, kind: 'UNREAD_PAGE' },   // a page to check
  ];
  assert.equal(askedOnPage(f, 'a.pdf', 1).length, 1);
});

test('counted per item and per case, by kind and reason, largest first, with the truth split', () => {
  const s = foundButAsked([
    { case: 'c1', kind: 'SSN', reason: 'OTHER_LABEL_CLAIMS', truth: 'TRUE_VALUE' },
    { case: 'c1', kind: 'SSN', reason: 'OTHER_LABEL_CLAIMS', truth: 'TRUE_VALUE' },
    { case: 'c2', kind: 'SSN', reason: 'OTHER_LABEL_CLAIMS', truth: 'MUST_NOT' },
    { case: 'c2', kind: 'CREDIT_CARD_NUMBER', reason: '', truth: 'NEITHER' },
  ]);
  assert.deepEqual([s.items, s.cases], [4, 2]);
  assert.deepEqual(s.rows[0], { kind: 'SSN', reason: 'OTHER_LABEL_CLAIMS', total: 3, TRUE_VALUE: 2, MUST_NOT: 1, NEITHER: 0 });
  assert.equal(s.rows[1].reason, 'no reason given');
  assert.equal(askedLine(s), 'Found but asked: 4 items in 2 cases');
  const md = askedMarkdown(s).join('\n');
  assert.match(md, /\| SSN \| OTHER_LABEL_CLAIMS \| 3 \| 2 \| 1 \| 0 \|/);
});

test('nothing asked: zero, and no table', () => {
  const s = foundButAsked([]);
  assert.deepEqual([s.items, s.cases, s.rows.length], [0, 0, 0]);
  assert.equal(askedMarkdown(s).some((l) => l.startsWith('| Kind')), false);
});
