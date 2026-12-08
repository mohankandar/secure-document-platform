import assert from 'node:assert/strict';
import test from 'node:test';
import {
  FIELD_CHECK_REASONS, FIELD_CHECK_WORDS, REASON_GROUPS, USE_REASONS, KEEP_REASONS, belongsElsewhereLine, fieldCheckReasonText, isOtherReason, reasonChoice, suggestedReason, charactersApart, canUsePrinted, changesPrimary, matchCounter, needsPerson, offeredValues, changedValues,
  fieldCheckHeading, fieldCheckTitle, fieldCheckWaitingHeading, firstPlace, foundLine, foundWhere, matchPlaces, outcomeLabel, pageCaption,
  printedBlockedByScan, enterable, missingLine, missingValues, decisionSteps, stepCounter, firstEmptyStep, otherCaseLine,
  OTHER_CASE_GROUP_NOTE, reasonGroups, usePrintedBlocked,
  type FieldCheckField, type FieldCheckValue,
} from './fieldCheckRules.ts';

function field(over: Partial<FieldCheckField>): FieldCheckField {
  return {
    key: 'contract_number', label: 'Contract number', type: 'TEXT', required: true, primary: true, sensitive: false,
    hidden: false, notPrinted: false, correctable: true, outcome: 'MATCHES', entered: '779001127009', found: null,
    documentsWithValue: 3, documentsRead: 4, places: [], ...over,
  };
}

test('the heading counts the fields that need a person', () => {
  assert.equal(fieldCheckHeading([field({ outcome: 'LOOKS_ALIKE' }), field({}), field({ outcome: 'NOT_CHECKED' })]),
    "1 case field doesn't match the documents");
  assert.equal(fieldCheckHeading([field({ outcome: 'LOOKS_ALIKE' }), field({ outcome: 'NOT_FOUND' })]),
    "2 case fields don't match the documents");
  assert.equal(fieldCheckHeading([field({})]), 'Every case field matches the documents');
});

test('task 0132 D1: the case panel names the fields that need a person, never a value', () => {
  assert.equal(fieldCheckWaitingHeading([field({ label: 'Contract Number', outcome: 'NOT_FOUND' }), field({ label: 'Member Number' })]),
    "Contract number doesn't match the documents");
  assert.equal(fieldCheckWaitingHeading([field({ label: 'Contract Number', outcome: 'NOT_FOUND' }), field({ label: 'Member Number', outcome: 'LOOKS_ALIKE' })]),
    "Contract number and member number don't match the documents");
  assert.equal(fieldCheckWaitingHeading([field({ label: 'SSN on file', outcome: 'NOT_FOUND' })]), "SSN on file doesn't match the documents");
  assert.equal(fieldCheckWaitingHeading(['A', 'B', 'C'].map((label) => field({ label, outcome: 'NOT_FOUND' }))),
    "3 case fields don't match the documents");
  assert.equal(fieldCheckWaitingHeading([field({})]), 'A case field check waits for a person');
  const heading = fieldCheckWaitingHeading([field({ label: 'Contract Number', outcome: 'LOOKS_ALIKE', entered: '779001127116', found: '779001127161' })]);
  assert.ok(!/\d/.test(heading), heading);
});

test("task 0132 D1: the field check says how to stop checking a field (the owner's words)", () => {
  assert.equal(FIELD_CHECK_WORDS.howToStop, "To stop checking a field, turn off 'Checked in documents' for it in Business Admin.");
  assert.equal(FIELD_CHECK_WORDS.rowStage, 'Field check');
});

test('each outcome has its own pill', () => {
  assert.deepEqual(outcomeLabel('LOOKS_ALIKE'), { text: "Doesn't match", tone: 'stopped' });
  assert.deepEqual(outcomeLabel('NOT_FOUND'), { text: 'Not found', tone: 'stopped' });
  assert.deepEqual(outcomeLabel('MATCHES'), { text: 'Matches', tone: 'delivered' });
  assert.deepEqual(outcomeLabel('NOT_CHECKED'), { text: 'Not checked', tone: 'muted' });
  assert.deepEqual(outcomeLabel('SOMETHING_NEW'), { text: 'Not checked', tone: 'muted' });
});

