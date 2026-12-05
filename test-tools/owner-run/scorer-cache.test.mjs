// Task 0171: tests for the scorer cache and its proof (node --test test-tools/owner-run/scorer-cache.test.mjs).
// No app, no database, no Java, no Tesseract: the readers are stand-ins writing made-up bytes.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { ScorerCache, keyOf } from './scorer-cache.mjs';
import { compareReads, diffScores, proofMarkdown } from './scorer-proof.mjs';

const scratch = () => mkdtempSync(join(tmpdir(), 'scorer-cache-test-'));
/** A stand-in for PdfPages: pages.json and one image per PDF, from the PDF's bytes; counts its calls. */
function standIn() {
  const calls = [];
  const readMany = (todo) => {
    calls.push(todo.length);
    for (const { pdf, folder } of todo) {
      mkdirSync(folder, { recursive: true });
      const body = readFileSync(pdf, 'utf8');
      writeFileSync(join(folder, 'pages.json'), JSON.stringify({ pages: [{ page: 1, hasText: true, text: body }] }));
      writeFileSync(join(folder, 'page-1.png'), `image of ${body}`);
    }
  };
  return { calls, readMany };
}

test('keys: parts are kept apart, and any change of a part gives another key', () => {
  assert.notEqual(keyOf('ab', 'c'), keyOf('a', 'bc'));
  assert.equal(keyOf('x', Buffer.from('y')), keyOf('x', 'y'));
  assert.notEqual(keyOf('tool 1', 'page'), keyOf('tool 2', 'page'));
});

