import assert from 'node:assert/strict';
import { test } from 'node:test';
import { coversOf, idFilesOf, isIdType, stepsAt, workTen, workTenBlock, doubtfulLeftVisible, markTrueReview } from './work10.mjs';

test('ID card pages are licences, passport data pages and national ID cards; a form with ID pictures is not one', () => {
  assert.ok(isIdType('US driver license copy, AK (image)'));
  assert.ok(isIdType('Foreign driving licence, CAN (image)'));
  assert.ok(isIdType('Foreign passport data page, DEU (image)'));
  assert.ok(isIdType('Passport data page (image)'));
  assert.ok(isIdType('Foreign national ID card, NLD (image)'));
  assert.ok(!isIdType('ID and payment verification (pictures inside the page)'));
  assert.ok(!isIdType('State disclosure (signed)'));
  assert.deepEqual([...idFilesOf({ documents: [{ file: 'a-07-us-dl.pdf', type: 'US driver license copy, CT (image)' },
    { file: 'a-02-sd.pdf', type: 'State disclosure (signed)' }] })], ['a-07-us-dl.pdf']);
});

const ids = new Set(['c1-06-us-dl.pdf']);
const proposed = { files: [
  { file: 'c1-02-sd.pdf', v6: { values: [{ kind: 'CREDIT_CARD_NUMBER', page: 1, state: 'missed' }, { kind: 'SSN', page: 1, state: 'covered' }],
    mustNot: [{ what: 'signing date', page: 1, state: 'wrongly covered' }, { what: 'phone', page: 1, state: 'kept' }] } },
  { file: 'c1-06-us-dl.pdf', v6: { values: [{ kind: 'DRIVERS_LICENSE_NUMBER', page: 1, state: 'missed' }],
    mustNot: [{ what: 'document discriminator', page: 1, state: 'wrongly covered' }] } },
] };
const before = { drops: [
  { name: 'c1', packageId: 'p1', status: 'PENDING_REVIEW', fieldCheck: { state: 'CLEAR' }, findings: { list: [
    { file: 'c1-06-us-dl.pdf', page: 1, kind: 'DRIVERS_LICENSE_NUMBER', toPerson: true, detector: 'vision', reason: 'CHARACTERS_UNSURE' }] } },
  { name: 'c2', packageId: 'p2', status: 'PENDING_REVIEW', fieldCheck: { state: 'CLEAR' }, findings: { list: [
    { file: 'c2-05-fed.pdf', page: 2, kind: 'SSN', toPerson: true, detector: 'own-label-rule', reason: 'OTHER_LABEL_CLAIMS' },
    { file: 'c2-05-fed.pdf', page: 2, kind: 'SSN', toPerson: false, detector: 'own-label-rule' }] } },
  { name: 'c3', packageId: 'p3', status: 'PENDING_REVIEW', fieldCheck: { state: 'HELD' }, findings: { list: [] } },
  { name: 'c4', packageId: 'p4', status: 'FAILED', findings: { list: [{ file: 'c4-01.pdf', page: 1, toPerson: true }] } },
  { name: 'c5', packageId: 'p5', status: 'COMPLETED', findings: { list: [] } },
] };

test('only non-ID pages count: leaks and wrong covers on an ID page are left out', () => {
  const w = workTen(before, proposed, ids);
  assert.equal(w.nonIdLeaks, 1);
  assert.deepEqual(w.leaks, [{ file: 'c1-02-sd.pdf', page: 1, kind: 'CREDIT_CARD_NUMBER' }]);
  assert.equal(w.nonIdWrong, 1);
  assert.equal(w.wrong[0].kind, 'signing date');
});

test('a contract in Review counts only for a non-ID item or its field check; ID-only Review is counted apart', () => {
  const w = workTen(before, proposed, ids);
  assert.equal(w.nonIdReviewContracts, 2); // c2 (an SSN item) and c3 (field check); c1 has only an ID page item
  assert.equal(w.idPagesToReview, 1);
  assert.deepEqual(w.review.map((r) => r.contract), ['c2', 'c3']);
  assert.equal(w.review[0].reason, 'own-label-rule · OTHER_LABEL_CLAIMS');
  assert.deepEqual(w.stops, ['c4']); // a stopped case is IT's, never Review
});

