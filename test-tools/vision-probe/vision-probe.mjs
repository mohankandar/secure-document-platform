#!/usr/bin/env node
/*
 * Task 0153 test tool (not product code): one page, sent to the local vision model in several ways, measured.
 *
 *   node test-tools\vision-probe\vision-probe.mjs --pdf <file.pdf> --page <n> --expected <set-expected.json>
 *        [--prompt vision-prompt-v2|second-check-vision-v1] [--variants a,b,b-image-first,...] [--repeat 1] [--out <folder>] [--ai-link URL] [--vision-model NAME]
 *
 * Variants:
 *   a                the round-5 way (before task 0139): the server's own /api/chat, `images`, options
 *                    {temperature 0, num_ctx 8192, num_predict <tokens>}. Only for comparison; never product code.
 *   b                the current product request (VisionModelAdapter.ask): /v1/chat/completions, content [text, image_url],
 *                    temperature 0, max_tokens <tokens>, reasoning_effort when set.
 *   b-image-first    as b, the image part before the text part.
 *   b-shaped         as b, with response_format json_schema (the product's second asking).
 *   b-px<N>          as b, the page rendered with its longer side N pixels (the product: 1400).
 *   b-top-p          as b, with top_p and the penalties of the model's own defaults sent (see --top-p).
 *   b-tokens<N>      as b, max_tokens N.
 *   b-top, b-bottom  (task 0213) as b-image-first, on the page's top 0-55 % or bottom 45-100 % only, the product's
 *                    halves (VisionModelAdapter.Half; the product also names the items already listed, the probe not).
 *                    Not scored against the expected values (the boxes are of the half).
 *   b-band<F>-<T>    (task 0213) as b-top, on rows F..T percent of the page's height (b-band0-30).
 * Task 0215: --prompt-file <path> sends that prompt text instead (a test prompt, e.g. prompts/second-check-vision-v2-covers.txt);
 * --image <png> sends that image as the page (a leak trap from ProbeImages trap) instead of the PDF's render. Each answer's
 * items (kind, box 0-1; never the characters) are written to <tag>.items.json in --out.
 * Per variant it prints: the PNG bytes and size sent, the request size, seconds, finish reason, answer tokens, the items
 * (kinds), and the boxes scored against the page's expected values:
 *   - in a box: the value's digits read by OCR inside one of the boxes (the box holds the value);
 *   - left readable: the value's digits still read by OCR on the page with every box blacked out;
 *   - readable on the page: the value's digits read by OCR on the page itself (a scan OCR can't read counts as unknown).
 * The answers, images and crops stay in --out (made-up test values only); nothing is printed but kinds, counts and codes.
 */
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { basename, dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { tmpdir } from 'node:os';
import { aiSettings, requireSetting, serverRoot, REPO_ROOT } from '../lib/ai-settings.mjs';
/** Task 0157: the PDFBox jars the backend builds with (backend/pom.xml pdfbox.version). */
const PDFBOX = readFileSync(new URL('../../backend/pom.xml', import.meta.url), 'utf8').match(/<pdfbox\.version>([^<]+)</)[1];

const here = dirname(fileURLToPath(import.meta.url));
const arg = (name, fallback = '') => {
  const i = process.argv.indexOf(`--${name}`);
  return i > 0 && i + 1 < process.argv.length ? process.argv[i + 1] : fallback;
};
const pdf = arg('pdf');
const page = Number(arg('page', '1'));
const expectedFile = arg('expected');
const variants = arg('variants', 'a,b').split(',').map((v) => v.trim()).filter(Boolean);
const repeat = Number(arg('repeat', '1'));
const tokens = Number(arg('tokens', '2048'));
const out = arg('out', join(tmpdir(), 'lexavault-0153-probe', `${basename(pdf, '.pdf')}-p${page}`));
const settings = aiSettings({ baseUrl: arg('ai-link'), visionModel: arg('vision-model') });
const link = serverRoot(settings.visionBaseUrl || settings.baseUrl || 'http://localhost:11434');
const model = requireSetting(settings.visionModel, 'vision model', '--vision-model');
const effort = settings.reasoningEffort;
if (!pdf || !existsSync(pdf)) throw new Error(`--pdf not found: ${pdf}`);
mkdirSync(out, { recursive: true });

/* ---------- the prompt, as the product builds it (VisionModelAdapter.prompt) ---------- */
const COORDINATES = 'Give each box as [x1, y1, x2, y2] on a 0 to 1000 scale of the image width and height, with the '
  + 'origin at the top left.';
// --prompt second-check-vision-v1: the final check's prompt (trimmed, as the product sends it).
const promptFile = arg('prompt-file');
const promptVersion = promptFile ? basename(promptFile, '.txt') : arg('prompt', 'vision-prompt-v2');
const promptText = readFileSync(promptFile || join(REPO_ROOT, 'backend', 'securedoc-ai', 'src', 'main', 'resources', `${promptVersion}.txt`), 'utf8')
  .replace(/\r\n/g, '\n').replace('{COORDINATES}', COORDINATES);
const prompt = promptVersion.startsWith('second-check-vision-') ? promptText.trim() : promptText;
const SHAPE = { type: 'object', required: ['items'], properties: { items: { type: 'array', items: { type: 'object',
  required: ['type', 'box'], properties: { type: { type: 'string' }, box: { type: 'array', items: { type: 'number' } } } } } } };

/* ---------- images (ProbeImages.java, PDFBox as the product) ---------- */
let classPath;
function pdfbox() {
  if (classPath) return classPath;
  const m2 = join(process.env.USERPROFILE, '.m2', 'repository');
  const logging = join(m2, 'commons-logging', 'commons-logging');
  const version = readdirSync(logging).find((v) => /^\d/.test(v) && readdirSync(join(logging, v)).some((f) => f.endsWith('.jar')));
  classPath = [...['pdfbox', 'fontbox', 'pdfbox-io'].map((a) => join(m2, 'org', 'apache', 'pdfbox', a, PDFBOX, `${a}-${PDFBOX}.jar`)),
    join(logging, version, `commons-logging-${version}.jar`)].join(';');
  return classPath;
}
const images = (...args) => execFileSync('java', ['-cp', pdfbox(), join(here, 'ProbeImages.java'), ...args], { encoding: 'utf8' });
function render(longSide) {
  const file = join(out, `page-${longSide}.png`);
  const size = existsSync(`${file}.size`) ? readFileSync(`${file}.size`, 'utf8') : images('render', pdf, String(page), String(longSide), file).trim();
  writeFileSync(`${file}.size`, size);
  const [width, height] = size.split(' ').map(Number);
  return { file, png: readFileSync(file), width, height };
}
const ocr = (png, psm = '6') => {
  try {
    return execFileSync('tesseract', [png, '-', '--psm', psm], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] });
  } catch { return ''; }
};

