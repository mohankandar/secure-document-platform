// Task 0350: the worker trace's folders (retention, Clear-Traces, index).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { clearTraces, folderSize, makeRoomForRun, runFolders, traceRoot, writeIndex } from './trace-folder.mjs';

function root() {
  const r = mkdtempSync(join(tmpdir(), 'lv-trace-'));
  for (const name of ['20261208-090000', '20261209-090000', '20261210-090000', '20261211-090000', '20261212-090000', '20261213-090000']) {
    mkdirSync(join(r, name, 'case'), { recursive: true });
    writeFileSync(join(r, name, 'case', 'a-p1.txt'), 'x'.repeat(100));
  }
  mkdirSync(join(r, 'not-a-run'));
  writeFileSync(join(r, 'notes.txt'), 'keep me');
  return r;
}

test('the trace root is C:\\dev\\lexavault\\trace unless LV_TRACE_ROOT says otherwise', () => {
  assert.equal(traceRoot({}), 'C:\\dev\\lexavault\\trace');
  assert.match(traceRoot({ LV_TRACE_ROOT: 'D:\\t' }), /D:\\t$/);
});

test('a new run leaves the last 5 runs (itself included); marked and other folders stay', () => {
  const r = root();
  writeFileSync(join(r, '20261208-090000', 'keep'), '');
  const { deleted, freed } = makeRoomForRun(r, '20261214-090000');
  assert.deepEqual(deleted.map((d) => d.name), ['20261209-090000']);
  assert.equal(freed, 100);
  assert.deepEqual(runFolders(r).map((f) => f.name), ['20261208-090000', '20261210-090000', '20261211-090000', '20261212-090000', '20261213-090000']);
  assert.ok(existsSync(join(r, 'not-a-run')), 'a folder not named like a run is never touched');
  assert.ok(existsSync(join(r, 'notes.txt')));
});

test('Clear-Traces deletes every unmarked run and nothing else', () => {
  const r = root();
  writeFileSync(join(r, '20261212-090000', 'keep'), '');
  const { deleted } = clearTraces(r);
  assert.equal(deleted.length, 5);
  assert.deepEqual(runFolders(r).map((f) => f.name), ['20261212-090000']);
  assert.ok(existsSync(join(r, 'not-a-run')));
});

test('index.html puts Review cases first and each page opens its picture beside its text', () => {
  const r = root();
  const dir = join(r, '20261213-090000');
  mkdirSync(join(dir, 'ts1w-02'), { recursive: true });
  writeFileSync(join(dir, 'ts1w-02', 'doc-p1.txt'), 'RUN id=x');
  mkdirSync(join(dir, 'ts1w-01'), { recursive: true });
  writeFileSync(join(dir, 'ts1w-01', 'doc-p1.txt'), 'RUN id=y');
  const file = writeIndex(dir, { round: '20261213-090000', set: 'ts1w', blockLines: ['Leaks: 0'],
    drops: [{ name: 'ts1w-01', status: 'EXPORTED' }, { name: 'ts1w-02', status: 'PENDING_REVIEW' }] });
  const html = readFileSync(file, 'utf8');
  assert.ok(html.indexOf('ts1w-02') < html.indexOf('ts1w-01'), 'Review first');
  assert.match(html, /Leaks: 0/);
  assert.match(html, /<a href="ts1w-02\/doc-p1.html">doc-p1<\/a>/);
  const viewer = readFileSync(join(dir, 'ts1w-02', 'doc-p1.html'), 'utf8');
  assert.match(viewer, /<img src="doc-p1.jpg"/);
  assert.match(viewer, /<iframe src="doc-p1.txt"/);
  assert.ok(folderSize(dir) > 0);
});
