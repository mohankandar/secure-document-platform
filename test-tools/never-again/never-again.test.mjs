import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { checkCase, judge, loadCases, replayGroups, trapLists, verdicts } from './never-again.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const good = { id: 'NA-0100', title: 't', from: 'task 9999, 1 Jan', expect: 'HELD', reading: 'standard', kinds: 'SSN,CVV',
  page: { pdf: 'watched-drops-v6d/x/y.pdf', page: 1, cover: 0, box: [0.1, 0.2, 0.1, 0.02] } };

test('a good case passes; anything unclear stops the run', () => {
  assert.equal(checkCase(good), good);
  for (const [change, why] of [
    [{ id: 'NA-1' }, /id/], [{ title: '' }, /title/], [{ expect: 'KEPT' }, /no runner yet/], [{ reading: 'vision' }, /reading/],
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

const covered = { ...good, id: 'NA-0200', expect: 'COVERED', kind: 'CREDIT_CARD_NUMBER',
  page: { ...good.page, box: [0.28, 0.79, 0.16, 0.014], answers: '20261215-155230' } };
const pageOf = (...entries) => ({ file: 'y.pdf', page: 1, entries });

test('COVERED and PERSON cases name their kind and the trace run whose answers they replay', () => {
  assert.equal(checkCase(covered), covered);
  assert.equal(checkCase({ ...covered, expect: 'PERSON' }).expect, 'PERSON');
  assert.throws(() => checkCase({ ...covered, kind: undefined }), /kind/);
  assert.throws(() => checkCase({ ...covered, kind: 'card' }), /kind/);
  assert.throws(() => checkCase({ ...covered, page: { ...covered.page, answers: undefined } }), /answers/);
  assert.throws(() => checkCase({ ...covered, page: { ...covered.page, answers: 'C:/dev/x' } }), /answers/);
});

test('the trap lists hold only the HELD cases', () => {
  const lists = trapLists([good, covered]);
  assert.deepEqual(lists.map((l) => l.list.traps.length), [1]);
});

test('COVERED: a cover of the kind that holds the place, within the replay slack; anything less fails and says what was seen', () => {
  const cover = (box, kind = 'CREDIT_CARD_NUMBER') => ({ kind, outcome: 'cover', reason: null, source: 'rule', box });
  assert.deepEqual(judge(covered, pageOf(cover([0.282, 0.786, 0.161, 0.015]))).pass, true);
  assert.equal(judge(covered, pageOf(cover([0.27, 0.78, 0.2, 0.03]))).pass, true, 'a bigger cover holds it');
  const short = judge(covered, pageOf(cover([0.30, 0.786, 0.10, 0.015])));
  assert.equal(short.pass, false);
  assert.match(short.seen, /does not hold the place/);
  assert.equal(judge(covered, pageOf(cover([0.282, 0.786, 0.161, 0.015], 'BANK_ACCOUNT_NUMBER'))).pass, false, 'another kind');
  const held = judge(covered, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'person', reason: 'STRONG_SHAPE_NO_LABEL', source: 'ai', box: [0.28, 0.79, 0.16, 0.014] }));
  assert.deepEqual(held, { pass: false, seen: 'CREDIT_CARD_NUMBER person STRONG_SHAPE_NO_LABEL' });
  assert.deepEqual(judge(covered, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'visible', at: [3, 9] })),
    { pass: false, seen: 'nothing covered or for a person at the place' });
  assert.deepEqual(judge(covered, null), { pass: false, seen: 'page not replayed' });
  assert.equal(judge(covered, pageOf(cover([0.282, 0.786, 0.161, 0.015])), 'REDACTION_VALUE_IN_OUTPUT_TEXT').pass, false);
});

test('PERSON: an item of the kind at the place, or the whole page, reaches a person; a cover is as good', () => {
  const person = { ...covered, expect: 'PERSON' };
  assert.equal(judge(person, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'person', reason: 'X', source: 'ai', box: [0.3, 0.79, 0.05, 0.01] })).pass, true);
  assert.equal(judge(person, pageOf({ kind: 'ID_PAGE', outcome: 'person', reason: 'ID_PAGE', source: 'rule', wholePage: true })).pass, true);
  assert.equal(judge(person, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'cover', reason: null, source: 'rule', box: [0.28, 0.79, 0.16, 0.014] })).pass, true);
  assert.equal(judge(person, pageOf({ kind: 'SSN', outcome: 'person', reason: 'X', source: 'ai', box: [0.3, 0.79, 0.05, 0.01] })).pass, false, 'another kind');
  assert.equal(judge(person, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'person', reason: 'X', source: 'ai', box: [0.6, 0.1, 0.05, 0.01] })).pass, false, 'elsewhere');
});

