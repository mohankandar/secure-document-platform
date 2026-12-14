import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_PATTERN, applyDiscovery, changed, discoveryLine, dropLine, dropNames, fieldOptions, fileListOptions, fileNameOptions, formatWords, foundLabel, layoutFor,
  markerWarning, nameKey, parseWords, readinessFor, suggestFields, suggestedPattern, testLines, toBase64, toSend, versionLine,
} from './triggerMappingRules.ts';
import type { MappableField, TriggerDiscovery, TriggerMapping } from '../../types';

const base: TriggerMapping = { format: 'XML', pattern: ' *.xml ', fields: { contract_number: ' /P/N ', member_number: '  ' }, priorityWords: { RUSH: 'URGENT' }, levelWords: {}, filesPath: '', priorityPath: '/P/H' };

test('words are one per line, ours upper case, blank and broken lines ignored', () => {
  assert.deepEqual(parseWords('RUSH = urgent\n\nno equals\n = LOW\nRestricted=CONFIDENTIAL'), { RUSH: 'URGENT', Restricted: 'CONFIDENTIAL' });
  assert.equal(formatWords({ RUSH: 'URGENT' }), 'RUSH = URGENT');
  assert.equal(formatWords(null), '');
});

test('what is sent: trimmed, blank paths dropped', () => {
  const s = toSend(base);
  assert.equal(s.pattern, '*.xml');
  assert.deepEqual(s.fields, { contract_number: '/P/N' });
  assert.equal(s.filesPath, null);
  assert.equal(s.priorityPath, '/P/H');
  assert.equal(s.entityCheckValue, null);
});

test('a marker or LexaVault JSON sends no paths or words', () => {
  const s = toSend({ ...base, format: 'MARKER', entityCheckPath: '/E', entityCheckValue: 'N' });
  assert.deepEqual(s.fields, {});
  assert.equal(s.priorityPath, null);
  assert.deepEqual(s.priorityWords, {});
  assert.equal(s.entityCheckPath, null);
});

test('changed ignores what is not sent', () => {
  assert.equal(changed(base, { ...base, pattern: '*.xml' }), false);
  assert.equal(changed(base, { ...base, fields: { contract_number: '/P/M' } }), true);
});

test('a version line says when it went back', () => {
  assert.equal(versionLine({ ...base, version: 3, pattern: '*.xml', restoredFrom: 1 }), "Version 3: The sender's own XML, *.xml (back to version 1)");
});

test('a Test shows a refusal, values, and never a sensitive value', () => {
  assert.deepEqual(testLines({ refusalCode: 'LV-INT-039', refusedAt: 'entityCheck', fields: [], priority: null, level: null, files: [], notFound: [] }, []),
    ['The drop would be refused: LV-INT-039 (at entityCheck).']);
  const lines = testLines({ refusalCode: null, refusedAt: null, priority: 'URGENT', level: null, files: ['a.pdf'], notFound: [],
    fields: [{ key: 'contract_number', found: true, value: '4471200981', masked: false }, { key: 'member_ssn', found: true, value: null, masked: true }, { key: 'x', found: false, value: null, masked: false }] },
  [{ key: 'contract_number', label: 'Contract Number', sensitive: false }, { key: 'member_ssn', label: 'Member SSN', sensitive: true }]);
  assert.deepEqual(lines, ['Contract Number: 4471200981', 'Member SSN: found (sensitive, not shown)', 'x: not found; the case has no value from the file',
    'Priority: URGENT', 'Level: the folder’s level', 'Files: a.pdf']);
});

test('0304 (design 2a): Test says whether a drop with the names given would be taken now or would wait, and why', () => {
  assert.deepEqual(dropNames(' a.pdf\nbatch.xml,  batch.xml.done \r\n\n'), ['a.pdf', 'batch.xml', 'batch.xml.done']);
  assert.equal(dropLine(undefined), null);
  assert.equal(dropLine({ waiting: null, settleSeconds: 0 }), 'A drop with these names would be taken now.');
  assert.equal(dropLine({ waiting: null, settleSeconds: 60 }), 'A drop with these names would be taken once nothing in it has changed for 60 seconds.');
  assert.equal(dropLine({ waiting: 'marker', settleSeconds: 0 }), 'A drop with these names would wait: the completion marker is not there.');
  assert.equal(dropLine({ waiting: 'lock', settleSeconds: 0 }), 'A drop with these names would wait: a lock file is still there.');
  assert.equal(dropLine({ waiting: 'trigger', settleSeconds: 0 }), 'A drop with these names would wait: no file matches the trigger file name.');
  assert.equal(dropLine({ waiting: 'two-triggers', settleSeconds: 0 }), 'A drop with these names would be refused: two files match the trigger file name.');
  const lines = testLines({ refusalCode: 'LV-INT-039', refusedAt: 'entityCheck', fields: [], priority: null, level: null, files: [], notFound: [],
    drop: { waiting: 'marker', settleSeconds: 0 } }, []);
  assert.deepEqual(lines, ['A drop with these names would wait: the completion marker is not there.', 'The drop would be refused: LV-INT-039 (at entityCheck).']);
});

