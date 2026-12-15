// Tests for the trace key block and the per-worker scorer (made-up values only).
import test from 'node:test';
import assert from 'node:assert/strict';
import { parseLine, parseTrace, parseKey, parseBox, quote } from './trace-lines.mjs';
import { keyLines, withKey } from './trace-key.mjs';
import { samePlace, scorePage, scoreRun, scoreText } from './trace-score.mjs';

const doc = {
  file: '700000000001-03-ts-deed.pdf',
  expected: [['SSN', '900-12-3456', 1], ['Date of birth', '01/02/1950', 2]],
  must_not: [['contract number', '700-000000-001', 1], ['card deposit date', '03/04/1988', 1]],
  not_human_readable: [['SSN', '900-12-3456', 1, [0.5, 0.5, 0.1, 0.02], 'smudge']],
  places: [
    { list: 'expected', i: 0, label: 'SS#', value_box: [0.3, 0.2, 0.15, 0.02], label_box: [0.2, 0.2, 0.05, 0.02] },
    { list: 'must_not', i: 0, label: null, value_box: [0.6, 0.1, 0.15, 0.02], label_box: null },
  ],
};

test('a line gives its verb and fields, quoted values unescaped', () => {
  const e = parseLine('PROPOSE item=3 worker=text-ai kind=SSN text="say \\"hi\\" there" box=0.1,0.2,0.3,0.04');
  assert.equal(e.verb, 'PROPOSE');
  assert.equal(e.fields.text, 'say "hi" there');
  assert.deepEqual(parseBox(e.fields.box), [0.1, 0.2, 0.3, 0.04]);
  assert.equal(parseLine('Header: run 20261213-144533'), null);
});

test('answer and key blocks are never events', () => {
  const ev = parseTrace(['BEGIN-KEY x', 'KEY list=cover kind=SSN', 'END-KEY', 'READ worker=reader-python words=3',
    'BEGIN-ANSWER worker=text-ai', 'PROPOSE item=9 worker=fake', 'END-ANSWER', 'FINAL item=1 outcome=cover'].join('\n'));
  assert.deepEqual(ev.map((e) => e.verb), ['READ', 'FINAL']);
});

