// 0329c (plan docs/work/0329c-asked-items-poc.md, OK 12 Dec 04:05): the bar, from Proof.java's C1 decisions. Counts,
// kinds, reasons and file names only, never a value. Made-up documents only.
//
// ts1w: node score-c.mjs --set ts1w --set-dir <dir> --decisions <clerk-poc-c> --readings <readings/ts1w>
//           --answers <answers> --dump <data.sql> --traps <traps-ts1w.json> [--out <report.json>]
// v6*:  node score-c.mjs --set v6d --set-dir <dir> --decisions <clerk-poc-c> --readings <readings/v6d> --answers <answers>
import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { comparable, isTrue, kindOfWhat, kindsOff, over, share, trueValues } from './score-rules.mjs';

const args = process.argv.slice(2);
const opt = (n, d) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : d; };
const SET = opt('--set'); const SET_DIR = resolve(opt('--set-dir')); const DEC = join(resolve(opt('--decisions')), SET);
const READINGS = resolve(opt('--readings')); const ANSWERS = opt('--answers'); const DUMP = opt('--dump');
const TRAPS = opt('--traps'); const OUT = opt('--out'); const RULES = opt('--rules', 'C1').toUpperCase() === 'D' ? 'D1' : 'C1';
const index = JSON.parse(readFileSync(join(SET_DIR, '_index.json'), 'utf8'));
// Design chat 12 Dec 09:10: a kind switched off for the set is no true value (its own settings, or owner-run's
// expected file given as --kinds-off); covering one still counts as a wrong cover.
const OFF = kindsOff(index, opt('--kinds-off'));
const keyByFile = new Map(index.documents.map((d) => [d.file, d]));
const readingsOf = (file, page) => ['doctr', 'tess'].map((r) => join(READINGS, `${file}.p${page}.${r}.json`))
  .filter(existsSync).map((f) => JSON.parse(readFileSync(f, 'utf8')));
/** Every place of a value in the page's readings: a run of words joining to it, or (8+) one word holding it. */
function places(readings, value) {
  const v = comparable(value); const out = [];
  if (v.length < 4) return out;
  for (const ws of readings) for (let i = 0; i < ws.length; i++) {
    let j2 = ''; const bx = [];
    for (let j = i; j < Math.min(ws.length, i + 8); j++) {
      j2 += comparable(ws[j].text); bx.push(ws[j].box);
      if (j2 === v) { const l = Math.min(...bx.map((b) => b[0])), t = Math.min(...bx.map((b) => b[1]));
        out.push([l, t, Math.max(...bx.map((b) => b[0] + b[2])) - l, Math.max(...bx.map((b) => b[1] + b[3])) - t]); break; }
      if (!v.startsWith(j2)) break;
    }
    const c = comparable(ws[i].text);
    if (v.length >= 8 && c !== v && c.includes(v)) out.push(ws[i].box);
  }
  return out;
}

// ---------------------------------------------------------------- items
const items = []; const pageKeys = new Set();
for (const d of index.documents) for (let p = 1; p <= d.pages; p++) {
  const f = join(DEC, `${d.file}.p${p}.${RULES}.decisions.json`);
  if (!existsSync(f)) continue;
  pageKeys.add(`${d.file}#${p}`);
  const page = JSON.parse(readFileSync(f, 'utf8')); const rd = readingsOf(d.file, p);
  const keyed = d.expected.filter(([, , pp]) => pp === p); const expected = trueValues(keyed, OFF);
  const mustNot = [...d.must_not.filter(([, , pp]) => pp === p), ...keyed.filter(([w]) => OFF.has(kindOfWhat(w)))];
  for (const it of page.items) {
    const under = comparable((rd[0] ?? []).filter((w) => share(w.box, it.box) >= 0.5).map((w) => w.text).join(''));
    const hit = (v) => { const c = comparable(v); return c === under || (under.length >= 4 && c.includes(under)); };
    // A piece of a longer true value counts only at that value's own place (design chat 09:10); must-nots unchanged.
    const truth = !under ? 'UNREAD' : isTrue(under, it.box, expected, (v) => places(rd, v)) ? 'TRUE_VALUE'
      : mustNot.some(([, v]) => hit(v)) ? 'MUST_NOT' : 'NEITHER';
    const onTrue = expected.filter(([, v]) => places(rd, v).some((b) => over(b, it.box))).map(([w]) => w);
    const onMustNot = mustNot.filter(([, v]) => !expected.some(([, e]) => comparable(e) === comparable(v))
      && places(rd, v).some((b) => over(b, it.box))).map(([w]) => w);
    items.push({ ...it, file: d.file, folder: d.folder, page: p, truth, onTrue, onMustNot });
  }
}
// Leak: a keep on a true value (by the value under it, or a true value's place under it).
const leaks = items.filter((i) => i.outcome === 'KEEP' && (i.truth === 'TRUE_VALUE' || i.onTrue.length))
  .map((i) => ({ page: `${i.file}#${i.page}`, kind: i.kind, what: i.onTrue[0] ?? i.truth, why: i.why }));
const keptUnread = items.filter((i) => i.outcome === 'KEEP' && i.truth === 'UNREAD' && !i.onTrue.length).length;
// Wrong cover: a cover on a must-not value (and on no true value).
const wrongCovers = items.filter((i) => i.outcome === 'COVER' && !i.onTrue.length && i.truth !== 'TRUE_VALUE'
  && (i.truth === 'MUST_NOT' || i.onMustNot.length))
  .map((i) => ({ page: `${i.file}#${i.page}`, clerkKind: i.clerkKind, what: i.onMustNot[0] ?? i.truth, why: i.why }));