test('0293 (design chat 23:14): a marker on an entity with a required or Primary field warns that drops will be refused', () => {
  const fields = [{ key: 'contract', label: 'Contract number', sensitive: false, required: true },
    { key: 'note', label: 'Note', sensitive: false, required: false }];
  assert.equal(markerWarning('MARKER', fields),
    'This entity requires Contract number. A marker file gives no case fields, so every marker drop here will be refused. '
      + 'Use a format that holds them (start from an example).');
  assert.equal(markerWarning('MARKER', [fields[1]]), null);
  assert.equal(markerWarning('XML', fields), null);
  assert.equal(markerWarning('MARKER', []), null);
});

// ---- Task 0304 ----

const caseFields: MappableField[] = [
  { key: 'contract_number', label: 'Contract Number', sensitive: false, required: true },
  { key: 'member_ssn', label: 'Member SSN', sensitive: true },
  { key: 'sale_date', label: 'Sale date', sensitive: false },
  { key: 'plan', label: 'Plan', sensitive: false },
];

const csv: TriggerDiscovery = {
  format: 'DELIMITED', layout: { delimiter: ';', header: true, rows: 'PER_DOCUMENT', listSeparator: ';' }, rows: 2,
  fields: [
    { name: 'Contract No.', path: 'Contract No.', repeated: true, sample: null, shape: '10 digits', group: null },
    { name: 'SSN', path: 'SSN', repeated: true, sample: null, shape: '9 digits', group: null },
    { name: 'Plan Code', path: 'Plan Code', repeated: true, sample: 'Gold', shape: 'text, 4 characters', group: null },
    { name: 'Plan Name', path: 'Plan Name', repeated: true, sample: 'Gold plan', shape: 'text, 9 characters', group: null },
    { name: 'File', path: 'File', repeated: true, sample: 'a.pdf', shape: 'text, 5 characters', group: null },
  ],
  filesPath: 'File', fileNamePath: null,
};

test('names match ignoring case, spaces, dots and the spellings of number', () => {
  assert.equal(nameKey('ContractNumber'), nameKey('contract_no'));
  assert.equal(nameKey('Contract No.'), nameKey('contract_number'));
  assert.equal(nameKey('Member Identifier'), nameKey('member-id'));
});

test('suggestions only where the best match is clear; a found field is used once', () => {
  const s = suggestFields(csv, caseFields);
  assert.equal(s.contract_number, 'Contract No.', 'the same name');
  assert.equal(s.member_ssn, 'SSN', 'one name inside the other, and only one such');
  assert.equal(s.plan, undefined, 'Plan Code and Plan Name tie: nothing is guessed');
  assert.equal(s.sale_date, undefined);
  const once = suggestFields(csv, [caseFields[0], { key: 'contract_no', label: 'Contract no', sensitive: false }]);
  assert.deepEqual(Object.values(once), ['Contract No.']);
});

test('a sensitive case field shows only the shape of what it could be filled from', () => {
  assert.equal(foundLabel(csv.fields[2]), 'Plan Code (“Gold”)');
  assert.equal(foundLabel(csv.fields[2], true), 'Plan Code (text, 4 characters)');
  assert.equal(foundLabel(csv.fields[1]), 'SSN (9 digits)');
  assert.deepEqual(fieldOptions(csv, true)[3], ['Plan Code', 'Plan Code (text, 4 characters)']);
  assert.deepEqual(fieldOptions(csv, false)[0], ['', '— not in the file —']);
});

const xml: TriggerDiscovery = {
  format: 'XML', layout: {}, rows: 0, filesPath: '/P/Docs/Doc', fileNamePath: 'File',
  fields: [
    { name: 'Number', path: '/P/Number', repeated: false, sample: null, shape: '10 digits', group: null },
    { name: 'Doc', path: '/P/Docs/Doc', repeated: true, sample: null, shape: 'a list of 2 entries', group: null },
    { name: 'File', path: 'File', repeated: true, sample: 'a.pdf', shape: 'text, 5 characters', group: '/P/Docs/Doc' },
    { name: 'id', path: '@id', repeated: true, sample: 'D-1', shape: 'text, 3 characters', group: '/P/Docs/Doc' },
  ],
};

test('JSON and XML: case fields from single values, the file list from a repeated list, the name within one entry', () => {
  assert.deepEqual(fieldOptions(xml, false).map(([v]) => v), ['', '/P/Number']);
  assert.deepEqual(fileListOptions(xml).map(([v]) => v), ['', '/P/Docs/Doc']);
  assert.deepEqual(fileNameOptions(xml, '/P/Docs/Doc').map(([v]) => v), ['', 'File', '@id']);
  assert.deepEqual(fileNameOptions(xml, null).map(([v]) => v), ['']);
  assert.deepEqual(fileListOptions(csv).map(([v]) => v), ['', 'Contract No.', 'SSN', 'Plan Code', 'Plan Name', 'File'], 'rows: any column');
});

