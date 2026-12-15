/**
 * The morning summary (BACKLOG B 4, owner 13 Dec 16:07): the overnight run's standard result block and what changed
 * against the last comparable night (same set, same number of cases, same manager vision), for the 7:30 brief.
 * Reads only the run folders' score files (score-before-review.json, score-as-proposed.json). Cases, files, pages,
 * kinds and counts only, never a value.
 *
 *   node morning-summary.mjs [--set ts1w] [--run <run folder>] [--last <run folder>] [--out <file>]
 *
 * Without --run: the newest run folder of the set under %TEMP%\lexavault-0106 with both score files. Without --last:
 * the newest earlier one with the same set, case count and manager vision. Without --out:
 * C:\dev\lexavault\overnight\morning-<date of the run>.md.
 */
import { existsSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { resultBlock, resultBlockLines } from './result-block.mjs';

const STATUS = { COMPLETED: 'exported', PENDING_REVIEW: 'Review', IN_REVIEW: 'Review', PENDING_FINAL_APPROVAL: 'Review', APPROVED: 'Review', FAILED: 'stopped' };
const statusOf = (d) => (d.stuck ? 'stopped' : STATUS[d.status] ?? d.status ?? 'not taken');

/** One night: its block and its case-level facts (no values). */
export function nightOf(before, proposed) {
  const fcv = before.finalCheckVision === 'off' ? 'off' : 'on';
  const leaks = [];
  const wrong = [];
  for (const [label, card] of [['before review', before], ['as proposed', proposed]]) {
    if (!card) continue;
    for (const f of card.files ?? []) {
      for (const l of f.leaks ?? []) leaks.push({ pass: label, drop: f.drop, file: f.file, page: l.page, kind: l.kind });
      for (const m of f.v6?.mustNot ?? []) if (m.state === 'wrongly covered') wrong.push({ pass: label, drop: f.drop, file: f.file, page: m.page ?? null, what: m.what });
    }
  }
  return {
    round: before.round ?? '?', set: before.set ?? '?', commit: before.commit ?? null, finalCheckVision: fcv,
    block: resultBlock(before, proposed, fcv),
    cases: new Map((before.drops ?? []).map((d) => [d.name, statusOf(d)])),
    leaks, wrong,
    roundSeconds: before.timing?.roundSeconds ?? null,
  };
}

const key = (x) => `${x.pass}|${x.drop}|${x.file}|${x.page}|${x.kind ?? x.what}`;
// Made cases carry their round's suffix in some sets; the case number and name are what match across nights.
const caseKey = (name) => String(name).replace(/(-\d+)+$/, '');

/** What moved from last night to tonight: the block's measures, the cases whose outcome changed, leaks and wrong covers new or gone. */
export function changesOf(tonight, last) {
  const measures = [];
  const pairs = [
    ['Leaks before review', 'leaksBefore'], ['Leaks as proposed', 'leaksProposed'],
    ['Wrong covers before review', 'wrongBefore'], ['Wrong covers as proposed', 'wrongProposed'],
    ['Covered before review', 'coveredBefore'], ['Covered as proposed', 'coveredProposed'],
    ['System review', 'systemReview'], ['True review', 'trueReview'], ['Stopped (IT)', 'stopped'],
    ['First check alone: Review', 'firstReview'], ['Manager caught (items)', 'finalItems'], ['Manager alone sent to Review', 'finalOnlyReview'],
  ];
  for (const [name, k] of pairs) {
    const a = last.block[k];
    const b = tonight.block[k];
    if (a == null && b == null) continue;
    measures.push({ name, last: a, tonight: b, change: a != null && b != null ? b - a : null });
  }
  if (tonight.roundSeconds != null || last.roundSeconds != null) {
    measures.push({ name: 'Round time (min)', last: minutes(last.roundSeconds), tonight: minutes(tonight.roundSeconds),
      change: tonight.roundSeconds != null && last.roundSeconds != null ? minutes(tonight.roundSeconds) - minutes(last.roundSeconds) : null });
  }
  const lastCases = new Map([...last.cases].map(([n, s]) => [caseKey(n), s]));
  const moved = [];
  for (const [name, s] of tonight.cases) {
    const was = lastCases.get(caseKey(name));
    if (was !== undefined && was !== s) moved.push({ drop: name, last: was, tonight: s });
  }
  const norm = (list) => new Map(list.map((x) => [key({ ...x, drop: caseKey(x.drop) }), x]));
  const lastLeaks = norm(last.leaks);
  const nowLeaks = norm(tonight.leaks);
  const lastWrong = norm(last.wrong);
  const nowWrong = norm(tonight.wrong);
  return {
    measures, moved,
    newLeaks: [...nowLeaks].filter(([k]) => !lastLeaks.has(k)).map(([, x]) => x),
    goneLeaks: [...lastLeaks].filter(([k]) => !nowLeaks.has(k)).map(([, x]) => x),
    newWrong: [...nowWrong].filter(([k]) => !lastWrong.has(k)).map(([, x]) => x),
    goneWrong: [...lastWrong].filter(([k]) => !nowWrong.has(k)).map(([, x]) => x),
  };
}
const minutes = (s) => (s == null ? null : Math.round(s / 60));
const signed = (n) => (n == null ? '-' : n > 0 ? `+${n}` : String(n));

/** The summary as Markdown. */
export function summaryMarkdown(tonight, last) {
  const out = [`# Morning summary: ${tonight.set}, round ${tonight.round}`, ''];
  out.push(`Manager's vision ${tonight.finalCheckVision === 'off' ? 'OFF (test run)' : 'ON (full read)'}${tonight.commit ? `; commit \`${String(tonight.commit).slice(0, 8)}\`` : ''}.`, '');
  out.push(...resultBlockLines(tonight.block, true));
  if (!last) {
    out.push('No earlier night with the same set, case count and manager vision to compare with.', '');
    return out;
  }
  const c = changesOf(tonight, last);
  out.push(`## Changes against round ${last.round}`, '', '| Measure | Last | Tonight | Change |', '|---|---|---|---|');
  for (const m of c.measures) out.push(`| ${m.name} | ${m.last ?? '-'} | ${m.tonight ?? '-'} | ${signed(m.change)} |`);
  out.push('');
  const list = (title, rows, fmt) => {
    out.push(`**${title}:** ${rows.length ? '' : 'none'}`);
    for (const r of rows) out.push(`- ${fmt(r)}`);
    out.push('');
  };
  list('Cases whose outcome changed', c.moved, (r) => `${r.drop}: ${r.last} -> ${r.tonight}`);
  const place = (r) => `${r.drop} · ${r.file} p${r.page ?? '?'}`;
  list('New leaks', c.newLeaks, (r) => `${place(r)} · ${r.kind} (${r.pass})`);
  list('Leaks gone', c.goneLeaks, (r) => `${place(r)} · ${r.kind} (${r.pass})`);
  list('New wrong covers', c.newWrong, (r) => `${place(r)} · ${r.what} (${r.pass})`);
  list('Wrong covers gone', c.goneWrong, (r) => `${place(r)} · ${r.what} (${r.pass})`);
  return out;
}

/* ---------- finding the runs ---------- */
const readJson = (f) => JSON.parse(readFileSync(f, 'utf8'));

/** Every run folder (and set folder of a several-set round) with both score files: { dir, round, set, cases, fcv }. */
export function runsUnder(root) {
  const found = [];
  const look = (dir) => {
    const b = join(dir, 'score-before-review.json');
    const p = join(dir, 'score-as-proposed.json');
    if (!existsSync(b) || !existsSync(p)) return;
    const s = readJson(b);
    found.push({ dir, round: String(s.round ?? ''), set: s.set, cases: (s.drops ?? []).length, fcv: s.finalCheckVision === 'off' ? 'off' : 'on' });
  };
  if (!existsSync(root)) return found;
  for (const name of readdirSync(root)) {
    const dir = join(root, name);
    look(dir);
    const sets = join(dir, 'sets');
    if (existsSync(sets)) for (const s of readdirSync(sets)) look(join(sets, s));
  }
  return found.sort((a, b) => a.round.localeCompare(b.round));
}

/** Tonight (the newest of the set, or the given folder) and the newest earlier comparable night. */
export function pickRuns(runs, set, runDir = null) {
  const ofSet = runs.filter((r) => r.set === set);
  const tonight = runDir ? runs.find((r) => r.dir === runDir) : ofSet.at(-1);
  if (!tonight) return { tonight: null, last: null };
  const last = ofSet.filter((r) => r.round < tonight.round && r.cases === tonight.cases && r.fcv === tonight.fcv).at(-1) ?? null;
  return { tonight, last };
}

function loadNight(dir) {
  return nightOf(readJson(join(dir, 'score-before-review.json')), readJson(join(dir, 'score-as-proposed.json')));
}

function main(argv) {
  const opt = (name, dflt) => { const i = argv.indexOf(name); return i >= 0 ? argv[i + 1] : dflt; };
  const set = opt('--set', 'ts1w');
  const runs = runsUnder(join(process.env.TEMP ?? tmpdir(), 'lexavault-0106'));
  const runDir = opt('--run', null);
  const picked = pickRuns(runs, set, runDir);
  const tonightDir = runDir ?? picked.tonight?.dir;
  if (!tonightDir) throw new Error(`no run of set ${set} with both score files`);
  const lastDir = opt('--last', null) ?? picked.last?.dir ?? null;
  const tonight = loadNight(tonightDir);
  const last = lastDir ? loadNight(lastDir) : null;
  const lines = summaryMarkdown(tonight, last);
  const day = String(tonight.round).slice(0, 8);
  const file = opt('--out', join('C:\\dev\\lexavault\\overnight', `morning-${day}.md`));
  writeFileSync(file, lines.join('\n') + '\n');
  console.log(lines.join('\n'));
  console.log(`\nMorning summary: ${file}`);
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) main(process.argv.slice(2));
