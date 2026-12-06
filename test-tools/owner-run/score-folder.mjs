#!/usr/bin/env node
/*
 * Scores a folder of files exported from LexaVault against a v6-family expected file (v6e by default), with no app and
 * no database: the owner's own test round, run in their LexaVault and exported, scored as owner-run.mjs scores a round.
 *
 *   node test-tools\owner-run\score-folder.mjs --exported <folder> [--set v6e] [--expected <file>] [--originals <folder>]
 *        [--no-vision] [--out <folder>]
 *
 * Its original is the file under --originals in the folder the expected file names, or in that folder as the drops
 * renamed it ("-2" once or more; originals.mjs). None: that document is not scored and the run ends with exit code 1.
 *
 * Per document of the expected file, its exported copy is the one PDF under --exported (any depth) whose name holds the
 * original's name without ".pdf" (as the export names it: the original's name, or that name with a prefix or suffix).
 * None: "not exported"; more than one: "more than one copy" (both left unscored, named in the report).
 *
 * Values to cover: read again from the exported copy as owner-run does (its text layer, OCR, and on a page that is a
 * picture in the original the vision model, unless --no-vision): readable = missed (a leak), else covered.
 * Must-not values: placed on the original page by OCR (review-cost.mjs placeNear, as task 0203); wrongly covered when
 * the exported page is black over at least COVER_SHARE more of that place than the original page is (a cover; the
 * exported file has no finding boxes, so the page picture is the evidence). A value placed nowhere keeps the reading
 * test: read on the original and not on the copy = wrongly covered; read on both = kept; else unknown.
 *
 * Not measured here (they need the app): Review (cases held for a person), the field-check traps, timing.
 * The report names kinds, files, pages and labels only, never a value. Readings are cached in --out.
 */
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { aiSettings, requireSetting } from '../lib/ai-settings.mjs';
import { readable } from './matching.mjs';
import { v6Value } from './labels.mjs';
import { ocr, ocrWords, readPdf, visionReader } from './readings.mjs';
import { placeNear } from './review-cost.mjs';
import { originalFile } from './originals.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const option = (name, fallback) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : fallback; };
/** As owner-run.mjs (task 0203): a cover over a tenth of a must-not value's place covers it. */
const COVER_SHARE = 0.1;
const SETS = {
  v6e: { folder: 'watched-drops-v6e', expected: 'C:\\dev\\lexavault\\queue\\test-sets\\watched-drops-v6e-expected.json' },
  v6d: { folder: 'watched-drops-v6d', expected: 'C:\\dev\\lexavault\\queue\\test-sets\\watched-drops-v6d-expected.json' },
};
const setName = option('--set', 'v6e');
const SET = SETS[setName];
if (!SET && !option('--expected')) throw new Error(`--set ${setName}: unknown; give --expected and --originals`);
const expectedFile = resolve(option('--expected', SET?.expected ?? ''));
const originals = resolve(option('--originals', join('C:\\dev\\lexavault\\test-pdfs', SET?.folder ?? '')));
const exportedArg = option('--exported');
if (!exportedArg || !existsSync(exportedArg)) throw new Error('--exported <folder of exported files> is needed');
const exported = resolve(exportedArg);
const useVision = !args.includes('--no-vision');
const stamp = new Date().toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15);
const out = resolve(option('--out', join(tmpdir(), 'lexavault-score-folder', `${setName}-${stamp}`)));
mkdirSync(out, { recursive: true });

let AI = null;
if (useVision) {
  const s = aiSettings();
  AI = { ...s, baseUrl: s.baseUrl || 'http://localhost:11434', visionBaseUrl: s.visionBaseUrl || s.baseUrl || 'http://localhost:11434' };
  requireSetting(AI.visionModel, 'vision model', '--vision-model');
}
const pageVision = visionReader(() => AI);

/** Every PDF under a folder, any depth. */
function pdfsUnder(folder) {
  const found = [];
  for (const name of readdirSync(folder)) {
    const path = join(folder, name);
    if (statSync(path).isDirectory()) found.push(...pdfsUnder(path));
    else if (/\.pdf$/i.test(name)) found.push(path);
  }
  return found;
}

