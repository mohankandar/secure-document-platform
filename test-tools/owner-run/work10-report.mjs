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
import { inkLeftVisible, rejudgeByInk, rejudgeTurnedCovers } from './turned-covers.mjs';
import { traceRoot } from './trace-folder.mjs';
import { coversOf, doubtfulLeftVisible, idFilesOf, markTrueReview, stepsAt, workTen, workTenBlock } from './work10.mjs';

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
// The answer key of the run's own set: a batch such as ts1w-work10b is part of ts1w. Another set's key would match none
// of the run's files, and the ink and ID-page lists would come out empty, so no key stops the report.
const setName = String(proposed.set ?? '');
const keyNames = [...new Set([setName, setName.split('-')[0]])].filter(Boolean).map((n) => `watched-drops-${n}-expected.json`);
const expected = [resolve(here, '..', '..', '..', 'queue', 'test-sets'), 'C:\\dev\\lexavault\\queue\\test-sets']
  .flatMap((d) => keyNames.flatMap((n) => [join(d, n), join(d, 'held-back', n)])).map(read).find(Boolean);
if (!expected) { console.error(`STOPPED: no answer key for set ${proposed.set}`); process.exit(1); }
// Design chat 14 Dec 20:43: a must-not under a turned cover (T37) is judged by the ink its burn hides, not the upright box.
// A round of several sets keeps each set's cards in sets/<name> and the pictures in the round's own folder (appRun).
const pictures = proposed.appRun ?? run;
// A set of a combined round made before 15 Dec has no traceDir of its own: the round's trace folder (named after the round).
const roundTrace = proposed.appRun ? join(traceRoot(), proposed.appRun.split(/[\\/]/).pop()) : null;
const traceDir = proposed.traceDir ?? before.traceDir ?? (roundTrace && existsSync(roundTrace) ? roundTrace : null);
// Design chat 15 Dec 00:17 (2): the scorer's count first, then every wrongly covered must-not judged by its ink.
const scorerWrong = workTen(before, structuredClone(proposed), idFilesOf(expected)).nonIdWrong;
const turnedJudged = rejudgeTurnedCovers(proposed, pictures, traceDir);
const inkJudged = rejudgeByInk(proposed, pictures);
const w = workTen(before, proposed, idFilesOf(expected));
w.nonIdWrongScorer = scorerWrong;
// Owner 14 Dec 20:58: values to cover whose ink is mostly not hidden on the delivered page, whatever the readers read (apart).
const inkVisible = inkLeftVisible(proposed, expected, pictures);
const idFilesAll = idFilesOf(expected);
// Design chat 18:59: doubtful values left visible, from the truth marks (T27); beside leaks, never inside them.
const marks = read(resolve(here, '..', '..', '..', 'queue', 'docs', 'readability-truth-marks.json'))
  ?? read('C:\\dev\\lexavault\\queue\\docs\\readability-truth-marks.json');
const dv = marks ? doubtfulLeftVisible(proposed, expected, marks, idFilesOf(expected)) : null;
if (dv) w.doubtfulVisible = dv.visible.filter((x) => !x.id).length;
// Owner 14 Dec 19:39: Review items on a page the truth marks call not readable are true review.
if (marks) markTrueReview(w, marks);

