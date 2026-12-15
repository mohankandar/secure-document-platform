// Design chat 13 Dec 10:47 item 2 (with A's 0350 trace folder): after a traced run, every page file
// <trace>/<case>/<document>-p<N>.txt gets its KEY block from the set's key, and the run folder gets worker-score.txt
// (per worker found / missed / false hits / other; leaks; wrong covers; the Review cases, first five marked).
import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { keyLines, withKey, writeKey } from './trace-key.mjs';
import { parseKey, parseTrace, quote } from './trace-lines.mjs';
import { scoreRun, scoreText } from './trace-score.mjs';

const PAGE_FILE = /^(.+)-p(\d+)\.txt$/;
const PAGE_DIR = /^page-(\d+)$/;

/**
 * The page files of a trace folder in case and page order: [{ case, document, page, file, trace }].
 * Two layouts: the first one, <case>/<document>-p<N>.txt, whose key block goes at the file's top; and task 0181's,
 * <folder>/<document>.pdf/page-<N>/trace.md (B 15 Dec: the folder is the app's installed_<id>, not the case name),
 * whose key goes in key.txt beside trace.md, so the app's page file and readers of it are never changed.
 * `file` is where the key block is (the page file, or key.txt); `trace` is the page file the app writes.
 */
export function pageFiles(traceDir) {
  if (!existsSync(traceDir)) return [];
  const out = [];
  for (const c of readdirSync(traceDir).sort()) {
    const dir = join(traceDir, c);
    if (!statSync(dir).isDirectory()) continue;
    for (const f of readdirSync(dir).sort()) {
      const m = PAGE_FILE.exec(f);
      if (m) { out.push({ case: c, document: m[1], page: Number(m[2]), file: join(dir, f), trace: join(dir, f) }); continue; }
      const docDir = join(dir, f);
      if (!/\.pdf$/i.test(f) || !statSync(docDir).isDirectory()) continue;
      for (const pg of readdirSync(docDir).sort()) {
        const pm = PAGE_DIR.exec(pg);
        const trace = join(docDir, pg, 'trace.md');
        if (pm && existsSync(trace)) {
          out.push({ case: c, document: f.replace(/\.pdf$/i, ''), page: Number(pm[1]), file: join(docDir, pg, 'key.txt'), trace, markdown: true });
        }
      }
    }
  }
  return out.sort((a, b) => a.case.localeCompare(b.case) || a.document.localeCompare(b.document) || a.page - b.page);
}

/** The page files with no key block at their top (the app wrote them again after the keying), as case/document-pN. */
export function unkeyedPages(traceDir) {
  return pageFiles(traceDir).filter((p) => !existsSync(p.file) || !readFileSync(p.file, 'utf8').startsWith('BEGIN-KEY'))
    .map((p) => `${p.case}/${p.document}-p${p.page}`);
}

/**
 * BACKLOG B 8: every page of a keyed trace carries its KEY block. Writes key-check.txt in the trace folder (PASS, or
 * FAIL with each page without its block) and returns { ok, pages, unkeyed }. Page names only, never a value.
 */
export function keyCheck(traceDir) {
  const pages = pageFiles(traceDir).length;
  const unkeyed = unkeyedPages(traceDir);
  const ok = pages > 0 && unkeyed.length === 0;
  const text = ok ? `PASS: all ${pages} trace pages carry their KEY block.\n`
    : pages === 0 ? 'FAIL: no trace pages found.\n'
      : `FAIL: ${unkeyed.length} of ${pages} trace pages without their KEY block:\n${unkeyed.map((u) => `  ${u}\n`).join('')}`;
  writeFileSync(join(traceDir, 'key-check.txt'), text);
  return { ok, pages, unkeyed };
}

/** The time (ms) of the newest page-file write in a trace folder; 0 with none. */
export function newestPageWrite(traceDir) {
  return pageFiles(traceDir).reduce((t, p) => Math.max(t, statSync(p.trace).mtimeMs), 0);
}

/**
 * Design chat 13 Dec 14:20: the app still writes some page files for a few seconds after a case's status is final, and
 * writing a page again drops its key block. So the keying waits until no page file has been written for quietMs
 * (at most maxMs). Returns the ms waited.
 */
export async function waitQuiet(traceDir, { quietMs = 20000, maxMs = 300000, stepMs = 2000, now = Date.now,
  sleep = (ms) => new Promise((r) => setTimeout(r, ms)) } = {}) {
  const start = now();
  let waited = 0;
  while (waited < maxMs && now() - newestPageWrite(traceDir) < quietMs) {
    await sleep(stepMs);
    waited = now() - start;
  }
  return waited;
}

/**
 * Keys every page file and scores the run. key: the set's key (documents with file, expected, must_not, places).
 * reviewOrder (optional): the run's Review cases in the order index.html lists them; else the cases with a FINAL review.
 * Returns { pages, keyed, notInKey, score, scoreFile }.
 */
export function keyAndScore(traceDir, key, setName, reviewOrder = null) {
  const docs = new Map((key.documents ?? []).map((d) => [d.file.replace(/\.pdf$/i, ''), d]));
  const pages = pageFiles(traceDir);
  const scored = [];
  let keyed = 0;
  const notInKey = [];
  for (const p of pages) {
    const doc = docs.get(p.document);
    if (!doc) { notInKey.push(`${p.case}/${p.document}`); continue; }
    if (p.markdown) {
      // Task 0181's layout: the key in key.txt; trace.md has no event lines the worker score reads, so it is keyed only.
      const lines = keyLines(doc, p.page);
      writeFileSync(p.file, withKey('', `set=${setName} document=${quote(doc.file)} page=${p.page} values=${lines.length}`, lines));
      keyed += 1;
      continue;
    }
    writeKey(p.file, doc, p.page, setName);
    keyed += 1;
    const text = readFileSync(p.file, 'utf8');
    scored.push({ case: p.case, document: p.document, page: p.page, key: parseKey(text), events: parseTrace(text) });
  }
  const score = scoreRun(scored);
  if (reviewOrder) {
    // The run knows which cases went to Review (their status); the trace's FINAL lines are only the pages' view.
    score.reviewCases = [...reviewOrder];
    score.loop = score.reviewCases.slice(0, 5);
  }
  const lines = [`Worker score: set ${setName}, ${keyed} pages keyed${notInKey.length ? `, ${notInKey.length} pages not in the key` : ''}`, '',
    scoreText(score)];
  const scoreFile = join(traceDir, 'worker-score.txt');
  writeFileSync(scoreFile, lines.join('\n') + '\n');
  return { pages: pages.length, keyed, notInKey, score, scoreFile };
}
