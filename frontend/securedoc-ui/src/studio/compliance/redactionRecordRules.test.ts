import { test } from 'node:test';
import assert from 'node:assert/strict';
import { counts, decidedLine, factsLine, foundByLine, idOrNull, itemTitle, settingsLine, words, type RecordItem } from './redactionRecordRules.ts';

const auto: RecordItem = { page: 1, kind: 'SSN', outcome: 'HIDDEN', shown: 'KEEP_LAST_FOUR', foundBy: 'TEXT',
  decidedBy: 'AUTOMATIC', rule: 'CONFIDENCE_POLICY', decidedAt: '2026-12-08T23:00:00Z' };
const person: RecordItem = { page: 2, kind: 'DATE_OF_BIRTH', outcome: 'NOT_HIDDEN', shown: null, foundBy: 'TEXT,VISION',
  decidedBy: 'PERSON', person: 'Rita Reviewer', personId: 'p-1', decidedAt: '2026-12-08T22:00:00Z', heldReason: 'LOW_CONFIDENCE' };
const old: RecordItem = { page: 3, kind: 'PHONE_NUMBER', outcome: 'HIDDEN', shown: 'REMOVE_FULLY', decidedBy: 'NOT_RECORDED' };

test('an item reads as page, kind, outcome and how it is shown', () => {
  assert.match(itemTitle(auto), /^Page 1 · .+ · Hidden \(last four kept\)$/);
  assert.match(itemTitle(person), /^Page 2 · .+ · Not hidden$/);
});

test('who decided: the rule, the person with why it was held, or not recorded (never made up)', () => {
  assert.equal(decidedLine(auto), "Decided automatically by the entity's confidence rule, 2026-12-08T23:00:00Z");
  assert.equal(decidedLine(person), 'Decided by Rita Reviewer, 2026-12-08T22:00:00Z; held because: low confidence');
  assert.equal(decidedLine({ ...person, person: null }), 'Decided by a person (id p-1), 2026-12-08T22:00:00Z; held because: low confidence');
  assert.equal(decidedLine(old), 'Who decided: not recorded');
});

test('how it was found, and the counts', () => {
  assert.equal(foundByLine(person), "Found by the page's text, the AI reading the page picture");
  assert.equal(foundByLine(old), 'Found by: not recorded');
  assert.deepEqual(counts({ items: [auto, person, old], pagesFinished: [], checks: [] }),
    { hidden: 2, notHidden: 1, byPerson: 1, automatic: 1, notRecorded: 1 });
});

test('a check shows its counts only; an unknown code is shown as it is', () => {
  assert.equal(factsLine({ check: 'DOCUMENT_REDACTION_VERIFIED', result: 'SUCCESS', facts: { pages: '3', coveredRedactions: '2' } }),
    'pages 3 · coveredRedactions 2');
  assert.equal(words('SOMETHING_NEW'), 'SOMETHING_NEW');
});

test('only an id is sent to the server', () => {
  assert.equal(idOrNull('  0A1B2C3D-1111-2222-3333-444455556666 '), '0a1b2c3d-1111-2222-3333-444455556666');
  assert.equal(idOrNull('case 42'), null);
});

test('0322: the settings line names the kinds and presets on and the list version; never a key, never made up', () => {
  const body = { items: [], pagesFinished: [], checks: [] };
  assert.equal(settingsLine(body), null);
  assert.equal(settingsLine({ ...body, kindsListVersion: '2026.12.1' }), 'kinds list 2026.12.1');
  assert.equal(settingsLine({ ...body, kindsListVersion: '2026.12.1',
    settings: { kindsOn: ['SSN', 'MEDICAL_RECORD_NUMBER'], presetsOn: ['GLBA', 'PCI_DSS'] } }),
    '2 kinds on (Social Security Number, Medical record number) · presets Financial (GLBA), Card (PCI DSS) · kinds list 2026.12.1');
  assert.equal(settingsLine({ ...body, settings: { kindsOn: [], presetsOn: [] } }), 'no kinds on · no presets');
});