// The page's trace, when the run was traced: <traceDir>\installed_*\<file>\page-<n>\trace.md.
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
  ...(dv ? [`## Doubtful values left visible (truth marks "doubtful"; no reader reads them exactly; no cover over their place) (${dv.visible.length}, non-ID ${w.doubtfulVisible})`, '',
    'Reported apart, never inside the 0 leaks (design chat 14 Dec 18:59).', '',
    row(['File', 'Page', 'Kind', 'ID page', 'Trace']), row(['---', '---', '---', '---', '---']),
    ...dv.visible.map((x) => row([x.file, x.page, x.kind, x.id ? 'yes (not counted)' : 'no', traceOf(x.file, x.page)])), '',
    `Doubtful values without a key place (not judged): ${dv.noPlace.length ? dv.noPlace.map((x) => `${x.file} p${x.page} ${x.kind}`).join('; ') : 'none'}. Pages whose key and scored values don't match up: ${dv.notMatched.length ? dv.notMatched.join('; ') : 'none'}.`, '']
    : ['Doubtful values left visible: not judged (no truth marks file).', '']),
  `## Non-ID wrong covers as proposed (${w.wrong.length})`, '',
  row(['File', 'Page', 'What', 'Finding there (scorer)', 'Cover step (trace)', 'Trace']), row(['---', '---', '---', '---', '---', '---']),
  ...w.wrong.map((x) => row([x.file, x.page, x.kind, findingOf(x), coverSteps(x), traceOf(x.file, x.page)])), '',
  `## Values to cover whose ink is not hidden on the delivered page (${inkVisible.length}; non-ID ${inkVisible.filter((x) => !idFilesAll.has(x.file)).length}), apart`, '',
  'The scorer counts a value covered when no reader reads it exactly; this list measures the ink at the key place instead (less than half hidden by a solid black area). A list to look at, never inside the leaks: a key place can sit a little off on a scan (owner 14 Dec 20:58, the Dutch ID back zone).', '',
  row(['File', 'Page', 'Value', 'ID page', 'Ink pixels / hidden']), row(['---', '---', '---', '---', '---']),
  ...inkVisible.map((x) => row([x.file, x.page, x.label, idFilesAll.has(x.file) ? 'yes' : 'no', `${x.ink} / ${x.hidden}`])), '',
  `## Must-not values under a turned cover, judged by ink (${turnedJudged.length} changed)`, '',
  'The scorer measures a cover by its upright box; a turned cover (T37) burns only a band along the slope. A must-not value the scorer called wrongly covered is judged again by the ink the burn hides on the delivered page (CoverShare, as score-folder does): kept only when the ink says kept (design chat 14 Dec 20:43).', '',
  row(['File', 'Page', 'What', 'Scorer (upright box)', 'By ink', 'Ink pixels / hidden on copy']), row(['---', '---', '---', '---', '---', '---']),
  ...turnedJudged.map((x) => row([x.file, x.page, x.what, x.before, x.after, `${x.ink.ink} / ${x.ink.after - x.ink.before}`])), '',
  `## Must-not values the scorer called wrongly covered, judged by ink (${inkJudged.length} kept by ink; non-ID ${inkJudged.filter((x) => !idFilesAll.has(x.file)).length})`, '',
  'The scorer calls a must-not wrongly covered when a cover box touches its key place, even by a few pixels. Each one is measured on its ink on the delivered page (CoverShare, as for turned covers): kept only when none of its ink is newly hidden; no picture or no ink keeps it wrongly covered (design chat 15 Dec 00:17 (2)). The scorer\'s count stays in the block beside it.', '',
  row(['File', 'Page', 'What', 'Scorer', 'By ink', 'Ink pixels / hidden on copy']), row(['---', '---', '---', '---', '---', '---']),
  ...inkJudged.map((x) => row([x.file, x.page, x.what, x.before, x.after, `${x.ink.ink} / ${x.ink.after - x.ink.before}`])), '',
  `## Non-ID Review items, before review (${w.review.length} items in ${w.nonIdReviewContracts} contracts)`, '',
  row(['Contract', 'File', 'Page', 'Kind', 'Reason (detector · code)', 'True review (page not readable)', 'Trace']), row(['---', '---', '---', '---', '---', '---', '---']),
  ...w.review.map((x) => row([x.contract, x.file, x.page, x.kind, x.reason, x.trueReview ? 'yes' : x.trueReview === false ? 'no' : '-', x.file === '-' ? '-' : traceOf(x.file, x.page)])), '',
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