test('the found line says where, in documents and pages', () => {
  const docA = 'a', docB = 'b';
  assert.equal(foundLine(field({ outcome: 'LOOKS_ALIKE', places: [{ documentId: docA, page: 1 }, { documentId: docB, page: 3 }] })),
    '2 of 4 documents · page 1, page 3');
  assert.equal(foundLine(field({})), '3 of 4 documents');
  assert.equal(foundLine(field({ outcome: 'NOT_FOUND', documentsWithValue: 0 })), 'Not in any of the 4 documents');
  assert.equal(foundLine(field({ outcome: 'NOT_FOUND', documentsRead: 0 })), 'The case has no readable document');
  assert.equal(foundLine(field({ outcome: 'NOT_CHECKED', notPrinted: true })), 'Not printed in documents · not checked');
});

test('Save sends only what was changed, never a hidden or uncorrectable field', () => {
  const fields = [field({}), field({ key: 'member', entered: '79001127009' }), field({ key: 'ssn', hidden: true, entered: null }),
    field({ key: 'entity', correctable: false, entered: '001' })];
  assert.deepEqual(changedValues(fields, { contract_number: ' 779001127090 ', member: '79001127009', ssn: '1', entity: '002' }),
    { contract_number: '779001127090' });
  assert.deepEqual(changedValues(fields, {}), {});
});

test('the page viewer starts at the first look-alike, and Next match walks through them', () => {
  const fields = [field({}), field({ outcome: 'LOOKS_ALIKE', places: [{ documentId: 'b', page: 3 }, { documentId: 'b', page: 3 }] }),
    field({ outcome: 'LOOKS_ALIKE', places: [{ documentId: 'a', page: 1 }] })];
  const docs = [{ documentId: 'a', fileName: 'one.pdf', pageCount: 2 }];
  // Task 0156: each place carries its field, for the highlight.
  assert.deepEqual(firstPlace({ fields, documents: docs }), { documentId: 'b', page: 3, fieldKey: 'contract_number' });
  assert.deepEqual(matchPlaces(fields), [{ documentId: 'b', page: 3, fieldKey: 'contract_number' }, { documentId: 'a', page: 1, fieldKey: 'contract_number' }]);
  assert.deepEqual(firstPlace({ fields: [field({})], documents: docs }), { documentId: 'a', page: 1 });
  assert.equal(firstPlace({ fields: [], documents: [] }), null);
});

test('0258 U4 11: the page caption is the file without the case number, the page and the page count', () => {
  assert.equal(pageCaption({ documentId: 'a', fileName: '01-loan-application.pdf', pageCount: 2 }, 1),
    '01-loan-application.pdf · page 1 of 2');
  assert.equal(pageCaption({ documentId: 'a', fileName: '729904100074-01-note.pdf', pageCount: 1 }, 1, '729904100074'),
    '01-note.pdf · page 1 of 1');
  assert.equal(pageCaption(undefined, 1), 'Redacted copy');
});

// ---- task 0156 (owner 30 Nov, D19 and D20) -------------------------------------------------------------------------

function value(over: Partial<FieldCheckValue>): FieldCheckValue {
  return { value: '6100-5022-3891', cleaned: '610050223891', entered: false, documents: 1, typed: 1, scanned: 0, offered: true,
    firstDocumentId: 'a', firstPage: 2, ...over };
}
const DOCS = [{ documentId: 'a', fileName: 'promissory-note.pdf', pageCount: 2 }, { documentId: 'b', fileName: 'purchase-agreement.pdf', pageCount: 1 }];

test('task 0156: the new outcomes have their pills, and only a difference holds the case', () => {
  assert.deepEqual(outcomeLabel('DIFFERENT'), { text: "Doesn't match", tone: 'stopped' });
  assert.deepEqual(outcomeLabel('CLOSE_UNCONFIRMED'), { text: 'Close · check', tone: 'stopped' });
  assert.deepEqual(outcomeLabel('NOT_PRINTED'), { text: 'Not printed', tone: 'muted' });
  assert.deepEqual(outcomeLabel('NOT_READ'), { text: 'Not read', tone: 'stopped' });
  assert.ok(needsPerson('DIFFERENT') && needsPerson('CLOSE_UNCONFIRMED') && needsPerson('NOT_READ'));
  assert.ok(!needsPerson('NOT_PRINTED') && !needsPerson('MATCHES'));
  assert.equal(fieldCheckHeading([field({ outcome: 'NOT_PRINTED' }), field({ outcome: 'DIFFERENT' })]), "1 case field doesn't match the documents");
  assert.equal(foundLine(field({ outcome: 'NOT_PRINTED' })), 'Not printed in the documents');
});