test('PDFs not kept are read in one call, then come from the cache byte for byte', () => {
  const dir = scratch();
  try {
    writeFileSync(join(dir, 'a.pdf'), 'A'); writeFileSync(join(dir, 'b.pdf'), 'B');
    const cache = new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r1', ocrKey: 'o1' });
    const first = standIn();
    cache.readPdfs([{ pdf: join(dir, 'a.pdf'), folder: join(dir, 'run1', 'a') }, { pdf: join(dir, 'b.pdf'), folder: join(dir, 'run1', 'b') }], first.readMany);
    assert.deepEqual(first.calls, [2], 'one call for both');
    writeFileSync(join(dir, 'run1', 'a', 'page-1.png.ocr.txt'), 'not part of a read');
    const second = standIn();
    cache.readPdfs([{ pdf: join(dir, 'a.pdf'), folder: join(dir, 'run2', 'a') }], second.readMany);
    assert.deepEqual(second.calls, [], 'no read for a kept PDF');
    for (const f of ['pages.json', 'page-1.png']) assert.deepEqual(readFileSync(join(dir, 'run2', 'a', f)), readFileSync(join(dir, 'run1', 'a', f)));
    assert.deepEqual(readdirSync(join(dir, 'run2', 'a')).sort(), ['page-1.png', 'pages.json'], 'OCR and vision answers are not copied');
    assert.deepEqual(cache.stats, { pdfsFromCache: 1, pdfsRead: 2, ocrFromCache: 0, ocrRead: 0 });
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('another tool version, or other PDF bytes, is read fresh; a folder already read is left alone', () => {
  const dir = scratch();
  try {
    writeFileSync(join(dir, 'a.pdf'), 'A');
    new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r1', ocrKey: 'o1' }).readPdfs([{ pdf: join(dir, 'a.pdf'), folder: join(dir, 'run1') }], standIn().readMany);
    const newTool = standIn();
    new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r2', ocrKey: 'o1' }).readPdfs([{ pdf: join(dir, 'a.pdf'), folder: join(dir, 'run2') }], newTool.readMany);
    assert.deepEqual(newTool.calls, [1]);
    writeFileSync(join(dir, 'a.pdf'), 'A changed');
    const changed = standIn();
    new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r1', ocrKey: 'o1' }).readPdfs([{ pdf: join(dir, 'a.pdf'), folder: join(dir, 'run3') }], changed.readMany);
    assert.deepEqual(changed.calls, [1]);
    const already = standIn();
    new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r1', ocrKey: 'o1' }).readPdfs([{ pdf: join(dir, 'a.pdf'), folder: join(dir, 'run3') }], already.readMany);
    assert.deepEqual(already.calls, []);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('a read that wrote nothing stops the pass, and nothing is kept for it', () => {
  const dir = scratch();
  try {
    writeFileSync(join(dir, 'a.pdf'), 'A');
    const cache = new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r1', ocrKey: 'o1' });
    assert.throws(() => cache.readPdfs([{ pdf: join(dir, 'a.pdf'), folder: join(dir, 'run1') }], () => {}), /no pages\.json/);
    assert.equal(existsSync(join(dir, 'cache', 'pages')), false);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('OCR: kept by image bytes and OCR settings; a failed OCR is not kept', () => {
  const dir = scratch();
  try {
    const png = join(dir, 'p.png');
    writeFileSync(png, 'pixels');
    let runs = 0;
    const tesseract = () => { runs++; return { ok: true, text: 'words' }; };
    const cache = new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r1', ocrKey: 'o1' });
    assert.equal(cache.ocr(png, tesseract), 'words');
    assert.equal(cache.ocr(png, tesseract), 'words');
    assert.equal(runs, 1);
    assert.equal(new ScorerCache({ dir: join(dir, 'cache'), readKey: 'r1', ocrKey: 'o2' }).ocr(png, tesseract), 'words');
    assert.equal(runs, 2, 'other OCR settings: read again');
    writeFileSync(png, 'other pixels');
    let failed = 0;
    const failing = () => { failed++; return { ok: false, text: '' }; };
    assert.equal(cache.ocr(png, failing), '');
    assert.equal(cache.ocr(png, failing), '');
    assert.equal(failed, 2, 'a failure is tried again, not kept');
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('proof: every differing field is named, at any depth; the time of the pass may differ', () => {
  const a = { at: 1, totals: { leaks: 0 }, files: [{ leaks: [], by: ['OCR'] }], scoringVisionRetries: 0 };
  assert.deepEqual(diffScores(a, { ...a, at: 2, scoringVisionRetries: 1 }), []);
  assert.deepEqual(diffScores(a, { ...a, totals: { leaks: 1 } }), ['totals.leaks']);
  assert.deepEqual(diffScores(a, { ...a, files: [{ leaks: [{ page: 1 }], by: ['OCR', 'vision'] }] }),
    ['files[0].by.length', 'files[0].leaks.length']);
  assert.deepEqual(diffScores(a, { ...a, extra: 1 }), ['extra']);
  assert.deepEqual(diffScores({ x: [1] }, { x: { 0: 1 } }), ['x']);
});

test('proof: read folders compared file by file, by kind', () => {
  const dir = scratch();
  try {
    for (const [side, png] of [['old', 'same'], ['new', 'same']]) {
      mkdirSync(join(dir, side, 'original', 'd'), { recursive: true });
      writeFileSync(join(dir, side, 'original', 'd', 'page-1.png'), png);
      writeFileSync(join(dir, side, 'original', 'd', 'page-1.png.ocr.txt'), side === 'old' ? 'a' : 'b');
    }
    writeFileSync(join(dir, 'new', 'original', 'd', 'pages.json'), '{}');
    const reads = compareReads(join(dir, 'old'), join(dir, 'new'));
    assert.deepEqual(reads, {
      'page image': { same: 1, different: 0, onlyOld: 0, onlyNew: 0 },
      OCR: { same: 0, different: 1, onlyOld: 0, onlyNew: 0 },
      'page text': { same: 0, different: 0, onlyOld: 0, onlyNew: 1 },
    });
    const md = proofMarkdown({ label: 'x', differences: [], reads, oldSeconds: 9, newSeconds: 3, cacheStats: {} }).join('\n');
    assert.match(md, /\*\*EQUAL:\*\*/);
    assert.match(proofMarkdown({ label: 'x', differences: ['totals.leaks'], reads, oldSeconds: 9, newSeconds: 3, cacheStats: {} }).join('\n'), /DIFFERENT: 1 field/);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});