test('a value the final check held reaches a person: PERSON passes, VISIBLE fails, COVERED still needs a cover', () => {
  const date = { ...covered, kind: 'DATE_OF_BIRTH' };
  const hold = (code, kinds, box) => ({ code, kinds, outcome: 'person', reason: 'CHARACTERS_UNSURE', source: 'final-check', box });
  const page = (...checkHolds) => ({ file: 'y.pdf', page: 1, entries: [], checkHolds });
  const atPlace = hold('DOB', ['DATE_OF_BIRTH'], [0.28, 0.79, 0.16, 0.014]);
  assert.equal(judge({ ...date, expect: 'PERSON' }, page(atPlace)).pass, true);
  const visible = judge({ ...date, expect: 'VISIBLE' }, page(atPlace));
  assert.deepEqual(visible, { pass: false, seen: 'DATE_OF_BIRTH person CHARACTERS_UNSURE (final check)' });
  assert.equal(judge(date, page(atPlace)).pass, false, 'a hold is not a cover');
  assert.equal(judge({ ...date, expect: 'PERSON' }, page(hold('SSN', ['SSN'], [0.28, 0.79, 0.16, 0.014]))).pass, false, 'another kind');
  assert.equal(judge({ ...covered, kind: 'PASSPORT_NUMBER', expect: 'PERSON' },
    page(hold('ID', ['PASSPORT_NUMBER', 'NATIONAL_ID_NUMBER'], [0.28, 0.79, 0.16, 0.014]))).pass, true, 'ID stands for each identity number');
  assert.equal(judge({ ...date, expect: 'VISIBLE' }, { file: 'y.pdf', page: 1, entries: [] }).pass, true,
    'a record from before holds were kept judges as before');
});

test('verdicts: each replayed case against a gate record, by file and page; a stop or a missing page fails', () => {
  const record = { pages: [{ file: 'y.pdf', page: 1, entries: [{ kind: 'CREDIT_CARD_NUMBER', outcome: 'cover', reason: null, source: 'rule', box: [0.28, 0.79, 0.16, 0.014] }] }], stopped: [] };
  const other = { ...covered, id: 'NA-0201', page: { ...covered.page, page: 2 } };
  const v = verdicts([good, covered, other], record);
  assert.equal(v.passed, 1);
  assert.equal(v.of, 2, 'the HELD case is the trap runner\'s');
  assert.deepEqual(v.lines, ['NA-0200 PASS COVERED y.pdf p1 CREDIT_CARD_NUMBER: CREDIT_CARD_NUMBER cover',
    'NA-0201 FAIL COVERED y.pdf p2 CREDIT_CARD_NUMBER: page not replayed']);
  const stopped = verdicts([covered], { ...record, stopped: [{ file: 'y.pdf', code: 'REDACTION_VALUE_IN_OUTPUT_TEXT' }] });
  assert.match(stopped.lines[0], /FAIL .*safety check stopped the file \(REDACTION_VALUE_IN_OUTPUT_TEXT\)/);
});

test('replay groups: one per reading and kinds', () => {
  const g = replayGroups([good, covered, { ...covered, id: 'NA-0202', reading: 'python' }, { ...covered, id: 'NA-0203' }]);
  assert.deepEqual(g.map((x) => [x.reading, x.cases.map((c) => c.id)]), [['python', ['NA-0202']], ['standard', ['NA-0200', 'NA-0203']]]);
});