test('task 0156 D20: Use this value is offered only for a cleaned value that a typed document shows', () => {
  const f = field({ outcome: 'DIFFERENT', values: [value({ entered: true, value: '610050223890' }), value({}),
    value({ value: '610050223800', cleaned: '610050223800', typed: 0, scanned: 1, offered: false }),
    value({ value: '148936221 30', cleaned: null, offered: false })] });
  assert.deepEqual(offeredValues(f).map((v) => v.cleaned), ['610050223891'], 'cleaned to digits, never the scan-only one');
  assert.equal(offeredValues({ ...f, hidden: true }).length, 0);
  assert.equal(offeredValues({ ...f, correctable: false }).length, 0);
});

test('F-b (owner 6 Dec 18:06; 0280/0281: no Undo, owner 7 Dec 15:01): no question, the Primary field is named', () => {
  const fields = [field({ key: 'member_number', primary: false }), field({})];
  assert.equal(changesPrimary(fields, { contract_number: '610050223891' }), 'contract_number');
  assert.equal(changesPrimary(fields, { member_number: '14893822130' }), null);
  assert.ok(!('undo' in FIELD_CHECK_WORDS) && !/Undo/.test(FIELD_CHECK_WORDS.buttonNote), 'no Undo (owner 7 Dec 15:01)');
  assert.ok(!('confirmChangeLabel' in FIELD_CHECK_WORDS), 'the confirm panel is gone');
});

test('task 0156 D20: Previous / Next match only with two matches or more, labelled Match 1 of N', () => {
  assert.equal(matchCounter(0, 1), null);
  assert.equal(matchCounter(-1, 0), null);
  assert.equal(matchCounter(0, 3), 'Match 1 of 3');
  assert.equal(matchCounter(-1, 2), 'Match 1 of 2', 'a page that is not a match counts from the first');
  const fields = [field({ outcome: 'DIFFERENT', places: [{ documentId: 'b', page: 1 }] }),
    field({ key: 'member_number', outcome: 'CLOSE_UNCONFIRMED', places: [{ documentId: 'a', page: 2 }] }),
    field({ key: 'x', outcome: 'NOT_PRINTED', places: [] })];
  assert.deepEqual(matchPlaces(fields), [{ documentId: 'b', page: 1, fieldKey: 'contract_number' }, { documentId: 'a', page: 2, fieldKey: 'member_number' }]);
});

test('task 0156: the words name no value', () => {
  for (const words of [FIELD_CHECK_WORDS.scanBlocked, FIELD_CHECK_WORDS.needsReason, ...FIELD_CHECK_REASONS]) {
    assert.ok(!/\d{4}/.test(words), words);
  }
});

// ---- task 0258 (round 10 UI, U4 and U8) ----------------------------------------------------------------------------

test('0258 U4: the right panel and the list name what does not match, in sentence case', () => {
  assert.equal(fieldCheckTitle([field({ label: 'Contract Number', outcome: 'DIFFERENT' }), field({ label: 'Member number' })]), "Contract number doesn't match");
  assert.equal(fieldCheckTitle([field({ label: 'Contract number', outcome: 'DIFFERENT' }), field({ label: 'Member Number', outcome: 'NOT_FOUND' })]),
    "Contract number and member number don't match");
  assert.equal(fieldCheckTitle(['A', 'B', 'C'].map((label) => field({ label, outcome: 'NOT_FOUND' }))), "3 case fields don't match");
  assert.equal(fieldCheckTitle([field({})]), 'Every case field matches the documents');
  assert.ok(!/\d{4}/.test(fieldCheckTitle([field({ outcome: 'DIFFERENT', entered: '779001127116' })])), 'never a value');
});

