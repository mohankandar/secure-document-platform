import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, rmSync, writeFileSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { ocrAhead, pagesToRead, pool, wordsAhead, serialQueue, stepClock, stepLine } from './fast-score.mjs';

test('the vision queue runs one job at a time, in the order asked, and a page asked again is not read twice', async () => {
  const q = serialQueue();
  const log = [];
  let running = 0;
  const job = (k) => async () => { running++; assert.equal(running, 1); log.push(k); await new Promise((r) => setTimeout(r, 5)); running--; return k; };
  const a = q.run('a', job('a'));
  const b = q.run('b', job('b'));
  const a2 = q.run('a', job('a-again'));
  assert.equal(await a2, 'a');
  assert.equal(await b, 'b');
  assert.equal(await a, 'a');
  assert.deepEqual(log, ['a', 'b']);
});

test('a failed vision read asked ahead stops nothing; whoever waits for it sees the error; the queue goes on', async () => {
  const q = serialQueue();
  q.run('bad', async () => { throw new Error('server 500'); });
  await assert.rejects(q.run('bad', async () => 'never'), /server 500/);
  assert.equal(await q.run('next', async () => 'ok'), 'ok');
});

test('the pool keeps at most n going and finishes all', async () => {
  let now = 0; let most = 0; const done = [];
  await pool([1, 2, 3, 4, 5, 6, 7], 3, async (x) => { now++; most = Math.max(most, now); await new Promise((r) => setTimeout(r, 3)); done.push(x); now--; });
  assert.equal(most, 3);
  assert.deepEqual(done.sort(), [1, 2, 3, 4, 5, 6, 7]);
});

test('the pages to read: OCR for every page of both, vision for picture pages (redacted first, then the original)', () => {
  const pages = { o: { pages: [{ page: 1, hasText: true }, { page: 2, hasText: false }] }, r: { pages: [{ page: 1 }, { page: 2 }] } };
  const read = pagesToRead([{ original: 'o', redacted: 'r' }], (f) => pages[f]);
  assert.deepEqual(read.ocr, [join('o', 'page-1.png'), join('o', 'page-2.png'), join('r', 'page-1.png'), join('r', 'page-2.png')]);
  assert.deepEqual(read.vision, [join('r', 'page-2.png'), join('o', 'page-2.png')]);
});

test('OCR ahead writes the cache file the old way writes, leaves an existing one alone, and writes "" for a failed read', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'fast-'));
  try {
    const [a, b, c] = ['a.png', 'b.png', 'c.png'].map((f) => join(dir, f));
    for (const f of [a, b, c]) writeFileSync(f, 'png');
    writeFileSync(`${b}.ocr.txt`, 'kept');
    const made = await ocrAhead([a, b, c, join(dir, 'missing.png')], ['stdout'], 2,
      async (png) => (png === c ? { ok: false, text: '' } : { ok: true, text: `text of ${png.slice(-5)}` }));
    assert.equal(made, 2);
    assert.equal(readFileSync(`${a}.ocr.txt`, 'utf8'), 'text of a.png');
    assert.equal(readFileSync(`${b}.ocr.txt`, 'utf8'), 'kept');
    assert.equal(readFileSync(`${c}.ocr.txt`, 'utf8'), '');
    assert.equal(existsSync(join(dir, 'missing.png.ocr.txt')), false);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('the step clock counts each step\'s calls and waiting time, and the rest is "other"', async () => {
  let t = 0;
  const clock = stepClock(() => t);
  clock.sync('render', () => { t += 1500; });
  clock.sync('render', () => { t += 500; });
  assert.equal(await clock.wait('vision', async () => { t += 3000; return 'read'; }), 'read');
  assert.throws(() => clock.sync('OCR', () => { t += 250; throw new Error('x'); }));
  const s = clock.summary(10000);
  assert.deepEqual(s.steps, [{ name: 'render', calls: 2, seconds: 2 }, { name: 'vision', calls: 1, seconds: 3 }, { name: 'OCR', calls: 1, seconds: 0.3 }]);
  assert.equal(s.otherSeconds, 4.8);
  assert.equal(stepLine(s), 'render 2 x 2.0 s; vision 1 x 3.0 s; OCR 1 x 0.3 s; other 4.8 s (of 10.0 s)');
  clock.reset();
  assert.deepEqual(clock.summary(0).steps, []);
});
