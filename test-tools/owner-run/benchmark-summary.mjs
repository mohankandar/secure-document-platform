/**
 * Task 0183 (owner 3 Dec 09:50): one report for a benchmark of several sets, per set and in total, against the round-8
 * targets: 0 leaks, 0 over-redaction, at most 1 case in 100 to Review (field-check hold traps not counted). Reads what
 * owner-run saved in each round's run folder (score-before-review.json, score-as-proposed.json); no app, no database.
 *
 *   node test-tools/owner-run/benchmark-summary.mjs [--title "Shared benchmark"] <run folder> <run folder> ...
 *
 * A run folder is the one owner-run names at its start ("Run folder: ..."). Writes results\benchmark-<time>.md beside
 * this tool and prints its path. Files, pages, kinds, detectors and codes only; never a value.
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { benchmarkMarkdown, setFigures } from './review-cost.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const titleAt = args.indexOf('--title');
const title = titleAt >= 0 ? args[titleAt + 1] : 'Benchmark';
const runs = args.filter((a, i) => !a.startsWith('--') && !(titleAt >= 0 && i === titleAt + 1));
if (!runs.length) {
  console.error('STOPPED: name at least one run folder (see the top of benchmark-summary.mjs)');
  process.exit(1);
}
const read = (run, label) => {
  const file = join(resolve(run), `score-${label}.json`);
  return existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : null;
};
const sets = runs.map((run) => {
  const before = read(run, 'before-review');
  if (!before) {
    console.error(`STOPPED: no score-before-review.json in ${run}`);
    process.exit(1);
  }
  const holdTraps = (before.v6?.traps ?? []).filter((t) => t.expected === 'hold').map((t) => t.drop);
  return setFigures(before, read(run, 'as-proposed'), holdTraps);
});
mkdirSync(join(here, 'results'), { recursive: true });
const out = join(here, 'results', `benchmark-${new Date().toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15)}.md`);
writeFileSync(out, benchmarkMarkdown(sets, title));
console.log(`Benchmark report: ${out}`);
