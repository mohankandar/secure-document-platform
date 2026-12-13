// Task 0350 (owner 13 Dec 10:27-10:50): the worker trace's folders. Each traced run writes to
// <trace root>\<run id>\ (C:\dev\lexavault\trace by default; LV_TRACE_ROOT changes it). Only the last 3 traced runs are
// kept, plus any folder marked with a file named "keep"; nothing outside the trace root is ever deleted, and inside it
// only folders named like a run id (20261213-144533, optionally with a suffix). index.html lists every case (Review
// first) and opens each page's picture beside its trace text; no server needed.
import { existsSync, readdirSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { join, resolve, sep } from 'node:path';

export const DEFAULT_TRACE_ROOT = 'C:\\dev\\lexavault\\trace';
export const KEEP_RUNS = 3;
const RUN_NAME = /^\d{8}-\d{6}([-_][A-Za-z0-9-]+)?$/;

export function traceRoot(env = process.env) {
  return resolve(env.LV_TRACE_ROOT && env.LV_TRACE_ROOT.trim() ? env.LV_TRACE_ROOT.trim() : DEFAULT_TRACE_ROOT);
}

/** The run folders under the root, oldest first (run ids sort by time), and whether each is marked keep. */
export function runFolders(root) {
  if (!existsSync(root)) return [];
  return readdirSync(root, { withFileTypes: true })
    .filter((d) => d.isDirectory() && RUN_NAME.test(d.name))
    .map((d) => ({ name: d.name, path: join(root, d.name), keep: existsSync(join(root, d.name, 'keep')) }))
    .sort((a, b) => a.name.localeCompare(b.name));
}

/** Bytes in a folder and everything under it. */
export function folderSize(dir) {
  if (!existsSync(dir)) return 0;
  let total = 0;
  for (const e of readdirSync(dir, { withFileTypes: true })) {
    const p = join(dir, e.name);
    total += e.isDirectory() ? folderSize(p) : statSync(p).size;
  }
  return total;
}

function remove(root, folder) {
  const full = resolve(folder.path);
  if (!full.startsWith(resolve(root) + sep)) throw new Error(`refusing to delete outside the trace root: ${full}`);
  const bytes = folderSize(full);
  rmSync(full, { recursive: true, force: true });
  return { name: folder.name, bytes };
}

/**
 * Before a traced run: the unmarked run folders beyond the newest (keep - 1) are deleted, so with the new run at most
 * {@code keep} unmarked runs stay. Returns what was deleted and the bytes freed.
 */
export function makeRoomForRun(root, runId, keep = KEEP_RUNS) {
  const unmarked = runFolders(root).filter((f) => !f.keep && f.name !== runId);
  const surplus = unmarked.slice(0, Math.max(0, unmarked.length - (keep - 1)));
  const deleted = surplus.map((f) => remove(root, f));
  return { deleted, freed: deleted.reduce((n, d) => n + d.bytes, 0) };
}

/** Clear-Traces: every unmarked run folder is deleted. */
export function clearTraces(root) {
  const deleted = runFolders(root).filter((f) => !f.keep).map((f) => remove(root, f));
  return { deleted, freed: deleted.reduce((n, d) => n + d.bytes, 0) };
}

export function megabytes(bytes) {
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

const esc = (s) => String(s ?? '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

const STATUS_ORDER = { PENDING_REVIEW: 0, FAILED: 1 };
function statusWord(status) {
  if (status === 'PENDING_REVIEW') return 'Review';
  if (status === 'FAILED') return 'Stopped';
  if (status === 'EXPORTED' || status === 'DELIVERED' || status === 'COMPLETED') return 'Exported';
  return status ?? 'unknown';
}

/**
 * index.html (and one viewer page per traced page): the standard block at the top, then every case, Review first,
 * each page a link that opens its picture beside its trace text. {@code drops}: the score's drops (name, status);
 * {@code blockLines}: the result block's lines.
 */
export function writeIndex(dir, { round, set, blockLines = [], drops = [], note = '' }) {
  const cases = [...drops].sort((a, b) => (STATUS_ORDER[a.status] ?? 9) - (STATUS_ORDER[b.status] ?? 9)
    || a.name.localeCompare(b.name));
  const rows = [];
  for (const d of cases) {
    const caseDir = join(dir, d.name);
    const pages = existsSync(caseDir)
      ? readdirSync(caseDir).filter((f) => f.endsWith('.txt')).sort() : [];
    const links = pages.map((txt) => {
      const stem = txt.slice(0, -4);
      writeFileSync(join(caseDir, `${stem}.html`), viewer(d.name, stem));
      return `<a href="${esc(d.name)}/${esc(stem)}.html">${esc(stem)}</a>`;
    });
    rows.push(`<tr><td>${esc(statusWord(d.status))}</td><td>${esc(d.name)}</td><td>${links.join(' · ') || '(no trace)'}</td></tr>`);
  }
  const worker = (existsSync(join(dir, 'worker-score.txt'))
    ? '<p><a href="worker-score.txt">Worker score (each worker against the answer key)</a></p>' : '')
    + (existsSync(join(dir, 'worker-report.md'))
      ? '<p><a href="worker-report.md">Worker report (design chat)</a></p>' : '');
  const html = `<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Worker trace ${esc(round)}</title>
<style>body{font-family:system-ui,sans-serif;margin:1.5rem;max-width:80rem}pre{background:#f4f4f4;padding:.75rem;overflow:auto}
table{border-collapse:collapse;width:100%}td,th{border-bottom:1px solid #ddd;padding:.3rem .5rem;text-align:left;vertical-align:top}</style>
</head><body>
<h1>Worker trace, run ${esc(round)}${set ? ` (set ${esc(set)})` : ''}</h1>
<p>Development only, made-up test sets only. ${esc(note)}</p>
<pre>${esc(blockLines.join('\n'))}</pre>
${worker}
<table><thead><tr><th>Outcome</th><th>Case</th><th>Pages</th></tr></thead><tbody>
${rows.join('\n')}
</tbody></table>
</body></html>
`;
  writeFileSync(join(dir, 'index.html'), html);
  return join(dir, 'index.html');
}

function viewer(caseName, stem) {
  return `<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>${esc(caseName)} ${esc(stem)}</title>
<style>body{margin:0;font-family:system-ui,sans-serif}header{padding:.5rem 1rem;background:#eee}
main{display:flex;height:calc(100vh - 2.5rem)}main>*{flex:1;height:100%;border:0;overflow:auto}img{max-width:100%;object-fit:contain}</style>
</head><body>
<header><a href="../index.html">All cases</a> · ${esc(caseName)} · ${esc(stem)}</header>
<main><div><img src="${esc(stem)}.png" alt="Page picture"></div><iframe src="${esc(stem)}.txt" title="Trace text"></iframe></main>
</body></html>
`;
}