/** Task 0213: a band of the 1400 px page (the product's halves). */
function band(from, to) {
  const file = join(out, `page-1400-${from}-${to}.png`);
  const [width, height] = images('band', base.file, String(from), String(to), file).trim().split(' ').map(Number);
  return { file, png: readFileSync(file), width, height };
}

/* ---------- the expected values of this file ---------- */
function expectedValues() {
  if (!expectedFile) return [];
  const set = JSON.parse(readFileSync(expectedFile, 'utf8'));
  const doc = set.documents.find((d) => d.file === basename(pdf));
  if (!doc) return [];
  // v6 gives a page per value; real-v3/v4 don't (the value may be on any page).
  return doc.expected.filter((e) => e.length < 3 || e[2] === page).map(([kind, value]) => ({ kind, value }));
}
const digits = (s) => s.replace(/\D/g, '');
function readableIn(value, text) {
  const d = digits(value);
  if (d.length >= 4) return digits(text).includes(d);
  return text.replace(/\s+/g, ' ').includes(value);
}

/* ---------- the requests ---------- */
function request(variant, image) {
  const b64 = image.png.toString('base64');
  if (variant === 'a') {
    return { url: `${link}/api/chat`, body: { model, stream: false, keep_alive: '5m',
      messages: [{ role: 'user', content: prompt, images: [b64] }],
      options: { temperature: 0, num_ctx: 8192, num_predict: tokens } } };
  }
  const text = { type: 'text', text: prompt };
  const picture = { type: 'image_url', image_url: { url: `data:image/png;base64,${b64}` } };
  const body = { model, stream: false, temperature: 0, max_tokens: tokens };
  if (effort) body.reasoning_effort = effort;
  const imageFirst = variant === 'b-image-first' || variant === 'b-top' || variant === 'b-bottom' || variant.startsWith('b-band');
  body.messages = [{ role: 'user', content: imageFirst ? [picture, text] : [text, picture] }];
  if (variant === 'b-shaped') body.response_format = { type: 'json_schema', json_schema: { name: 'answer', schema: SHAPE } };
  if (variant === 'b-top-p') Object.assign(body, JSON.parse(arg('top-p', '{"top_p":0.8,"presence_penalty":1.5}')));
  const m = /^b-tokens(\d+)$/.exec(variant);
  if (m) body.max_tokens = Number(m[1]);
  return { url: `${link}/v1/chat/completions`, body };
}
function answerOf(variant, envelope) {
  if (variant === 'a') {
    return { content: envelope.message?.content ?? '', finish: envelope.done_reason ?? '', tokens: envelope.eval_count ?? 0,
      promptTokens: envelope.prompt_eval_count ?? 0 };
  }
  const choice = envelope.choices?.[0] ?? {};
  return { content: choice.message?.content ?? '', finish: choice.finish_reason ?? '',
    tokens: envelope.usage?.completion_tokens ?? 0, promptTokens: envelope.usage?.prompt_tokens ?? 0 };
}
/** As VisionModelAdapter.parse/item: kinds and boxes, 0-1. */
function items(content) {
  const s = content.indexOf('{');
  const e = content.lastIndexOf('}');
  if (s < 0 || e <= s) return null;
  let list;
  try { list = JSON.parse(content.slice(s, e + 1)).items; } catch { return null; }
  if (!Array.isArray(list)) return null;
  const found = [];
  let unplaced = 0;
  for (const it of list) {
    const box = it?.box;
    if (!Array.isArray(box) || box.length !== 4 || box.some((n) => typeof n !== 'number')) { unplaced++; continue; }
    const n = box.map((v) => Math.max(0, Math.min(1, v / 1000)));
    const left = Math.min(n[0], n[2]); const top = Math.min(n[1], n[3]);
    const width = Math.max(n[0], n[2]) - left; const height = Math.max(n[1], n[3]) - top;
    if (width <= 0 || height <= 0) { unplaced++; continue; }
    found.push({ kind: String(it.type ?? '').toUpperCase(), box: [left, top, width, height] });
  }
  return { found, unplaced };
}

