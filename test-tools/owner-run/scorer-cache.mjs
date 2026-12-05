/**
 * Task 0171: the scorer's page reads kept by content, so a test-set page read once is not read again.
 *
 * - A PDF's pages (pages.json and page-N.png, written by PdfPages.java) are kept under the PDF's own bytes plus `readKey`
 *   (PdfPages.java's bytes and the PDFBox version), and copied into the run folder exactly where they are read today.
 * - An OCR text is kept under the page image's bytes plus `ocrKey` (Tesseract's version, its language data and the
 *   arguments). A failed OCR is not kept.
 * - The vision model's answers are not kept here (they are not always the same for the same image; owner 2 Dec).
 *
 * Same bytes in, same tool, same bytes out: shown byte-identical across rounds before this was built (0171 step 1), and
 * proven per round with the proof switch (owner-run --prove-scorer-cache). Any change of file, tool or settings gives
 * another key and a fresh read. The cache holds test-set pages only, never app data; it lives outside every repository.
 */
import { createHash } from 'node:crypto';
import { copyFileSync, existsSync, mkdirSync, readdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

/** One key from several parts; each part is length-prefixed, so ("ab","c") and ("a","bc") differ. */
export function keyOf(...parts) {
  const h = createHash('sha256');
  for (const p of parts) {
    const b = Buffer.isBuffer(p) ? p : Buffer.from(String(p), 'utf8');
    h.update(`${b.length}:`);
    h.update(b);
  }
  return h.digest('hex');
}

/** The files PdfPages writes for one PDF (its OCR and vision answers beside them are not part of a read). */
const isReadFile = (name) => name === 'pages.json' || /^page-\d+\.png$/.test(name);

export class ScorerCache {
  /**
   * @param dir      where the cache lives (outside the repository)
   * @param readKey  what a PDF read depends on besides the PDF
   * @param ocrKey   what an OCR text depends on besides the image
   */
  constructor({ dir, readKey, ocrKey }) {
    if (!dir || !readKey || !ocrKey) throw new Error('scorer cache: dir, readKey and ocrKey are all needed');
    Object.assign(this, { dir, readKey, ocrKey, stats: { pdfsFromCache: 0, pdfsRead: 0, ocrFromCache: 0, ocrRead: 0 } });
  }

  /**
   * Fills each {pdf, folder} whose folder has no pages.json yet: from the cache where it holds the PDF, else by one call
   * of `readMany(todo)` for all the rest (one JVM), whose reads are then kept.
   */
  readPdfs(pairs, readMany) {
    const todo = [];
    for (const pair of pairs) {
      if (existsSync(join(pair.folder, 'pages.json'))) continue;
      const kept = join(this.dir, 'pages', keyOf(this.readKey, readFileSync(pair.pdf)));
      if (existsSync(join(kept, 'pages.json'))) {
        mkdirSync(pair.folder, { recursive: true });
        for (const f of readdirSync(kept).filter(isReadFile)) copyFileSync(join(kept, f), join(pair.folder, f));
        this.stats.pdfsFromCache++;
      } else {
        todo.push({ ...pair, kept });
      }
    }
    if (!todo.length) return;
    readMany(todo.map(({ pdf, folder }) => ({ pdf, folder })));
    for (const { folder, kept } of todo) {
      if (!existsSync(join(folder, 'pages.json'))) throw new Error(`scorer cache: no pages.json after reading into ${folder}`);
      this.stats.pdfsRead++;
      if (existsSync(join(kept, 'pages.json'))) continue; // the same PDF twice in one pass
      // Written beside, then renamed: a half-written entry is never taken (pages.json is copied last).
      const part = `${kept}.part-${process.pid}`;
      rmSync(part, { recursive: true, force: true });
      mkdirSync(part, { recursive: true });
      const files = readdirSync(folder).filter(isReadFile).sort((a, b) => (a === 'pages.json') - (b === 'pages.json'));
      for (const f of files) copyFileSync(join(folder, f), join(part, f));
      try { renameSync(part, kept); } catch { rmSync(part, { recursive: true, force: true }); }
    }
  }

  /** The OCR text of one page image: the kept one, else `run(png)` ({ ok, text }); only a good read is kept. */
  ocr(png, run) {
    const file = join(this.dir, 'ocr', `${keyOf(this.ocrKey, readFileSync(png))}.txt`);
    if (existsSync(file)) {
      this.stats.ocrFromCache++;
      return readFileSync(file, 'utf8');
    }
    const { ok, text } = run(png);
    this.stats.ocrRead++;
    if (!ok) return '';
    mkdirSync(join(this.dir, 'ocr'), { recursive: true });
    const part = `${file}.part-${process.pid}`;
    writeFileSync(part, text);
    try { renameSync(part, file); } catch { rmSync(part, { force: true }); }
    return text;
  }
}
