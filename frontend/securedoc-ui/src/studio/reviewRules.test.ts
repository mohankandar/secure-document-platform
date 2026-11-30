import assert from 'node:assert/strict';
import test from 'node:test';
import { alreadyDecidedText, bulkButtonText, bulkConfirmBody, bulkUnplacedNote, bulkConfirmTitle, bulkPlan, bulkResultText, bulkWaitingText, heldCheckNotice, heldChecksInView, isAlreadyDecided, maskFoundText, nextZoom, fitWidth, FIT_MAX_PERCENT, OWN_FIELD_CHECK_LINE } from './reviewRules.ts';
import { whyAsked } from './words.ts';

const item = (findingId: string, packageId: string, entityType: string, hasBoundingBox = true) =>
  ({ findingId, packageId, entityType, hasBoundingBox });

test('bulk: counts only the same type in the same case', () => {
  const selected = item('a', 'case-1', 'SSN');
  const items = [
    selected,
    item('b', 'case-1', 'SSN'),
    item('c', 'case-1', 'US_SSN'), // alias of the same type
    item('d', 'case-1', 'DATE_OF_BIRTH'), // other type
    item('e', 'case-2', 'SSN'), // other case
  ];
  const plan = bulkPlan(items, selected)!;
  assert.deepEqual(plan.all.map((i) => i.findingId), ['a', 'b', 'c']);
  assert.equal(bulkWaitingText(plan), '2 more Social Security Numbers are waiting in this case.');
  assert.equal(bulkButtonText(plan), 'Redact all 3 like this');
});

test('bulk: not offered when no other finding of the type waits in the case', () => {
  const selected = item('a', 'case-1', 'SSN');
  assert.equal(bulkPlan([selected, item('d', 'case-1', 'CREDIT_SCORE'), item('e', 'case-2', 'SSN')], selected), null);
  assert.equal(bulkPlan([], null), null);
});

test('bulk: skips findings whose place is not found; a drawn mark places the selected one', () => {
  const selected = item('a', 'case-1', 'DATE_OF_BIRTH', false);
  const items = [selected, item('b', 'case-1', 'DATE_OF_BIRTH'), item('c', 'case-1', 'DATE_OF_BIRTH', false)];

  const plan = bulkPlan(items, selected)!;
  assert.deepEqual(plan.toRedact.map((i) => i.findingId), ['b']);
  assert.deepEqual(plan.skipped.map((i) => i.findingId), ['a', 'c']);
  assert.equal(bulkWaitingText(plan), '2 more Dates of birth are waiting in this case.');

  const marked = bulkPlan(items, selected, true)!;
  assert.deepEqual(marked.toRedact.map((i) => i.findingId), ['a', 'b']);
  assert.deepEqual(marked.skipped.map((i) => i.findingId), ['c']);
});

test('bulk: one more uses the singular', () => {
  const selected = item('a', 'case-1', 'SSN');
  assert.equal(bulkWaitingText(bulkPlan([selected, item('b', 'case-1', 'SSN')], selected)!),
    '1 more Social Security Number is waiting in this case.');
});

test('bulk: the confirmation names how many will be redacted and the type', () => {
  const selected = item('a', 'case-1', 'SSN');
  const plan = bulkPlan([selected, item('b', 'case-1', 'SSN'), item('c', 'case-1', 'SSN', false)], selected)!;
  assert.equal(bulkConfirmTitle(plan), 'Redact 2 Social Security Number findings?');
  assert.equal(bulkConfirmBody(plan), 'Each one is redacted and recorded as its own decision. 1 has no place on the page and is not part of this: the case is not delivered until someone marks its place or keeps it visible.');
  const one = bulkPlan([item('x', 'case-1', 'CREDIT_SCORE', false), item('y', 'case-1', 'CREDIT_SCORE')], item('x', 'case-1', 'CREDIT_SCORE', false))!;
  assert.equal(bulkConfirmTitle(one), 'Redact 1 Credit score finding?');
});

test('bulk: the result says what was skipped and what failed', () => {
  assert.equal(bulkResultText(3, 0, 0), 'Redacted 3 findings.');
  assert.equal(bulkResultText(1, 1, 0), 'Redacted 1 finding. 1 has no place on the page and is still waiting: the case is not delivered until someone marks its place or keeps it visible.');
  assert.equal(bulkResultText(2, 2, 1), 'Redacted 2 findings. 2 have no place on the page and are still waiting: the case is not delivered until someone marks their place or keeps them visible. 1 could not be saved and stays in the queue.');
});

test('queue text: last 4 only from 8 characters; shorter values masked in full', () => {
  assert.equal(maskFoundText('412-55-0193'), '••••0193');
  assert.equal(maskFoundText('4532 0151 1283 0366'), '••••0366');
  assert.equal(maskFoundText('12345678'), '••••5678', '8 characters: last 4 shown');
  assert.equal(maskFoundText('1234567'), '••••', '7 characters: masked in full');
  assert.equal(maskFoundText('3/4/79'), '••••');
  assert.equal(maskFoundText('712'), '••••');
  assert.equal(maskFoundText(''), null);
  assert.equal(maskFoundText(undefined), null);
  assert.ok(!maskFoundText('412-55-0193')!.includes('412'));
});