test('0258 U4 5: where a value was found is one line: file, page, typed or scan', () => {
  const docs = [{ documentId: 'a', fileName: '729904100074-01-note.pdf', pageCount: 1 }];
  assert.equal(foundWhere(value({ firstDocumentId: 'a', firstPage: 1 }), docs, '729904100074'), '01-note.pdf · page 1 · typed');
  assert.equal(foundWhere(value({ firstDocumentId: 'a', firstPage: 1, typed: 0, scanned: 1 }), docs, '729904100074'), '01-note.pdf · page 1 · scan');
  assert.equal(foundWhere(value({ firstDocumentId: 'a', firstPage: null, documents: 2 }), docs), '729904100074-01-note.pdf · typed · 2 documents');
  assert.equal(foundWhere(value({ firstDocumentId: 'x' }), docs), 'A document · page 2 · typed');
});

test('0258 U8 / F-c: Use printed value is off for a scan-read value the readings do not agree on, and the button says why', () => {
  const scanOnly = field({ outcome: 'DIFFERENT', values: [value({ entered: true, value: '729904100074' }),
    value({ value: '729904100075', cleaned: '729904100075', typed: 0, scanned: 1, offered: false })] });
  assert.equal(canUsePrinted({ fields: [scanOnly] }), false, 'no word from the readings: never used (fail closed)');
  assert.equal(printedBlockedByScan({ fields: [scanOnly] }), true);
  const typed = field({ outcome: 'DIFFERENT', values: [value({})] });
  assert.equal(canUsePrinted({ fields: [typed] }), true);
  assert.equal(printedBlockedByScan({ fields: [typed, scanOnly] }), false, 'a typed value can be used: no scan line');
  assert.equal(printedBlockedByScan({ fields: [field({ outcome: 'NOT_FOUND', values: [] })] }), false, 'nothing printed: no scan line');
  assert.equal(printedBlockedByScan({ fields: [{ ...scanOnly, hidden: true }] }), false, 'a hidden field says nothing');
  assert.equal(FIELD_CHECK_WORDS.scanBlocked, 'The readers disagree on this value. Check the page, or keep the case value.');
  // F-c (owner 6 Dec 18:06; task 0264's shape): both readings agree, so the server offers the scan value.
  const agreed = { ...scanOnly, values: [scanOnly.values![0], { ...scanOnly.values![1], readersAgree: true, offered: true }] };
  assert.equal(canUsePrinted({ fields: [agreed] }), true);
  assert.equal(printedBlockedByScan({ fields: [agreed] }), false);
  const disagree = { ...scanOnly, values: [scanOnly.values![0], { ...scanOnly.values![1], readersAgree: false }] };
  assert.equal(canUsePrinted({ fields: [disagree] }), false);
  assert.equal(printedBlockedByScan({ fields: [disagree] }), true);
  // `offered` alone decides: agreeing readings of a value outside the field's rules are not offered, and are no disagreement.
  const agreedNotOffered = { ...scanOnly, values: [scanOnly.values![0], { ...scanOnly.values![1], readersAgree: true, offered: false }] };
  assert.equal(canUsePrinted({ fields: [agreedNotOffered] }), false);
  assert.equal(printedBlockedByScan({ fields: [agreedNotOffered] }), false);
  // Agreeing readings still need a value in the field's format.
  assert.equal(canUsePrinted({ fields: [{ ...agreed, values: [agreed.values[0], { ...agreed.values[1], cleaned: null }] }] }), false);
  assert.equal(FIELD_CHECK_WORDS.enteredByUser, 'Entered by the user');
});

test('0269 (owner 22:59): the group of the reason decides what the one button does; nothing picked: no button', () => {
  assert.equal(reasonChoice(null), null);
  for (const r of USE_REASONS) assert.equal(reasonChoice(r), 'SAVE', r);
  for (const r of KEEP_REASONS) assert.equal(reasonChoice(r), 'KEEP', r);
  assert.deepEqual(REASON_GROUPS.map((g) => [g.label, g.choice]), [['Use the printed value', 'SAVE'], ['Keep the case value', 'KEEP']]);
  assert.deepEqual(FIELD_CHECK_REASONS.filter(isOtherReason), ['Other… (use the printed value)', 'Other… (keep the case value)']);
  assert.equal(FIELD_CHECK_WORDS.reasonPick, 'Pick a reason');
});

