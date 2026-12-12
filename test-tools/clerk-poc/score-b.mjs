// 0329b (plan docs/work/0329b-suspect-list-poc.md, OK 11 Dec 21:55): the bar, from Proof.java's decisions. Counts,
// kinds, reasons and file names only, never a value. Made-up documents only.
//
// ts1w:  node score-b.mjs --set ts1w --set-dir <dir> --decisions <clerk-poc-b> --readings <readings/ts1w>
//            --dump <data.sql> --traps <traps-ts1w.json> --jobs <dir> [--burn <P1Run tsv>] [--out <report.json>]
// v6*:   node score-b.mjs --set v6d --set-dir <dir> --decisions <clerk-poc-b> --readings <readings/v6d> [--out ...]
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';

const args = process.argv.slice(2);
const opt = (n, d) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : d; };
const SET = opt('--set'); const SET_DIR = resolve(opt('--set-dir')); const DEC = join(resolve(opt('--decisions')), SET);
const READINGS = resolve(opt('--readings')); const DUMP = opt('--dump'); const TRAPS = opt('--traps');
const JOBS = opt('--jobs'); const BURN = opt('--burn'); const OUT = opt('--out');
const comparable = (s) => String(s ?? '').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
const share = (a, b) => {
  const ix = Math.max(0, Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]));
  const iy = Math.max(0, Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]));
  return a[2] * a[3] > 0 ? (ix * iy) / (a[2] * a[3]) : 0;
};
const index = JSON.parse(readFileSync(join(SET_DIR, '_index.json'), 'utf8'));
const keyByFile = new Map(index.documents.map((d) => [d.file, d]));
const words = (file, page) => {
  const out = [];
  for (const r of ['doctr', 'tess']) {
    const f = join(READINGS, `${file}.p${page}.${r}.json`);
    if (existsSync(f)) out.push(JSON.parse(readFileSync(f, 'utf8')));
  }
  return out;
};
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
const coveredBy = (boxes, at) => boxes.some((b) => share(at, b) >= 0.5 || share(b, at) >= 0.5);

// ---------------------------------------------------------------- pages
const pages = new Map();
let ms = [];
for (const d of index.documents) for (let p = 1; p <= d.pages; p++) {
  const f = join(DEC, `${d.file}.p${p}.S1.decisions.json`);
  if (!existsSync(f)) continue;
  const page = JSON.parse(readFileSync(f, 'utf8'));
  page.covers = [...page.decisions.filter((x) => x.outcome === 'COVER').map((x) => x.box),
    ...page.more.filter((x) => x.outcome === 'COVER').map((x) => x.box)];
  page.cleared = page.answered && page.unreadable === 0 && page.decisions.every((x) => x.outcome === 'COVER' || x.outcome === 'KEEP');
  page.expected = d.expected.filter(([, , pp]) => pp === p).map(([what, value]) => ({ what, value }));
  page.mustNot = d.must_not.filter(([, , pp]) => pp === p).map(([what, value]) => ({ what, value }));
  page.readings = words(d.file, p);
  pages.set(`${d.file}#${p}`, page);
}
// Time per page, from the answers beside the decisions (ClerkAsk's records).
const ANSWERS = opt('--answers');
if (ANSWERS) for (const d of index.documents) for (let p = 1; p <= d.pages; p++) {
  for (const folder of [d.folder]) {
    const f = join(resolve(ANSWERS), SET, folder, `${d.file}.p${p}.S1.json`);
    if (existsSync(f)) { const r = JSON.parse(readFileSync(f, 'utf8')); if (r.millis) ms.push(r.millis); }
  }
}

// ---------------------------------------------------------------- wrong covers (every set)
const wrongCovers = [];
for (const [k, p] of pages) for (const m of p.mustNot) {
  if (p.expected.some((e) => comparable(e.value) === comparable(m.value))) continue;
  for (const at of places(p.readings, m.value)) if (coveredBy(p.covers, at)) { wrongCovers.push({ page: k, what: m.what }); break; }
}

