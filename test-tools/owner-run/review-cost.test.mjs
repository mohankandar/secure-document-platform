// Task 0183: tests for the benchmark report's leaks, over-redaction and Review cost
// (node --test test-tools/owner-run/review-cost.test.mjs). Small made-up scorecards, no real values.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { attribute, benchmarkMarkdown, coveredAt, findingText, pipelineWaits, placeInWord, placeNear, placeOfValue, reviewCost, setFigures } from './review-cost.mjs';

const w = (text, l, t = 0.3) => ({ text, box: [l, t, 0.01 * text.length, 0.012] });

test('a value is placed on the shortest run of OCR words that holds it', () => {
  const words = [w('SSN', 0.10), w('XXX-XX-5130', 0.20), w('Pay', 0.40), w('Date', 0.45)];
  const near = (a, b) => a.every((x, i) => Math.abs(x - b[i]) < 1e-9);
  assert.ok(near(placeOfValue(words, 'XXX-XX-5130'), [0.20, 0.3, 0.11, 0.012]));
  // Split by OCR over two words: both are the place.
  const split = [w('Acct', 0.1), w('0044', 0.2), w('17733', 0.25)];
  const box = placeOfValue(split, '004417733');
  assert.equal(box[0], 0.2);
  assert.ok(Math.abs(box[2] - 0.1) < 1e-9);
  assert.equal(placeOfValue(words, '999-99-9999'), null, 'not read: no place');
  assert.equal(placeOfValue(words, '12'), null, 'too short to place');
});

test('a leak or a covered must-not value names the finding at its place, its own kind first', () => {
  const findings = [
    { file: 'a.pdf', page: 1, kind: 'DATE_OF_BIRTH', detector: 'vision', status: 'REDACTED', reason: '', box: [0.19, 0.29, 0.2, 0.03] },
    { file: 'a.pdf', page: 1, kind: 'SSN', detector: 'own-label-rule', status: 'DISMISSED', reason: 'OTHER_LABEL_CLAIMS', box: [0.2, 0.3, 0.1, 0.012] },
    { file: 'a.pdf', page: 2, kind: 'SSN', detector: 'ai', status: 'REDACTED', reason: '', box: [0.2, 0.3, 0.1, 0.012] },
  ];
  assert.deepEqual(attribute(findings, { file: 'a.pdf', page: 1, kind: 'SSN', box: [0.2, 0.3, 0.11, 0.012] }),
    { kind: 'SSN', detector: 'own-label-rule', status: 'DISMISSED', reason: 'OTHER_LABEL_CLAIMS', by: 'place' });
  assert.equal(attribute(findings, { file: 'a.pdf', page: 1, kind: 'SSN', box: [0.7, 0.7, 0.1, 0.01] }), null, 'nothing there');
  assert.equal(attribute(findings, { file: 'a.pdf', page: 2, kind: 'SSN', box: null }).by, 'kind on page');
  assert.equal(findingText({ finding: null, placed: false }), 'no finding; value not placed by OCR');
  assert.equal(findingText({ finding: null }), 'no finding there');
});

const finding = (reason, detector) => ({ toPerson: true, reason, detector, kind: 'SSN' });
const kase = (name, toPerson, fieldCheck = null, status = 'PENDING_REVIEW') => ({ name, packageId: name, status, fieldCheck,
  findings: { list: toPerson, toPerson: toPerson.length } });

test('Review cost: items, cases, and the cases a cause alone sends to Review; hold traps apart', () => {
  const cases = [
    kase('v6d-01', [finding('CHARACTERS_UNSURE', 'vision')]),
    kase('v6d-02', [], { state: 'HELD' }),
    kase('v6d-03', [finding('CHARACTERS_UNSURE', 'vision'), finding('CHARACTERS_UNSURE', 'vision'), finding('LEFT_READABLE', 'final-check')]),
    kase('v6d-04', [finding('LABEL_NOT_RECOGNISED', 'ai')], { state: 'HELD' }),
    kase('v6d-05', [], { state: 'CLEAR' }, 'COMPLETED'),
  ];
  const r = reviewCost(cases, ['v6d-02']);
  assert.equal(r.cases, 5);
  assert.equal(r.inReview, 4);
  assert.equal(r.counted, 3, 'the hold trap held only by the field check is not counted');
  assert.deepEqual(r.rows[0], { reason: 'CHARACTERS_UNSURE', detector: 'vision', items: 3, cases: ['v6d-01', 'v6d-03'], alone: ['v6d-01'] });
  assert.deepEqual(r.rows.find((x) => x.reason === 'LABEL_NOT_RECOGNISED').alone, [], 'not alone: the field check holds it too');
  assert.deepEqual(r.fieldCheckHolds, [{ drop: 'v6d-02', trap: true, only: true }, { drop: 'v6d-04', trap: false, only: false }]);
});

