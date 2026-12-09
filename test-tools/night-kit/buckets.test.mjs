// Task 0299: tests for the night kit's reconciliation rules (node --test test-tools/night-kit/buckets.test.mjs).
// Made-up cases and ids only.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { reconcile, caseState, dropReference, DELIVERED, IN_REVIEW, STOPPED, REFUSED, WORKING, UNACCOUNTED, CLOSED } from './buckets.mjs';

const drop = (name, files = ['a.pdf', 'b.pdf']) => ({ case: name, reference: `installed/${name}`, files });
const empty = () => ({ observations: [], packages: [], documents: [], jobs: [], exports: [], incidents: [], jobDoubles: 0 });
const taken = (db, name, id, status, files = ['a.pdf', 'b.pdf']) => {
  db.observations.push({ reference: `installed/${name}`, status: 'ACCEPTED', packageId: id });
  db.packages.push({ id, status });
  for (const f of files) db.documents.push({ packageId: id, fileName: f });
};

test('the drop reference is the folder key and the first 12 hex of the folder name\'s SHA-256', async () => {
  const r = await dropReference('mig1-001-timeshare-x');
  assert.match(r, /^installed\/[0-9a-f]{12}$/);
  assert.equal(r, await dropReference('mig1-001-timeshare-x'));
  assert.notEqual(r, await dropReference('mig1-002-timeshare-x'));
});

test('every document lands in one bucket, and a clean night is ok', () => {
  const db = empty();
  taken(db, 'c1', 'p1', 'COMPLETED'); db.exports.push({ packageId: 'p1', cycle: 1 });
  taken(db, 'c2', 'p2', 'PENDING_REVIEW');
  taken(db, 'c3', 'p3', 'FAILED'); db.jobs.push({ packageId: 'p3', status: 'NEEDS_IT', lvCode: 'LV-PRC-012', updatedAt: '2' });
  db.observations.push({ reference: 'installed/c4', status: 'REJECTED', code: 'LV-INT-038' });
  const r = reconcile([drop('c1'), drop('c2'), drop('c3'), drop('c4')], db);
  assert.equal(r.documentsIn, 8);
  assert.equal(r.totals[DELIVERED], 2);
  assert.equal(r.totals[IN_REVIEW], 2);
  assert.equal(r.totals[STOPPED], 2);
  assert.equal(r.totals[REFUSED], 2);
  assert.equal(r.totals[UNACCOUNTED], 0);
  assert.ok(r.ok);
  assert.deepEqual(r.byCode.map((c) => c.code).sort(), ['LV-INT-038', 'LV-PRC-012']);
});

test('a completed case without an export record is unaccounted, never delivered', () => {
  const db = empty();
  taken(db, 'c1', 'p1', 'COMPLETED');
  const r = reconcile([drop('c1')], db);
  assert.equal(r.totals[DELIVERED], 0);
  assert.equal(r.totals[UNACCOUNTED], 2);
  assert.equal(r.ok, false);
});

test('a drop left in _processing (restart with coordination off) is unaccounted', () => {
  const r = reconcile([drop('c1')], empty(), { processing: ['c1'], incoming: [] });
  assert.equal(r.totals[UNACCOUNTED], 2);
  assert.equal(r.byCode[0].code, 'left in _processing');
  assert.equal(r.ok, false);
});

test('a drop never seen and not in any folder is unaccounted; one still in the root is still working', () => {
  const r = reconcile([drop('gone'), drop('waiting')], empty(), { processing: [], incoming: ['waiting'] });
  assert.equal(r.totals[UNACCOUNTED], 2);
  assert.equal(r.totals[WORKING], 2);
});

test('a dropped file missing from a finished case is unaccounted; the rest of the case keeps its bucket', () => {
  const db = empty();
  taken(db, 'c1', 'p1', 'PENDING_REVIEW', ['a.pdf']);
  const r = reconcile([drop('c1')], db);
  assert.equal(r.totals[IN_REVIEW], 1);
  assert.equal(r.totals[UNACCOUNTED], 1);
  assert.equal(r.ok, false);
});

test('a file missing from a case still being taken in is still working, not unaccounted', () => {
  const db = empty();
  taken(db, 'c1', 'p1', 'CREATED', ['a.pdf']);
  const r = reconcile([drop('c1')], db);
  assert.equal(r.totals[WORKING], 2);
  assert.equal(r.totals[UNACCOUNTED], 0);
});

