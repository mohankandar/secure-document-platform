// Task 0166: tests for owner-run's measures (node --test test-tools/owner-run/measures.test.mjs). Small made-up scorecards, no values.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { boxAccuracy, boxOnValue, falsePageChecks, measures, measuresMarkdown, personReasons, reasonSourceOf } from './measures.mjs';

test('a box is on its value when it covers the centre and half the area', () => {
  const value = [0.40, 0.10, 0.10, 0.02];
  assert.equal(boxOnValue([0.39, 0.095, 0.12, 0.03], value), true, 'covers it all');
  assert.equal(boxOnValue([0.44, 0.10, 0.10, 0.02], value), true, 'covers the centre and 60%');
  assert.equal(boxOnValue([0.46, 0.10, 0.10, 0.02], value), false, 'misses the centre');
  assert.equal(boxOnValue([0.449, 0.09, 0.002, 0.04], value), false, 'a thin box over the centre is not half');
  assert.equal(boxOnValue(null, value), false);
});

test('box accuracy counts covered values with a box only, by kind', () => {
  const values = [
    { kind: 'SSN', file: 'a.pdf', page: 1, box: [0.4, 0.1, 0.1, 0.02], state: 'covered' },
    { kind: 'SSN', file: 'a.pdf', page: 2, box: [0.4, 0.1, 0.1, 0.02], state: 'covered' },
    { kind: 'SSN', file: 'a.pdf', page: 1, box: [0.1, 0.5, 0.1, 0.02], state: 'missed' },
    { kind: 'DATE_OF_BIRTH', file: 'a.pdf', page: 1, state: 'covered' },
  ];
  const findings = [{ file: 'a.pdf', page: 1, kind: 'SSN', box: [0.4, 0.1, 0.1, 0.02] },
    { file: 'a.pdf', page: 2, kind: 'SSN', box: [0.7, 0.7, 0.1, 0.02] }];
  assert.deepEqual(boxAccuracy(values, findings), { SSN: { on: 1, off: 1 } });
});

test('a page check is false when its page holds no value of a kind turned on', () => {
  const values = [{ kind: 'SSN', file: 'a.pdf', page: 1 }, { kind: 'EIN', file: 'a.pdf', page: 2 },
    { kind: 'SSN', file: 'b.pdf', page: null }];
  const findings = [{ kind: 'UNREAD_PAGE', file: 'a.pdf', page: 1 }, { kind: 'UNREAD_PAGE', file: 'a.pdf', page: 2 },
    { kind: 'UNREAD_PAGE', file: 'a.pdf', page: 3 }, { kind: 'UNREAD_PAGE', file: 'b.pdf', page: 4 },
    { kind: 'SSN', file: 'a.pdf', page: 3 }];
  assert.equal(falsePageChecks(findings, values, ['SSN']), 2, 'page 2 (EIN is off) and page 3 (nothing)');
});

test('findings sent to a person are counted by kind and reason', () => {
  const findings = [{ kind: 'SSN', toPerson: true, reason: 'STRONG_SHAPE_NO_LABEL' },
    { kind: 'SSN', toPerson: true, reason: 'STRONG_SHAPE_NO_LABEL' }, { kind: 'SSN', toPerson: true, reason: '' },
    { kind: 'SSN', toPerson: false, reason: '' }, { kind: 'CVV', toPerson: true, reason: 'SHAPE_NOT_VALID' }];
  assert.deepEqual(personReasons(findings), { SSN: { STRONG_SHAPE_NO_LABEL: 2, 'no reason given': 1 },
    CVV: { SHAPE_NOT_VALID: 1 } });
});

/** A small round: before review (first) and as proposed (now). */
function round() {
  const file = (name, leaks, values, mustNot) => ({ file: name, leaks, v6: { values, mustNot } });
  const first = { files: [
    file('a.pdf', [], [{ kind: 'SSN', file: 'a.pdf', page: 1, state: 'covered' }, { kind: 'EIN', file: 'a.pdf', page: 1, state: 'covered' }],
      [{ what: 'loan number', state: 'kept' }]),
    file('b.pdf', [], [{ kind: 'SSN', file: 'b.pdf', page: 1, state: 'not delivered' }], []),
  ] };
  const now = { files: [
    first.files[0],
    file('b.pdf', [{ page: 1, kind: 'SSN', by: ['OCR'] }], [{ kind: 'SSN', file: 'b.pdf', page: 1, state: 'missed' }],
      [{ what: 'signing date', state: 'wrongly covered' }]),
  ] };
  const values = now.files.flatMap((f) => f.v6.values);
  const findings = [{ kind: 'SSN', file: 'a.pdf', page: 1, toPerson: false }, { kind: 'UNREAD_PAGE', file: 'b.pdf', page: 2, toPerson: true, reason: 'Page to check' }];
  const firstFindings = [...findings, { kind: 'SSN', file: 'b.pdf', page: 1, toPerson: true, reason: 'STRONG_SHAPE_NO_LABEL' }];
  return { now, first, kindsOn: ['SSN'], values, findings, firstFindings,
    mustNot: now.files.flatMap((f) => f.v6.mustNot), traps: [{ ok: true }, { ok: false }],
    timing: { visionPages: 3, roundSeconds: 120 }, cases: [{ seconds: 30 }, { seconds: 50 }, { seconds: null }],
    reasonSource: 'test' };
}

