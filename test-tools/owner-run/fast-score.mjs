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
 * The page images of a pass: pairs [{ original, redacted }] (read folders holding pages.json; redacted null for a file
 * not delivered, whose original the loop still reads). Returns { ocr, vision, words }: every page image of a delivered pair (OCR),
 * for a page whose original has no text (a picture page) its redacted then its original image (the vision model, in the
 * order the scoring loop reads them), and every original page image (OCR words, for placing values on the original).
 */
export function pagesToRead(pairs, readJson = (f) => JSON.parse(readFileSync(join(f, 'pages.json'), 'utf8'))) {
  const ocr = [];
  const vision = [];
  const words = [];
  for (const { original, redacted } of pairs) {
    const o = readJson(original);
    const r = redacted ? readJson(redacted) : {};
    const img = (folder, page) => join(folder, `page-${page}.png`);
    for (const p of o.pages ?? []) {
      if (redacted) ocr.push(img(original, p.page));
      words.push(img(original, p.page));
    }
    for (const p of r.pages ?? []) {
      ocr.push(img(redacted, p.page));
      const before = (o.pages ?? []).find((x) => x.page === p.page);
      if (before && !before.hasText) vision.push(img(redacted, p.page), img(original, p.page));
    }
  }
  return { ocr: [...new Set(ocr)], vision: [...new Set(vision)], words: [...new Set(words)] };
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
export async function ocrAhead(pngs, tessArgs, n, run = tesseractAsync, suffix = '.ocr.txt') {
  const todo = pngs.filter((png) => existsSync(png) && !existsSync(`${png}${suffix}`));
  await pool(todo, n, async (png) => {
    const { text } = await run(png, tessArgs);
    if (!existsSync(`${png}${suffix}`)) writeFileSync(`${png}${suffix}`, text);
  });
  return todo.length;
}

/**
 * Writes each page image's OCR words cache (`<png>.tsv`) the old way would write (readings.mjs ocrWords(), its
 * WORDS_ARGS), n Tesseract processes at a time.
 */
export const wordsAhead = (pngs, wordsArgs, n, run = tesseractAsync) => ocrAhead(pngs, wordsArgs, n, run, '.tsv');

/**
 * Where a scoring pass's time goes (B's 15:33 proposal): each step's calls and the milliseconds the scoring loop waited
 * on it. The rest of the pass (matching, the database, writing) is the total less the steps. Counts and times only.
 */
export function stepClock(now = () => performance.now()) {
  const steps = new Map();
  const add = (name, ms) => {
    const s = steps.get(name) ?? { calls: 0, ms: 0 };
    s.calls += 1;
    s.ms += ms;
    steps.set(name, s);
  };
  return {
    add,
    reset() { steps.clear(); },
    sync(name, fn) { const t = now(); try { return fn(); } finally { add(name, now() - t); } },
    async wait(name, fn) { const t = now(); try { return await fn(); } finally { add(name, now() - t); } },
    /** { steps: [{ name, calls, seconds }], otherSeconds, totalSeconds }, one decimal. */
    summary(totalMs) {
      const r = (ms) => Math.round(ms / 100) / 10;
      const list = [...steps].map(([name, s]) => ({ name, calls: s.calls, seconds: r(s.ms) }));
      const used = [...steps.values()].reduce((n, s) => n + s.ms, 0);
      return { steps: list, otherSeconds: r(Math.max(0, totalMs - used)), totalSeconds: r(totalMs) };
    },
  };
}

/** One line for the console: "render 40 x 36.0 s; OCR 120 x 11.7 s; ...; other 3.1 s (of 61.0 s)". */
export function stepLine(summary) {
  const parts = summary.steps.map((s) => `${s.name} ${s.calls} x ${s.seconds.toFixed(1)} s`);
  return `${[...parts, `other ${summary.otherSeconds.toFixed(1)} s`].join('; ')} (of ${summary.totalSeconds.toFixed(1)} s)`;
}
