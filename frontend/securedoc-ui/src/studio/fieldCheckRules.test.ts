import assert from 'node:assert/strict';
import test from 'node:test';
import {
  FIELD_CHECK_WORDS, agreementLine, fieldCheckItem, changesPrimary, contractChangeQuestion, correctedReason, keptReason, matchCounter,
  needsPerson, notOfferedWhy, offeredValues, resultLabel, changedValues, fieldCheckHeading, fieldCheckWaitingHeading, fieldHint, firstPlace, foundLine, matchPlaces, nextStepLine, outcomeLabel, pageCaption,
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
  assert.equal(FIELD_CHECK_WORDS.howToStop, "To stop checking a field, turn off 'Printed in documents' for it in Business Admin.");
  assert.equal(FIELD_CHECK_WORDS.rowStage, 'Field check');
});

test('each outcome has its own pill', () => {
  assert.deepEqual(outcomeLabel('LOOKS_ALIKE'), { text: "Doesn't match", tone: 'stopped' });
  assert.deepEqual(outcomeLabel('NOT_FOUND'), { text: 'Not found', tone: 'stopped' });
  assert.deepEqual(outcomeLabel('MATCHES'), { text: 'Matches', tone: 'delivered' });
  assert.deepEqual(outcomeLabel('NOT_CHECKED'), { text: 'Not checked', tone: 'muted' });
  assert.deepEqual(outcomeLabel('SOMETHING_NEW'), { text: 'Not checked', tone: 'muted' });
});

