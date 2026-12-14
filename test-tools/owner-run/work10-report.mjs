#!/usr/bin/env node
// Owner 14 Dec 08:56, design chat 09:05 (1): after each run of the working 10, every non-ID leak, wrong cover and Review
// item with its file, page, kind, reason and trace link, in queue/docs/work10/<round>.md. Kinds, places and reason
// codes only, never a value.
//
//   node test-tools/owner-run/work10-report.mjs <run folder> [--out <folder>]   (default C:\dev\lexavault\queue\docs\work10)
//
// The run folder is owner-run's (it holds score-before-review.json and score-as-proposed.json). Stops (exit 1) when a
// card is missing: a run with no as-proposed card is never reported as clean.
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { coversOf, idFilesOf, stepsAt, workTen, workTenBlock } from './work10.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const run = args[0];
const outAt = args.indexOf('--out');
const out = outAt >= 0 ? args[outAt + 1] : 'C:\\dev\\lexavault\\queue\\docs\\work10';
if (!run || run.startsWith('--')) { console.error('STOPPED: name the run folder'); process.exit(1); }
const read = (f) => (existsSync(f) ? JSON.parse(readFileSync(f, 'utf8')) : null);
const before = read(join(run, 'score-before-review.json'));
const proposed = read(join(run, 'score-as-proposed.json'));
if (!before || !proposed) { console.error('STOPPED: the run has no before-review or as-proposed card'); process.exit(1); }
const expected = read(resolve(here, '..', '..', '..', 'queue', 'test-sets', 'watched-drops-ts1w-expected.json'))
  ?? read('C:\\dev\\lexavault\\queue\\test-sets\\watched-drops-ts1w-expected.json');
if (!expected) { console.error('STOPPED: no ts1w answer key'); process.exit(1); }
const w = workTen(before, proposed, idFilesOf(expected));

// The page's trace, when the run was traced: <traceDir>\installed_*\<file>\page-<n>\trace.md.
const traceDir = proposed.traceDir ?? before.traceDir ?? null;
const installed = traceDir && existsSync(traceDir) ? readdirSync(traceDir).filter((d) => d.startsWith('installed_')) : [];
function traceOf(file, page) {
  for (const d of installed) {
    const t = join(traceDir, d, file, `page-${page}`, 'trace.md');
    if (existsSync(t)) return t;
  }
  return '-';
}
// Design chat 12:10: the step that made each wrong cover, from the page trace's cover list (A's redaction.targets).
function coverSteps(x) {
  const t = traceOf(x.file, x.page);
  if (t === '-') return 'no trace';
  if (!x.box) return 'no place (scorer)';
  const covers = coversOf(readFileSync(t, 'utf8'));
  if (!covers.length) return 'no cover list in the trace';
  return stepsAt(covers, x.box).join('; ') || 'no cover over its place';
}
const findingOf = (x) => (x.finding ? `${x.finding.kind} · ${x.finding.detector}${x.finding.reason ? ` · ${x.finding.reason}` : ''}` : '-');
const row = (cells) => `| ${cells.join(' | ')} |`;
const lines = [
  `# Working 10, round ${proposed.round} · set ${proposed.set} · commit \`${proposed.commit ?? '?'}\``, '',
  `Manager's vision ${proposed.finalCheckVision ?? '?'} · reading ${proposed.reading ?? '?'} · ${proposed.at ?? ''}`, '',
  ...workTenBlock(w, true), '',
  `## Non-ID leaks as proposed (${w.leaks.length})`, '',
  row(['File', 'Page', 'Kind', 'Trace']), row(['---', '---', '---', '---']),
  ...w.leaks.map((x) => row([x.file, x.page, x.kind, traceOf(x.file, x.page)])), '',
  `## Non-ID wrong covers as proposed (${w.wrong.length})`, '',
  row(['File', 'Page', 'What', 'Finding there (scorer)', 'Cover step (trace)', 'Trace']), row(['---', '---', '---', '---', '---', '---']),
  ...w.wrong.map((x) => row([x.file, x.page, x.kind, findingOf(x), coverSteps(x), traceOf(x.file, x.page)])), '',
  `## Non-ID Review items, before review (${w.review.length} items in ${w.nonIdReviewContracts} contracts)`, '',
  row(['Contract', 'File', 'Page', 'Kind', 'Reason (detector · code)', 'Trace']), row(['---', '---', '---', '---', '---', '---']),
  ...w.review.map((x) => row([x.contract, x.file, x.page, x.kind, x.reason, x.file === '-' ? '-' : traceOf(x.file, x.page)])), '',
  `Stopped (IT): ${w.stops.length ? w.stops.join(', ') : 'none'}.`, '',
  `Not delivered as proposed (contract numbers; their values and must-nots are not scored, so the numbers above can be low): ${w.notDelivered.length ? w.notDelivered.join(', ') : 'none'}.`, '',
  `## Non-ID items not scored (${w.notScored.length})`, '',
  row(['File', 'Page', 'Kind', 'State']), row(['---', '---', '---', '---']),
  ...w.notScored.map((x) => row([x.file, x.page, x.kind, x.state])), '',
];
mkdirSync(out, { recursive: true });
const file = join(out, `${proposed.round}.md`);
writeFileSync(file, lines.join('\n'));
console.log(workTenBlock(w).join('\n'));
console.log(`Items: ${file}`);