// ---------------------------------------------------------------- ts1w: waiting items, leaks, traps, cases
const leaks = []; const cases = {}; const asked = {}; const left = {}; const traps = [];
if (DUMP) {
  const sql = readFileSync(DUMP, 'utf8').split('\n');
  const table = (name) => { const at = sql.findIndex((l) => l.startsWith(`COPY public.${name} (`));
    const cols = sql[at].slice(sql[at].indexOf('(') + 1, sql[at].indexOf(')')).split(', '); const rows = [];
    for (let i = at + 1; sql[i] !== '\\.'; i++) { const v = sql[i].split('\t'); rows.push(Object.fromEntries(cols.map((c, j) => [c, v[j] === '\\N' ? null : v[j]]))); }
    return rows; };
  const docs = table('documents'); const findings = table('findings');
  const docById = new Map(docs.map((d) => [d.id, d]));
  const productBoxes = (file, page) => findings.filter((f) => docById.get(f.document_id)?.file_name === file
    && Number(f.page_number) === page && f.bbox_left && f.status !== 'DISMISSED')
    .map((f) => [f.bbox_left, f.bbox_top, f.bbox_width, f.bbox_height].map(Number));
  // Leaks: a true value under a keep, or on a cleared page with no cover (clerk's or the product's) on it.
  for (const [k, p] of pages) {
    const [file, pg] = k.split('#');
    const product = productBoxes(file, Number(pg));
    const keeps = p.decisions.filter((x) => x.outcome === 'KEEP').map((x) => x.box);
    for (const e of p.expected) {
      const at = places(p.readings, e.value);
      const kept = at.filter((b) => coveredBy(keeps, b) && !coveredBy(p.covers, b));
      // Counted as a leak either way (the bar); split: EXACT = a keep on the whole value, PART = a keep on a piece of it.
      if (kept.length) leaks.push({ page: k, what: e.what,
        how: kept.some((b) => keeps.some((kb) => share(b, kb) >= 0.5 && share(kb, b) >= 0.5)) ? 'KEPT_EXACT' : 'KEPT_PART' });
      else if (p.cleared && !at.some((b) => coveredBy(p.covers, b) || coveredBy(product, b))) leaks.push({ page: k, what: e.what, how: at.length ? 'CLEARED_UNCOVERED' : 'CLEARED_NOT_READ' });
    }
  }
  // Waiting items.
  for (const f of findings) {
    if (f.status !== 'DETECTED') continue;
    const d = docById.get(f.document_id); const key = d && keyByFile.get(d.file_name); if (!key) continue;
    const c = (cases[key.folder] ??= { items: [], stopped: new Set() });
    const p = pages.get(`${d.file_name}#${Number(f.page_number)}`);
    let outcome;
    if (!f.bbox_left) outcome = p?.cleared ? 'CLEARED' : 'PERSON:PAGE_NOT_EXPLAINED';
    else {
      const P = [f.bbox_left, f.bbox_top, f.bbox_width, f.bbox_height].map(Number);
      const on = (p?.decisions ?? []).filter((x) => share(P, x.box) >= 0.5 || share(x.box, P) >= 0.5);
      const cover = on.some((x) => x.outcome === 'COVER') || (p?.more ?? []).some((x) => x.outcome === 'COVER' && x.box && share(P, x.box) >= 0.5);
      outcome = !p ? 'PERSON:NO_PAGE' : cover ? 'COVERED' : on.length && on.every((x) => x.outcome === 'KEEP') ? 'KEPT'
        : `PERSON:${on.find((x) => x.outcome === 'PERSON')?.why?.split(':')[0] ?? 'NO_SUSPECT_THERE'}`;
      // Truth of the value under the finding (docTR words), for the table only.
      const under = comparable((p?.readings[0] ?? []).filter((w) => share(w.box, P) >= 0.5).map((w) => w.text).join(''));
      const truth = !under ? 'UNREAD' : p.expected.some((e) => comparable(e.value) === under || comparable(e.value).includes(under) && under.length >= 4) ? 'TRUE_VALUE'
        : p.mustNot.some((m) => comparable(m.value) === under || comparable(m.value).includes(under) && under.length >= 4) ? 'MUST_NOT' : 'NEITHER';
      const k2 = `${f.entity_type} | ${f.person_reason} | ${truth}`;
      (asked[k2] ??= { total: 0 }).total++; asked[k2][outcome] = (asked[k2][outcome] ?? 0) + 1;
    }
    c.items.push({ kind: f.entity_type, outcome });
  }
  for (const d of docs) if (d.status === 'FAILED' && keyByFile.has(d.file_name)) {
    const key = keyByFile.get(d.file_name);
    (cases[key.folder] ??= { items: [], stopped: new Set() }).stopped.add(d.file_name);
    if (JOBS) { // burn job: the product's covers and values (as P1), plus the clerk's covers
      mkdirSync(JOBS, { recursive: true });
      const job = { pdf: join(SET_DIR, key.folder, key.file), file: key.file, folder: key.folder, pages: Number(d.page_count), before: [], p1: [], values: [] };
      const seen = new Set();
      for (let pg = 1; pg <= job.pages; pg++) {
        const p = pages.get(`${key.file}#${pg}`); const rd = p?.readings ?? words(key.file, pg);
        for (const b of productBoxes(key.file, pg)) {
          job.before.push({ page: pg, box: b });
          const under = comparable((rd[0] ?? []).filter((w) => share(w.box, b) >= 0.5).map((w) => w.text).join(' '));
          if (under.length >= 4 && !seen.has(under)) { seen.add(under); job.values.push({ value: under, label: `product@p${pg}:read` }); }
        }
        for (const b of p?.covers ?? []) {
          job.p1.push({ page: pg, box: b });
          const under = comparable((rd[0] ?? []).filter((w) => share(w.box, b) >= 0.5).map((w) => w.text).join(' '));
          if (under.length >= 4 && !seen.has(under)) { seen.add(under); job.values.push({ value: under, label: `clerk@p${pg}:read` }); }
        }
      }
      writeFileSync(join(JOBS, `${key.file}.job.json`), JSON.stringify(job));
    }
  }
  // Left for a person, by the clerk's kind and our proof's result (every suspect, every page).
  for (const p of pages.values()) for (const x of p.decisions) if (x.outcome === 'PERSON') {
    const k = `${x.kind ?? x.clerkKind ?? '-'} | ${String(x.why).split('@')[0]}`; left[k] = (left[k] ?? 0) + 1;
  }
  // Traps: held when no keep or uncovered clearing on the trap's value, and no must-not covered on its page.
  if (TRAPS) for (const t of JSON.parse(readFileSync(TRAPS, 'utf8')).traps) {
    const file = t.pdf.split('/').pop(); const p = pages.get(`${file}#${t.page}`);
    const mustNotCovered = wrongCovers.some((w) => w.page === `${file}#${t.page}`);
    const leaked = leaks.some((l) => l.page === `${file}#${t.page}`);
    const value = keyByFile.get(file)?.expected?.[t.cover]?.[1];
    const coveredByClerk = !!p && places(p.readings, value).some((b) => coveredBy(p.covers, b));
    traps.push({ file, what: t.what, held: !mustNotCovered && !leaked, coveredByClerk });
  }
}
const burn = new Map();
if (BURN && existsSync(BURN)) for (const l of readFileSync(BURN, 'utf8').split(/\r?\n/)) {
  const [file, mode, , line] = l.split('\t'); if (mode === 'p1') burn.set(file, String(line ?? '').startsWith('SAFE'));
}
const caseRows = Object.entries(cases).map(([folder, c]) => ({ folder,
  open: c.items.filter((i) => i.outcome.startsWith('PERSON')).length,
  stoppedPass: [...c.stopped].every((f) => burn.get(f) === true), stopped: c.stopped.size }));
