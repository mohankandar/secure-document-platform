/**
 * The fast scoring pass (design chat 13 Dec 15:42, B's proposal): the same reads as the old way, made sooner.
 *   - Every PDF of the pass is rendered in one JVM (PdfPages compiled once) instead of one JVM per file, which compiled
 *     PdfPages.java from source every time; the same read() writes the same pages.json and page images.
 *   - Every page image's OCR text is made up front, several Tesseract processes at a time, into the same cache file the
 *     old way writes (`<png>.ocr.txt`, the same Tesseract and arguments).
 *   - The vision reads go through one queue, one at a time as before, in the order the scoring loop asks for them, and
 *     start while the OCR runs, so the GPU and the CPU work together.
 * Nothing here judges a value; the scoring loop reads these caches exactly as before. owner-run's --prove-fast-score
 * scores a pass both ways and compares every field (scorer-proof.mjs).
 */
import { spawn } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

/** A queue that runs one job at a time in the order asked; a job asked again (same key) gets the same promise. */
export function serialQueue() {
  let tail = Promise.resolve();
  const asked = new Map();
  return {
    run(key, job) {
      if (asked.has(key)) return asked.get(key);
      const p = tail.then(() => job());
      tail = p.catch(() => {});
      p.catch(() => {}); // a job nobody waits for must not stop the run; whoever waits still sees its error
      asked.set(key, p);
      return p;
    },
    get size() { return asked.size; },
  };
}

/** Runs fn over items, at most n at a time; resolves when all are done (the first error rejects, after the rest end). */
export async function pool(items, n, fn) {
  let next = 0;
  let failure = null;
  const worker = async () => {
    while (next < items.length) {
      const item = items[next++];
      try { await fn(item); } catch (e) { failure ??= e; }
    }
  };
  await Promise.all(Array.from({ length: Math.max(1, Math.min(n, items.length)) }, worker));
  if (failure) throw failure;
}

/**
 * The page images of a pass: pairs [{ original, redacted }] (read folders holding pages.json). Returns { ocr, vision }:
 * every page image of both (OCR), and for a page whose original has no text (a picture page) its redacted then its
 * original image (the vision model, in the order the scoring loop reads them).
 */
export function pagesToRead(pairs, readJson = (f) => JSON.parse(readFileSync(join(f, 'pages.json'), 'utf8'))) {
  const ocr = [];
  const vision = [];
  for (const { original, redacted } of pairs) {
    const o = readJson(original);
    const r = readJson(redacted);
    const img = (folder, page) => join(folder, `page-${page}.png`);
    for (const p of o.pages ?? []) ocr.push(img(original, p.page));
    for (const p of r.pages ?? []) {
      ocr.push(img(redacted, p.page));
      const before = (o.pages ?? []).find((x) => x.page === p.page);
      if (before && !before.hasText) vision.push(img(redacted, p.page), img(original, p.page));
    }
  }
  return { ocr: [...new Set(ocr)], vision: [...new Set(vision)] };
}

/** Tesseract on one page image, as readings.mjs tesseract() runs it, without blocking: { ok, text }. */
export function tesseractAsync(png, tessArgs) {
  return new Promise((resolve) => {
    const child = spawn('tesseract', [png, ...tessArgs], { stdio: ['ignore', 'pipe', 'ignore'] });
    const out = [];
    child.stdout.on('data', (b) => out.push(b));
    child.on('error', () => resolve({ ok: false, text: '' }));
    child.on('close', (code) => resolve(code === 0 ? { ok: true, text: Buffer.concat(out).toString('utf8') } : { ok: false, text: '' }));
  });
}

/** Writes each page image's OCR cache file the old way would write, n Tesseract processes at a time. */
export async function ocrAhead(pngs, tessArgs, n, run = tesseractAsync) {
  const todo = pngs.filter((png) => existsSync(png) && !existsSync(`${png}.ocr.txt`));
  await pool(todo, n, async (png) => {
    const { text } = await run(png, tessArgs);
    if (!existsSync(`${png}.ocr.txt`)) writeFileSync(`${png}.ocr.txt`, text);
  });
  return todo.length;
}