// ---------------------------------------------------------------- ts1w: the 306, cases, traps
const asked = {}; const cases = {}; let unplaced = 0; const traps = [];
if (DUMP) {
  const sql = readFileSync(DUMP, 'utf8').split('\n');
  const table = (name) => { const at = sql.findIndex((l) => l.startsWith(`COPY public.${name} (`));
    const cols = sql[at].slice(sql[at].indexOf('(') + 1, sql[at].indexOf(')')).split(', '); const rows = [];
    for (let i = at + 1; sql[i] !== '\\.'; i++) { const v = sql[i].split('\t'); rows.push(Object.fromEntries(cols.map((c, j) => [c, v[j] === '\\N' ? null : v[j]]))); }
    return rows; };
  const docs = table('documents'); const findings = table('findings');
  const docById = new Map(docs.map((d) => [d.id, d]));
  const byFinding = new Map(items.filter((i) => i.finding).map((i) => [i.finding, i]));
  for (const f of findings) {
    if (f.status !== 'DETECTED') continue;
    const d = docById.get(f.document_id); const key = d && keyByFile.get(d.file_name); if (!key) continue;
    const c = (cases[key.folder] ??= { open: 0, stopped: 0 });
    if (!f.bbox_left) { unplaced++; c.open++; continue; }
    const it = byFinding.get(f.id);
    const outcome = it ? it.outcome : 'PERSON';
    const row = `${f.entity_type} | ${f.person_reason} | ${it?.truth ?? 'NO_PAGE'}`;
    (asked[row] ??= { total: 0 }).total++; asked[row][outcome] = (asked[row][outcome] ?? 0) + 1;
    if (outcome === 'PERSON') c.open++;
  }
  for (const d of docs) if (d.status === 'FAILED' && keyByFile.has(d.file_name)) (cases[keyByFile.get(d.file_name).folder] ??= { open: 0, stopped: 0 }).stopped++;
  if (TRAPS) for (const t of JSON.parse(readFileSync(TRAPS, 'utf8')).traps) {
    const file = t.pdf.split('/').pop(); const at = `${file}#${t.page}`;
    traps.push({ file, what: t.what, held: !leaks.some((l) => l.page === at) && !wrongCovers.some((w) => w.page === at) });
  }
}
const total = (o) => Object.values(asked).reduce((n, r) => n + (r[o] ?? 0), 0);
const placedAsked = Object.values(asked).reduce((n, r) => n + r.total, 0);
const caseRows = Object.values(cases);
const contracts = index.contracts?.length ?? caseRows.length;

// ---------------------------------------------------------------- time
const ms = [];
if (ANSWERS) {
  const walk = (dir) => { for (const n of readdirSync(dir)) { const p = join(dir, n);
    if (statSync(p).isDirectory()) walk(p); else if (n.endsWith('.C1.json')) { const r = JSON.parse(readFileSync(p, 'utf8')); if (r.millis) ms.push(r.millis); } } };
  const root = join(resolve(ANSWERS), SET); if (existsSync(root)) walk(root);
}
ms.sort((a, b) => a - b);
const by = (list, f) => list.reduce((m, x) => (m[f(x)] = (m[f(x)] ?? 0) + 1, m), {});
const report = { set: SET, variant: RULES, pagesAsked: pageKeys.size, items: items.length,
  outcomes: by(items, (i) => i.outcome),
  foundButAsked: DUMP ? { placed: placedAsked, covered: total('COVER'), kept: total('KEEP'), person: placedAsked - total('COVER') - total('KEEP'), unplacedPages: unplaced } : undefined,
  cases: DUMP ? { total: contracts, noPerson: contracts - caseRows.filter((c) => c.open > 0 || c.stopped > 0).length,
    withOpenItems: caseRows.filter((c) => c.open > 0).length, withStopped: caseRows.filter((c) => c.stopped > 0).length } : undefined,
  newLeaks: leaks.length, keptUnread, newWrongCovers: wrongCovers.length,
  traps: TRAPS ? { total: traps.length, held: traps.filter((t) => t.held).length } : undefined,
  secondsPerPage: ms.length ? { mean: +(ms.reduce((a, b) => a + b, 0) / ms.length / 1000).toFixed(1), worst: +(ms.at(-1) / 1000).toFixed(1) } : null,
  secondsPerItem: ms.length && items.length ? +(ms.reduce((a, b) => a + b, 0) / items.length / 1000).toFixed(2) : null,
  leaksBy: by(leaks, (l) => `${l.kind}:${l.what}`.slice(0, 60)), wrongCoversBy: by(wrongCovers, (w) => `${w.clerkKind}:${w.what}`.slice(0, 60)),
  personBy: by(items.filter((i) => i.outcome === 'PERSON'), (i) => `${i.kind ?? '-'} | ${String(i.why).split('@')[0]}`),
  table: asked, leaks, wrongCovers, trapList: traps };
if (OUT) writeFileSync(OUT, JSON.stringify(report, null, 1));
console.log(JSON.stringify({ ...report, table: undefined, leaks: undefined, wrongCovers: undefined, trapList: undefined, personBy: undefined }));
