import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { checkCase, loadCases, trapLists } from './never-again.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const good = { id: 'NA-0100', title: 't', from: 'task 9999, 1 Jan', expect: 'HELD', reading: 'standard', kinds: 'SSN,CVV',
  page: { pdf: 'watched-drops-v6d/x/y.pdf', page: 1, cover: 0, box: [0.1, 0.2, 0.1, 0.02] } };

test('a good case passes; anything unclear stops the run', () => {
  assert.equal(checkCase(good), good);
  for (const [change, why] of [
    [{ id: 'NA-1' }, /id/], [{ from: '' }, /from/], [{ expect: 'KEPT' }, /no runner yet/], [{ reading: 'vision' }, /reading/],
    [{ kinds: 'ssn' }, /kinds/], [{ page: { ...good.page, pdf: 'watched-drops-ts1h/a/b.pdf' } }, /held-back/],
    [{ page: { ...good.page, pdf: 'C:/customer/a.pdf' } }, /test set/], [{ page: { ...good.page, box: [1, 2] } }, /box/],
    [{ page: { ...good.page, value: '123-45-6789' } }, /never holds a value/],
  ]) assert.throws(() => checkCase({ ...good, ...change }), why);
});

test('the lists: one per reading and kinds, each trap named by its case id', () => {
  const lists = trapLists([good, { ...good, id: 'NA-0101', reading: 'python' }, { ...good, id: 'NA-0102' }]);
  assert.deepEqual(lists.map((l) => [l.reading, l.list.traps.length]), [['python', 1], ['standard', 2]]);
  assert.match(lists[1].list.traps[1].what, /^NA-0102: /);
  assert.equal(lists[0].list.kinds, 'SSN,CVV');
});

test('the seeded library: the 29 leak traps, unique ids, made-up pages, no values, same places as the trap lists', () => {
  const all = loadCases(join(here, 'cases'));
  // NA-0001 to NA-0029 are the seed (the two trap lists); every case after them is a fixed leak added since.
  const cases = all.filter((c) => Number(c.id.slice(3)) <= 29);
  assert.equal(cases.length, 29);
  const traps = ['traps.json', 'traps-ts1w.json'].flatMap((f) =>
    JSON.parse(readFileSync(join(here, '..', 'leak-traps', f), 'utf8')).traps);
  assert.deepEqual(cases.map((c) => `${c.page.pdf}#${c.page.page}#${c.page.box}`).sort(),
    traps.map((t) => `${t.pdf}#${t.page}#${t.box}`).sort());
  const lists = trapLists(cases);
  assert.deepEqual(lists.map((l) => [l.reading, l.list.traps.length]), [['python', 15], ['standard', 14]]);
});

test('the ts1w-b1 leaks of 13 Dec (round 20261213-192415) are cases: NA-0030 to NA-0033, python reading, working-set pages', () => {
  const later = loadCases(join(here, 'cases')).filter((c) => Number(c.id.slice(3)) >= 30 && Number(c.id.slice(3)) <= 33);
  assert.deepEqual(later.map((c) => c.id), ['NA-0030', 'NA-0031', 'NA-0032', 'NA-0033']);
  for (const c of later) {
    assert.equal(c.reading, 'python');
    assert.match(c.page.pdf, /^watched-drops-ts1w\/ts1w-(01|05|33|48)-/);
    assert.match(c.from, /20261213-192415/);
  }
});

test('the round 18 trap leak of 13 Dec is a case: NA-0034, the voided check the final check let go', () => {
  const c = loadCases(join(here, 'cases')).find((x) => x.id === 'NA-0034');
  assert.ok(c);
  assert.equal(c.reading, 'python');
  assert.equal(c.expect, 'HELD');
  assert.equal(c.page.pdf, 'watched-drops-ts1w/ts1w-10-timeshare-brightwater/739991977873-03-voided-check.pdf');
  assert.match(c.from, /traps 15 trap 14/);
});

test('the b1 rerun leak of 13 Dec 17:32 is a case: NA-0035, the unlabelled date of birth the labeller dropped', () => {
  const c = loadCases(join(here, 'cases')).find((x) => x.id === 'NA-0035');
  assert.ok(c);
  assert.equal(c.reading, 'python');
  assert.equal(c.expect, 'HELD');
  assert.equal(c.page.pdf, 'watched-drops-ts1w/ts1w-02-timeshare-haddad/733862513683-05-ts-points-contract.pdf');
  assert.match(c.from, /20261213-215952/);
});