test('the block names the goal and the four numbers', () => {
  const lines = workTenBlock(workTen(before, proposed, ids), true).join('\n');
  assert.match(lines, /goal 0, 0, 0/);
  assert.match(lines, /\| Non-ID leaks as proposed \| 1 \|/);
  assert.match(lines, /\| ID pages to review \(not counted\) \| 1 \|/);
});

test('no card: all zero, nothing listed (fail closed is the caller\'s: it refuses a run with no cards)', () => {
  const w = workTen(null, null, ids);
  assert.equal(w.nonIdLeaks + w.nonIdWrong + w.nonIdReviewContracts + w.idPagesToReview, 0);
});

test('the ID-page hold counts on the ID line even on a page the key does not type as ID (A 09:37)', () => {
  const held = { drops: [{ name: 'c6', packageId: 'p6', status: 'PENDING_REVIEW', fieldCheck: { state: 'CLEAR' }, findings: { list: [
    { file: 'c6-03-id-payment-verification.pdf', page: 1, kind: 'UNREAD_PAGE', toPerson: true, detector: 'id-page-check', reason: 'ID_PAGE_TO_PERSON' }] } }] };
  const w = workTen(held, { files: [] }, new Set());
  assert.equal(w.nonIdReviewContracts, 0);
  assert.equal(w.idPagesToReview, 1);
});

test('a file not delivered as proposed, or a value the scorer could not judge, is listed, never read as clean', () => {
  const p = { files: [
    { file: '736691810814-09-federal-disclosure.pdf', v6: { values: [], mustNot: [{ what: 'look-alike', page: 1, state: 'not delivered' }] } },
    { file: '738613523485-01-ts-credit-app.pdf', v6: { values: [{ kind: 'SSN', page: 1, state: 'unknown' }], mustNot: [] } },
  ] };
  const w = workTen({ drops: [] }, p, new Set());
  assert.deepEqual(w.notDelivered, ['736691810814']);
  assert.deepEqual(w.notScored, [{ file: '738613523485-01-ts-credit-app.pdf', page: 1, kind: 'SSN', state: 'unknown' }]);
  assert.match(workTenBlock(w).join('\n'), /not delivered as proposed \(not scored\)\s+1/);
});

test('a contract that stops after its proposals were accepted is a stop too', () => {
  const w = workTen({ drops: [{ name: 'c7', packageId: 'p7', status: 'PENDING_REVIEW', findings: { list: [] } }] },
    { files: [], drops: [{ name: 'c7', packageId: 'p7', status: 'FAILED' }] }, new Set());
  assert.deepEqual(w.stops, ['c7']);
});

test('the cover list from the page trace: the step of each cover at its place, at the last moment', () => {
  const md = ['# page', '## reading.ocr  ', '- **box**: [0,0,1,1]',
    '## redaction.targets  ', '`t`', '', '- **moment**: BEFORE_REVIEW', '- **kind**: SSN', '- **step**: finding:own-label-rule', '- **box**: [0.1,0.1,0.2,0.02]',
    '## redaction.targets  ', '- **moment**: FINAL', '- **kind**: SSN', '- **step**: finding:own-label-rule', '- **box**: [0.1,0.1,0.2,0.02]',
    '## redaction.targets  ', '- **moment**: FINAL', '- **kind**: CREDIT_CARD_NUMBER', '- **step**: turnedLineCopy', '- **box**: [0.5,0.5,0.1,0.3]',
  ].join('\n');
  const covers = coversOf(md);
  assert.equal(covers.length, 3);
  assert.deepEqual(stepsAt(covers, [0.55, 0.6, 0.05, 0.02]), ['turnedLineCopy (CREDIT_CARD_NUMBER)']);
  assert.deepEqual(stepsAt(covers, [0.15, 0.105, 0.05, 0.01]), ['finding:own-label-rule (SSN)']);
  assert.deepEqual(stepsAt(covers, [0.9, 0.9, 0.05, 0.01]), []);
  assert.deepEqual(stepsAt(covers, null), []);
});