test('why a person is asked names the policy level', () => {
  assert.equal(whyAsked('LOW_CONFIDENCE', 0.62, 0.85),
    'LexaVault is 62% sure this is sensitive. Your policy redacts automatically from 85%, so a person decides.');
  assert.equal(whyAsked('LOW_CONFIDENCE', 0.62, null),
    'LexaVault is 62% sure this is sensitive. That is below your policy’s level for automatic redaction, so a person decides.');
  assert.match(whyAsked('LOCATION_UNCERTAIN', 0.9, 0.85), /not its exact place/);
  assert.match(whyAsked('POLICY_REVIEW', 0.97, 0.85), /^LexaVault is 97% sure/);
});

test('zoom steps up and down and stops at the ends', () => {
  assert.equal(nextZoom(100, 1), 125);
  assert.equal(nextZoom(100, -1), 75);
  assert.equal(nextZoom(88, 1), 100, 'from a fit percentage to the next step');
  assert.equal(nextZoom(88, -1), 75);
  assert.equal(nextZoom(300, 1), 300);
  assert.equal(nextZoom(50, -1), 50);
});

test('"Fit" fills the viewer width, up to 150% of the page (U020)', () => {
  assert.equal(FIT_MAX_PERCENT, 150);
  assert.equal(fitWidth(816), 'min(100%, 1224px)');
  assert.equal(fitWidth(0), null);
  assert.equal(fitWidth(Number.NaN), null);
});

/* ---------- Task 0023 D5 (#160): "already decided by someone else" ---------- */

test('0023 D5: only HTTP 409 with errorCode REVIEW_ALREADY_DECIDED counts as already decided', () => {
  assert.equal(isAlreadyDecided({ httpStatus: 409, errorCode: 'REVIEW_ALREADY_DECIDED', message: 'x' }), true);
  // The old check looked for code "CONFLICT", which no backend sends: never again a match.
  assert.equal(isAlreadyDecided({ httpStatus: 409, code: 'CONFLICT' }), false);
  assert.equal(isAlreadyDecided({ httpStatus: 409, errorCode: 'CONFLICT' }), false);
  assert.equal(isAlreadyDecided({ httpStatus: 409 }), false);
  assert.equal(isAlreadyDecided({ httpStatus: 400, errorCode: 'REVIEW_ALREADY_DECIDED' }), false);
  assert.equal(isAlreadyDecided({ httpStatus: 409, errorCode: 'review_already_decided' }), false);
  assert.equal(isAlreadyDecided({ httpStatus: 400, errorCode: 'VALIDATION_ERROR' }), false);
  assert.equal(isAlreadyDecided(new Error('REVIEW_ALREADY_DECIDED')), false);
  assert.equal(isAlreadyDecided(null), false);
  assert.equal(isAlreadyDecided(undefined), false);
});

test('0023 D5: the message is fixed wording (never the server text)', () => {
  assert.equal(alreadyDecidedText(true), 'Someone else already decided this finding. Moved to the next one.');
  assert.equal(alreadyDecidedText(false), 'Someone else already decided this finding.');
});

test('0023 D5: Redact all like this counts findings someone else already decided on their own', () => {
  assert.equal(bulkResultText(2, 0, 0, 1), 'Redacted 2 findings. 1 was already decided by someone else.');
  assert.equal(bulkResultText(1, 1, 1, 2), 'Redacted 1 finding. 1 has no place on the page and is still waiting: the case is not delivered until someone marks its place or keeps it visible. 1 could not be saved and stays in the queue. 2 were already decided by someone else.');
  assert.equal(bulkResultText(3, 0, 0, 0), 'Redacted 3 findings.');
});

test('task 0100 (R8): a finding without a place is never skipped: the note says the case waits for it', () => {
  assert.equal(bulkUnplacedNote(1), '1 of them has no place on the page. The case is not delivered until someone marks its place or keeps it visible.');
  assert.equal(bulkUnplacedNote(2), '2 of them have no place on the page. The case is not delivered until someone marks their place or keeps them visible.');
  assert.equal(bulkUnplacedNote(0), null);
});

test('task 0148 (D17): opened for one case, Review names only that case\'s own field check', () => {
  assert.equal(heldCheckNotice(['other-case'], 'this-case'), null, 'never another case');
  assert.deepEqual(heldCheckNotice(['other-case', 'this-case'], 'this-case'), { kind: 'own' });
  assert.equal(OWN_FIELD_CHECK_LINE, 'This case also has a case field check, after its findings.');
  assert.deepEqual(heldChecksInView(['a', 'this-case', 'b'], 'this-case'), ['this-case'], 'counted: its own only');
  assert.deepEqual(heldChecksInView(['a', 'b'], 'this-case'), []);
});

test('task 0148: the whole queue keeps the list of waiting checks', () => {
  assert.deepEqual(heldCheckNotice(['a', 'b'], null), { kind: 'list', ids: ['a', 'b'] });
  assert.equal(heldCheckNotice([], null), null);
  assert.deepEqual(heldChecksInView(['a', 'b'], null), ['a', 'b']);
});
