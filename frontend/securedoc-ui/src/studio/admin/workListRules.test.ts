import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  actionsOf, applyDiscovery, checkLine, countsLine, emptyDraft, fieldChoices, paceLine, pickField, progress, stateWord, toUpload, uploadProblems,
} from './workListRules.ts';
import type { TriggerDiscovery, WorkListCounts } from '../../types';

const counts = (c: Partial<WorkListCounts>): WorkListCounts => ({
  rows: 0, waiting: 0, fetching: 0, fetched: 0, notFound: 0, skipped: 0, refused: 0, failed: 0, duplicates: 0, left: 0, ...c,
});

test('0308: a list reads as its counts, its progress and what may be done with it', () => {
  const c = counts({ rows: 10, fetched: 4, notFound: 1, refused: 1, failed: 1, waiting: 2, fetching: 1, left: 3, duplicates: 1 });
  assert.equal(countsLine(c), '4 fetched · 1 not found · 0 skipped · 1 refused · 1 failed · 3 left · 1 repeated row kept once');
  assert.equal(countsLine(counts({ rows: 1, fetched: 1 })), '1 fetched · 0 not found · 0 skipped · 0 refused · 0 failed · 0 left');
  assert.equal(progress(c), 70);
  assert.equal(progress(counts({})), 100);
  assert.equal(stateWord('PAUSED'), 'Paused');
  assert.deepEqual(actionsOf('RUNNING'), ['pause', 'cancel']);
  assert.deepEqual(actionsOf('PAUSED'), ['resume', 'cancel']);
  assert.deepEqual(actionsOf('DONE'), []);
  assert.deepEqual(actionsOf('CANCELLED'), []);
  assert.equal(paceLine({ atATime: 2, windowStart: '20:00', windowEnd: '06:00', slowSeconds: 10 }),
    '2 at a time, 20:00 to 06:00 entity time; an answer over 10 s is slow');
  assert.equal(paceLine({ atATime: 1, windowStart: '00:00', windowEnd: '00:00', slowSeconds: 5 }), '1 at a time, all day; an answer over 5 s is slow');
});

test('0308: a check says what would be fetched and what is refused', () => {
  assert.equal(checkLine({ listId: null, rows: 6, toFetch: 4, otherEntity: 1, noContractNumber: 0, duplicates: 1, preview: [] }),
    '6 rows: 4 to fetch · 1 for another entity (refused) · 1 repeated (kept once)');
  assert.equal(checkLine({ listId: null, rows: 1, toFetch: 0, otherEntity: 0, noContractNumber: 1, duplicates: 0, preview: [] }),
    '1 row: 0 to fetch · 1 without a contract number (refused)');
});

const csvFound: TriggerDiscovery = {
  format: 'DELIMITED', layout: { delimiter: ';', header: true }, rows: 3, filesPath: null, fileNamePath: null,
  fields: [
    { name: 'Contract', path: 'Contract', repeated: false, sample: null, shape: '10 digits', group: null },
    { name: 'Entity', path: 'Entity', repeated: false, sample: 'north', shape: 'text, 5 characters', group: null },
  ],
};

const jsonFound: TriggerDiscovery = {
  format: 'JSON', layout: {}, rows: 0, filesPath: null, fileNamePath: null,
  fields: [
    { name: 'batch', path: '/batch', repeated: false, sample: 'B1', shape: 'text, 2 characters', group: null },
    { name: 'number', path: '/number', repeated: true, sample: null, shape: '10 digits', group: '/contracts' },
    { name: 'entity', path: '/entity', repeated: true, sample: 'north', shape: 'text, 5 characters', group: '/contracts' },
  ],
};

test('0308: the file sets the format; the fields are picked from what it holds, a sensitive-looking value only by its shape', () => {
  const d = applyDiscovery(emptyDraft(), csvFound);
  assert.equal(d.format, 'DELIMITED');
  assert.equal(d.delimiter, ';');
  const choices = fieldChoices(csvFound, d.format);
  assert.deepEqual(choices.map((c) => c.label), ['Contract: 10 digits', 'Entity: north']);
  const picked = pickField(pickField(d, 'contractNumber', choices[0]), 'entityId', choices[1]);
  assert.equal(picked.contractNumber, 'Contract');
  assert.equal(picked.entityId, 'Entity');
  assert.equal(picked.rowsPath, '');

  const j = applyDiscovery(emptyDraft(), jsonFound);
  const items = fieldChoices(jsonFound, j.format);
  assert.deepEqual(items.map((c) => c.label), ['number (in /contracts): 10 digits', 'entity (in /contracts): north']);
  const pj = pickField(pickField(j, 'contractNumber', items[0]), 'entityId', items[1]);
  assert.deepEqual([pj.rowsPath, pj.contractNumber, pj.entityId], ['/contracts', '/number', '/entity']);
  assert.equal(fieldChoices(null, 'DELIMITED').length, 0);
});

test('0308: an upload is refused until it is complete, and is sent with the settings', () => {
  const d = emptyDraft();
  assert.deepEqual(uploadProblems(d), ['Choose the work list file.', 'Say where the contract number is.', 'Say where the entity ID is.']);
  const ready = { ...d, name: ' night.csv ', fileBase64: 'YQ==', contractNumber: 'Contract', entityId: 'Entity' };
  assert.deepEqual(uploadProblems(ready), []);
  assert.deepEqual(uploadProblems({ ...ready, atATime: 11, windowStart: '24:00', slowSeconds: 0 }),
    ['At a time is 1 to 10.', 'The window is two times, HH:MM.', 'Slow is 1 to 300 seconds.']);
  assert.deepEqual(uploadProblems({ ...ready, format: 'JSON' }), ['Say which repeated item is one contract.']);
  assert.deepEqual(toUpload(ready), {
    name: 'night.csv', fileBase64: 'YQ==', format: 'DELIMITED', layout: { delimiter: ',', header: true }, rowsPath: null,
    contractNumber: 'Contract', entityId: 'Entity', atATime: 2, windowStart: '20:00', windowEnd: '06:00', slowSeconds: 10,
    fetchAgainEvenIfMigrated: false,
  });
  assert.equal(toUpload({ ...ready, format: 'XML', rowsPath: '/list/c' }).layout, null);
  assert.equal(toUpload({ ...ready, format: 'XLSX' }).layout?.delimiter, null);
});
