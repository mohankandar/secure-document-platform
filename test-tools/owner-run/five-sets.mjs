// B, 15 Dec 2026 (design chat 10:16, check-1 simplification §4): the five-set comparison. Reads work10-report files
// (queue/docs/work10/<round>.md) and puts each set's old and new numbers side by side: missed, wrongly covered,
// contracts to a person, ID pages, doubtful visible. Counts only, never values.
//
//   node test-tools/owner-run/five-sets.mjs --old <report.md> ... --new <report.md> ...
//
// A set may have several reports on one side (two runs): each run is shown. The verdict per set follows the pass
// mark: no more missed, no more wrongly covered, no more contracts to a person than the old side's best run.
import { readFileSync } from 'node:fs';
import { basename } from 'node:path';
import { pathToFileURL } from 'node:url';

export const MEASURES = [
  ['missed', 'Non-ID leaks as proposed'],
  ['wrongly covered', 'Non-ID wrong covers as proposed'],
  ['contracts to a person', 'Contracts in system review for a non-ID reason'],
  ['ID pages', 'ID pages to review'],
  ['doubtful visible', 'Non-ID doubtful values left visible'],
];

/** One report's set, round, commit and measures, from its markdown. */
export function parseReport(text, name = '') {
  const head = text.split(/\r?\n/, 1)[0];
  const m = head.match(/round (\S+?)(?:-ts1w\S*)? · set (\S+) · commit `([0-9a-f]+)`/);
  if (!m) throw new Error(`not a work10 report: ${name}`);
  const values = {};
  for (const [key, row] of MEASURES) {
    const line = text.split(/\r?\n/).find((l) => l.startsWith(`| ${row}`));
    const n = line ? Number(line.split('|')[2].trim()) : NaN;
    if (!Number.isFinite(n)) throw new Error(`${name}: no "${row}" row`);
    values[key] = n;
  }
  return { round: m[1], set: m[2], commit: m[3], values, name };
}

/** The pass mark of §4 for one set: the new side's worst run against the old side's best, on the three counted measures. */
export function verdict(oldRuns, newRuns) {
  if (!oldRuns.length || !newRuns.length) return 'no comparison';
  const worse = [];
  for (const key of ['missed', 'wrongly covered', 'contracts to a person']) {
    const best = Math.min(...oldRuns.map((r) => r.values[key]));
    const worst = Math.max(...newRuns.map((r) => r.values[key]));
    if (worst > best) worse.push(`${key} ${best} → ${worst}`);
  }
  return worse.length ? `WORSE: ${worse.join('; ')}` : 'not worse';
}

export function table(oldReports, newReports) {
  const sets = [...new Set([...oldReports, ...newReports].map((r) => r.set))].sort();
  const lines = [`| Set | Side | Round | Commit | ${MEASURES.map(([k]) => k).join(' | ')} |`,
    `|---|---|---|---|${MEASURES.map(() => '---').join('|')}|`];
  const verdicts = [];
  for (const set of sets) {
    const o = oldReports.filter((r) => r.set === set);
    const n = newReports.filter((r) => r.set === set);
    for (const [side, runs] of [['old', o], ['new', n]]) {
      for (const r of runs) lines.push(`| ${set} | ${side} | ${r.round} | \`${r.commit}\` | ${MEASURES.map(([k]) => r.values[k]).join(' | ')} |`);
    }
    verdicts.push(`- ${set}: ${verdict(o, n)}`);
  }
  return [...lines, '', ...verdicts].join('\n');
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const args = process.argv.slice(2);
  const side = { old: [], new: [] };
  let at = null;
  for (const a of args) {
    if (a === '--old' || a === '--new') at = a.slice(2);
    else if (at) side[at].push(parseReport(readFileSync(a, 'utf8'), basename(a)));
    else { console.error('usage: five-sets.mjs --old <report.md> ... --new <report.md> ...'); process.exit(1); }
  }
  console.log(table(side.old, side.new));
}