test('PIPELINE_STATUS lines give the most jobs waiting at once and the mean, per stage', () => {
  const log = 'x PIPELINE_STATUS TEXT=waiting:0/running:1 FIND=waiting:4/running:2 VISION=waiting:6/running:1 aiInFlight=2\n'
    + 'y PIPELINE_STATUS TEXT=waiting:0/running:0 FIND=waiting:1/running:2 VISION=waiting:9/running:1 aiInFlight=1\n';
  const p = pipelineWaits(log);
  assert.equal(p.lines, 2);
  assert.deepEqual(p.byStage.FIND, { max: 4, mean: 2.5 });
  assert.deepEqual(p.byStage.VISION, { max: 9, mean: 7.5 });
  assert.deepEqual(pipelineWaits('').byStage, {});
});

test('a benchmark sums the sets against the targets', () => {
  const card = (set, leaks, wrongly, cases) => ({ set, round: 'r', commit: 'c', drops: cases,
    files: [{ file: `${set}.pdf`, leaks, v6: { mustNot: wrongly } }],
    timing: { roundSeconds: 100, stages: [{ stage: 'FIND', jobs: 3, working: 10, waiting: 5 }], waits: pipelineWaits('') } });
  const clean = setFigures(card('v6d', [], [], [kase('v6d-01', [finding('CHARACTERS_UNSURE', 'vision')])]), null, []);
  const leaky = setFigures(card('real-v3', [{ page: 1, kind: 'SSN', by: ['OCR'], finding: null, placed: true }],
    [{ what: 'contract number', page: 2, state: 'wrongly covered', finding: { kind: 'BANK_ACCOUNT_NUMBER', detector: 'ai', status: 'REDACTED', reason: '', by: 'place' } }], []), null, []);
  assert.equal(leaky.leaksBefore.length, 1);
  assert.equal(leaky.overBefore.length, 1);
  const md = benchmarkMarkdown([clean, leaky], 'Shared benchmark');
  assert.match(md, /\| \*\*Total\*\* \| \| \*\*1\*\* \| \*\*1\*\* \| \*\*1\*\* \| \*\*1\*\* \(at most 0\) \| 200 \|/);
  assert.match(md, /Targets: \*\*not met\*\*/);
  assert.match(md, /\| real-v3\.pdf \| 2 \| contract number \| - \| BANK_ACCOUNT_NUMBER · ai · REDACTED \|/);
  assert.match(md, /\| CHARACTERS_UNSURE \| vision \| 1 \| 1 \| 1: v6d-01 \|/);
  assert.doesNotMatch(md, /5130|004417733/, 'no value in the report');
});

