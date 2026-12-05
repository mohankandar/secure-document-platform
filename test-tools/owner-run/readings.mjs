/**
 * Reading a PDF page as the scorers do: its text layer and picture (PdfPages.java, PDFBox), OCR (Tesseract) and the vision
 * model (the AI settings' vision model). Shared by owner-run.mjs and score-folder.mjs (moved here from owner-run.mjs).
 * Every reading is cached beside the page picture.
 */
import { execFileSync, spawnSync } from 'node:child_process';
import { existsSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chat, retrying } from '../lib/ai-settings.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const PDFBOX = readFileSync(new URL('../../backend/pom.xml', import.meta.url), 'utf8').match(/<pdfbox\.version>([^<]+)</)[1];

let classPath;
export function pdfboxClassPath() {
  if (classPath) return classPath;
  const m2 = join(process.env.USERPROFILE, '.m2', 'repository');
  const logging = join(m2, 'commons-logging', 'commons-logging');
  const version = readdirSync(logging).find((v) => /^\d/.test(v) && readdirSync(join(logging, v)).some((f) => f.endsWith('.jar')));
  classPath = [...['pdfbox', 'fontbox', 'pdfbox-io'].map((a) => join(m2, 'org', 'apache', 'pdfbox', a, PDFBOX, `${a}-${PDFBOX}.jar`)),
    join(logging, version, `commons-logging-${version}.jar`)].join(';');
  return classPath;
}
/** The pages of one PDF: { pages: [{ page, hasText, text, image }], error }. Cached in `folder`. */
export function readPdf(pdf, folder) {
  if (!existsSync(join(folder, 'pages.json'))) {
    execFileSync('java', ['-cp', pdfboxClassPath(), join(here, 'PdfPages.java'), pdf, folder], { stdio: 'ignore' });
  }
  const read = JSON.parse(readFileSync(join(folder, 'pages.json'), 'utf8'));
  for (const p of read.pages) p.image = join(folder, `page-${p.page}.png`);
  return read;
}
export function ocr(png) {
  const cache = `${png}.ocr.txt`;
  if (!existsSync(cache)) {
    const out = spawnSync('tesseract', [png, 'stdout'], { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
    writeFileSync(cache, out.status === 0 ? out.stdout : '');
  }
  return readFileSync(cache, 'utf8');
}
/**
 * Task 0183: the OCR words of a page image with their places (shares of the page), in reading order, for placing a
 * leaked or wrongly covered value (review-cost.mjs placeOfValue). Cached beside the image in the run folder; the words
 * are matched in memory and never written to a scorecard.
 */
export function ocrWords(png) {
  if (!png || !existsSync(png)) return [];
  const cache = `${png}.tsv`;
  if (!existsSync(cache)) {
    const out = spawnSync('tesseract', [png, 'stdout', 'tsv'], { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
    writeFileSync(cache, out.status === 0 ? out.stdout : '');
  }
  const lines = readFileSync(cache, 'utf8').split(/\r?\n/).slice(1).map((l) => l.split('\t'));
  const page = lines.find((c) => c[0] === '1');
  if (!page) return [];
  const [pw, ph] = [Number(page[8]), Number(page[9])];
  return lines.filter((c) => c[0] === '5' && c[11]?.trim()).map((c) => ({ text: c[11].trim(),
    box: [Number(c[6]) / pw, Number(c[7]) / ph, Number(c[8]) / pw, Number(c[9]) / ph] }));
}
/**
 * The vision model's reading of a page picture, as a person would read it, also handwriting (OCR can't). Same settings
 * every time. {@code ai} gives the AI settings when a page is read (they are set after this is made).
 */
export function visionReader(ai) {
  let retries = 0;
  /** The vision model reads the page as a person would, also handwriting (OCR can't). Same settings every time. */
  async function read(png) {
    const cache = `${png}.vision.txt`;
    if (!existsSync(cache)) {
      // Task 0139: the OpenAI-compatible chat format. How long the model stays loaded is the AI server's own setting now
      // (it was keep_alive in the request).
      // Task 0166: a server error mid-answer (HTTP 500) is read again, twice at most. Seen in the v7x round on a redacted
      // scan: the model repeated itself until the server stopped it ("token repeat limit reached"), every time, since
      // temperature 0 gives the same answer. So the retries add a small frequency penalty; the first read is unchanged,
      // so every other page reads as before. The scorecard counts these retries.
      const answer = await retrying((n) => chat(ai().visionBaseUrl, { model: ai().visionModel, temperature: 0, seed: 106, max_tokens: 1500,
        ...(n > 1 ? { frequency_penalty: 0.3 } : {}),
        messages: [{ role: 'user', content: [
          { type: 'text', text: 'Write out all text you can read on this page, printed or handwritten, exactly as written, line by line. Skip nothing you can read. Write nothing else.' },
          { type: 'image_url', image_url: { url: `data:image/png;base64,${readFileSync(png).toString('base64')}` } }] }] },
      { apiKey: ai().apiKey, reasoningEffort: ai().reasoningEffort }), { onRetry: (n, e) => {
        retries++;
        console.log(`  the vision model: ${e.message}; reading the page again (${n} of 2)`);
      } }).catch((e) => { throw new Error(`the vision model: ${e.message}`); });
      writeFileSync(cache, answer.content);
    }
    const text = readFileSync(cache, 'utf8');
    // On an empty page the model says so ("There is no text on this page."): that is no text, not words of the page.
    return /^\W*(there is |there are )?no (visible |readable )?(text|words)\b[^\n]{0,40}$/i.test(text.trim()) ? '' : text;
  }
  return { read, retries: () => retries };
}
