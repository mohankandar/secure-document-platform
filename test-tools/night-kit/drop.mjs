#!/usr/bin/env node
// Task 0299: drips a made-up set's cases into the watched folder, as a night's migration export would.
//   node test-tools/night-kit/drop.mjs --set <set folder> --watched <watched folder> --night <name>
//        [--trigger lexavault|xml|customer-json] [--wave 50] [--every 120] [--limit N] [--folder-key installed]
// Each case: its PDFs are copied in place first, then its trigger file is moved in last (written beside the watched
// folder and renamed in, so it appears whole). Writes <watched>/../drops-<night>.json: the "documents in" list
// that reconcile.mjs checks. Never a timeshare part (ts1w, ts1h). File names and counts only, never a value.
import { copyFileSync, existsSync, mkdirSync, readdirSync, renameSync, statSync, writeFileSync } from 'node:fs';
import { basename, dirname, join, resolve } from 'node:path';
import { dropReference } from './buckets.mjs';

export const TRIGGERS = { lexavault: 'manifest.json', xml: 'manifest.xml', 'customer-json': 'manifest-customer.json' };

export function parseArgs(argv) {
  const a = { trigger: 'lexavault', wave: '50', every: '120', 'folder-key': 'installed' };
  for (let i = 0; i < argv.length; i += 2) {
    if (!argv[i].startsWith('--') || argv[i + 1] === undefined) throw new Error(`bad argument: ${argv[i]}`);
    a[argv[i].slice(2)] = argv[i + 1];
  }
  for (const k of ['set', 'watched', 'night']) if (!a[k]) throw new Error(`--${k} is required`);
  if (/ts1[wh]/i.test(basename(resolve(a.set)))) throw new Error('refused: the timeshare parts are never used by the night kit');
  if (!TRIGGERS[a.trigger]) throw new Error(`--trigger must be one of ${Object.keys(TRIGGERS).join(', ')}`);
  if (!/^[A-Za-z0-9-]{1,40}$/.test(a.night)) throw new Error('--night: letters, digits and dashes only');
  for (const k of ['wave', 'every']) if (!/^\d+$/.test(a[k]) || (k === 'wave' && Number(a[k]) < 1)) throw new Error(`--${k} must be a whole number`);
  return a;
}

/** The cases in order, cut into waves. A drop's folder name carries the night, so a database used again sees new drops. */
export function planWaves(caseFolders, wave, limit, night) {
  const cases = [...caseFolders].sort().slice(0, limit ?? undefined).map((c) => ({ case: c, drop: `${c}~${night}` }));
  const waves = [];
  for (let i = 0; i < cases.length; i += wave) waves.push(cases.slice(i, i + wave));
  return waves;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

export async function dropCase(setFolder, watched, staging, c, triggerName, folderKey) {
  const from = join(setFolder, c.case);
  const files = readdirSync(from).filter((f) => f.toLowerCase().endsWith('.pdf')).sort();
  if (!existsSync(join(from, triggerName))) throw new Error(`${c.case} has no ${triggerName}`);
  const to = join(watched, c.drop);
  if (existsSync(to)) throw new Error(`${c.drop} is already in the watched folder`);
  mkdirSync(to);
  for (const f of files) copyFileSync(join(from, f), join(to, f));
  // The trigger file last, and whole: copied beside the watched folder, then renamed in (same disk).
  const staged = join(staging, `${c.drop}-${triggerName}`);
  copyFileSync(join(from, triggerName), staged);
  renameSync(staged, join(to, triggerName));
  return { case: c.case, drop: c.drop, reference: await dropReference(c.drop, folderKey), files,
    bytes: files.reduce((s, f) => s + statSync(join(from, f)).size, 0), droppedAt: new Date().toISOString() };
}

async function main() {
  const a = parseArgs(process.argv.slice(2));
  const setFolder = resolve(a.set);
  const watched = resolve(a.watched);
  if (!existsSync(watched)) throw new Error(`no watched folder at ${watched}`);
  const staging = join(dirname(watched), `staging-${a.night}`);
  mkdirSync(staging, { recursive: true });
  const folders = readdirSync(setFolder).filter((d) => statSync(join(setFolder, d)).isDirectory());
  const waves = planWaves(folders, Number(a.wave), a.limit ? Number(a.limit) : null, a.night);
  const out = join(dirname(watched), `drops-${a.night}.json`);
  const record = { night: a.night, set: basename(setFolder), trigger: a.trigger, folderKey: a['folder-key'], started: new Date().toISOString(), drops: [] };
  for (const [i, wave] of waves.entries()) {
    for (const c of wave) record.drops.push(await dropCase(setFolder, watched, staging, c, TRIGGERS[a.trigger], a['folder-key']));
    writeFileSync(out, JSON.stringify(record, null, 2));
    const documents = record.drops.reduce((s, d) => s + d.files.length, 0);
    console.log(`wave ${i + 1} of ${waves.length}: ${record.drops.length} cases, ${documents} documents dropped`);
    if (i < waves.length - 1) await sleep(Number(a.every) * 1000);
  }
  record.ended = new Date().toISOString();
  writeFileSync(out, JSON.stringify(record, null, 2));
  console.log(`drops written to ${out}`);
}

if (process.argv[1]?.endsWith('drop.mjs')) main().catch((e) => { console.error(`STOPPED: ${e.message}`); process.exitCode = 1; });