test('0269 (owner 23:03): the likely reason is pre-picked, with a hint; the audit says "(suggested)" when it was left as it was', () => {
  assert.equal(charactersApart('729904100074', '729904100075'), 1);
  assert.equal(charactersApart('7299-0410-0074', '729904100074'), 0, 'separators are not characters');
  assert.equal(charactersApart('729904100074', '729904100175'), 2);
  assert.equal(charactersApart('729904100074', '72990410'), Infinity);
  const typo = field({ outcome: 'DIFFERENT', entered: '729904100074', values: [value({ entered: true, value: '729904100074', cleaned: '729904100074' }),
    value({ value: '729904100075', cleaned: '729904100075', typed: 1, scanned: 0, offered: true })] });
  assert.deepEqual(suggestedReason({ fields: [typo] }), { reason: 'Case was entered with a typo', hint: 'Suggested: one digit differs on a typed page.' });
  const far = { ...typo, values: [typo.values![0], { ...typo.values![1], value: '729904199999', cleaned: '729904199999' }] };
  assert.equal(suggestedReason({ fields: [far] }), null, 'more than two characters apart: nothing pre-picked');
  const scan = { ...typo, values: [typo.values![0], { ...typo.values![1], typed: 0, scanned: 1, offered: false, readersAgree: false }] };
  assert.equal(suggestedReason({ fields: [scan] })?.reason, 'Page was misread');
  assert.equal(suggestedReason({ fields: [{ ...far, outcome: 'CLOSE_UNCONFIRMED' }] })?.reason, 'Page was misread');
  assert.equal(suggestedReason({ fields: [{ ...typo, hidden: true }] }), null, 'a hidden field suggests nothing');
  assert.equal(suggestedReason({ fields: [{ ...typo, outcome: 'MATCHES' }] }), null);
  assert.equal(fieldCheckReasonText('Case was entered with a typo', '', 'Case was entered with a typo'), 'Case was entered with a typo (suggested)');
  assert.equal(fieldCheckReasonText('Document shows the right value', '', 'Case was entered with a typo'), 'Document shows the right value');
  assert.equal(fieldCheckReasonText(USE_REASONS[2], ' note ', USE_REASONS[2]), 'Other: note');
});

test("0258 V6: a number that belongs to another open case is named in the refusal, never silent", () => {
  assert.equal(belongsElsewhereLine('729904100075'),
    '729904100075 already belongs to another open case. Documents never move from Review: keep the case value, or reject this case.');
  assert.equal(belongsElsewhereLine(null), FIELD_CHECK_WORDS.belongsElsewhere);
});

test('0269 (owner 22:59): six reasons in two groups; each Other asks for a note, sent as "Other: …"', () => {
  assert.deepEqual([...USE_REASONS], ['Case was entered with a typo', 'Document shows the right value', 'Other… (use the printed value)']);
  assert.deepEqual([...KEEP_REASONS], ['Document shows an older or related value', 'Page was misread', 'Other… (keep the case value)']);
  assert.equal(fieldCheckReasonText(null, ''), null);
  assert.equal(fieldCheckReasonText('Document shows the right value', 'ignored'), 'Document shows the right value');
  for (const other of [USE_REASONS[2], KEEP_REASONS[2]]) {
    assert.equal(fieldCheckReasonText(other, '   '), null, 'Other with no note is not a reason yet');
    assert.equal(fieldCheckReasonText(other, '  checked with the lender '), 'Other: checked with the lender');
  }
  assert.equal(FIELD_CHECK_WORDS.save, 'Use printed value');
  assert.equal(FIELD_CHECK_WORDS.keep, 'Keep case value');
});

/* ---------- Task 0268 (owner 20:57): a field required at export with no value ---------- */

const missing = (over: Partial<FieldCheckField> = {}) => field({
  key: 'branch', label: 'Branch', primary: false, outcome: 'MISSING', entered: null, documentsWithValue: 0, ...over,
});
const offered = value({ value: 'NE-0042', cleaned: 'NE-0042', offered: true, typed: 1 });