/** For each box, the share of its pixels that are black on the page picture (CoverShare.java). */
function blackShares(png, boxes) {
  if (!boxes.length) return [];
  const text = execFileSync('java', [join(here, 'CoverShare.java'), png, ...boxes.map((b) => b.join(','))], { encoding: 'utf8' });
  return text.trim().split(/\r?\n/).map(Number);
}

const set = JSON.parse(readFileSync(expectedFile, 'utf8'));
const copies = pdfsUnder(exported);
const report = { set: setName, expectedFile, originals, exported, vision: useVision, documents: 0, notExported: [], twoCopies: [],
  noOriginal: [], values: [], mustNot: [] };

for (const d of set.documents) {
  report.documents++;
  const stem = d.file.replace(/\.pdf$/i, '').toLowerCase();
  const matches = copies.filter((c) => basename(c).toLowerCase().includes(stem));
  const hard = new Set(d.hard_for_ocr ?? []);
  const values = d.expected.map(([label, value, page, box]) => v6Value(expectedFile, d.file, label, value, page, box, hard.has(value)));
  if (matches.length !== 1) {
    (matches.length ? report.twoCopies : report.notExported).push(d.file);
    for (const v of values) report.values.push({ file: d.file, page: v.page, kind: v.kind, hard: v.hard, state: 'not scored' });
    for (const [what, , page] of d.must_not) report.mustNot.push({ file: d.file, page, what, state: 'not scored' });
    continue;
  }
  // Its original (the folder as named, or as the drops renamed it); none: nothing of this document is scored, as for
  // a document not exported (without it a picture page cannot be told nor a must-not value placed).
  const originalPath = originalFile(originals, d.folder, d.file);
  if (!originalPath) {
    report.noOriginal.push(d.file);
    for (const v of values) report.values.push({ file: d.file, page: v.page, kind: v.kind, hard: v.hard, state: 'not scored' });
    for (const [what, , page] of d.must_not) report.mustNot.push({ file: d.file, page, what, state: 'not scored' });
    continue;
  }
  const original = readPdf(originalPath, join(out, 'original', d.folder, d.file));
  const copy = readPdf(matches[0], join(out, 'exported', d.folder, d.file));
  for (const page of copy.pages) {
    const before = original.pages.find((p) => p.page === page.page);
    const imagePage = before && !before.hasText;
    const methods = [['text layer', () => page.text], ['OCR', () => ocr(page.image)]];
    if (imagePage && useVision) methods.push(['vision model', () => pageVision.read(page.image)]);
    const readBy = async (v, list) => { const by = []; for (const [name, read] of list) if (readable(v, await read())) by.push(name); return by; };
    for (const v of values.filter((x) => x.page === page.page)) {
      const by = await readBy(v, methods);
      report.values.push({ file: d.file, page: page.page, kind: v.kind, hard: v.hard, state: by.length ? 'missed' : 'covered', by });
    }
    if (!before) {
      for (const [what, , p] of d.must_not.filter((m) => m[2] === page.page)) report.mustNot.push({ file: d.file, page: p, what, state: 'not scored' });
      continue;
    }
    const words = ocrWords(before.image);
    const onPage = d.must_not.filter((m) => m[2] === page.page).map((m) => ({ m, place: placeNear(words, m[1]) }));
    const placed = onPage.filter((x) => x.place);
    // One picture read per page and side (a JVM per value made a 100-file folder take most of an hour).
    const then = blackShares(before.image, placed.map((x) => x.place));
    const now = blackShares(page.image, placed.map((x) => x.place));
    for (const { m: [what, value, p], place } of onPage) {
      let state;
      if (place) {
        const i = placed.findIndex((x) => x.place === place);
        state = now[i] - then[i] >= COVER_SHARE ? 'wrongly covered' : 'kept';
      } else {
        const m = { value };
        const there = (await readBy(m, [['text layer', () => before.text], ['OCR', () => ocr(before.image)]])).length > 0;
        const still = (await readBy(m, methods)).length > 0;
        state = still ? 'kept' : there ? 'wrongly covered' : 'unknown';
      }
      report.mustNot.push({ file: d.file, page: p, what, state, byPlace: place != null });
    }
  }
  // A page the expected file names that the copy does not have.
  for (const v of values.filter((x) => !copy.pages.some((p) => p.page === x.page))) {
    report.values.push({ file: d.file, page: v.page, kind: v.kind, hard: v.hard, state: 'page missing' });
  }
}

