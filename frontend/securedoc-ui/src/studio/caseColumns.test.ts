import assert from 'node:assert/strict';
import test from 'node:test';
import { caseGridTemplates, extraColumnKeys, extraTrack, idTrack, measureColumns } from './caseColumns.ts';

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

test('task 0132 D6: the other columns want their longest value and give way first, down to a minimum', () => {
  assert.equal(extraTrack('member_number', 11), 'minmax(56px, 96px)');
  assert.equal(extraTrack('received', 0), 'minmax(56px, 92px)');
  assert.equal(extraTrack('notes', 400), 'minmax(56px, 240px)');
  assert.equal(extraTrack('service_entity', 3), 'minmax(35px, 35px)');
});

test('task 0132 D6: every width keeps the ID and the ticked columns; narrower widths drop docs, then source', () => {
  const widths = measureColumns([
    { id: '003712600805', values: { member_number: '00010325966', received: '2h ago' } },
    { id: '000400000001', values: { member_number: '1', received: 'just now' } },
  ], ['member_number', 'received']);
  assert.deepEqual(widths, { idChars: 12, extras: [{ key: 'member_number', chars: 11 }, { key: 'received', chars: 8 }] });
  const t = caseGridTemplates(widths);
  const head = '122px minmax(56px, 96px) minmax(56px, 92px)';
  assert.equal(t.wide, `${head} 90px 80px minmax(0, 1fr) var(--cf-stage-col, 236px) 80px`);
  assert.equal(t.mid, `${head} 80px minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`);
  assert.equal(t.narrow, `${head} minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`);
});