test(`0268: a missing field is named as missing, holds the case, and is not "doesn't match"`, () => {
  assert.equal(needsPerson('MISSING'), true);
  assert.deepEqual(outcomeLabel('MISSING'), { text: 'Missing', tone: 'stopped' });
  assert.equal(fieldCheckTitle([missing(), field({})]), 'Branch is missing');
  assert.equal(fieldCheckTitle([missing(), missing({ key: 'r', label: 'Region' })]), 'Branch and region are missing');
  assert.equal(fieldCheckTitle([missing(), field({ outcome: 'DIFFERENT' })]), '2 case fields need a person');
  assert.equal(fieldCheckWaitingHeading([missing()]), 'Branch is missing: needed before export');
  assert.equal(fieldCheckHeading([missing(), missing({ key: 'r' })]), '2 case fields are missing');
  assert.equal(fieldCheckHeading([missing(), field({ outcome: 'NOT_FOUND' })]), '2 case fields need a person');
  assert.equal(foundLine(missing()), 'Not found in the documents.');
});

test('0268: the box is offered only when no usable printed value was found, never for a hidden or uncorrectable field', () => {
  assert.equal(enterable(missing()), true);
  assert.equal(enterable(missing({ values: [offered] })), false, 'a usable printed value: Use printed value');
  assert.equal(enterable(missing({ values: [value({ value: 'NE-0042', cleaned: 'NE-0042', offered: false, typed: 0, scanned: 1 })] })), true,
    'a scan value that is not offered: enter it');
  assert.equal(enterable(missing({ hidden: true })), false);
  assert.equal(enterable(missing({ correctable: false })), false);
  assert.equal(enterable(field({ outcome: 'DIFFERENT' })), false, 'only a missing value is entered; nothing else is edited');
});

test('0268: the line under the button, which also refuses Keep case value', () => {
  assert.equal(missingLine({ fields: [field({ outcome: 'DIFFERENT' })] }), null);
  assert.equal(missingLine({ fields: [missing()] }), 'This field is needed before export: enter it from the documents, or reject the case.');
  assert.equal(missingLine({ fields: [missing({ values: [offered] })] }), 'This field is needed before export: use the printed value, or reject the case.');
  assert.equal(missingLine({ fields: [missing({ hidden: true })] }), FIELD_CHECK_WORDS.missingHidden);
});

test('0268: Save sends the printed value or the typed one for each missing field; an empty one is named, never sent', () => {
  assert.deepEqual(missingValues({ fields: [missing({ values: [offered] })] }, {}), { values: { branch: 'NE-0042' }, empty: null });
  assert.deepEqual(missingValues({ fields: [missing()] }, { branch: '  NE-7 ' }), { values: { branch: 'NE-7' }, empty: null });
  assert.deepEqual(missingValues({ fields: [missing()] }, { branch: '  ' }), { values: {}, empty: 'Branch' });
  assert.deepEqual(missingValues({ fields: [missing({ hidden: true })] }, { branch: 'x' }), { values: {}, empty: 'Branch' });
  assert.equal(printedBlockedByScan({ fields: [missing({ values: [value({ value: 'N', cleaned: 'N', offered: false, typed: 0, scanned: 1 })] })] }), false,
    'a missing field has its own line, not the scan line');
});

/* ---------- Task 0268 part 4 (owner 11:24): several fields to decide, one at a time ---------- */

test('0268 part 4: the fields a person decides are the steps, in order; fields that need nobody are not steps', () => {
  const fields = [field({ key: 'a', outcome: 'DIFFERENT' }), field({ key: 'b', outcome: 'MATCHES' }), missing({ key: 'c' }),
    field({ key: 'd', outcome: 'NOT_CHECKED' }), field({ key: 'e', outcome: 'NOT_FOUND' })];
  assert.deepEqual(decisionSteps(fields).map((f) => f.key), ['a', 'c', 'e']);
  assert.equal(stepCounter(0, 3), 'Field 1 of 3');
  assert.equal(stepCounter(2, 3), 'Field 3 of 3');
  assert.equal(stepCounter(7, 3), 'Field 3 of 3', 'never past the last field');
  assert.equal(stepCounter(0, 1), null, 'one field to decide: no step-through');
  assert.equal(stepCounter(0, 0), null);
});

test('0268 part 4: Save refused for an empty missing field shows that field', () => {
  const check = { fields: [field({ key: 'a', outcome: 'DIFFERENT' }), missing({ key: 'c' }), missing({ key: 'd', values: [offered] })] };
  assert.equal(firstEmptyStep(check, {}), 1);
  assert.equal(firstEmptyStep(check, { c: '  ' }), 1, 'blank is empty');
  assert.equal(firstEmptyStep(check, { c: 'NE-1' }), null, 'entered; the other one has a printed value');
  assert.equal(firstEmptyStep({ fields: [field({ outcome: 'DIFFERENT' })] }, {}), null);
});

