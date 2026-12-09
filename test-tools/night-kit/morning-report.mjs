#!/usr/bin/env node
// Task 0299: the morning report an operator reads after a migration night. One Markdown page.
//   node test-tools/night-kit/morning-report.mjs --reconciled <reconcile --json file> --drops <drops json>
//        [--log <app log>] [--hardware <hw-sample jsonl>] [--out report.md]
// Counts, codes, times and the hardware seen only, never a value.
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { DELIVERED, IN_REVIEW, STOPPED, REFUSED, CLOSED, WORKING, UNACCOUNTED } from './buckets.mjs';

const here = dirname(fileURLToPath(import.meta.url));
export const GUIDE = join(here, '..', '..', 'frontend', 'securedoc-ui', 'src', 'studio', 'lvErrorCodes.generated.ts');

/** The product's own code list (generated from docs/api/error-codes.md): title, who acts, what to do. */
export function readGuide(text) {
  const guide = new Map();
  const field = (body, name) => new RegExp(`${name}: '((?:[^'\\\\]|\\\\.)*)'`).exec(body)?.[1]?.replace(/\\'/g, "'") ?? null;
  for (const m of text.matchAll(/'(LV-[A-Z]+-\d+)': \{([^\n]*)\}/g)) {
    guide.set(m[1], { title: field(m[2], 'title'), whoActs: field(m[2], 'whoActs'), whatToDo: field(m[2], 'whatToDo') });
  }
  return guide;
}

/** Work time per stage, summed over the CASE_FINISHED lines of the app log. */
export function stageTimes(logText) {
  const work = {};
  let cases = 0; let notHere = 0;
  for (const line of logText.split('\n')) {
    const m = /CASE_FINISHED case=\S+ outcome=\S+ documents=\d+ pages=\d+ time=(\S+)/.exec(line);
    if (!m) continue;
    cases++;
    if (m[1] === 'not-on-this-server') { notHere++; continue; }
    for (const s of m[1].matchAll(/([A-Z_]+):wait=(\d+)ms\/work=(\d+)ms/g)) work[s[1]] = (work[s[1]] ?? 0) + Number(s[3]);
  }
  return { cases, notHere, work };
}

/** What the AI server ran on during the night, from hw-sample.mjs lines. */
export function hardware(lines) {
  const samples = lines.filter(Boolean).map((l) => JSON.parse(l));
  if (!samples.length) return 'not sampled';
  const gpuBusy = samples.filter((s) => (s.gpuUtil ?? 0) > 0);
  const inVram = samples.filter((s) => (s.modelsInVram ?? 0) > 0);
  const most = Math.max(...samples.map((s) => s.gpuUtil ?? 0));
  if (inVram.length === 0) return `CPU (no model in GPU memory in any of ${samples.length} samples)`;
  return `GPU (models in GPU memory in ${inVram.length} of ${samples.length} samples; GPU busy in ${gpuBusy.length}, at most ${most} %)`;
}

const minutes = (ms) => (ms == null || Number.isNaN(ms) ? '?' : `${Math.round(ms / 60000)} min`);

export function render({ r, drops, stages, hw, guide }) {
  const t = r.totals;
  const first = drops.drops[0]?.droppedAt ? Date.parse(drops.drops[0].droppedAt) : null;
  const last = r.timing?.lastJobDone ? Date.parse(r.timing.lastJobDone.replace(' ', 'T').replace(/([+-]\d\d)$/, '$1:00')) : null;
  const span = first != null && last != null ? last - first : null;
  const per100 = (n) => (span != null && n > 0 ? minutes((span / n) * 100) : '?');
  const out = [];
  out.push(`# Night report: ${drops.night}`, '');
  out.push(r.ok ? '**Every document is accounted for, and nothing was taken in twice.**'
    : `**NOT RECONCILED: ${t[UNACCOUNTED]} documents unaccounted, ${r.doubles.length} doubles. Do not start the next night before this is explained.**`, '');
  out.push('| | Documents |', '|---|---|');
  out.push(`| Dropped (${r.cases} cases) | ${r.documentsIn} |`);
  for (const [b, label] of [[DELIVERED, 'Delivered'], [IN_REVIEW, 'Waiting in Review'], [STOPPED, 'Stopped'], [REFUSED, 'Refused at intake'],
    [CLOSED, 'Closed by a person'], [WORKING, 'Still working'], [UNACCOUNTED, '**Unaccounted (must be 0)**']]) out.push(`| ${label} | ${t[b]} |`);
  out.push(`| **Taken in twice (must be 0)** | ${r.doubles.length} |`, '');
  if (r.byIntake) {
    // Task 0307 (R12): live and migration counted separately; migration documents are never routed again under a live rule.
    const keys = ['LIVE', 'MIGRATION', 'NO_CASE'].filter((k) => r.byIntake[k]);
    const names = { LIVE: 'Live', MIGRATION: 'Migration', NO_CASE: 'No case made' };
    out.push('## Live and migration', '', `| | ${keys.map((k) => names[k]).join(' | ')} |`, `|---|${keys.map(() => '---|').join('')}`);
    for (const [b, label] of [[DELIVERED, 'Delivered'], [IN_REVIEW, 'Waiting in Review'], [STOPPED, 'Stopped'], [REFUSED, 'Refused at intake'],
      [CLOSED, 'Closed by a person'], [WORKING, 'Still working'], [UNACCOUNTED, 'Unaccounted']]) out.push(`| ${label} | ${keys.map((k) => r.byIntake[k][b]).join(' | ')} |`);
    out.push('', `Routing skipped: migration, for ${r.routingSkipped ?? 0} case${r.routingSkipped === 1 ? '' : 's'} (live-only rules left out; the main export is unchanged).`, '');
  }
  const problems = r.byCode;
  if (problems.length) {
    out.push('## Stopped, refused and open, by reason', '', '| Reason | Cases | Documents | Who acts | What to do |', '|---|---|---|---|---|');
    for (const c of problems) {
      const g = guide.get(c.code);
      out.push(`| ${c.bucket}: ${c.code}${g?.title ? ` ${g.title}` : ''} | ${c.cases} | ${c.documents} | ${g?.whoActs ?? ''} | ${g?.whatToDo ?? ''} |`);
    }
    out.push('');
  }
  const busy = r.byCode.find((c) => c.code === 'LV-PRC-012');
  if (busy) {
    out.push(`**${busy.cases} cases stopped because the text reader was too busy (LV-PRC-012).** IT Admin: Support, "Retry ${busy.cases} cases stopped as too busy since ${drops.started ?? 'the night\'s start'}" retries each once.`, '');
  }
  if (r.doubles.length) out.push('## Taken in twice', '', ...r.doubles.map((d) => `- ${d.case}: ${d.what}`), '');
  out.push('## Time', '');
  out.push(`- First drop to last stage job done: ${minutes(span)}.`);
  out.push(`- Per 100 documents: ${per100(r.documentsIn)}; per 100 pages: ${per100(r.timing?.pages ?? 0)} (${r.timing?.pages ?? '?'} pages).`);
  if (stages?.cases) {
    const order = Object.entries(stages.work).sort((a, b) => b[1] - a[1]);
    out.push(`- Work time by stage (${stages.cases - stages.notHere} of ${stages.cases} finished cases timed on this server): ${order.map(([s, ms]) => `${s} ${minutes(ms)}`).join(', ') || 'none'}.`);
  }
  out.push(`- AI ran on: ${hw}.`, '');
  return out.join('\n');
}

if (process.argv[1]?.endsWith('morning-report.mjs')) {
  const a = {};
  const argv = process.argv.slice(2);
  for (let i = 0; i < argv.length; i += 2) a[argv[i].replace(/^--/, '')] = argv[i + 1];
  if (!a.reconciled || !a.drops) { console.error('STOPPED: --reconciled and --drops are required'); process.exit(1); }
  const text = render({
    r: JSON.parse(readFileSync(a.reconciled, 'utf8')),
    drops: JSON.parse(readFileSync(a.drops, 'utf8')),
    stages: a.log && existsSync(a.log) ? stageTimes(readFileSync(a.log, 'utf8')) : null,
    hw: a.hardware && existsSync(a.hardware) ? hardware(readFileSync(a.hardware, 'utf8').split('\n')) : 'not sampled',
    guide: readGuide(readFileSync(GUIDE, 'utf8')),
  });
  if (a.out) writeFileSync(a.out, text); else console.log(text);
}
