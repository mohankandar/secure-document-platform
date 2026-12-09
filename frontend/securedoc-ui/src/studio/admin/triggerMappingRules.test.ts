import { test } from 'node:test';
import assert from 'node:assert/strict';
import { changed, formatWords, markerWarning, parseWords, testLines, toSend, versionLine } from './triggerMappingRules.ts';
import type { TriggerMapping } from '../../types';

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

test('0293 (design chat 23:14): a marker on an entity with a required or Primary field warns that drops will be refused', () => {
  const fields = [{ key: 'contract', label: 'Contract number', sensitive: false, required: true },
    { key: 'note', label: 'Note', sensitive: false, required: false }];
  assert.equal(markerWarning('MARKER', fields),
    'This entity requires Contract number. A marker file gives no case fields, so every marker drop here will be refused. '
      + 'Use JSON or XML to read them from the trigger file.');
  assert.equal(markerWarning('MARKER', [fields[1]]), null);
  assert.equal(markerWarning('XML', fields), null);
  assert.equal(markerWarning('MARKER', []), null);
});
