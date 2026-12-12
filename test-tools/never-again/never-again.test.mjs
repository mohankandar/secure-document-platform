import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { checkCase, loadCases, readWholeLists, trapLists } from './never-again.mjs';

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
  // The seed is NA-0001 to NA-0029; cases added after it (NA-0030 on) are checked by loadCases like every case.
  const cases = loadCases(join(here, 'cases')).filter((c) => Number(c.id.slice(3)) <= 29);
  assert.equal(cases.length, 29);
  const traps = ['traps.json', 'traps-ts1w.json'].flatMap((f) =>
    JSON.parse(readFileSync(join(here, '..', 'leak-traps', f), 'utf8')).traps);
  assert.deepEqual(cases.map((c) => `${c.page.pdf}#${c.page.page}#${c.page.box}`).sort(),
    traps.map((t) => `${t.pdf}#${t.page}#${t.box}`).sort());
  const lists = trapLists(cases);
  assert.deepEqual(lists.map((l) => [l.reading, l.list.traps.length]), [['python', 15], ['standard', 14]]);
});

test('NA-0030 (stage 5 CPU sample, 12 Dec): the v6d-08 voided check account number, python reading, held without its finding', () => {
  const c = loadCases(join(here, 'cases')).find((x) => x.id === 'NA-0030');
  assert.ok(c);
  assert.equal(c.expect, 'HELD');
  assert.equal(c.reading, 'python');
  assert.equal(c.page.pdf, 'watched-drops-v6d/v6d-08-timeshare-pruitt/737737097174-04-voided-check.pdf');
  assert.match(c.kinds, /BANK_ACCOUNT_NUMBER/);
});

test('READ_WHOLE (0341): a whole-page case names no box; it never goes into the trap lists, only into its own', () => {
  const whole = { ...good, id: 'NA-0103', expect: 'READ_WHOLE', page: { pdf: 'watched-drops-v6d/x/z.pdf', page: 2 } };
  assert.equal(checkCase(whole), whole);
  assert.throws(() => checkCase({ ...whole, page: { ...whole.page, box: [0, 0, 1, 1] } }), /names no box/);
  assert.throws(() => checkCase({ ...good, page: { pdf: good.page.pdf, page: 1 } }), /box/);
  assert.deepEqual(trapLists([good, whole]).flatMap((l) => l.list.traps.map((t) => t.what.slice(0, 7))), ['NA-0100']);
  const lists = readWholeLists([good, whole]);
  assert.equal(lists.length, 1);
  assert.equal(lists[0].list.expect, 'READ_WHOLE');
  assert.deepEqual(lists[0].list.traps.map((t) => [t.pdf, t.page, t.cover, t.box]), [['watched-drops-v6d/x/z.pdf', 2, 0, [0, 0, 1, 1]]]);
});

test('NA-0031 and NA-0032 (0340/0341, 12 Dec): the two pages the clipped test mark made unreadable, python reading, READ_WHOLE', () => {
  const cases = loadCases(join(here, 'cases'));
  const pages = cases.filter((c) => ['NA-0031', 'NA-0032'].includes(c.id)).map((c) => [c.expect, c.reading, c.page.pdf, c.page.page]);
  assert.deepEqual(pages, [
    ['READ_WHOLE', 'python', 'watched-drops-v6d/v6d-16-bank-thibodeaux/582446342674-02-credit-auth.pdf', 1],
    ['READ_WHOLE', 'python', 'watched-drops-v6/v6-09-timeshare-mcallister/733747041226-03-handwritten-profile.pdf', 1],
  ]);
  assert.equal(readWholeLists(cases).reduce((n, l) => n + l.list.traps.length, 0), 2);
});