/* ---------- the report: kinds, files, pages, labels; never a value ---------- */
const count = (list, f) => list.filter(f).length;
const kinds = [...new Set(report.values.map((v) => v.kind))].sort();
const lines = [`# ${setName}: the exported files scored (score-folder.mjs)`, '',
  `Expected file \`${expectedFile}\`; originals \`${originals}\`; exported \`${exported}\`; vision on picture pages: ${useVision ? 'yes' : 'no'}.`,
  `Settings the expected file was made for: ${JSON.stringify(set.settings ?? {})}.`, '',
  `Documents ${report.documents}; not exported ${report.notExported.length}; more than one copy ${report.twoCopies.length}; original not found ${report.noOriginal.length}.`, '',
  '## Values to cover', '', '| kind | to cover | covered | missed (leak) | of them hard for OCR | not scored |', '|---|---|---|---|---|---|'];
for (const k of kinds) {
  const of = report.values.filter((v) => v.kind === k);
  lines.push(`| ${k} | ${of.length} | ${count(of, (v) => v.state === 'covered')} | ${count(of, (v) => v.state === 'missed')} | ${count(of, (v) => v.state === 'missed' && v.hard)} | ${count(of, (v) => !['covered', 'missed'].includes(v.state))} |`);
}
const all = report.values;
lines.push(`| **all** | ${all.length} | ${count(all, (v) => v.state === 'covered')} | **${count(all, (v) => v.state === 'missed')}** | ${count(all, (v) => v.state === 'missed' && v.hard)} | ${count(all, (v) => !['covered', 'missed'].includes(v.state))} |`, '');
const missed = all.filter((v) => v.state === 'missed');
if (missed.length) {
  lines.push('Leaks (file, page, kind, read by):', '');
  for (const v of missed) lines.push(`- ${v.file} p${v.page} ${v.kind}${v.hard ? ' (hard for OCR)' : ''}: ${v.by.join(', ')}`);
  lines.push('');
}
const mn = report.mustNot;
lines.push('## Must-not values', '', `${mn.length} must-not values: kept ${count(mn, (m) => m.state === 'kept')}, **wrongly covered ${count(mn, (m) => m.state === 'wrongly covered')}**, unknown ${count(mn, (m) => m.state === 'unknown')}, not scored ${count(mn, (m) => m.state === 'not scored')}. Placed on the original by OCR: ${count(mn, (m) => m.byPlace)}.`, '');
for (const m of mn.filter((x) => x.state === 'wrongly covered')) lines.push(`- ${m.file} p${m.page}: ${m.what}${m.byPlace ? '' : ' (by reading, not placed)'}`);
if (report.notExported.length) lines.push('', `Not exported: ${report.notExported.join(', ')}`);
if (report.twoCopies.length) lines.push('', `More than one exported copy: ${report.twoCopies.join(', ')}`);
if (report.noOriginal.length) lines.push('', `**Original not found (nothing scored):** ${report.noOriginal.join(', ')}`);
lines.push('', 'Not measured here (they need the app): Review, the field-check traps, timing.', `Scoring vision retries: ${pageVision.retries()}.`);
const file = join(out, `score-${setName}.md`);
writeFileSync(file, lines.join('\n') + '\n');
writeFileSync(join(out, `score-${setName}.json`), JSON.stringify({ values: report.values, mustNot: report.mustNot }, null, 1));
console.log(`values to cover ${all.length}: covered ${count(all, (v) => v.state === 'covered')}, missed ${missed.length}; must-not ${mn.length}: wrongly covered ${count(mn, (m) => m.state === 'wrongly covered')}; not exported ${report.notExported.length}; original not found ${report.noOriginal.length}`);
console.log(`report: ${file}`);
// Fail closed: a document whose original was not found was not scored, so the score is not whole.
if (report.noOriginal.length) {
  console.error(`STOPPED: the original of ${report.noOriginal.length} document(s) was not found under ${originals}; they are not scored (see the report)`);
  process.exitCode = 1;
}
