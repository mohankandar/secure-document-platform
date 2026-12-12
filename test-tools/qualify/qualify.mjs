#!/usr/bin/env node
// Task 0331 (design chat 10 Dec 09:50, OK 11 Dec 20:22): one qualification command. Every plug-in candidate (a reader,
// a vision or text AI, a labeller, a check) runs the same steps on one code version and one setting, and gets one sheet:
//   1. the never-again library: the 14 + 15 leak traps and every fixed case since   run-leak-traps.mjs per list
//   2. the working sets v6d, v6, v6e, ts1w, fs1w in one round, fresh db   owner-run.mjs --sets ...
//   3. only with --final "<queue stamp>": the held-back sets, each alone   owner-run.mjs --set ... --held-back
// PASS needs every trap held and 0 leaks and 0 must-not values wrongly covered in every set (R1, R2). System review per
// 1,000 contracts, found but asked and seconds a page are stated (R3, R16). Counts only: no value reaches the sheet.
//
//   node test-tools/qualify/qualify.mjs --candidate <name> [--switch securedoc.x=value ...] [--machine <label>]
//        [--ai-settings <file>] [--final "<queue line stamp>"] [--only traps|rounds] [--final-check-vision on|off]
//
// The candidate's switches go to the app and the trap replays as environment variables (envOf). The traps need Maven and
// platform-core's packages, so they run where those are (the laptop; 0306). The sheet: test-tools/qualify/results/.
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { envOf, parseSetGroups, planSteps, setLine, sheetMarkdown, trapLine, verdict } from './qualify-sheet.mjs';
import { loadCases, trapLists } from '../never-again/never-again.mjs';
import { resultBlock } from '../owner-run/result-block.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, '..', '..');
const args = process.argv.slice(2);
const opt = (n, d = null) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : d; };
const all = (n) => args.flatMap((a, i) => (a === n ? [args[i + 1]] : []));

let steps;
const switches = {};
try {
  for (const s of all('--switch')) {
    const eq = s?.indexOf('=') ?? -1;
    if (eq < 1) throw new Error(`STOPPED: --switch ${s}: key=value`);
    envOf(s.slice(0, eq));
    switches[s.slice(0, eq)] = s.slice(eq + 1);
  }
  steps = planSteps({ candidate: opt('--candidate'), switches, final: args.includes('--final'), finalNamed: opt('--final') });
} catch (e) { console.error(e.message); process.exit(2); }

const candidate = opt('--candidate');
const only = opt('--only');
const env = { ...process.env, ...Object.fromEntries(Object.entries(switches).map(([k, v]) => [envOf(k), v])) };
const aiSettings = opt('--ai-settings');
const node = (script, scriptArgs, extraEnv = {}) => {
  console.log(`\n> node ${script} ${scriptArgs.join(' ')}`);
  const r = spawnSync(process.execPath, [join(repo, script), ...scriptArgs], { cwd: repo, env: { ...env, ...extraEnv },
    encoding: 'utf8', stdio: ['ignore', 'pipe', 'inherit'], maxBuffer: 256 * 1024 * 1024 });
  process.stdout.write(r.stdout ?? '');
  return r;
};
/** owner-run --group-sets: the sets in groups that can share one round; stops when owner-run cannot say. */
const setGroups = (sets) => {
  const r = spawnSync(process.execPath, [join(repo, 'test-tools/owner-run/owner-run.mjs'), '--sets', sets.join(','), '--group-sets'],
    { cwd: repo, env, encoding: 'utf8' });
  const groups = parseSetGroups(r.stdout, sets);
  console.log(`\nSet groups: ${groups.map((g) => g.join(' + ')).join(' | ')}`);
  return groups;
};
const readJson = (f) => (existsSync(f) ? JSON.parse(readFileSync(f, 'utf8')) : null);
const commit = spawnSync('git', ['rev-parse', '--short', 'HEAD'], { cwd: repo, encoding: 'utf8' }).stdout.trim();

const finalCheckVision = opt('--final-check-vision', 'on');
if (!['on', 'off'].includes(finalCheckVision)) { console.error('STOPPED: --final-check-vision on|off'); process.exit(2); }
const sheet = { candidate, commit, machine: opt('--machine', 'laptop'), switches, finalCheckVision, traps: [], sets: [], blocks: [], missing: [] };
for (const step of steps) {
  if (step.kind === 'library' && only !== 'rounds') {
    const lists = trapLists(loadCases(join(repo, 'test-tools', 'never-again', 'cases')));
    const listDir = join(here, 'results', 'lists');
    mkdirSync(listDir, { recursive: true });
    lists.forEach(({ reading, list }, i) => {
      const id = `${step.id} ${reading}${lists.filter((l) => l.reading === reading).length > 1 ? ` ${i + 1}` : ''}`;
      const run = `${step.run}-${i + 1}`;
      const file = join(listDir, `${run}.json`);
      writeFileSync(file, JSON.stringify(list, null, 2));
      node('test-tools/leak-traps/run-leak-traps.mjs', ['--run', run, '--traps', file, ...(aiSettings ? ['--ai-settings', aiSettings] : [])],
        reading === 'python' ? { REPLAY_READING: 'python' } : {});
      const summary = readJson(join(repo, '.run', 'debug', `leak-traps-${run}`, 'summary.json'));
      if (summary) sheet.traps.push(trapLine(id, summary)); else sheet.missing.push(id);
    });
  }
  if (step.kind === 'round' && only !== 'traps') {
    // Held-back sets run alone (0289); the working sets together in one round.
    // The working sets in kind-groups (design chat 12 Dec 15:36): owner-run says which sets can share one round.
    const rounds = step.id === 'held-back' ? step.sets.map((s) => [s]) : setGroups(step.sets);
    for (const sets of rounds) {
      const a = [...(sets.length > 1 ? ['--sets', sets.join(',')] : ['--set', sets[0]]), '--reading', 'python', '--fresh-db',
        ...(step.id === 'held-back' ? ['--held-back'] : []), '--final-check-vision', finalCheckVision];
      const r = node('test-tools/owner-run/owner-run.mjs', a);
      const run = /Run folder: (.+)$/m.exec(r.stdout ?? '')?.[1]?.trim();
      for (const s of sets) {
        const score = run && (readJson(join(run, 'sets', s, 'score-before-review.json')) ?? (sets.length === 1 ? readJson(join(run, 'score-before-review.json')) : null));
        if (score) sheet.sets.push(setLine(s, score)); else sheet.missing.push(s);
        // The owner's standard result block (12 Dec 11:35), from the same round's two cards.
        const proposed = run && (readJson(join(run, 'sets', s, 'score-as-proposed.json')) ?? (sets.length === 1 ? readJson(join(run, 'score-as-proposed.json')) : null));
        if (score?.drops) sheet.blocks.push(resultBlock({ ...score, set: s }, proposed, finalCheckVision));
      }
    }
  }
}

const v = verdict(sheet);
const out = join(here, 'results');
mkdirSync(out, { recursive: true });
const stamp = new Date().toISOString().replace(/[-:]/g, '').slice(0, 13);
const file = join(out, `${stamp}-${candidate}.md`);
writeFileSync(file, sheetMarkdown(sheet).join('\n') + '\n');
writeFileSync(file.replace(/\.md$/, '.json'), JSON.stringify({ ...sheet, verdict: v }, null, 2));
console.log(`\nQUALIFY ${candidate} ${v.pass ? 'PASS' : 'FAIL'}${v.why.length ? ': ' + v.why.join('; ') : ''}\nSheet: ${file}`);
process.exit(v.pass ? 0 : 1);