test('a set reported apart is shown on its own and left out of the totals and targets', () => {
  const card = (set, leaks) => ({ set, round: 'r', commit: 'c', drops: [kase(`${set}-01`, [finding('CHARACTERS_UNSURE', 'vision')])],
    files: [{ file: `${set}.pdf`, leaks, v6: { mustNot: [] } }],
    timing: { roundSeconds: 100, stages: [], waits: pipelineWaits('') } });
  const counted = setFigures(card('v6d', []), null, []);
  const apart = { ...setFigures(card('v6d-layered', [{ page: 1, kind: 'SSN', by: ['OCR'], finding: null, placed: true }]), null, []), apart: true };
  const md = benchmarkMarkdown([counted, apart], 'Shared benchmark');
  assert.match(md, /\| \*\*Total\*\* \| \| \*\*1\*\* \| \*\*0\*\* \| \*\*0\*\* \| \*\*1\*\* \(at most 0\) \| 100 \|/);
  // Owner 4 Dec 17:37: at most 10% to Review; 138 cases allow 13, and 13 meets it with 0 leaks and 0 over-redaction.
  const many = (n, inReview) => ({ ...setFigures(card('v6d', []), null, []), review: { cases: n, counted: inReview, rows: [], fieldCheckHolds: [] } });
  assert.match(benchmarkMarkdown([many(138, 13)]), /\*\*13\*\* \(at most 13\)[\s\S]*Targets: \*\*met\*\*/);
  assert.match(benchmarkMarkdown([many(138, 14)]), /Targets: \*\*not met\*\*/);
  assert.match(md, /## Reported apart \(not in the totals or the targets\)/);
  assert.match(md, /\| v6d-layered \| r \| 1 \| 1 \/ - \| 0 \/ - \| 1 \| 100 \|/);
  assert.match(md, /## Set v6d-layered \(apart\)/);
  assert.match(md, /\| CHARACTERS_UNSURE \| vision \| 1 \| 1 \| 1: v6d-01 \|/, 'the summed cost has the counted set only');
});

test('task 0199: an MRZ line value is placed on its own part of the line and judged covered by place', () => {
  // A made-up MRZ line 2 as one OCR word: number (10 with its check digit), country, date of birth...
  const line = { text: 'L898902C36UTO7408122F1204159', box: [0.1, 0.5, 0.56, 0.02] };
  const words = [{ text: 'P<UTOERIKSSON', box: [0.1, 0.47, 0.3, 0.02] }, line];
  const number = placeInWord(words, 'L898902C36');
  const near = (a, b) => a.every((x, i) => Math.abs(x - b[i]) < 1e-9);
  assert.ok(near(number, [0.1, 0.5, 0.2, 0.02]), String(number));
  const dob = placeInWord(words, '740812');
  assert.ok(near(dob, [0.1 + 0.02 * 13, 0.5, 0.12, 0.02]), String(dob));
  const findings = [{ file: 'p.pdf', page: 1, kind: 'DATE_OF_BIRTH', status: 'REDACTED', box: dob }];
  assert.equal(coveredAt(findings, { file: 'p.pdf', page: 1, box: number }), false, 'the DOB cover is not on the number');
  assert.equal(coveredAt(findings, { file: 'p.pdf', page: 1, box: dob }), true);
  // A finding for a person (not REDACTED), another page or file: no cover.
  assert.equal(coveredAt([{ ...findings[0], status: 'DETECTED' }], { file: 'p.pdf', page: 1, box: dob }), false);
  assert.equal(coveredAt(findings, { file: 'p.pdf', page: 2, box: dob }), false);
  // A whole-line cover covers the number.
  assert.equal(coveredAt([{ ...findings[0], box: line.box }], { file: 'p.pdf', page: 1, box: number }), true);
  // Over several words, or not read: as placeOfValue.
  assert.equal(placeInWord(words, '999999'), null);
  // Fillers take their places (benchmark 20261204-111120, v6d-08: dropping them made the number's place 0.214 wide,
  // reaching the date of birth's cover): 44 places, the number the first 10.
  const full = { text: 'L898902C36UTO7408122F1204159<<<<<<<<<<123406', box: [0.1, 0.5, 0.88, 0.02] };
  const inFull = placeInWord([full], 'L898902C36');
  assert.ok(near(inFull, [0.1, 0.5, 0.2, 0.02]), String(inFull));
  const afterFillers = placeInWord([full], '123406');
  assert.ok(near(afterFillers, [0.1 + 0.02 * 38, 0.5, 0.12, 0.02]), String(afterFillers));
});

test('task 0203: a must-not value is placed with one character read wrong, dropped or added, at one place only', () => {
  const near = (a, b) => a && a.every((x, i) => Math.abs(x - b[i]) < 1e-9);
  const words = [{ text: 'Phone', box: [0.5, 0.3, 0.05, 0.02] }, { text: "(663)'555-0167", box: [0.6, 0.3, 0.1, 0.02] },
    { text: 'Fax', box: [0.5, 0.4, 0.03, 0.02] }, { text: '(407)', box: [0.6, 0.4, 0.03, 0.02] }, { text: '§55-0159', box: [0.64, 0.4, 0.06, 0.02] }];
  // A stamp across the phone: one digit read wrong (v6d-06), one read as a mark that condensing drops (v6-06).
  assert.ok(near(placeNear(words, '(563) 555-0167'), [0.6, 0.3, 0.1, 0.02]));
  assert.ok(near(placeNear(words, '(407) 555-0159'), [0.6, 0.4, 0.1, 0.02]));
  // Two edits, a short value, or two places that match with one edit: no place (the reading test stays).
  assert.equal(placeNear(words, '(564) 556-0167'), null);
  assert.equal(placeNear(words, '555-018'), null, 'under 7 letters and digits: exact only');
  const twice = [{ text: '555-0161', box: [0.1, 0.1, 0.1, 0.02] }, { text: '555-0162', box: [0.1, 0.5, 0.1, 0.02] }];
  assert.equal(placeNear(twice, '555-0163'), null);
  // A cover over a tenth of the place counts; a cover grazing its edge does not (COVER_SHARE in owner-run is 0.1).
  const place = [0.6, 0.3, 0.1, 0.02];
  const cover = (box) => [{ file: 'p.pdf', page: 1, status: 'REDACTED', box }];
  assert.equal(coveredAt(cover([0.6, 0.319, 0.1, 0.02]), { file: 'p.pdf', page: 1, box: place }, 0.1), false, 'a twentieth of the height grazed');
  assert.equal(coveredAt(cover([0.6, 0.31, 0.1, 0.02]), { file: 'p.pdf', page: 1, box: place }, 0.1), true, 'half the height');
});
