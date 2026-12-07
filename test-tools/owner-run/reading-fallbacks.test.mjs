import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { countReadingFallbacks, documentReadings, documentReadingsIn, documentReadingsMarkdown, readingFallbacksIn,
  readingFallbacksMarkdown } from './reading-fallbacks.mjs';

const line = (page) => `{"message":"READING_FALLBACK page=${page} reason=BUSY reading=STANDARD","level":"WARN"}`;

test('each READING_FALLBACK page line counts once; other lines do not', () => {
  assert.equal(countReadingFallbacks([line(1), line(2), '{"message":"READING_ENGINE engine=PYTHON"}'].join('\n')), 2);
  assert.equal(countReadingFallbacks('nothing here'), 0);
});

test("the count is read from the run folder's app log; no log is null", () => {
  const run = mkdtempSync(join(tmpdir(), 'fallbacks-'));
  assert.equal(readingFallbacksIn(run), null);
  mkdirSync(join(run, 'logs'));
  writeFileSync(join(run, 'logs', 'app.log'), [line(3), line(4), line(5)].join('\n'));
  assert.equal(readingFallbacksIn(run), 3);
});

test('a python run with fallbacks says it is mixed; 0 is shown plainly; standard shows its count', () => {
  assert.match(readingFallbacksMarkdown('python (http://127.0.0.1:8765)', 45), /mixed run, 45 page/);
  assert.equal(readingFallbacksMarkdown('python (http://127.0.0.1:8765)', 0), ' · reading fallbacks 0');
  assert.equal(readingFallbacksMarkdown('standard', 0), ' · reading fallbacks 0');
  assert.match(readingFallbacksMarkdown('python (x)', null), /not counted/);
  assert.equal(readingFallbacksMarkdown(undefined, 3), '');
});

const doc = (id, stage, reading) => `{"message":"DOCUMENT_READING document=${id} stage=${stage} reading=${reading} pythonPages=1 standardPages=0 fallbackPages=0"}`;

test('task 0263 part 2: each document counted once by its reading across its steps; MIXED when steps differ', () => {
  const log = [doc('a', 'TEXT', 'PYTHON'), doc('a', 'FIND', 'PYTHON'), doc('b', 'TEXT', 'PYTHON'), doc('b', 'FIND', 'STANDARD'),
    doc('c', 'TEXT', 'MIXED'), doc('d', 'TEXT', 'STANDARD'), line(1)].join('\n');
  assert.deepEqual(documentReadings(log), { PYTHON: 1, MIXED: 2, STANDARD: 1 });
  assert.equal(documentReadings(line(1)), null, 'an app from before 0263');
  assert.equal(documentReadingsMarkdown({ PYTHON: 1, MIXED: 2, STANDARD: 1 }), ' · documents read: python 1, mixed 2, standard 1');
  assert.equal(documentReadingsMarkdown(null), '');
  const run = mkdtempSync(join(tmpdir(), 'readings-'));
  assert.equal(documentReadingsIn(run), null);
  mkdirSync(join(run, 'logs'));
  writeFileSync(join(run, 'logs', 'app.log'), log);
  assert.deepEqual(documentReadingsIn(run), { PYTHON: 1, MIXED: 2, STANDARD: 1 });
});