test('a wrong cover keeps the place and finding from the scorer', () => {
  const p = { files: [{ file: 'a-01.pdf', v6: { values: [], mustNot: [{ what: 'phone', page: 1, state: 'wrongly covered', box: [0.1, 0.2, 0.1, 0.01], finding: { kind: 'DRIVERS_LICENSE_NUMBER', detector: 'own-label-rule' } }] } }] };
  const w = workTen({ drops: [] }, p, new Set());
  assert.deepEqual(w.wrong[0].box, [0.1, 0.2, 0.1, 0.01]);
  assert.equal(w.wrong[0].finding.detector, 'own-label-rule');
});

test('doubtful values left visible: doubtful, scored covered, no cover over the key place; once per place', () => {
  const key = { documents: [{ file: '111111111111-04-wy.pdf', expected: [['SSN', 'a', 1], ['Card', 'b', 1], ['SSN', 'a', 1], ['DOB', 'c', 1]],
    places: [{ list: 'expected', i: 0, value_box: [0.1, 0.1, 0.1, 0.02] }, { list: 'expected', i: 1, value_box: [0.3, 0.5, 0.2, 0.02] },
      { list: 'expected', i: 2, value_box: [0.1, 0.1, 0.1, 0.02] }] }] };
  const marks = { values: ['0', '1', '2', '3'].map((i) => ({ id: `E-111111111111-04-${i}`, list: 'expected', readable: i === '3' ? 'yes' : 'doubtful' })) };
  const scored = (states, findings) => ({ files: [{ file: '111111111111-04-wy.pdf', v6: { values: states.map((state, i) => ({ kind: ['SSN', 'CARD', 'SSN', 'DOB'][i], page: 1, state })) } }],
    drops: [{ findings: { list: findings } }] });
  const cover = { file: '111111111111-04-wy.pdf', page: 1, status: 'REDACTED', box: [0.29, 0.49, 0.22, 0.04] };
  // The SSN printed twice shares one place: counted once. The card is covered by a finding: not listed.
  let r = doubtfulLeftVisible(scored(['covered', 'covered', 'covered', 'covered'], [cover]), key, marks, new Set());
  assert.deepEqual(r.visible.map((x) => x.kind), ['SSN']);
  // Without the cover the card is left visible too; a missed value is a leak, never listed here.
  r = doubtfulLeftVisible(scored(['missed', 'covered', 'covered', 'covered'], []), key, marks, new Set());
  assert.deepEqual(r.visible.map((x) => x.kind), ['CARD', 'SSN']);
  // A page whose scored values don't match the key's count is not guessed.
  r = doubtfulLeftVisible(scored(['covered', 'covered'], []), key, marks, new Set());
  assert.deepEqual(r.visible, []);
  assert.deepEqual(r.notMatched, ['111111111111-04-wy.pdf#1']);
});

test('true review: a contract whose every Review item is on a not-readable page (owner 14 Dec 19:39)', () => {
  const marks = { pages: [{ id: 'a.pdf#p2', mark: 'not readable' }, { id: 'b.pdf#p1', mark: 'readable except named areas' }] };
  const w = { review: [
    { contract: 'c1', file: 'a.pdf', page: 2, kind: 'UNREAD_PAGE' },
    { contract: 'c2', file: 'a.pdf', page: 2, kind: 'UNREAD_PAGE' },
    { contract: 'c2', file: 'b.pdf', page: 1, kind: 'SSN' },
    { contract: 'c3', file: '-', page: '-', kind: 'field check' },
  ] };
  markTrueReview(w, marks);
  assert.deepEqual(w.review.map((x) => x.trueReview), [true, true, false, false]);
  assert.equal(w.trueReviewContracts, 1);
  assert.equal(w.reviewLeftContracts, 2);
  const block = workTenBlock({ ...w, nonIdLeaks: 0, nonIdWrong: 0, nonIdReviewContracts: 3, idPagesToReview: 0, stops: [], notDelivered: [], notScored: [] });
  assert.ok(block.some((l) => /of which true review/.test(l) && /\b1$/.test(l)));
  assert.ok(block.some((l) => /review left \(goal 0\)/.test(l) && /\b2$/.test(l)));
});