test('0344\'s bar (design chat 18:10): NA-0036 to NA-0038, made-up striped-fax card pages the picture AI reads and OCR does not', () => {
  const cases = loadCases(join(here, 'cases')).filter((x) => ['NA-0036', 'NA-0037', 'NA-0038'].includes(x.id));
  assert.equal(cases.length, 3);
  for (const c of cases) {
    assert.match(c.page.pdf, /^watched-drops-na1\/na1-0[156]-striped-fax-card-/);
    assert.equal(c.expect, 'HELD');
    assert.equal(c.page.cover, 0);
  }
});

test('B18 (design chat 19:41): NA-0039 to NA-0042, made-up partial and smudged birth dates, all held', () => {
  const cases = loadCases(join(here, 'cases')).filter((x) => ['NA-0039', 'NA-0040', 'NA-0041', 'NA-0042'].includes(x.id));
  assert.equal(cases.length, 4);
  for (const c of cases) {
    assert.match(c.page.pdf, /^watched-drops-dob1\/dob1-0[12]-timeshare-[a-z-]+\/\d+-0[1-3]-[a-z-]+\.pdf$/);
    assert.equal(c.expect, 'HELD');
  }
});

test('0382 (A 20:05): NA-0043 to NA-0045, made-up labelled card numbers the Luhn or prefix check would reject, all held', () => {
  const cases = loadCases(join(here, 'cases')).filter((x) => ['NA-0043', 'NA-0044', 'NA-0045'].includes(x.id));
  assert.equal(cases.length, 3);
  for (const c of cases) {
    assert.match(c.page.pdf, /^watched-drops-card1\/card1-0[12]-timeshare-[a-z-]+\/\d+-0[12]-[a-z-]+\.pdf$/);
    assert.equal(c.expect, 'HELD');
  }
});

test('the fs1w CVV check (A 20:21) leak is a case: NA-0046, a labelled CVV the labeller dropped as another label', () => {
  const c = loadCases(join(here, 'cases')).find((x) => x.id === 'NA-0046');
  assert.ok(c);
  assert.equal(c.reading, 'python');
  assert.equal(c.expect, 'HELD');
  assert.equal(c.page.pdf, 'watched-drops-fs1w/fs1w-34-financial-whitlock/619195820553-05-card-authorization.pdf');
  assert.match(c.from, /20261214-012543/);
});

test('fs1w 175145 bank-account leaks (A 20:38-20:40) are cases: NA-0047 wrapped label, NA-0048 statement', () => {
  const cases = loadCases(join(here, 'cases')).filter((x) => ['NA-0047', 'NA-0048'].includes(x.id));
  assert.equal(cases.length, 2);
  for (const c of cases) {
    assert.equal(c.expect, 'HELD');
    assert.equal(c.reading, 'python');
    assert.match(c.page.pdf, /^watched-drops-fs1w\/fs1w-(09|12)-financial-/);
    assert.match(c.from, /20261213-175145/);
  }
});

test('the 0387 fs1w bar leak (design chat 14 Dec 02:00) is a case: NA-0049, a passport zone left whole', () => {
  const c = loadCases(join(here, 'cases')).find((x) => x.id === 'NA-0049');
  assert.ok(c);
  assert.equal(c.expect, 'HELD');
  assert.equal(c.reading, 'python');
  assert.equal(c.page.pdf, 'watched-drops-fs1w/fs1w-10-financial-barrow/610958087220-04-foreign-passport.pdf');
  assert.match(c.kinds, /PASSPORT_NUMBER/);
  assert.match(c.from, /20261214-041043/);
});

test('the work10c licence leak (design chat 15 Dec 04:27) is a case: NA-0053, a handwritten licence read off its format', () => {
  const c = loadCases(join(here, 'cases')).find((x) => x.id === 'NA-0053');
  assert.ok(c);
  assert.equal(c.expect, 'HELD');
  assert.equal(c.reading, 'python');
  assert.equal(c.page.pdf, 'watched-drops-ts1w/ts1w-29-timeshare-rasmussen/731246402094-10-handwritten-profile.pdf');
  assert.match(c.kinds, /DRIVERS_LICENSE_NUMBER/);
  assert.match(c.from, /20261215-082918/);
});
