import assert from 'node:assert/strict';
import test from 'node:test';
import { SOURCE_SLOT_PX, caseGridTemplates, estimate, extraColumnKeys, extraTrack, fontMeasure, idTrack, measureColumns, sourceTrack } from './caseColumns.ts';

test('task 0132 D6: each ticked column is its own column, in the View menu order; Source keeps its own slot', () => {
  const offered = ['member_number', 'service_entity', 'received', 'uploaded', 'source'];
  assert.deepEqual(extraColumnKeys(['received', 'member_number', 'source', 'uploaded', 'service_entity'], offered),
    ['member_number', 'service_entity', 'received', 'uploaded']);
  assert.deepEqual(extraColumnKeys(['received', 'source'], offered), ['received']);
  assert.deepEqual(extraColumnKeys([], offered), []);
  // A column the server no longer offers but the person still has ticked keeps its place at the end.
  assert.deepEqual(extraColumnKeys(['old_field', 'received'], offered), ['received', 'old_field']);
});

test('task 0132 D6: the main ID column fits the longest main ID and never shrinks', () => {
  // 12 digits in 15 px IBM Plex Mono (9 px each) plus the cell padding.
  assert.equal(idTrack(12), '122px');
  assert.ok(!idTrack(12).includes('minmax'), 'a fixed track: it never gives way');
  assert.equal(idTrack(2), idTrack(6), 'a short ID still gets a usable column');
});

test('task 0132 D6: the other columns want their widest value plus padding and give way first, down to a minimum', () => {
  assert.equal(extraTrack(86.2), 'minmax(56px, 101px)');
  assert.equal(extraTrack(500), 'minmax(56px, 240px)');
  // A short value still gets a column a little wider than three characters, and never shrinks below its value.
  assert.equal(extraTrack(23), 'minmax(38px, 38px)');
  assert.equal(extraTrack(0), 'minmax(38px, 38px)');
});

test('task 0132 D6: Source keeps its old slot, and grows (giving way first) only for a longer value', () => {
  assert.equal(sourceTrack(0), `${SOURCE_SLOT_PX}px`, 'not ticked: the slot stays, so the columns stay in line');
  assert.equal(sourceTrack(40), `${SOURCE_SLOT_PX}px`);
  assert.equal(sourceTrack(101.5), `minmax(${SOURCE_SLOT_PX}px, 116px)`);
});

test('task 0132 D6: widths come from the measure; the estimate is generous enough for 13 px digits', () => {
  const rows = [
    { id: '003712600805', values: { member_number: '00010325966', received: '2h ago' }, source: 'Upload' },
    { id: '000400000001', values: { member_number: '1', received: 'just now' }, source: 'Watched folder' },
  ];
  const measure = (text: string, cell: 'col' | 'source') => text.length * (cell === 'source' ? 7 : 8);
  assert.deepEqual(measureColumns(rows, ['member_number', 'received'], measure),
    { idChars: 12, extras: [{ key: 'member_number', px: 88 }, { key: 'received', px: 64 }], sourcePx: 98 });
  // IBM Plex Sans digits at 13 px are about 7.7 px wide: the estimate gives more.
  assert.ok(estimate('00010325966', 'col') >= 11 * 7.7);
  // No canvas (as in these tests): the estimate.
  assert.equal(fontMeasure(undefined), estimate);
});

test('task 0132 D6: every width keeps the ID and the ticked columns; narrower widths drop docs, then source', () => {
  const t = caseGridTemplates({ idChars: 12, extras: [{ key: 'member_number', px: 88 }, { key: 'received', px: 64 }], sourcePx: 98 });
  const head = '122px minmax(56px, 102px) minmax(56px, 78px)';
  const source = `minmax(${SOURCE_SLOT_PX}px, 112px)`;
  assert.equal(t.wide, `${head} ${source} 80px minmax(0, 1fr) var(--cf-stage-col, 236px) 80px`);
  assert.equal(t.mid, `${head} ${source} minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`);
  assert.equal(t.narrow, `${head} minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`);
});