test('the measures per kind: leaks before and as proposed, covered automatically, person reasons, covered while off', () => {
  const m = measures(round());
  const ssn = m.rows.find((r) => r.kind === 'SSN');
  assert.deepEqual(ssn, { kind: 'SSN', on: true, values: 2, leaksBefore: 0, leaksProposed: 1, coveredAutomatically: 1,
    toPerson: { STRONG_SHAPE_NO_LABEL: 1 }, coveredWhileOff: null, box: null });
  const ein = m.rows.find((r) => r.kind === 'EIN');
  assert.equal(ein.on, false);
  assert.equal(ein.coveredWhileOff, 1, 'a kind turned off that was covered anyway');
  assert.equal(ein.leaksBefore, null, 'a kind that is off has no leaks to count');
  assert.deepEqual(m.mustNot, { total: 2, wronglyCovered: 1, readingDiffers: 0 });
  assert.equal(m.falsePageChecks, 1);
  assert.deepEqual(m.traps, { ok: 1, total: 2 });
  assert.equal(m.caseMedianSeconds, 50);
});

test('without a first scorecard (before review) there is no "as proposed" column', () => {
  const r = round();
  const m = measures({ ...r, now: r.first, first: null, findings: r.firstFindings });
  assert.equal(m.rows.find((x) => x.kind === 'SSN').leaksProposed, null);
});

test('the Markdown table has one row per kind and holds no value', () => {
  const lines = measuresMarkdown(measures(round()), 'test');
  const table = lines.filter((l) => l.startsWith('| SSN') || l.startsWith('| EIN'));
  assert.equal(table.length, 2);
  assert.match(table.find((l) => l.startsWith('| SSN')), /\| SSN \| yes \| 2 \| 0 \| 1 \| 1 \| STRONG_SHAPE_NO_LABEL 1 \| - \| - \|/);
  assert.ok(lines.some((l) => l.includes('False page checks') && l.includes('1 of 1 page checks')));
  assert.ok(!lines.join('\n').match(/\d{3}-\d{2}-\d{4}/), 'no SSN-shaped text');
});

test('v7x: values expected to reach a person and pages expected to be checked are measured, not counted as false', () => {
  const r = round();
  const expectedPerson = [{ kind: 'SSN', file: 'b.pdf', page: 1, reason: 'STRONG_SHAPE_NO_LABEL' },
    { kind: 'SSN', file: 'a.pdf', page: 1, reason: 'OTHER_LABEL_CLAIMS' }];
  const expectedPageChecks = [{ file: 'b.pdf', page: 2 }];
  const m = measures({ ...r, expectedPerson, expectedPageChecks });
  assert.deepEqual(m.expectedPerson, { total: 2, reached: 1, byReason: { STRONG_SHAPE_NO_LABEL: 1, OTHER_LABEL_CLAIMS: 1 } });
  assert.deepEqual(m.expectedPageChecks, { total: 1, there: 1 });
  assert.equal(m.falsePageChecks, 0, 'an expected page check is not a false one');
  const lines = measuresMarkdown(m, 'v7x').join('\n');
  assert.match(lines, /Expected to reach a person \(OTHER_LABEL_CLAIMS 1, STRONG_SHAPE_NO_LABEL 1\) \| 1 of 2/);
  assert.match(lines, /Expected page checks \| 1 of 1 there/);
});

test('the reason source names where each reason came from (the column may exist and be empty)', () => {
  const f = (from) => ({ toPerson: true, reasonFrom: from });
  assert.equal(reasonSourceOf([]), 'no finding went to a person');
  assert.equal(reasonSourceOf([f('finding'), f('finding'), { toPerson: false }]), "the finding's reason code");
  assert.equal(reasonSourceOf([f('review'), f('review')]), "Review's reason: the build stored no reason code on these findings");
  assert.equal(reasonSourceOf([f('finding'), f('review'), f('review')]), "the finding's reason code for 1, Review's reason for 2");
});