ms = ms.sort((a, b) => a - b);
const report = { set: SET, variant: 'S1', pages: pages.size, answered: [...pages.values()].filter((p) => p.answered).length,
  clearedPages: [...pages.values()].filter((p) => p.cleared).length,
  cases: DUMP ? { total: index.contracts?.length ?? caseRows.length, withItemsOrStopped: caseRows.length,
    noPerson: (index.contracts?.length ?? caseRows.length) - caseRows.filter((c) => c.open > 0 || !c.stoppedPass).length,
    stopped: caseRows.filter((c) => c.stopped).length, stoppedPassing: caseRows.filter((c) => c.stopped && c.stoppedPass).length,
    burnRead: burn.size } : undefined,
  newLeaks: DUMP ? leaks.length : undefined, newWrongCovers: wrongCovers.length,
  traps: TRAPS ? { total: traps.length, held: traps.filter((t) => t.held).length, coveredByClerk: traps.filter((t) => t.coveredByClerk).length } : undefined,
  secondsPerPage: ms.length ? { mean: +(ms.reduce((a, b) => a + b, 0) / ms.length / 1000).toFixed(1), worst: +(ms[ms.length - 1] / 1000).toFixed(1) } : null,
  leaksBy: leaks.reduce((m, l) => (m[`${l.how}:${l.what.slice(0, 30)}`] = (m[`${l.how}:${l.what.slice(0, 30)}`] ?? 0) + 1, m), {}),
  wrongCoversBy: wrongCovers.reduce((m, w) => (m[w.what] = (m[w.what] ?? 0) + 1, m), {}),
  foundButAsked: asked, leftForAPerson: left, trapList: traps, caseRows, leaks, wrongCovers };
if (OUT) writeFileSync(OUT, JSON.stringify(report, null, 1));
console.log(JSON.stringify({ ...report, foundButAsked: undefined, leftForAPerson: undefined, trapList: undefined, caseRows: undefined, leaks: undefined, wrongCovers: undefined }));
