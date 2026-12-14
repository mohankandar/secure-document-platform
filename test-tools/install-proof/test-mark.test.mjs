// Task 0282: node --test test-tools/install-proof/test-mark.test.mjs
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { deflateSync } from 'node:zlib';
import { markedBytes } from './test-mark.mjs';

/** A small PDF whose information dictionary is in a compressed object stream, as LexaVault's output has it. */
const pdf = (info) => {
  const objects = deflateSync(Buffer.from(`1 0 << /Producer (proof) ${info} >>`, 'latin1'));
  const content = deflateSync(Buffer.from('BT /F1 12 Tf (page) Tj ET', 'latin1'));
  return Buffer.concat([Buffer.from('%PDF-1.7\n3 0 obj << /Length ' + content.length + ' /Filter /FlateDecode >>\nstream\n', 'latin1'),
    content, Buffer.from('\nendstream\nendobj\n4 0 obj << /Type /ObjStm /N 1 /First 4 /Filter /FlateDecode >>\nstream\n', 'latin1'),
    objects, Buffer.from('\nendstream\nendobj\n%%EOF\n', 'latin1')]);
};

test('the flag inside a compressed object stream is found', () => {
  assert.equal(markedBytes(pdf('/NonProduction true')), true);
});
test('a file without the flag is not marked, whatever its streams hold', () => {
  assert.equal(markedBytes(pdf('/Title (Production)')), false);
});
test('the flag in plain text is found too', () => {
  assert.equal(markedBytes(Buffer.from('%PDF-1.7\n1 0 obj << /NonProduction true >> endobj\n%%EOF', 'latin1')), true);
});
test('a stream that is not compressed is skipped, not an error', () => {
  assert.equal(markedBytes(Buffer.from('%PDF-1.7\n1 0 obj << /Length 4 >>\nstream\nabcd\nendstream\nendobj\n%%EOF', 'latin1')), false);
});