test('the replay list: the case page with its trace run\'s answers; a page or answers that are missing stop the run', async () => {
  const { listFor } = await import('./never-again-replay.mjs');
  const { mkdtempSync, mkdirSync, writeFileSync } = await import('node:fs');
  const { tmpdir } = await import('node:os');
  const root = mkdtempSync(join(tmpdir(), 'na-'));
  mkdirSync(join(root, 'watched-drops-v6d', 'x'), { recursive: true });
  writeFileSync(join(root, 'watched-drops-v6d', 'x', 'y.pdf'), '');
  const c = { ...covered, page: { ...covered.page, pdf: 'watched-drops-v6d/x/y.pdf' } };
  const traced = () => [{ file: 'y.pdf', answers: 'T/run/installed_1/y.pdf', pages: [1] }];
  assert.equal(listFor([c], root, 'T', traced), `${join(root, 'watched-drops-v6d', 'x', 'y.pdf')}\t1\tT/run/installed_1/y.pdf\n`);
  assert.throws(() => listFor([{ ...c, page: { ...c.page, page: 2 } }], root, 'T', traced), /no answers for y.pdf page 2/);
  assert.throws(() => listFor([c], root, 'T', () => []), /no answers/);
  assert.throws(() => listFor([{ ...c, page: { ...c.page, pdf: 'watched-drops-v6d/x/z.pdf' } }], root, 'T', traced), /no page/);
});

test('VISIBLE: no cover and no item for a person reaches into the place; a whole-page item is another value\'s', () => {
  const visible = { ...covered, id: 'NA-0300', expect: 'VISIBLE', kind: 'DATE_OF_BIRTH', page: { ...covered.page, box: [0.10, 0.20, 0.10, 0.012] } };
  const e = (outcome, box, kind = 'DRIVERS_LICENSE_NUMBER') => ({ kind, outcome, reason: outcome === 'person' ? 'X' : null, source: 'ai', box });
  assert.deepEqual(judge(visible, pageOf(e('visible', null))), { pass: true, seen: 'left readable' });
  assert.deepEqual(judge(visible, pageOf({ kind: 'ID_PAGE', outcome: 'person', reason: 'ID_PAGE', source: 'rule', wholePage: true })), { pass: true, seen: 'left readable' });
  assert.equal(judge(visible, pageOf(e('cover', [0.10, 0.208, 0.10, 0.02]))).pass, false, 'a cover reaching 0.004 into the row');
  assert.equal(judge(visible, pageOf(e('cover', [0.10, 0.211, 0.10, 0.02]))).pass, true, 'touching within the rounding');
  assert.deepEqual(judge(visible, pageOf(e('person', [0.12, 0.20, 0.05, 0.012], 'CREDIT_SCORE'))), { pass: false, seen: 'CREDIT_SCORE person X' });
  assert.equal(judge(visible, pageOf(e('cover', [0.5, 0.5, 0.1, 0.02]))).pass, true, 'elsewhere');
});

test('an open case (failed on arrival, its fix a backlog item) is shown but does not gate; passing, it can be closed', () => {
  assert.throws(() => checkCase({ ...covered, open: '' }), /backlog item/);
  const open = { ...covered, id: 'NA-0400', open: 'R27-A9' };
  assert.equal(checkCase(open), open);
  const none = { pages: [], stopped: [] };
  const v = verdicts([open, covered], none);
  assert.deepEqual([v.passed, v.failed, v.open, v.of], [0, 1, 1, 2]);
  assert.match(v.lines[0], /^NA-0400 FAIL .*page not replayed \(open: R27-A9\)$/);
  const record = { pages: [{ file: 'y.pdf', page: 1, entries: [{ kind: 'CREDIT_CARD_NUMBER', outcome: 'cover', reason: null, source: 'rule', box: [0.28, 0.79, 0.16, 0.014] }] }], stopped: [] };
  assert.match(verdicts([open], record).lines[0], /PASS .*\(open: R27-A9; passes now, can be closed\)$/);
  assert.equal(verdicts([open], none).failed, 0);
});

test('PERSON on a must-stay value: a person item passes, a cover over it fails (it is the wrong cover again)', () => {
  const stay = { ...covered, id: 'NA-0500', expect: 'PERSON', page: { ...covered.page, must_stay: true } };
  const at = [0.28, 0.79, 0.16, 0.014];
  assert.equal(judge(stay, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'person', reason: 'X', source: 'rule', box: at })).pass, true);
  assert.equal(judge(stay, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'cover', reason: null, source: 'rule', box: at })).pass, false);
  assert.equal(judge(stay, pageOf({ kind: 'CREDIT_CARD_NUMBER', outcome: 'person', reason: 'X', source: 'rule', box: at },
    { kind: 'CREDIT_CARD_NUMBER', outcome: 'cover', reason: null, source: 'rule', box: at })).pass, false);
});