test('the key lines of a page carry kind, text, place and label; unplaced values have no box', () => {
  const lines = keyLines(doc, 1);
  assert.equal(lines.length, 4);
  assert.match(lines[0], /^KEY list=cover kind=SSN text=900-12-3456 box=0\.3000,0\.2000,0\.1500,0\.0200 label=SS# label_box=/);
  assert.match(lines[1], /^KEY list=must-not kind="contract number"/);
  assert.doesNotMatch(lines[2], /box=/);
  assert.match(lines[3], /^KEY list=unreadable .* box=0\.5000/);
  assert.equal(keyLines(doc, 2).length, 1);
});

test('writing the key twice leaves one block', () => {
  const once = withKey('HEADER\nFINAL item=1 outcome=cover\n', 'h', ['KEY list=cover kind=SSN']);
  const twice = withKey(once, 'h', ['KEY list=cover kind=SSN']);
  assert.equal(twice, once);
  assert.equal(parseKey(twice).length, 1);
});

test('quote leaves plain words bare and quotes the rest', () => {
  assert.equal(quote('SSN'), 'SSN');
  assert.equal(quote('a "b"'), '"a \\"b\\""');
  assert.equal(quote(''), '""');
});

test('same place: half the smaller box overlapping', () => {
  assert.ok(samePlace([0.1, 0.1, 0.2, 0.02], [0.15, 0.1, 0.2, 0.02]));
  assert.ok(!samePlace([0.1, 0.1, 0.2, 0.02], [0.29, 0.1, 0.2, 0.02]));
  assert.ok(!samePlace(null, [0, 0, 1, 1]));
});

function page(events) {
  const text = withKey(events.join('\n'), 'h', keyLines(doc, 1));
  return { key: parseKey(text), events: parseTrace(text) };
}

test('per worker: found, missed, false hits, other; the final result gives leaks and wrong covers', () => {
  const { key, events } = page([
    'READ worker=reader-python words=40',
    'PROPOSE item=1 worker=pattern-rules kind=SSN text="900-12-3456" box=0.3,0.2,0.15,0.02',
    'PROPOSE item=2 worker=text-ai kind=ACCOUNT text="700-000000-001" box=0.6,0.1,0.15,0.02',
    'PROPOSE item=3 worker=text-ai kind=SSN text="x" box=0.8,0.8,0.1,0.02',
    'FINAL item=1 outcome=cover reason=PROVEN',
    'FINAL item=2 outcome=cover reason=AI',
    'FINAL item=3 outcome=review reason=UNSURE',
  ]);
  const s = scorePage(key, events);
  assert.deepEqual([s.workers['pattern-rules'].found, s.workers['pattern-rules'].missed], [1, 0]);
  assert.deepEqual([s.workers['text-ai'].found, s.workers['text-ai'].missed, s.workers['text-ai'].falseHits, s.workers['text-ai'].other], [0, 1, 1, 1]);
  assert.ok(!('reader-python' in s.workers && s.workers['reader-python'].missed));
  assert.deepEqual(s.leaks, []);
  assert.deepEqual(s.wrongCovers, ['contract number']);
  assert.equal(s.review.length, 1);
});

test('a value to cover with no final cover is a leak', () => {
  const { key, events } = page(['PROPOSE item=1 worker=labeller kind=SSN box=0.3,0.2,0.15,0.02', 'FINAL item=1 outcome=keep reason=X']);
  assert.deepEqual(scorePage(key, events).leaks, ['SSN']);
});

test('a run lists Review cases in order and marks the first five; the text has kinds, never values', () => {
  const p = (c, review) => {
    const { key, events } = page([`PROPOSE item=1 worker=pattern-rules kind=SSN box=0.3,0.2,0.15,0.02`, `FINAL item=1 outcome=${review ? 'review' : 'cover'}`]);
    return { case: c, document: 'd', page: 1, key, events };
  };
  const run = scoreRun(['c1', 'c2', 'c3', 'c4', 'c5', 'c6', 'c7'].map((c, i) => p(c, i !== 1)));
  assert.deepEqual(run.reviewCases, ['c1', 'c3', 'c4', 'c5', 'c6', 'c7']);
  assert.deepEqual(run.loop, ['c1', 'c3', 'c4', 'c5', 'c6']);
  const text = scoreText(run);
  assert.match(text, /pattern-rules/);
  assert.match(text, /\* c6/);
  assert.doesNotMatch(text, /900-12-3456/);
});

test('a traced run: every page file gets its key once, the run gets worker-score.txt with Review cases', async () => {
  const { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync } = await import('node:fs');
  const { tmpdir } = await import('node:os');
  const { join } = await import('node:path');
  const { keyAndScore } = await import('./trace-run.mjs');
  const dir = mkdtempSync(join(tmpdir(), 'trace-'));
  try {
    mkdirSync(join(dir, 'ts1w-01-x'));
    mkdirSync(join(dir, 'ts1w-02-y'));
    const stem = doc.file.replace('.pdf', '');
    writeFileSync(join(dir, 'ts1w-01-x', `${stem}-p1.txt`), 'HEADER run\nPROPOSE item=1 worker=pattern-rules kind=SSN box=0.3,0.2,0.15,0.02\nFINAL item=1 outcome=review\n');
    writeFileSync(join(dir, 'ts1w-02-y', 'other-doc-p1.txt'), 'HEADER\n');
    writeFileSync(join(dir, 'index.html'), '<html></html>');
    const r = keyAndScore(dir, { documents: [doc] }, 'ts1w');
    keyAndScore(dir, { documents: [doc] }, 'ts1w');
    assert.equal(r.keyed, 1);
    assert.deepEqual(r.notInKey, ['ts1w-02-y/other-doc']);
    const text = readFileSync(join(dir, 'ts1w-01-x', `${stem}-p1.txt`), 'utf8');
    assert.equal(text.match(/BEGIN-KEY/g).length, 1);
    assert.match(text, /^BEGIN-KEY set=ts1w/);
    const score = readFileSync(join(dir, 'worker-score.txt'), 'utf8');
    assert.match(score, /\* ts1w-01-x/);
    assert.doesNotMatch(score, /900-12-3456/);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('a page the app writes again after the keying is found unkeyed; keying waits for quiet first', async () => {
  const { mkdtempSync, mkdirSync, writeFileSync, rmSync, utimesSync } = await import('node:fs');
  const { tmpdir } = await import('node:os');
  const { join } = await import('node:path');
  const { keyAndScore, unkeyedPages, waitQuiet } = await import('./trace-run.mjs');
  const dir = mkdtempSync(join(tmpdir(), 'trace-'));
  try {
    mkdirSync(join(dir, 'ts1w-01-x'));
    const page = join(dir, 'ts1w-01-x', `${doc.file.replace('.pdf', '')}-p1.txt`);
    writeFileSync(page, 'HEADER run\n');
    keyAndScore(dir, { documents: [doc] }, 'ts1w');
    assert.deepEqual(unkeyedPages(dir), []);
    writeFileSync(page, 'HEADER run, written again by the app\n');
    assert.deepEqual(unkeyedPages(dir), [`ts1w-01-x/${doc.file.replace('.pdf', '')}-p1`]);
    // Just written: the wait goes on until 20 s after the newest write (a fake clock, no real waiting).
    let clock = Date.now();
    const waited = await waitQuiet(dir, { now: () => clock, sleep: async (ms) => { clock += ms; } });
    assert.ok(waited >= 18000 && waited <= 22000, `waited ${waited}`);
    // Quiet long ago: no wait.
    utimesSync(page, new Date(Date.now() - 60000), new Date(Date.now() - 60000));
    assert.equal(await waitQuiet(dir), 0);
    // Never quiet: stops at maxMs.
    clock = Date.now();
    const capped = await waitQuiet(dir, { quietMs: 1e12, maxMs: 10000, now: () => clock, sleep: async (ms) => { clock += ms; } });
    assert.equal(capped, 10000);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('the key check: PASS when every page has its KEY block, FAIL naming each page without; the command exits 1 on FAIL', async () => {
  const { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync } = await import('node:fs');
  const { tmpdir } = await import('node:os');
  const { join } = await import('node:path');
  const { spawnSync } = await import('node:child_process');
  const { fileURLToPath } = await import('node:url');
  const { keyAndScore, keyCheck } = await import('./trace-run.mjs');
  const dir = mkdtempSync(join(tmpdir(), 'trace-'));
  try {
    assert.equal(keyCheck(dir).ok, false); // no pages is not a pass
    mkdirSync(join(dir, 'ts1w-01-x'));
    const page = join(dir, 'ts1w-01-x', `${doc.file.replace('.pdf', '')}-p1.txt`);
    writeFileSync(page, 'HEADER run\n');
    keyAndScore(dir, { documents: [doc] }, 'ts1w');
    assert.deepEqual(keyCheck(dir), { ok: true, pages: 1, unkeyed: [] });
    assert.match(readFileSync(join(dir, 'key-check.txt'), 'utf8'), /^PASS: all 1 trace pages/);
    const cmd = fileURLToPath(new URL('./check-keys.mjs', import.meta.url));
    assert.equal(spawnSync(process.execPath, [cmd, dir]).status, 0);
    writeFileSync(page, 'HEADER run, written again by the app\n');
    const r = keyCheck(dir);
    assert.equal(r.ok, false);
    assert.match(readFileSync(join(dir, 'key-check.txt'), 'utf8'), /^FAIL: 1 of 1 trace pages without their KEY block:\n {2}ts1w-01-x\//);
    const run = spawnSync(process.execPath, [cmd, dir], { encoding: 'utf8' });
    assert.equal(run.status, 1);
    assert.match(run.stdout, /^FAIL .*: 0 of 1 pages keyed/);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test("task 0181's layout: <installed>/<document>.pdf/page-N/trace.md is keyed in key.txt beside it, trace.md untouched (B, 15 Dec)", async () => {
  const { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync, existsSync } = await import('node:fs');
  const { tmpdir } = await import('node:os');
  const { join } = await import('node:path');
  const { keyAndScore, keyCheck, pageFiles } = await import('./trace-run.mjs');
  const dir = mkdtempSync(join(tmpdir(), 'trace-'));
  try {
    const pageDir = join(dir, 'installed_0123abcd', doc.file, 'page-1');
    mkdirSync(pageDir, { recursive: true });
    const md = '# installed/0123abcd / page 1\n\n## reading.ocr\n';
    writeFileSync(join(pageDir, 'trace.md'), md);
    writeFileSync(join(pageDir, 'trace.json'), '{}');
    assert.deepEqual(pageFiles(dir).map((p) => [p.case, p.document, p.page]), [['installed_0123abcd', doc.file.replace('.pdf', ''), 1]]);
    assert.equal(keyCheck(dir).ok, false, 'not keyed yet');
    const r = keyAndScore(dir, { documents: [doc] }, 'ts1w');
    assert.equal(r.keyed, 1);
    assert.equal(readFileSync(join(pageDir, 'trace.md'), 'utf8'), md, 'the page file is never changed');
    assert.ok(existsSync(join(pageDir, 'key.txt')));
    assert.match(readFileSync(join(pageDir, 'key.txt'), 'utf8'), /^BEGIN-KEY set=ts1w document=\S+ page=1 values=\d+\n[\s\S]*END-KEY\n$/);
    assert.deepEqual(keyCheck(dir), { ok: true, pages: 1, unkeyed: [] });
    keyAndScore(dir, { documents: [doc] }, 'ts1w');
    assert.equal(readFileSync(join(pageDir, 'key.txt'), 'utf8').match(/BEGIN-KEY/g).length, 1, 'keying twice keeps one block');
  } finally { rmSync(dir, { recursive: true, force: true }); }
});