test('the hint under a field names whether it is required and, for numbers, its length', () => {
  assert.equal(fieldHint(field({})), 'Required · 12 characters');
  assert.equal(fieldHint(field({ required: false, primary: false, entered: 'Marisol' })), 'Optional');
  assert.equal(fieldHint(field({ type: 'DROPDOWN', entered: '001' })), 'Required · list');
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

test('the next step is named beside the buttons', () => {
  assert.equal(nextStepLine('EXPORT'), 'Next: export');
  assert.equal(nextStepLine('APPROVAL'), 'Next: approval before export');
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

test('the page caption names the redacted copy, never the original', () => {
  assert.equal(pageCaption({ documentId: 'a', fileName: '01-loan-application.pdf', pageCount: 2 }, 1),
    'Redacted copy · 01-loan-application.pdf · page 1 of 2');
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

test("task 0156: each document's result says where it was read", () => {
  assert.equal(resultLabel({ result: 'MATCHES', source: 'TYPED' }), 'Matches · typed text');
  assert.equal(resultLabel({ result: 'CLOSE', source: 'OCR' }), 'Close · scan');
  assert.equal(resultLabel({ result: 'DIFFERENT', source: 'TYPED' }), 'Different · typed text');
  assert.equal(resultLabel({ result: 'NOT_PRINTED', source: null }), 'Not printed');
  assert.equal(resultLabel({ result: 'NOT_READ', source: null }), 'Not read');
});

test('task 0156: how many documents agree with each value', () => {
  assert.equal(agreementLine({ documents: 2, typed: 1, scanned: 1 }), '2 documents · 1 typed, 1 scan');
  assert.equal(agreementLine({ documents: 1, typed: 0, scanned: 1 }), '1 document · 1 scan');
  assert.equal(agreementLine({ documents: 3, typed: 0, scanned: 3 }), '3 documents · 3 scans');
  assert.equal(agreementLine({ documents: 0, typed: 0, scanned: 0 }), 'No document');
});

test('task 0156 D20: Use this value is offered only for a cleaned value that a typed document shows', () => {
  const f = field({ outcome: 'DIFFERENT', values: [value({ entered: true, value: '610050223890' }), value({}),
    value({ value: '610050223800', cleaned: '610050223800', typed: 0, scanned: 1, offered: false }),
    value({ value: '148936221 30', cleaned: null, offered: false })] });
  assert.deepEqual(offeredValues(f).map((v) => v.cleaned), ['610050223891'], 'cleaned to digits, never the scan-only one');
  assert.equal(offeredValues({ ...f, hidden: true }).length, 0);
  assert.equal(offeredValues({ ...f, correctable: false }).length, 0);
  assert.equal(notOfferedWhy(f.values![2]), 'Read only from a scan: not offered as a correction.');
  assert.equal(notOfferedWhy(f.values![3]), "Doesn't fit the field's format: not offered.");
  assert.equal(notOfferedWhy(f.values![1]), null);
});

test('task 0156 D20: both buttons fill in the reason', () => {
  assert.equal(correctedReason(value({}), DOCS), 'Corrected to the number printed in promissory-note.pdf, page 2');
  const held = field({ outcome: 'CLOSE_UNCONFIRMED', values: [value({ entered: true, value: '610050223890', firstDocumentId: 'a' })],
    results: [{ documentId: 'a', result: 'MATCHES', source: 'TYPED', page: 1, found: null },
      { documentId: 'b', result: 'CLOSE', source: 'OCR', page: 1, found: '610050223800' }] });
  assert.equal(keptReason([held, field({})], DOCS),
    'Kept as entered: matches promissory-note.pdf (typed); the scanned page was read differently');
  const unsupported = field({ outcome: 'DIFFERENT', values: [value({ entered: true, documents: 0, typed: 0, firstDocumentId: null })] });
  assert.equal(keptReason([unsupported], DOCS), '', 'no document supports it: the person writes why');
});

test('task 0156 D20: a contract number changes only after a question', () => {
  const fields = [field({}), field({ key: 'member_number', primary: false })];
  assert.equal(changesPrimary(fields, { contract_number: '610050223891' }), 'contract_number');
  assert.equal(changesPrimary(fields, { member_number: '14893822130' }), null);
  assert.equal(contractChangeQuestion('610050223890', '610050223891'), 'Change contract 610050223890 to 610050223891?');
  assert.equal(contractChangeQuestion(null, '610050223891'), 'Change the contract number to 610050223891?');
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
  for (const words of [FIELD_CHECK_WORDS.scanOnlyNotOffered, FIELD_CHECK_WORDS.notOfferedFormat, FIELD_CHECK_WORDS.confirmChangeConsequence]) {
    assert.ok(!/\d{4}/.test(words), words);
  }
});

test('task 0186: the field check in the Review panel: its name, what a document prints, and why, decided once for the case', () => {
  const differs = field({ outcome: 'DIFFERENT', entered: '57307001256',
    values: [value({ entered: true, value: '57307001256' }), value({ value: '57307001257', cleaned: '57307001257', firstDocumentId: 'b' })] });
  const item = fieldCheckItem({ fields: [field({ key: 'member', label: 'Member number' }), differs], documents: DOCS });
  assert.equal(item.kind, 'Case field check: contract number');
  assert.equal(item.found, 'purchase-agreement.pdf prints 57307001257');
  assert.equal(item.why, 'purchase-agreement.pdf prints 57307001257; the case has 57307001256. Decide once for the case.');
  assert.equal(item.canUsePrinted, true);
  const hidden = fieldCheckItem({ fields: [field({ label: 'SSN on file', hidden: true, outcome: 'DIFFERENT', values: [value({})] })], documents: DOCS });
  assert.equal(hidden.found, 'Sensitive · hidden', 'a hidden field never shows its value');
  assert.equal(hidden.canUsePrinted, false);
  const missing = fieldCheckItem({ fields: [field({ outcome: 'NOT_FOUND', values: [] })], documents: DOCS });
  assert.equal(missing.found, 'not printed in the documents');
  assert.equal(missing.canUsePrinted, false, 'nothing printed to take: only Keep case number');
  assert.equal(FIELD_CHECK_WORDS.documentsStay, 'The documents stay in this case whatever you choose.');
});