/* ---------- one variant, measured and scored ---------- */
const expected = expectedValues();
const imageArg = arg('image');
const base = imageArg ? (() => {
  const png = readFileSync(imageArg);
  return { file: imageArg, png, width: png.readUInt32BE(16), height: png.readUInt32BE(20) };
})() : render(1400);
const onPage = ocr(base.file);
const pageReadable = expected.map((e) => readableIn(e.value, onPage));

async function run(variant, n) {
  const px = /^b-px(\d+)$/.exec(variant);
  const cut = /^b-band(\d+)-(\d+)$/.exec(variant);
  const image = px ? render(Number(px[1])) : variant === 'b-top' ? band(0, 0.55) : variant === 'b-bottom' ? band(0.45, 1)
    : cut ? band(Number(cut[1]) / 100, Number(cut[2]) / 100) : base;
  const { url, body } = request(variant, image);
  const payload = JSON.stringify(body);
  const started = Date.now();
  const res = await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: payload });
  const seconds = (Date.now() - started) / 1000;
  const envelope = await res.json().catch(() => ({}));
  const tag = `${promptVersion}-${variant}-${n}`;
  writeFileSync(join(out, `${tag}.answer.json`), JSON.stringify(envelope, null, 1));
  const answer = answerOf(variant, envelope);
  const parsed = res.status === 200 ? items(answer.content) : null;
  const row = { variant, n, status: res.status, png: image.png.length, size: `${image.width}x${image.height}`,
    request: payload.length, seconds: seconds.toFixed(1), finish: answer.finish, tokens: answer.tokens,
    promptTokens: answer.promptTokens, read: parsed !== null, items: parsed?.found.length ?? 0, unplaced: parsed?.unplaced ?? 0,
    kinds: parsed ? [...new Set(parsed.found.map((f) => f.kind))].join(' ') : '' };
  if (parsed) writeFileSync(join(out, `${tag}.items.json`), JSON.stringify(parsed.found));
  if (parsed) {
    // Task 0213: per kind, how many items, and the most items with the same kind and characters (a loop or a march).
    const same = {};
    try {
      const s = answer.content.indexOf('{'); const e = answer.content.lastIndexOf('}');
      for (const it of JSON.parse(answer.content.slice(s, e + 1)).items ?? []) {
        const key = `${it?.type}|${it?.text ?? ''}|${it?.label ?? ''}`;
        same[key] = (same[key] ?? 0) + 1;
      }
    } catch { /* counted as not read above */ }
    row.mostAlike = Math.max(0, ...Object.values(same));
    row.perKind = parsed.found.reduce((m, f) => ({ ...m, [f.kind]: (m[f.kind] ?? 0) + 1 }), {});
  }
  if (parsed && variant !== 'b-top' && variant !== 'b-bottom' && !cut) {
    const boxesFile = join(out, `${tag}.boxes.txt`);
    writeFileSync(boxesFile, parsed.found.map((f) => f.box.join(' ')).join('\n'));
    // Scored on the 1400 px page, whatever size was sent: boxes are 0-1 of the image.
    const crops = join(out, `${tag}-crops`);
    images('crop', base.file, boxesFile, crops);
    const inBoxes = parsed.found.map((_, i) => ocr(join(crops, `crop-${i}.png`), '7') + ' ' + ocr(join(crops, `crop-${i}.png`), '6'));
    images('mask', base.file, boxesFile, join(out, `${tag}.masked.png`));
    images('overlay', base.file, boxesFile, join(out, `${tag}.overlay.png`));
    const masked = ocr(join(out, `${tag}.masked.png`));
    row.inBox = expected.filter((e) => inBoxes.some((t) => readableIn(e.value, t))).length;
    row.leftReadable = expected.filter((e, i) => pageReadable[i] && readableIn(e.value, masked)).length;
    row.perValue = expected.map((e, i) => `${e.kind}:${inBoxes.some((t) => readableIn(e.value, t)) ? 'boxed'
      : 'not-boxed'}/${pageReadable[i] ? (readableIn(e.value, masked) ? 'LEFT' : 'covered') : 'ocr-unknown'}`).join('; ');
  }
  return row;
}

console.log(`page ${basename(pdf)} p${page}: ${base.width}x${base.height}, ${expected.length} expected (${expected.map((e) => e.kind).join(', ')}); `
  + `OCR reads ${pageReadable.filter(Boolean).length} of them on the page. prompt ${promptVersion}; effort=${effort || 'not set'}; out=${out}`);
const rows = [];
for (const v of variants) for (let n = 1; n <= repeat; n++) {
  const row = await run(v, n);
  rows.push(row);
  console.log(JSON.stringify(row));
}
writeFileSync(join(out, `rows-${promptVersion}.json`), JSON.stringify(rows, null, 1));
