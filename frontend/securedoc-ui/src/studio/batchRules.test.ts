import assert from 'node:assert/strict';
import test from 'node:test';
import { LINK_VERSION_WORDS, batchHeading, batchSummary, hasNewVersion, possibleVersions, showsHistory } from './batchRules.ts';

test('0124: a possible version is offered for linking only with the document it may follow', () => {
  const batch = { files: [
    { outcome: 'POSSIBLE_VERSION', documentId: 'd2', possibleVersionOf: 'd1' },
    { outcome: 'POSSIBLE_VERSION', documentId: 'd3', possibleVersionOf: null },
    { outcome: 'NEW_VERSION', documentId: 'd4', possibleVersionOf: 'd1' },
    { outcome: 'NEW_DOCUMENT', documentId: 'd5' },
  ] };
  assert.deepEqual(possibleVersions(batch), [{ documentId: 'd2', follows: 'd1' }]);
  assert.deepEqual(possibleVersions({ files: [] }), []);
  assert.equal(LINK_VERSION_WORDS.line('statement.pdf', 'statement.pdf (v1)'), 'statement.pdf may be a new version of statement.pdf (v1)');
});

test('a batch is named by its number and where it came from', () => {
  assert.equal(batchHeading({ number: 2, source: 'PUSH_API' }), 'Batch 2 · from the API');
  assert.equal(batchHeading({ number: 1, source: 'WATCHED_FOLDER' }), 'Batch 1 · from the watched folder');
  assert.equal(batchHeading({ number: 3, source: 'SOMETHING_NEW' }), 'Batch 3 · from another source');
});

test('a batch says what it brought, in plain words', () => {
  assert.equal(batchSummary({ files: [{ outcome: 'NEW_DOCUMENT', version: 1 }] }), '1 new document');
  assert.equal(batchSummary({ files: [
    { outcome: 'SKIPPED_IDENTICAL', version: null },
    { outcome: 'SKIPPED_IDENTICAL', version: null },
    { outcome: 'NEW_VERSION', version: 3 },
    { outcome: 'NEW_VERSION', version: 2 },
    { outcome: 'POSSIBLE_VERSION', version: 1 },
  ] }), '1 new document, 2 new versions (v2, v3), 2 exact copies not processed');
  assert.equal(batchSummary({ files: [] }), 'No files');
});

test('the history shows from the second batch; the badge only for a new version in the latest batch', () => {
  assert.equal(showsHistory(undefined), false);
  assert.equal(showsHistory([{}]), false);
  assert.equal(showsHistory([{}, {}]), true);
  assert.equal(hasNewVersion([{ number: 1, files: [{ outcome: 'NEW_DOCUMENT', version: 1 }] }]), false);
  assert.equal(hasNewVersion([
    { number: 1, files: [{ outcome: 'NEW_DOCUMENT', version: 1 }] },
    { number: 2, files: [{ outcome: 'NEW_VERSION', version: 2 }] }]), true);
  assert.equal(hasNewVersion([
    { number: 2, files: [{ outcome: 'NEW_VERSION', version: 2 }] },
    { number: 3, files: [{ outcome: 'NEW_DOCUMENT', version: 1 }] }]), false, 'only the latest batch counts');
});
