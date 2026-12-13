// Design chat 13 Dec 10:47 item 2 (with A's 0350 trace folder): after a traced run, every page file
// <trace>/<case>/<document>-p<N>.txt gets its KEY block from the set's key, and the run folder gets worker-score.txt
// (per worker found / missed / false hits / other; leaks; wrong covers; the Review cases, first five marked).
import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { writeKey } from './trace-key.mjs';
import { parseKey, parseTrace } from './trace-lines.mjs';
import { scoreRun, scoreText } from './trace-score.mjs';

const PAGE_FILE = /^(.+)-p(\d+)\.txt$/;

/** The page files of a trace folder in case and page order: [{ case, document, page, file }]. */
export function pageFiles(traceDir) {
  if (!existsSync(traceDir)) return [];
  const out = [];
  for (const c of readdirSync(traceDir).sort()) {
    const dir = join(traceDir, c);
    if (!statSync(dir).isDirectory()) continue;
    for (const f of readdirSync(dir).sort()) {
      const m = PAGE_FILE.exec(f);
      if (m) out.push({ case: c, document: m[1], page: Number(m[2]), file: join(dir, f) });
    }
  }
  return out.sort((a, b) => a.case.localeCompare(b.case) || a.document.localeCompare(b.document) || a.page - b.page);
}

/**
 * Keys every page file and scores the run. key: the set's key (documents with file, expected, must_not, places).
 * reviewOrder (optional): case names in the order the run listed its Review cases; else the scorer's own order.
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
    writeKey(p.file, doc, p.page, setName);
    keyed += 1;
    const text = readFileSync(p.file, 'utf8');
    scored.push({ case: p.case, document: p.document, page: p.page, key: parseKey(text), events: parseTrace(text) });
  }
  const score = scoreRun(scored);
  if (reviewOrder) {
    const listed = reviewOrder.filter((c) => score.reviewCases.includes(c));
    score.reviewCases = [...listed, ...score.reviewCases.filter((c) => !listed.includes(c))];
    score.loop = score.reviewCases.slice(0, 5);
  }
  const lines = [`Worker score: set ${setName}, ${keyed} pages keyed${notInKey.length ? `, ${notInKey.length} pages not in the key` : ''}`, '',
    scoreText(score)];
  const scoreFile = join(traceDir, 'worker-score.txt');
  writeFileSync(scoreFile, lines.join('\n') + '\n');
  return { pages: pages.length, keyed, notInKey, score, scoreFile };
}