test('an example sets the format, layout, file list and suggestions, and keeps the pattern, words and readiness', () => {
  const draft: TriggerMapping = { ...base, priorityPath: '/old', readiness: { mode: 'MANIFEST_AND_MARKER', pattern: '*.ok', settleSeconds: 0 } };
  const next = applyDiscovery(draft, csv, caseFields);
  assert.equal(next.format, 'DELIMITED');
  assert.equal(next.pattern, draft.pattern);
  assert.deepEqual(next.priorityWords, draft.priorityWords);
  assert.equal(next.priorityPath, null, 'paths of the old format are cleared');
  assert.equal(next.filesPath, 'File');
  assert.deepEqual(next.layout, { delimiter: ';', header: true, rows: 'PER_DOCUMENT', listSeparator: ';' });
  assert.deepEqual(next.readiness, draft.readiness);
  assert.equal(next.fields.contract_number, 'Contract No.');
  const marker = applyDiscovery(draft, { ...csv, format: 'MARKER', fields: [], filesPath: null }, caseFields);
  assert.deepEqual(marker.fields, {});
  assert.equal(discoveryLine({ ...csv, format: 'MARKER' }), 'This file has no fields we can read: it is used as a marker (its arrival is the trigger).');
  assert.equal(discoveryLine(csv), 'Found: CSV, TSV or another delimiter, 2 rows, 5 fields. Values that look sensitive show only their shape.');
});

test('what is sent: only the layout a format uses, and a readiness that holds', () => {
  assert.equal(layoutFor('JSON', { delimiter: ',' }), null);
  assert.deepEqual(layoutFor('KEY_VALUE', { header: true, listSeparator: '' }), { delimiter: null, header: false, rows: 'PER_DOCUMENT', listSeparator: ';' });
  assert.deepEqual(layoutFor('XLSX', { delimiter: ',', header: false, rows: 'ONE_ROW' }), { delimiter: null, header: false, rows: 'ONE_ROW', listSeparator: ';' });
  assert.deepEqual(readinessFor(null), { mode: 'TRIGGER', pattern: null, settleSeconds: 0 });
  assert.deepEqual(readinessFor({ mode: 'TRIGGER', pattern: '*.ok', settleSeconds: 30 }), { mode: 'TRIGGER', pattern: null, settleSeconds: 30 });
  assert.deepEqual(readinessFor({ mode: 'LOCK_WHILE_WRITING', pattern: ' *.lck ', settleSeconds: 0 }), { mode: 'LOCK_WHILE_WRITING', pattern: '*.lck', settleSeconds: 60 });
  const sent = toSend({ ...base, format: 'DELIMITED', fileNamePath: 'x', layout: { delimiter: '\t', header: true } });
  assert.equal(sent.fileNamePath, null, 'only JSON and XML have a name within an entry');
  assert.equal(sent.layout?.delimiter, '\t');
  assert.equal(changed(base, { ...base, readiness: { mode: 'TRIGGER', settleSeconds: 60 } }), true);
});

test('a file is sent as base64, byte for byte', () => {
  assert.equal(toBase64(new Uint8Array([0x50, 0x4b, 3, 4, 0xff])), 'UEsDBP8=');
  const big = new Uint8Array(100_000).fill(65);
  assert.equal(atob(toBase64(big)).length, 100_000);
});

test('0326 (F3): an example suggests its own extension while the pattern is blank or the built-in one; a chosen pattern stays', () => {
  assert.equal(suggestedPattern('TS-425566.xml'), '*.xml');
  assert.equal(suggestedPattern(' Batch.CSV '), '*.csv');
  assert.equal(suggestedPattern('manifest'), null);
  assert.equal(suggestedPattern('a.pdf'), null, 'a trigger file is never a PDF');
  assert.equal(suggestedPattern(undefined), null);
  const xmlFound: TriggerDiscovery = { ...csv, format: 'XML' };
  assert.equal(applyDiscovery({ ...base, pattern: DEFAULT_PATTERN }, xmlFound, caseFields, 'TS-425566.xml').pattern, '*.xml');
  assert.equal(applyDiscovery({ ...base, pattern: '  ' }, xmlFound, caseFields, 'TS-425566.xml').pattern, '*.xml');
  assert.equal(applyDiscovery({ ...base, pattern: 'drop-*.xml' }, xmlFound, caseFields, 'TS-425566.xml').pattern, 'drop-*.xml');
  assert.equal(applyDiscovery({ ...base, pattern: DEFAULT_PATTERN }, xmlFound, caseFields).pattern, DEFAULT_PATTERN, 'no name: kept');
});
