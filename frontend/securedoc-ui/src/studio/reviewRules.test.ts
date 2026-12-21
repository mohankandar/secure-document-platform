import assert from 'node:assert/strict';
import test from 'node:test';
import { alreadyDecidedText, caseAfter, caseCounts, finishConsequence, finishLabel, finishPlan, finishResultText, finishTitle, isAlreadyDecided, maskFoundText, nextZoom, fitWidth, FIT_MAX_PERCENT, NOTHING_ELSE_READABLE, pageGroups, pageHeading, reviewHeadline, shortFileName,
  adjustBox, anchorScroll, boxChanged, DOUBLE_CLICK_ZOOM, doubleClickZoom, markStateText, noValueHere, numberMarks, OPEN_ZOOM, openingZoom, pageStepEyebrow, remainingLabel, reviewBadgeCount, reviewBadgeLabel } from './reviewRules.ts';
import { foundSource, reviewReason } from './words.ts';

const item = (findingId: string, page: number, entityType = 'SSN', hasBoundingBox = true, documentId = 'd1') =>
  ({ findingId, packageId: 'c1', entityType, hasBoundingBox, documentId, fileName: documentId === 'd1' ? 'loan.pdf' : 'paystub.pdf', pageNumber: page });

test('queue text: last 4 only from 8 characters; shorter values masked in full', () => {
  assert.equal(maskFoundText('900-00-1414'), '••••1414');
  assert.equal(maskFoundText('4532 0151 1283 0366'), '••••0366');
  assert.equal(maskFoundText('12345678'), '••••5678', '8 characters: last 4 shown');
  assert.equal(maskFoundText('1234567'), '••••', '7 characters: masked in full');
  assert.equal(maskFoundText('3/4/79'), '••••');
  assert.equal(maskFoundText('712'), '••••');
  assert.equal(maskFoundText(''), null);
  assert.equal(maskFoundText(undefined), null);
  assert.ok(!maskFoundText('900-00-1414')!.includes('900'));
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


/* ---------- Task 0186: Review grouped by page ---------- */

test('0186: the open case\'s items under a heading per page, in the server\'s order', () => {
  const items = [item('a', 1), item('b', 1, 'DATE_OF_BIRTH'), item('c', 3), item('d', 1, 'SSN', true, 'd2')];
  const groups = pageGroups(items);
  assert.deepEqual(groups.map((g) => [g.documentId, g.pageNumber, g.items.map((i) => i.findingId)]),
    [['d1', 1, ['a', 'b']], ['d1', 3, ['c']], ['d2', 1, ['d']]]);
  assert.equal(pageHeading(groups[0]), 'loan.pdf · page 1', 'owner mock-up: the document and the page, always');
  assert.equal(pageHeading(groups[2]), 'paystub.pdf · page 1');
  assert.deepEqual(pageGroups([]), []);
});

test('0186: Finish this page covers the placed values of the selected page only; a page check and an unplaced value stay', () => {
  const items = [item('a', 2), item('b', 2, 'DATE_OF_BIRTH'), item('p', 2, 'UNREAD_PAGE', false), item('u', 2, 'SSN', false), item('x', 3), item('y', 2, 'SSN', true, 'd2')];
  const plan = finishPlan(items, items[0]);
  assert.ok(plan);
  assert.deepEqual(plan.toCover.map((i) => i.findingId), ['a', 'b']);
  assert.deepEqual(plan.pageChecks.map((i) => i.findingId), ['p'], 'the page check is closed with the page, after the tick');
  assert.deepEqual(plan.staying.map((i) => i.findingId), ['u'], 'a value without a place stays');
  assert.equal(finishTitle(plan), 'Finish loan.pdf page 2: redact 2?');
  assert.equal(finishLabel(plan), 'Redact 2 and finish');
  assert.equal(finishConsequence(plan), 'Each value is covered and recorded in the audit as its own decision, by you. This page has a page check: confirm below that nothing else is readable. Still yours on this page: Social Security Number (no place yet).');
  assert.equal(finishPlan(items, items[2])?.toCover.length, 2, 'from the page check too');
  const onlyCheck = finishPlan([item('p', 2, 'UNREAD_PAGE', false)], item('p', 2, 'UNREAD_PAGE', false));
  assert.ok(onlyCheck, 'a page with only its page check can be finished: F records the look-over');
  assert.equal(finishTitle(onlyCheck), 'Finish loan.pdf page 2?');
  assert.equal(finishLabel(onlyCheck), 'Finish page');
  assert.equal(finishPlan([item('u', 2, 'SSN', false)], item('u', 2, 'SSN', false)), null, 'nothing it can finish: no Finish');
  assert.equal(finishPlan(items, null), null);
  assert.equal(NOTHING_ELSE_READABLE, 'I looked over the whole page; nothing else is readable');
  assert.equal(finishResultText(2, 0, 2), 'Page 2 finished: 2 values covered.');
  assert.equal(finishResultText(0, 0, 3), 'Page 3 finished.');
  assert.equal(finishResultText(1, 1, 5), 'Page 5 finished: 1 value covered. 1 was already decided by someone else.');
});

test('0186: the header counts findings and case field checks together', () => {
  assert.equal(reviewHeadline(100, 3), '100 findings · 3 field checks need a decision');
  assert.equal(reviewHeadline(1, 0), '1 finding needs a decision');
  assert.equal(reviewHeadline(0, 1), '1 field check needs a decision');
  assert.equal(reviewHeadline(0, 0), null);
});

test('0186: a closed case is one line with its counts; the next case opens at the finished one\'s place', () => {
  assert.equal(caseCounts(12, true), '12 findings · 1 field check');
  assert.equal(caseCounts(1, false), '1 finding');
  assert.equal(caseCounts(0, true), '1 field check');
  const cases = [{ packageId: 'a' }, { packageId: 'b' }, { packageId: 'c' }];
  assert.equal(caseAfter(cases, 'b', 1)?.packageId, 'c');
  assert.equal(caseAfter(cases, 'c', 2)?.packageId, 'b', 'the last case finished: the one before');
  assert.equal(caseAfter([{ packageId: 'a' }], 'a', 0), null);
  assert.equal(caseAfter(cases, '', 0)?.packageId, 'a', 'nothing chosen: the first');
});

test('0186: every reason pinpoints the issue from its code and the label words; never a percentage', () => {
  const ssn = (reasonCode: string, labelWords: string | null = null) => reviewReason({ entityType: 'SSN', reasonCode, labelWords });
  assert.equal(ssn('NO_OWN_LABEL', 'Buyer'), 'Has the Social Security Number form, but the label beside it, “Buyer”, is not a Social Security Number label.');
  assert.equal(ssn('STRONG_SHAPE_NO_LABEL'), 'Has the Social Security Number format, but no label is beside it.');
  assert.equal(ssn('TWO_LABELS_CLAIM', 'Employee ID'), 'Two labels claim this value: “Employee ID” and a Social Security Number label.');
  assert.equal(ssn('OTHER_LABEL_CLAIMS', 'Reference No.'), 'Has the Social Security Number format, but its label “Reference No.” is for something else.');
  assert.equal(ssn('CHARACTERS_UNSURE', 'Soc. Sec. #'), 'Printed under “Soc. Sec. #”, but some of its characters were hard to read.');
  assert.equal(reviewReason({ entityType: 'DATE_OF_BIRTH', reasonCode: 'SHAPE_NOT_VALID', labelWords: 'DOB' }), 'Printed under “DOB”, but the value is not a real date of birth: check the characters.');
  assert.equal(reviewReason({ entityType: 'ITIN', reasonCode: 'STRONG_SHAPE_NO_LABEL' }), 'Has the ITIN format, but no label is beside it.');
  assert.equal(ssn('KINDS_DISAGREE'), 'One reading says Social Security Number; another reads the same spot as something else.');
  assert.equal(ssn('LEFT_READABLE', 'SSN'), 'Still readable in the finished file, under “SSN”: a Social Security Number.');
  assert.equal(ssn('SHAPE_NEAR_KIND_WORD'), 'Still readable in the finished file: the Social Security Number format next to the word Social Security Number.');
  assert.equal(ssn('LABEL_NOT_RECOGNISED', 'Soc Sec Nmbr'), 'The label “Soc Sec Nmbr” is not one LexaVault knows for a Social Security Number.');
  const codes = ['NO_OWN_LABEL', 'SHAPE_NOT_VALID', 'OTHER_LABEL_CLAIMS', 'TWO_LABELS_CLAIM', 'CHARACTERS_UNSURE', 'STRONG_SHAPE_NO_LABEL',
    'UNREADABLE_AFTER_LABEL', 'KINDS_DISAGREE', 'BOX_WORDS_NOT_KIND', 'KIND_UNSURE', 'LEFT_READABLE', 'SHAPE_NEAR_KIND_WORD',
    'LABEL_NOT_RECOGNISED', 'LABELS_NOT_RECOGNISED_ON_PAGE', 'NO_PLACE_FOUND', 'LABEL_WITHOUT_VALUE', 'MODEL_BOX_IMPLAUSIBLE',
    'TURNED_DIGITS_UNREAD'];
  const sentences = new Set<string>();
  for (const code of codes) {
    for (const label of [null, 'Acct']) {
      const text = ssn(code, label);
      assert.doesNotMatch(text, /%|undefined|null|A person needs to look/, `${code} ${label}`);
      sentences.add(text);
    }
  }
  assert.equal(sentences.size, codes.length * 2 - 6, 'each code says its own thing (6 have no use for a label)');
  assert.equal(ssn('TURNED_DIGITS_UNREAD'), 'Sideways line with a long number not recognised; check it.');
});

test('0186: an unknown code shows a plain sentence and logs the code once, never a value', () => {
  const logged: string[] = [];
  const warn = console.warn;
  console.warn = (line: string) => { logged.push(line); };
  try {
    assert.equal(reviewReason({ entityType: 'SSN', reasonCode: 'SOMETHING_NEW', labelWords: '123-45-6789' }), 'A person needs to look at this Social Security Number.');
    reviewReason({ entityType: 'SSN', reasonCode: 'SOMETHING_NEW' });
  } finally {
    console.warn = warn;
  }
  assert.deepEqual(logged, ['REVIEW_REASON_UNKNOWN code=SOMETHING_NEW']);
});

test('0186: findings saved before the codes and page checks get short reasons; how a value was read', () => {
  assert.equal(reviewReason({ entityType: 'SSN', reason: 'LOCATION_UNCERTAIN' }), 'A Social Security Number was found in the text, but not where it is on the page.');
  assert.equal(reviewReason({ entityType: 'SSN', reason: 'LOW_CONFIDENCE' }), 'LexaVault is not sure this is a Social Security Number.');
  assert.equal(reviewReason({ entityType: 'SSN', reason: 'POLICY_REVIEW' }), 'Your policy asks a person to confirm each Social Security Number.');
  assert.equal(reviewReason({ entityType: 'UNREAD_PAGE', pageCheck: 'TEXT_NOT_READABLE' }), 'The text on this page could not be read; the photo reading alone is not enough.');
  assert.equal(reviewReason({ entityType: 'UNREAD_PAGE', pageCheck: 'LV-AI-005' }), 'The photo reading could not read this page.');
  // Task 0190: a page the vision model read only in part says so, not "could not read".
  assert.equal(reviewReason({ entityType: 'UNREAD_PAGE', pageCheck: 'READ_IN_PART' }), 'The photo reading stopped part-way through this page; look over all of it.');
  assert.equal(reviewReason({ entityType: 'UNREAD_PAGE', secondCheck: ['FINAL', 'CARD'] }), 'The final check can still read card number on this page.');
  assert.equal(reviewReason({ entityType: 'UNREAD_PAGE', secondCheck: ['FINAL', 'UNREAD'] }), 'The final check could not read this page: confirm it is clean.');
  assert.equal(reviewReason({ entityType: 'UNREAD_PAGE', secondCheck: ['SSN'] }), 'The second check found SSN on this page.');
  assert.deepEqual(['PDF_TEXT', 'FORM_FIELD', 'OCR', 'VISION', 'PERSON', null].map(foundSource), ['typed', 'typed', 'scan', 'photo', null, null]);
});

test('0258 U4 2: the same words everywhere: findings and field checks', () => {
  assert.equal(reviewHeadline(11, 7), '11 findings · 7 field checks need a decision');
  assert.equal(reviewHeadline(1, 1), '1 finding · 1 field check need a decision');
  assert.equal(caseCounts(1, true), '1 finding · 1 field check');
  assert.equal(caseCounts(2, false), '2 findings');
});

test('0258 U3: a file name under its case drops only the case number in front', () => {
  assert.equal(shortFileName('900000151515-04-card-auth.pdf', '900000151515'), '04-card-auth.pdf');
  assert.equal(shortFileName('900000151515_note.pdf', '900000151515'), 'note.pdf');
  assert.equal(shortFileName('04-card-auth.pdf', '900000151515'), '04-card-auth.pdf');
  assert.equal(shortFileName('9000001515150-x.pdf', '900000151515'), '9000001515150-x.pdf');
  assert.equal(shortFileName('900000151515-', '900000151515'), '900000151515-');
  assert.equal(shortFileName('a.pdf', null), 'a.pdf');
  assert.equal(shortFileName(undefined as unknown as string, '900000151515'), undefined, 'no file name: no crash');
});

test('0258 U2: the findings of a page are numbered top to bottom, then left to right; one with no place comes last', () => {
  const at = (top: number, left: number) => ({ left, top, width: 0.1, height: 0.02 });
  const numbered = numberMarks([
    { findingId: 'cvv', box: at(0.40, 0.1) }, { findingId: 'nowhere', box: null },
    { findingId: 'exp', box: at(0.302, 0.5) }, { findingId: 'card', box: at(0.30, 0.1) },
  ]);
  assert.deepEqual(numbered.map((m) => `${m.number}:${m.findingId}`), ['1:card', '2:exp', '3:cvv', '4:nowhere']);
  // Two findings at the same place keep the same numbers whichever comes first (a decided one is listed after the open).
  const same = at(0.3, 0.1);
  const order = (ids: string[]) => numberMarks(ids.map((findingId) => ({ findingId, box: same }))).map((m) => m.findingId);
  assert.deepEqual(order(['f2', 'f1']), ['f1', 'f2']);
  assert.deepEqual(order(['f1', 'f2']), ['f1', 'f2']);
  assert.equal(pageStepEyebrow(1, 1, 3), 'Page 1 · finding 1 of 3');
  assert.equal(remainingLabel(2), 'Redact the remaining 2 on this page');
  assert.deepEqual((['now', 'open', 'redacted', 'kept'] as const).map(markStateText), ['now', 'open', '✓ redacted', 'kept']);
});

test('0258 safety rule: the tick names the kind, in a sentence', () => {
  assert.equal(noValueHere('DATE_OF_BIRTH'), 'I checked, there is no date of birth here');
  assert.equal(noValueHere('SSN'), 'I checked, there is no Social Security Number here');
  assert.ok(!/\d/.test(noValueHere('CREDIT_CARD_NUMBER')), 'never a value');
});

test('0258 U6: an edge or corner resizes, never past the other side; moving keeps the size; the box stays on the page', () => {
  const box = { left: 0.2, top: 0.3, width: 0.2, height: 0.05 };
  const near = (a: { left: number; top: number; width: number; height: number }, b: typeof a) =>
    assert.ok(!boxChanged(a, b), `${JSON.stringify(a)} vs ${JSON.stringify(b)}`);
  near(adjustBox(box, 'e', 0.05, 0), { left: 0.2, top: 0.3, width: 0.25, height: 0.05 });
  near(adjustBox(box, 'nw', -0.05, -0.1), { left: 0.15, top: 0.2, width: 0.25, height: 0.15 });
  near(adjustBox(box, 'w', 0.5, 0), { left: 0.39, top: 0.3, width: 0.01, height: 0.05 });
  near(adjustBox(box, 's', 0, -1), { left: 0.2, top: 0.3, width: 0.2, height: 0.005 });
  near(adjustBox(box, 'move', 0.1, 0.1), { left: 0.3, top: 0.4, width: 0.2, height: 0.05 });
  near(adjustBox(box, 'move', 2, -2), { left: 0.8, top: 0, width: 0.2, height: 0.05 });
  near(adjustBox(box, 'se', 5, 5), { left: 0.2, top: 0.3, width: 0.8, height: 0.7 });
  assert.equal(boxChanged(box, { ...box, left: 0.2003 }), false, 'less than a pixel is no change');
  assert.equal(boxChanged(box, { ...box, left: 0.21 }), true);
  assert.equal(boxChanged(null, box), true);
});

test('0258 U5: opens zoomed to a placed finding, at Fit without a place; double-click in and back; the point stays under the cursor', () => {
  assert.equal(openingZoom(true), OPEN_ZOOM);
  assert.equal(openingZoom(false), 'fit');
  assert.equal(doubleClickZoom('fit', 100), DOUBLE_CLICK_ZOOM);
  assert.equal(doubleClickZoom(150, 150), DOUBLE_CLICK_ZOOM);
  assert.equal(doubleClickZoom(DOUBLE_CLICK_ZOOM, DOUBLE_CLICK_ZOOM), 'fit');
  assert.equal(doubleClickZoom(300, 300), 'fit');
  assert.equal(doubleClickZoom('fit', 250), 'fit', 'already larger at Fit: nothing to zoom into');
  // A page 1000 px wide starting 24 px in; the point a quarter across, under a cursor 300 px into the viewer.
  assert.deepEqual(anchorScroll({ pageX: 24, pageY: 24, width: 1000, height: 1300, fx: 0.25, fy: 0.5, cx: 300, cy: 200 }), { left: 0, top: 474 });
  assert.deepEqual(anchorScroll({ pageX: 24, pageY: 24, width: 2000, height: 2600, fx: 0.25, fy: 0.5, cx: 300, cy: 200 }), { left: 224, top: 1124 });
});

test('0286: the Review tab badge counts cases, never findings plus field checks; the header keeps the breakdown', () => {
  // The owner's case: 9 findings and 6 field checks over 13 cases. The tab shows 13, as the tile and Needs you do.
  const page = { cases: [], totalCases: 13, totalFindings: 9, totalFieldChecks: 6, next: null };
  assert.equal(reviewBadgeCount(page), 13);
  assert.equal(reviewBadgeLabel(13), '13 cases waiting in Review');
  assert.equal(reviewBadgeLabel(1), '1 case waiting in Review');
  assert.equal(reviewHeadline(page.totalFindings, page.totalFieldChecks), '9 findings · 6 field checks need a decision');
  // Not loaded, nothing waiting, or a value that is not a whole count: no badge (fail closed: never a made-up number).
  for (const p of [undefined, null, {}, { totalCases: 0 }, { totalCases: -1 }, { totalCases: 2.5 }, { totalCases: '13' }, { totalCases: Number.NaN }]) {
    assert.equal(reviewBadgeCount(p), 0, JSON.stringify(p));
  }
});
