/**
 * The quick check (owner 5 Dec 00:14, design chat 00:16): from round 9 on, each fix is checked on a fixed set of 60
 * cases, v6d (30) and then v6 (30). The set does not grow. The full benchmark runs only overnight, once a day.
 *
 *   node test-tools/owner-run/owner-run.mjs --quick [--backend <folder>] [other round options]
 *
 * This runs owner-run's normal round once per set, one after the other, with the same options. It then writes one
 * summary over both sets with benchmark-summary.mjs, measured against the round targets, and prints how long each set
 * took. Last, A's 14 leak traps (design chat 5 Dec 00:36): test-tools/leak-traps/run-leak-traps.mjs, with the AI settings
 * of this checkout (lexavault-ai.properties); its result line is added to the summary. A leak or a failed replay there
 * fails the quick check.
 */
import { spawn, spawnSync } from 'node:child_process';
import { appendFileSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const QUICK_SETS = ['v6d', 'v6'];

/** Options that do not belong to one plain round, so they are refused with --quick (fail closed). */
const NOT_WITH_QUICK = ['--after', '--review', '--stop', '--only', '--set', '--rewrite'];

/** The option that --quick cannot be used with, or null. */
export function refusedWithQuick(args) {
  return NOT_WITH_QUICK.find((o) => args.includes(o)) ?? null;
}

/** One set's round options: the same as the quick check's, without --quick, with --set. */
export function setArgs(args, set) {
  return [...args.filter((a) => a !== '--quick'), '--set', set];
}

/** The run folder that owner-run names at a round's start, or null. */
export function runFolderOf(output) {
  const m = /Run folder: (.+?)\s*$/m.exec(output);
  return m ? m[1] : null;
}

/** The trap runner's result line ("LEAK_TRAPS held=14 of 14 kept=0 failed=0"), or null. */
export function trapsLineOf(output) {
  const m = /^LEAK_TRAPS .*$/m.exec(output);
  return m ? m[0].trim() : null;
}

/** The trap runner's exit code in words (A, 5 Dec 00:52: 0 all held, 1 a leak, 2 a failed replay). */
export function trapsVerdict(code) {
  return code === 0 ? 'all held' : code === 1 ? 'A LEAK' : code === 2 ? 'a replay failed' : `ended with code ${code}`;
}

/** The report's path from benchmark-summary's "Benchmark report: <path>" line, or null. */
export function reportPathOf(output) {
  const m = /Benchmark report: (.+?)\s*$/m.exec(output);
  return m ? m[1] : null;
}

/** "m min s s" for a number of milliseconds. */
export function minutes(ms) {
  const s = Math.round(ms / 1000);
  return `${Math.floor(s / 60)} min ${s % 60} s`;
}

function runSet(script, args) {
  return new Promise((done) => {
    let output = '';
    const child = spawn(process.execPath, [script, ...args], { stdio: ['inherit', 'pipe', 'inherit'] });
    child.stdout.on('data', (chunk) => {
      output += chunk;
      process.stdout.write(chunk);
    });
    child.on('close', (code) => done({ code, output }));
  });
}

/** Runs the quick check; returns the process exit code. */
export async function quickCheck(args) {
  const refused = refusedWithQuick(args);
  if (refused) {
    console.error(`STOPPED: --quick runs a plain round of each of its sets (${QUICK_SETS.join(', ')}); it cannot be used with ${refused}`);
    return 1;
  }
  const here = dirname(fileURLToPath(import.meta.url));
  const root = resolve(here, '..', '..');
  const runner = join(root, 'test-tools', 'leak-traps', 'run-leak-traps.mjs');
  if (!existsSync(runner)) {
    console.error(`STOPPED: no trap runner at ${runner}; the quick check is v6d + v6 + the 14 leak traps`);
    return 1;
  }
  const started = Date.now();
  const done = [];
  for (const set of QUICK_SETS) {
    console.log(`Quick check: set ${set} (${done.length + 1} of ${QUICK_SETS.length})`);
    const at = Date.now();
    const { code, output } = await runSet(join(here, 'owner-run.mjs'), setArgs(args, set));
    const run = runFolderOf(output);
    if (code !== 0 || !run) {
      console.error(`STOPPED: the ${set} round ended with code ${code}${run ? '' : ' and named no run folder'}; no summary`);
      return 1;
    }
    done.push({ set, run, ms: Date.now() - at });
  }
  console.log(`Quick check: the 14 leak traps (${QUICK_SETS.length + 1} of ${QUICK_SETS.length + 1})`);
  const trapsAt = Date.now();
  const traps = await runSet(runner, ['--ai-settings', join(root, 'lexavault-ai.properties'),
    '--run', `quick-${new Date().toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15)}`]);
  const trapsMs = Date.now() - trapsAt;
  const trapsLine = trapsLineOf(traps.output) ?? 'no LEAK_TRAPS line';
  const summary = spawnSync(process.execPath, [join(here, 'benchmark-summary.mjs'), '--title', 'Quick check (v6d + v6)',
    ...done.map((d) => d.run)], { encoding: 'utf8' });
  process.stdout.write(summary.stdout ?? '');
  process.stderr.write(summary.stderr ?? '');
  const report = reportPathOf(summary.stdout ?? '');
  const trapsMarkdown = `
## Leak traps

${trapsVerdict(traps.code)}: \`${trapsLine}\` (${minutes(trapsMs)})
`;
  if (report && existsSync(report)) appendFileSync(report, trapsMarkdown);
  console.log('');
  console.log(`Leak traps: ${trapsVerdict(traps.code)}: ${trapsLine}`);
  console.log('Quick check time:');
  for (const d of done) console.log(`  ${d.set}: ${minutes(d.ms)} (${d.run})`);
  console.log(`  leak traps: ${minutes(trapsMs)}`);
  console.log(`  total: ${minutes(Date.now() - started)}`);
  return summary.status === 0 && report && traps.code === 0 ? 0 : 1;
}