test('doubles: two cases for one drop, a file taken twice, an extra document, an export cycle twice, jobs twice', () => {
  const db = empty();
  taken(db, 'c1', 'p1', 'COMPLETED'); db.exports.push({ packageId: 'p1', cycle: 1 }, { packageId: 'p1', cycle: 1 });
  db.observations.push({ reference: 'installed/c1', status: 'ACCEPTED', packageId: 'p9' });
  db.documents.push({ packageId: 'p1', fileName: 'a.pdf' }, { packageId: 'p1', fileName: 'z.pdf' });
  db.jobDoubles = 3;
  const r = reconcile([drop('c1')], db);
  const what = r.doubles.map((d) => d.what);
  assert.ok(what.includes('2 cases for one drop'));
  assert.ok(what.includes('a file taken in 2 times'));
  assert.ok(what.includes('1 documents that were not dropped'));
  assert.ok(what.includes('an export cycle recorded twice'));
  assert.ok(what.includes('3 stage jobs done twice'));
  assert.equal(r.ok, false);
});

test('a drop seen again after a restart (duplicate observation, same case) is no double', () => {
  const db = empty();
  taken(db, 'c1', 'p1', 'COMPLETED'); db.exports.push({ packageId: 'p1', cycle: 1 });
  db.observations.push({ reference: 'installed/c1', status: 'DUPLICATE', packageId: 'p1' });
  const r = reconcile([drop('c1')], db);
  assert.ok(r.ok);
  assert.equal(r.totals[DELIVERED], 2);
});

test('stopped cases take the newest job code, else the incident reason', () => {
  assert.equal(caseState({ status: 'FAILED' }, [{ status: 'NEEDS_IT', lvCode: 'LV-PRC-005', updatedAt: '1' }, { status: 'NEEDS_IT', lvCode: 'LV-PRC-008', updatedAt: '2' }], [], []).code, 'LV-PRC-008');
  assert.equal(caseState({ status: 'FAILED' }, [], [], [{ reason: 'READING_SERVICE_BUSY' }]).code, 'READING_SERVICE_BUSY');
  assert.equal(caseState({ status: 'FAILED' }, [], [], []).code, 'no code recorded');
});

test('rejected and cancelled cases are closed by a person; an unknown status is unaccounted', () => {
  assert.equal(caseState({ status: 'REJECTED' }, [], [], []).bucket, CLOSED);
  assert.equal(caseState({ status: 'SOMETHING_NEW' }, [], [], []).bucket, UNACCOUNTED);
  assert.equal(caseState({ status: 'PROCESSING' }, [], [], []).bucket, WORKING);
});

test('task 0307: live and migration cases are counted apart when the app records the type; older apps: one table only', () => {
  const db = empty();
  taken(db, 'c1', 'p1', 'COMPLETED'); db.exports.push({ packageId: 'p1', cycle: 1 });
  taken(db, 'c2', 'p2', 'COMPLETED'); db.exports.push({ packageId: 'p2', cycle: 1 });
  taken(db, 'c3', 'p3', 'PENDING_REVIEW');
  db.observations.push({ reference: 'installed/c4', status: 'REJECTED', code: 'LV-INT-038' });
  const drops = [drop('c1'), drop('c2'), drop('c3'), drop('c4')];
  assert.equal(reconcile(drops, db).byIntake, null, 'no type recorded: no split');
  db.packages.find((p) => p.id === 'p1').intakeType = 'LIVE';
  db.packages.find((p) => p.id === 'p2').intakeType = 'MIGRATION';
  db.packages.find((p) => p.id === 'p3').intakeType = 'MIGRATION';
  db.routingSkipped = 2;
  const r = reconcile(drops, db);
  assert.equal(r.byIntake.LIVE[DELIVERED], 2);
  assert.equal(r.byIntake.MIGRATION[DELIVERED], 2);
  assert.equal(r.byIntake.MIGRATION[IN_REVIEW], 2);
  assert.equal(r.byIntake.NO_CASE[REFUSED], 2);
  assert.equal(r.routingSkipped, 2);
  assert.ok(r.ok);
});
