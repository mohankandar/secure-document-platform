import { test } from 'node:test';
import assert from 'node:assert/strict';
import { findingsKey, reusableResult } from './reuse-score.mjs';

const findings = [{ kind: 'SSN', page: 1, status: 'REDACTED', reason: null }, { kind: 'DATE_OF_BIRTH', page: 2, status: 'PENDING', reason: 'X' }];
const previous = {
  drops: [{ name: 'd1', findingsKey: findingsKey(findings) }],
  files: [{ drop: 'd1', file: 'a.pdf', delivered: true, sha256: 'aa', leaks: [], extra: [{ page: 1, words: 2 }] }],
};

test('the findings key does not depend on order, but on every field', () => {
  assert.equal(findingsKey(findings), findingsKey([...findings].reverse()));
  assert.notEqual(findingsKey(findings), findingsKey([{ ...findings[0], status: 'ACCEPTED' }, findings[1]]));
  assert.equal(findingsKey(undefined), findingsKey([]));
});

test('same bytes and same findings: the before-review result, a copy marked reused', () => {
  const r = reusableResult(previous, 'd1', 'a.pdf', 'aa', findingsKey(findings));
  assert.deepEqual(r, { ...previous.files[0], reused: true });
  r.extra.push({ page: 9 });
  assert.equal(previous.files[0].extra.length, 1, 'a copy: the before-review result is never changed');
});

test('other bytes, other findings, or nothing scored before: scored again', () => {
  const key = findingsKey(findings);
  assert.equal(reusableResult(previous, 'd1', 'a.pdf', 'bb', key), null);
  assert.equal(reusableResult(previous, 'd1', 'a.pdf', 'aa', findingsKey([findings[0]])), null);
  assert.equal(reusableResult(previous, 'd1', 'b.pdf', 'aa', key), null);
  assert.equal(reusableResult(previous, 'd2', 'a.pdf', 'aa', key), null);
  assert.equal(reusableResult(undefined, 'd1', 'a.pdf', 'aa', key), null);
  const noHash = { ...previous, files: [{ ...previous.files[0], sha256: undefined }] };
  assert.equal(reusableResult(noHash, 'd1', 'a.pdf', 'aa', key), null);
  const notDelivered = { ...previous, files: [{ ...previous.files[0], delivered: false }] };
  assert.equal(reusableResult(notDelivered, 'd1', 'a.pdf', 'aa', key), null);
});
