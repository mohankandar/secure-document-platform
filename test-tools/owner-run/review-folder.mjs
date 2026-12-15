#!/usr/bin/env node
// Owner 15 Dec 14:48-14:50 (design chat 14:50): results are judged by eye, not by the score. For a run, one picture per
// delivered page that has a key value or a cover: the original on the left with the key's values outlined and numbered,
// the delivered page on the right as delivered. index.md lists each number with its file, page, kind and place, and the
// pages skipped. Never a value in text.
//
//   node test-tools/owner-run/review-folder.mjs <run folder> [--out <folder>] [--only <file>#<page>,...] [--append]
//
// Default out: C:\dev\lexavault\queue\review\<round>. --only keeps the named pages; --append adds to an existing index
// (numbering goes on), so pages from several runs can share one folder.
import { execFileSync } from 'node:child_process';
import { appendFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { pictureOf } from './turned-covers.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const opt = (n) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : null; };
const run = args[0];
if (!run || run.startsWith('--')) { console.error('STOPPED: name the run folder'); process.exit(1); }
const read = (f) => (existsSync(f) ? JSON.parse(readFileSync(f, 'utf8')) : null);
const proposed = read(join(run, 'score-as-proposed.json'));
if (!proposed) { console.error('STOPPED: the run has no as-proposed card'); process.exit(1); }
const setName = String(proposed.set ?? '');
const keyNames = [...new Set([setName, setName.split('-')[0]])].filter(Boolean).map((n) => `watched-drops-${n}-expected.json`);
const key = [resolve(here, '..', '..', '..', 'queue', 'test-sets'), 'C:\\dev\\lexavault\\queue\\test-sets']
  .flatMap((d) => keyNames.flatMap((n) => [join(d, n), join(d, 'held-back', n)])).map(read).find(Boolean);
if (!key) { console.error(`STOPPED: no answer key for set ${setName}`); process.exit(1); }
const out = opt('--out') ?? join('C:\\dev\\lexavault\\queue\\review', String(proposed.round));
const only = (opt('--only') ?? '').split(',').filter(Boolean);
const append = args.includes('--append');
mkdirSync(out, { recursive: true });
const pictures = proposed.appRun ?? run;
const indexFile = join(out, 'index.md');
let number = 0;
if (append && existsSync(indexFile)) {
  for (const m of readFileSync(indexFile, 'utf8').matchAll(/^\| (\d+) \|/gm)) number = Math.max(number, Number(m[1]));
} else {
  writeFileSync(indexFile, `# Review pictures\n\nLeft: the original, the key's values outlined (red: to cover, blue: must stay). Right: the page as delivered (as proposed, before any person). File, page, kind and place only.\n\n`);
}

const covers = new Map(); // file#page -> boxes the run covered
for (const d of proposed.drops ?? []) for (const f of d.findings?.list ?? []) {
  if (!f.box || f.status !== 'REDACTED') continue;
  const k = `${f.file}#${f.page}`;
  covers.set(k, [...(covers.get(k) ?? []), f.box]);
}
const delivered = (proposed.files ?? []).filter((f) => f.v6).map((f) => f.file);
const lines = [`## Round ${proposed.round} · set ${setName} · commit \`${proposed.commit ?? '?'}\``, '', '| # | File | Page | Kind | Place (left, top, width, height) | Picture |', '| --- | --- | --- | --- | --- | --- |'];
const skipped = [];
for (const file of delivered) {
  const d = key.documents.find((x) => x.file === file);
  if (!d) continue;
  for (let page = 1; page <= (d.pages ?? 1); page++) {
    if (only.length && !only.includes(`${file}#${page}`)) continue;
    const values = [
      ...d.expected.map((e, i) => ({ e, i, list: 'expected', mark: 'v', kind: e[0] })),
      ...(d.must_not ?? []).map((e, i) => ({ e, i, list: 'must_not', mark: 'm', kind: `must stay: ${e[0]}` })),
    ].filter(({ e }) => e[2] === page);
    const covered = covers.get(`${file}#${page}`) ?? [];
    if (!values.length && !covered.length) { skipped.push(`${file} page ${page}`); continue; }
    const original = pictureOf(pictures, 'original', file, page), copy = pictureOf(pictures, 'as-proposed', file, page);
    if (!original || !copy) { skipped.push(`${file} page ${page} (no picture)`); continue; }
    const png = `${basename(file, '.pdf')}-p${page}.png`;
    const marks = [];
    for (const v of values) {
      number += 1;
      const box = (d.places ?? []).find((p) => p.list === v.list && p.i === v.i)?.value_box;
      if (box) marks.push([number, v.mark, ...box].join(','));
      lines.push(`| ${number} | ${file} | ${page} | ${v.kind} | ${box ? box.join(', ') : 'no place in the key'} | ${png} |`);
    }
    execFileSync('java', [join(here, 'ReviewPage.java'), join(out, png), original, copy, ...marks]);
  }
}
appendFileSync(indexFile, [...lines, '', skipped.length ? `Skipped (no key value and no cover): ${skipped.join('; ')}` : 'Skipped: none', '', ''].join('\n'));
console.log(`Review folder: ${out} (${number} numbered values)`);
