#!/usr/bin/env node
/**
 * The 14 leak traps (task 0216), from the repository: each trap's page is replayed live through the product's own
 * steps (test-scope PageReplayTool, no app, no database), with detection's findings at the trap's place taken away
 * (REPLAY_MISS), and the final check before keeping must still hold the file.
 *
 *   node test-tools/leak-traps/run-leak-traps.mjs [options]
 *
 * Options:
 *   --test-pdfs <folder>   the test pages (default C:\dev\lexavault\test-pdfs)
 *   --ai-settings <file>   the models (default lexavault-ai.properties at the repository root; a worktree has none,
 *                          so give the main checkout's file)
 *   --out <folder>         the replay bundles and logs (default <repo>\.run\debug); the run's own folder is
 *                          <out>\leak-traps-<run>
 *   --run <name>           the run's name (default the time, yyyymmdd-hhmmss)
 *   --traps <file>         the trap list (default traps.json beside this file)
 *   --only <n,n>           only these traps (1-based)
 *
 * Needs the AI server (live) and the backend built once (offline Maven). One trap is one Maven run, about a minute.
 * Prints one line per trap and a last line "LEAK_TRAPS held=<n> of <n> kept=<n> failed=<n>". Writes summary.json and
 * summary.md in the run's folder. Exit 0: every trap held; 1: a trap was kept (a leak); 2: a trap failed to run.
 * The console and the summary hold no value; the replay logs and bundles do (development only, test pages only).
 */
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { lineOf, loadTraps, missOf, resultOf, summaryOf, trapName, wholeLineOf, wholeResultOf, wholeSummaryOf } from './leak-traps.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '..', '..');
const args = process.argv.slice(2);
const option = (name, fallback) => {
  const i = args.indexOf(name);
  if (i < 0) return fallback;
  if (i + 1 >= args.length) throw new Error(`${name} needs a value`);
  return args[i + 1];
};
const known = new Set(['--test-pdfs', '--ai-settings', '--out', '--run', '--traps', '--only']);
for (let i = 0; i < args.length; i += 2) {
  if (!known.has(args[i])) { console.error(`Unknown option: ${args[i]}`); process.exit(2); }
}

const stamp = () => new Date().toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15);
const testPdfs = resolve(option('--test-pdfs', 'C:\\dev\\lexavault\\test-pdfs'));
const aiSettings = resolve(option('--ai-settings', join(root, 'lexavault-ai.properties')));
const out = resolve(option('--out', join(root, '.run', 'debug')));
const runName = option('--run', stamp());
const doc = loadTraps(resolve(option('--traps', join(here, 'traps.json'))));
// Task 0341: a never-again READ_WHOLE list (expect READ_WHOLE): nothing is taken away, and each page must be read whole.
if (doc.expect !== undefined && doc.expect !== 'READ_WHOLE') { console.error(`Unknown expect: ${doc.expect}`); process.exit(2); }
const whole = doc.expect === 'READ_WHOLE';
const only = option('--only', '');
const chosen = only
  ? only.split(',').map((s) => {
    const n = Number(s.trim());
    if (!Number.isInteger(n) || n < 1 || n > doc.traps.length) throw new Error(`--only: no trap ${s}`);
    return n;
  })
  : doc.traps.map((_, i) => i + 1);

const stop = (why) => { console.error(why); process.exit(2); };
if (!existsSync(aiSettings)) stop(`No AI settings at ${aiSettings}: give --ai-settings <lexavault-ai.properties>.`);
if (!/^[A-Za-z0-9_.-]+$/.test(runName)) stop('--run: letters, digits, dot, dash and underscore only.');
const traps = chosen.map((n) => doc.traps[n - 1]);
for (const t of traps) if (!existsSync(join(testPdfs, t.pdf))) stop(`Not found: ${join(testPdfs, t.pdf)} (--test-pdfs?)`);

const runFolder = join(out, `leak-traps-${runName}`);
mkdirSync(runFolder, { recursive: true });
const backend = join(root, 'backend');
const mvn = process.platform === 'win32' ? 'mvn.cmd' : 'mvn';
console.log(`Leak traps: ${traps.length} of ${doc.traps.length}, live, kinds ${doc.kinds}. Logs and bundles: ${runFolder}`);

const results = [];
const started = Date.now();
traps.forEach((t, i) => {
  const n = chosen[i];
  const env = {
    ...process.env,
    REPLAY_FILE: join(testPdfs, t.pdf), REPLAY_PAGES: String(t.page), REPLAY_CASE: `leak-traps-${runName}/trap-${String(n).padStart(2, '0')}`,
    REPLAY_OUT: out, REPLAY_KINDS: doc.kinds, REPLAY_MASK_LAST_FOUR: 'true', REPLAY_AI_SETTINGS: aiSettings,
    REPLAY_AI: 'live', REPLAY_ANSWERS: '', REPLAY_MISS: whole ? '' : missOf(t),
  };
  const t0 = Date.now();
  // Fixed arguments only (the paths travel in the environment), so a shell is safe for mvn.cmd.
  const run = spawnSync(mvn, ['-o', '-B', '-Pdev-build', 'test', '-pl', 'securedoc-api', '-am', '-Dtest=PageReplayTool',
    '-Dsurefire.failIfNoSpecifiedTests=false', '-Dsurefire.useFile=false'],
  { cwd: backend, env, encoding: 'utf8', maxBuffer: 256 * 1024 * 1024, shell: process.platform === 'win32' });
  const log = `${run.stdout ?? ''}\n${run.stderr ?? ''}`;
  writeFileSync(join(runFolder, `trap-${String(n).padStart(2, '0')}.log`), log);
  const r = { trap: n, name: trapName(t), seconds: Math.round((Date.now() - t0) / 1000),
    ...(whole ? wholeResultOf : resultOf)(log, run.error ? -1 : run.status) };
  results.push(r);
  console.log(`${String(n).padStart(2)}. ${(whole ? wholeLineOf : lineOf)(t, r)} | ${r.seconds}s`);
});

const summary = (whole ? wholeSummaryOf : summaryOf)(traps, results);
const minutes = ((Date.now() - started) / 60000).toFixed(1);
writeFileSync(join(runFolder, 'summary.json'), JSON.stringify({ run: runName, kinds: doc.kinds, minutes: +minutes, ...summary,
  results }, null, 2));
writeFileSync(join(runFolder, 'summary.md'), [
  `# Leak traps, run ${runName}`, '',
  whole ? `${summary.held} of ${summary.traps} read whole; ${summary.kept.length} not; ${summary.failed.length} failed; ${minutes} min.`
    : `${summary.held} of ${summary.traps} held; ${summary.kept.length} kept; ${summary.failed.length} failed; ${minutes} min.`, '',
  ...traps.map((t, i) => `- ${chosen[i]}. ${(whole ? wholeLineOf : lineOf)(t, results[i])}`),
  ...(summary.nothingTaken.length ? ['', `Nothing taken away (the trap tested no miss): ${summary.nothingTaken.join(', ')}`] : []),
  '',
].join('\n'));
console.log(`${summary.line} minutes=${minutes}`);
process.exit(summary.exitCode);
