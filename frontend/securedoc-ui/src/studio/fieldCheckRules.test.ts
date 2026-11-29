import assert from 'node:assert/strict';
import test from 'node:test';
import {
  changedValues, fieldCheckHeading, fieldHint, firstPlace, foundLine, matchPlaces, nextStepLine, outcomeLabel, pageCaption,
  type FieldCheckField,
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
  assert.deepEqual(firstPlace({ fields, documents: docs }), { documentId: 'b', page: 3 });
  assert.deepEqual(matchPlaces(fields), [{ documentId: 'b', page: 3 }, { documentId: 'a', page: 1 }]);
  assert.deepEqual(firstPlace({ fields: [field({})], documents: docs }), { documentId: 'a', page: 1 });
  assert.equal(firstPlace({ fields: [], documents: [] }), null);
});

test('the page caption names the redacted copy, never the original', () => {
  assert.equal(pageCaption({ documentId: 'a', fileName: '01-loan-application.pdf', pageCount: 2 }, 1),
    'Redacted copy · 01-loan-application.pdf · page 1 of 2');
  assert.equal(pageCaption(undefined, 1), 'Redacted copy');
});