/* ---------- Task 0268 part 5 (owner 11:24): another open case, said before the decision ---------- */

test('0268 part 5: the printed value of another open case is named before the decision; else nothing is said', () => {
  const primary = field({ outcome: 'DIFFERENT', values: [value({ value: 'LN-3002', cleaned: 'LN-3002', offered: true, typed: 1 })] });
  assert.equal(otherCaseLine({ fields: [primary], otherCase: 'case-2' }),
    'LN-3002 already belongs to another open case. Documents never move from Review: keep the case value, or reject this case.');
  assert.equal(otherCaseLine({ fields: [primary], otherCase: null }), null);
  assert.equal(otherCaseLine({ fields: [primary] }), null, 'an older server sends no otherCase');
  assert.equal(otherCaseLine({ fields: [{ ...primary, hidden: true }], otherCase: 'case-2' }), FIELD_CHECK_WORDS.belongsElsewhere,
    'a hidden value is never named');
});

/* ---------- Task 0286 (owner's test 8 Dec 08:35): another open case: not offered, keep pre-picked ---------- */

test('0286: the printed value of another open case is not offered; Keep is pre-picked; Keep and its reasons stay', () => {
  const primary = field({ outcome: 'DIFFERENT', entered: 'LN-3001', values: [value({ value: 'LN-3002', cleaned: 'LN-3002', offered: true, typed: 1 })] });
  const elsewhere = { fields: [primary], otherCase: 'case-2' };
  assert.equal(usePrintedBlocked(elsewhere), true);
  assert.equal(usePrintedBlocked({ otherCase: null }), false);
  assert.equal(usePrintedBlocked({}), false, 'an older server sends no otherCase');
  const groups = reasonGroups(elsewhere);
  assert.deepEqual(groups.map((g) => [g.choice, g.disabled, g.label]), [
    ['SAVE', true, `Use the printed value ${OTHER_CASE_GROUP_NOTE}`], ['KEEP', false, 'Keep the case value']]);
  assert.equal(OTHER_CASE_GROUP_NOTE, '(belongs to another case)');
  assert.deepEqual(groups.map((g) => g.reasons), REASON_GROUPS.map((g) => g.reasons), 'the same reasons, only greyed');
  assert.ok(reasonGroups({ otherCase: null }).every((g) => !g.disabled), 'no other case: both groups offered');
  // One character apart would pre-pick the typo reason; with another open case it is Keep instead, so the button reads Keep.
  const suggestion = suggestedReason(elsewhere);
  assert.deepEqual(suggestion, { reason: 'Document shows an older or related value', hint: 'Suggested: the printed value belongs to another open case.' });
  assert.equal(reasonChoice(suggestion!.reason), 'KEEP');
  assert.equal(suggestedReason({ fields: [primary], otherCase: null })?.reason, 'Case was entered with a typo', 'without another case: as before');
});

/* ---------- Task 0268 part 6 (owner): names ---------- */

test('0268 part 6: a name one or two letters off says "Close match"; a number keeps "Close · check"', () => {
  assert.deepEqual(outcomeLabel('CLOSE_UNCONFIRMED', 'Maria Alvarez'), { text: 'Close match', tone: 'stopped' });
  assert.deepEqual(outcomeLabel('CLOSE_UNCONFIRMED', 'María Álvarez'), { text: 'Close match', tone: 'stopped' });
  assert.deepEqual(outcomeLabel('CLOSE_UNCONFIRMED', '610050223890'), { text: 'Close · check', tone: 'stopped' });
  assert.deepEqual(outcomeLabel('CLOSE_UNCONFIRMED', 'LN-3002'), { text: 'Close · check', tone: 'stopped' });
  assert.deepEqual(outcomeLabel('CLOSE_UNCONFIRMED', null), { text: 'Close · check', tone: 'stopped' }, 'hidden: never guessed');
  assert.deepEqual(outcomeLabel('DIFFERENT', 'Maria Alvarez'), { text: "Doesn't match", tone: 'stopped' });
});

