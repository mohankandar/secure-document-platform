/**
 * The quick check (owner 5 Dec 00:14, design chat 00:16): from round 9 on, each fix is checked on a fixed set of 60
 * cases, v6d (30) and then v6 (30). The set does not grow. The full benchmark runs only overnight, once a day.
 *
 *   node test-tools/owner-run/owner-run.mjs --quick [--backend <folder>] [other round options]
 *
 * The speed-ups (owner 5 Dec 08:01):
 *   - 3: one owner-run round of both sets (--sets v6d,v6): one app start, both sets dropped together, each scored
 *     against its own expected file;
 *   - 2: the scorer reads the new way (--scorer-cache, task 0171). --prove-scorer-cache instead scores each pass both
 *     ways and compares them field by field (the first run with it must show every field EQUAL);
 *     --old-scorer reads the old way;
 *   - 1: as proposed reuses a file's before-review score only for the same bytes and the same findings (owner-run);
 *   - 4: A's 14 leak traps (design chat 5 Dec 00:36; test-tools/leak-traps/run-leak-traps.mjs, with the AI settings of
 *     this checkout, lexavault-ai.properties) start when the round's scoring starts.
 * It then writes one summary over both sets with benchmark-summary.mjs, measured against the round targets, adds the
 * traps' result line, and prints the times. A leak or a failed replay in the traps fails the quick check.
 */
import { spawn, spawnSync } from 'node:child_process';
import { appendFileSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const QUICK_SETS = ['v6d', 'v6'];

/** Options that do not belong to one plain round, so they are refused with --quick (fail closed). */
const NOT_WITH_QUICK = ['--after', '--review', '--stop', '--only', '--set', '--sets', '--rewrite'];

/** The option that --quick cannot be used with, or null. */
export function refusedWithQuick(args) {
  if (args.includes('--old-scorer') && (args.includes('--scorer-cache') || args.includes('--prove-scorer-cache'))) return '--old-scorer';
  return NOT_WITH_QUICK.find((o) => args.includes(o)) ?? null;
}

/**
 * The round's options: the quick check's, without --quick, with --sets v6d,v6 (speed-up 3) and the scorer's new way
 * (speed-up 2: --scorer-cache, unless --prove-scorer-cache is asked for, or --old-scorer for the old way).
 */
export function roundArgs(args) {
  const at = args.indexOf('--traps-ai-settings');
  const rest = args.filter((a, i) => a !== '--quick' && a !== '--old-scorer' && (at < 0 || (i !== at && i !== at + 1)));
  const way = args.includes('--old-scorer') || rest.includes('--scorer-cache') || rest.includes('--prove-scorer-cache') ? [] : ['--scorer-cache'];
  return [...rest, '--sets', QUICK_SETS.join(','), ...way];
}

/**
 * Task 0225: the AI settings the 14 leak traps run with: --traps-ai-settings <file> (a candidate model's settings), else
 * this checkout's lexavault-ai.properties, as before.
 */
export function trapsAiSettings(args, root) {
  const at = args.indexOf('--traps-ai-settings');
  return at >= 0 && args[at + 1] ? args[at + 1] : join(root, 'lexavault-ai.properties');
}

/** The run folder that owner-run names at a round's start, or null. */
export function runFolderOf(output) {
  const m = /^Round .*Run folder: (.+?)\s*$/m.exec(output);
  return m ? m[1] : null;
}

/** Each set's run folder in a round of several sets ("Set v6d run folder: <path>"), in the order printed. */
export function setRunFoldersOf(output) {
  return [...output.matchAll(/^Set (\S+) run folder: (.+?)\s*$/gm)].map((m) => ({ set: m[1], run: m[2] }));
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

/** The line owner-run prints when a round's scoring starts (the round's app work is done by then). */
export const SCORING_STARTS = /^Scoring \(/m;

/**
 * Runs a script; echo: its output is shown as it comes (else kept and returned). onOutput sees the output so far.
 * Returns { child, result }, result a promise of { code, output }.
 */
function start(script, args, { echo = true, onOutput } = {}) {
  let output = '';
  const child = spawn(process.execPath, [script, ...args], { stdio: ['ignore', 'pipe', echo ? 'inherit' : 'pipe'] });
  const take = (chunk) => {
    output += chunk;
    if (echo) process.stdout.write(chunk);
    if (onOutput) onOutput(output);
  };
  child.stdout.on('data', take);
  if (!echo) child.stderr.on('data', take);
  const result = new Promise((done) => child.on('close', (code) => done({ code, output })));
  return { child, result };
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
  // Speed-up 4 (owner 5 Dec 08:01): the traps start when the last round's scoring starts. The traps' replays use their
  // own app; only the AI server is shared with the scorer's vision model. Their output is shown after the rounds.
  let traps = null;
  let trapsAt = 0;
  const startTraps = () => {
    if (traps) return;
    console.log(`Quick check: the 14 leak traps start now, alongside the scoring`);
    trapsAt = Date.now();
    traps = start(runner, ['--ai-settings', trapsAiSettings(args, root),
      '--run', `quick-${new Date().toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15)}`], { echo: false });
  };
  console.log(`Quick check: one round of ${QUICK_SETS.join(' + ')}`);
  const round = start(join(here, 'owner-run.mjs'), roundArgs(args),
    { onOutput: (out) => { if (SCORING_STARTS.test(out)) startTraps(); } });
  const { code, output } = await round.result;
  const roundMs = Date.now() - started;
  const done = setRunFoldersOf(output);
  const named = QUICK_SETS.every((set) => done.some((d) => d.set === set));
  if (code !== 0 || !named) {
    console.error(`STOPPED: the round ended with code ${code}${named ? '' : ' and did not name a run folder for each set'}; no summary`);
    if (traps) { traps.child.kill(); await traps.result; }
    return 1;
  }
  // Speed-up 2: the proof's verdict, when asked for. A pass whose two ways differ fails the quick check.
  const proofs = proofLinesOf(output);
  const proofDiffers = proofs.some((l) => /DIFFERENT/.test(l));
  startTraps();
  const trapsRun = await traps.result;
  const trapsMs = Date.now() - trapsAt;
  process.stdout.write(trapsRun.output);
  traps = trapsRun;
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
  const proofMarkdown = proofs.length ? `
## Scorer proof (speed-up 2)

${proofs.map((l) => `- ${l}`).join('\n')}
` : '';
  if (report && existsSync(report)) appendFileSync(report, trapsMarkdown + proofMarkdown);
  console.log('');
  console.log(`Leak traps: ${trapsVerdict(traps.code)}: ${trapsLine}`);
  for (const l of proofs) console.log(l);
  if (proofDiffers) console.log('THE SCORER PROOF FOUND A DIFFERENCE: the new way must not be used (results\\*-scorer-proof.md)');
  console.log('Quick check time:');
  console.log(`  round (${QUICK_SETS.join(' + ')}, one app): ${minutes(roundMs)} (${runFolderOf(output) ?? 'no run folder named'})`);
  console.log(`  leak traps: ${minutes(trapsMs)}, alongside the scoring`);
  console.log(`  total: ${minutes(Date.now() - started)}`);
  return summary.status === 0 && report && traps.code === 0 && !proofDiffers ? 0 : 1;
}

/** owner-run's "Scorer proof (...): EQUAL|DIFFERENT ..." lines, trimmed. */
export function proofLinesOf(output) {
  return [...output.matchAll(/^Scorer proof .*$/gm)].map((m) => m[0].trim());
}
