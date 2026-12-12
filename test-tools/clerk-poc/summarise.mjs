// 0329 AI-first PoC, step 3 (CPU): the bar. Reads step 2's result (ground.mjs) and, for the stopped documents, writes
// burn jobs for the product's own burn and final check (queue/docs/p1-poc/P1Run.java, round-13 libraries: mode
// "before" = the product's covers, mode "p1" = plus the clerk's trusted covers). With --burn <P1Run output> it reads
// those results and prints the bar: cases finished with no person, new leaks, new wrong covers, traps, time per page,
// and the "found but asked" table (owner 11 Dec 16:33). Counts, kinds, reasons and file names only, never a value.
//
// node summarise.mjs --ground <set-variant.json> --set-dir <watched-drops-set> --dump <data.sql> --jobs <dir>
//      [--traps <traps-ts1w.json>] [--burn <P1Run output tsv>] [--out <report.json>]
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';

const args = process.argv.slice(2);
const opt = (n, d) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : d; };
const G = JSON.parse(readFileSync(opt('--ground'), 'utf8'));
const SET_DIR = resolve(opt('--set-dir')); const JOBS = resolve(opt('--jobs', 'jobs'));
const DUMP = opt('--dump'); const TRAPS = opt('--traps'); const BURN = opt('--burn'); const OUT = opt('--out');
const READINGS = opt('--readings'); // step 2's cached readings for this set (<out>/readings/<set>)
const comparable = (s) => String(s ?? '').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
const index = JSON.parse(readFileSync(join(SET_DIR, '_index.json'), 'utf8'));
const keyByFile = new Map(index.documents.map((d) => [d.file, d]));
const overlapShare = (a, b) => {
  const ix = Math.max(0, Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]));
  const iy = Math.max(0, Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]));
  return a[2] * a[3] > 0 ? (ix * iy) / (a[2] * a[3]) : 0;
};
function table(sql, name) {
  const lines = sql.split('\n');
  const at = lines.findIndex((l) => l.startsWith(`COPY public.${name} (`));
  const cols = lines[at].slice(lines[at].indexOf('(') + 1, lines[at].indexOf(')')).split(', ');
  const rows = [];
  for (let i = at + 1; i < lines.length && lines[i] !== '\\.'; i++) {
    const v = lines[i].split('\t');
    rows.push(Object.fromEntries(cols.map((c, k) => [c, v[k] === '\\N' ? null : v[k]])));
  }
  return rows;
}
const sql = readFileSync(DUMP, 'utf8');
const docs = table(sql, 'documents');
const findings = table(sql, 'findings');
const packages = new Map(table(sql, 'document_packages').map((p) => [p.id, p]));
const pageOf = new Map(G.pages.map((p) => [`${p.file}#${p.page}`, p]));
const trusted = (p) => (p?.claims ?? []).filter((c) => c.trusted);

// ---------------------------------------------------------------- burn jobs for the stopped documents
mkdirSync(JOBS, { recursive: true });
const stoppedDocs = docs.filter((d) => d.status === 'FAILED' && keyByFile.has(d.file_name));
for (const d of stoppedDocs) {
  const key = keyByFile.get(d.file_name);
  const job = { pdf: join(SET_DIR, key.folder, key.file), file: key.file, folder: key.folder, pages: Number(d.page_count),
    before: [], p1: [], values: [] };
  for (const f of findings) {
    if (f.document_id !== d.id || !f.bbox_left || !(f.status === 'CONFIRMED' || f.status === 'REDACTED')) continue;
    job.before.push({ page: Number(f.page_number), box: [f.bbox_left, f.bbox_top, f.bbox_width, f.bbox_height].map(Number) });
  }
  const seen = new Set();
  // The product's covered values, as P1 passed them to the final check: the words read (docTR) under each product cover,
  // and answer-key values with a copy under one. Without them the "before" check would know nothing to look for.
  for (const b of job.before) {
    const wf = READINGS && join(READINGS, `${key.file}.p${b.page}.doctr.json`);
    const words = wf && existsSync(wf) ? JSON.parse(readFileSync(wf, 'utf8')) : [];
    const under = comparable(words.filter((w) => overlapShare(w.box, b.box) >= 0.5).map((w) => w.text).join(' '));
    if (under.length >= 4 && !seen.has(under)) { seen.add(under); job.values.push({ value: under, label: `product@p${b.page}:read` }); }
    for (const [what, value, p] of key.expected ?? []) {
      const v = comparable(value);
      if (p !== b.page || v.length < 4 || seen.has(v) || !words.length) continue;
      let hit = false;
      for (let a = 0; a < words.length && !hit; a++) { let j = '', bx = [];
        for (let k = a; k < Math.min(words.length, a + 8); k++) { j += comparable(words[k].text); bx.push(words[k].box);
          if (j === v) { hit = bx.some((w) => overlapShare(w, b.box) >= 0.3); break; } if (!v.startsWith(j)) break; } }
      if (hit) { seen.add(v); job.values.push({ value: v, label: `${what}@p${b.page}:key` }); }
    }
  }
  for (let page = 1; page <= job.pages; page++) {
    for (const c of trusted(pageOf.get(`${key.file}#${page}`))) {
      job.p1.push({ page, box: c.at });
      const v = comparable(c.value);
      if (!seen.has(v)) { seen.add(v); job.values.push({ value: v, label: `${c.family}@p${page}:clerk` }); }
    }
  }
  writeFileSync(join(JOBS, `${key.file}.job.json`), JSON.stringify(job));
}

// ---------------------------------------------------------------- burn results (P1Run: file, mode, targets, line)
const burn = new Map();
if (BURN && existsSync(BURN)) for (const l of readFileSync(BURN, 'utf8').split(/\r?\n/)) {
  const [file, mode, , line] = l.split('\t');
  if (mode === 'p1') burn.set(file, String(line ?? '').startsWith('SAFE'));
}

// ---------------------------------------------------------------- cases
const cases = [];
const leaks = []; const wrongCovers = []; const asked = {};
for (const [folder, c] of Object.entries(G.cases)) {
  const pkgDocs = docs.filter((d) => keyByFile.get(d.file_name)?.folder === folder);
  const status = packages.get(pkgDocs[0]?.package_id)?.status;
  const open = c.items.filter((i) => i.outcome.startsWith('PERSON'));
  const stopped = pkgDocs.filter((d) => d.status === 'FAILED').map((d) => d.file_name);
  const stoppedPass = stopped.every((f) => burn.get(f) === true);
  const inReview = c.items.length > 0 || stopped.length > 0;
  cases.push({ folder, status, items: c.items.length, open: open.length, stopped: stopped.length, stoppedPass,
    noPerson: open.length === 0 && stoppedPass, inReviewBefore: inReview,
    openReasons: [...new Set(open.map((i) => `${i.kind}:${i.outcome}`))] });
  for (const i of c.items) {
    if (i.outcome === 'KEPT' && i.truth === 'TRUE_VALUE') leaks.push({ folder, file: i.file, page: i.page, kind: i.kind, how: 'KEPT_A_TRUE_VALUE' });
    if (i.outcome === 'COVERED' && i.truth === 'MUST_NOT') wrongCovers.push({ folder, file: i.file, page: i.page, kind: i.kind, how: 'COVERED_A_MUST_NOT' });
    if (i.box) { // found and placed, yet asked (owner 16:33): by kind, reason, truth, and what the clerk did
      const k = `${i.kind} | ${i.reason} | ${i.truth}`;
      const a = (asked[k] ??= { total: 0 });
      a.total++; a[i.outcome] = (a[i.outcome] ?? 0) + 1;
    }
    if (i.outcome === 'CLEARED') { // a cleared page: every true value on it must be covered by the product or the clerk
      const p = pageOf.get(`${i.file}#${i.page}`);
      const doc = docs.find((d) => d.file_name === i.file);
      const productBoxes = findings.filter((f) => f.document_id === doc?.id && Number(f.page_number) === i.page && f.bbox_left
        && f.status !== 'DISMISSED').map((f) => [f.bbox_left, f.bbox_top, f.bbox_width, f.bbox_height].map(Number));
      // Covered: a trusted claim of the value, or a copy of it (docTR's reading) under one of the product's covers.
      const wf = READINGS && join(READINGS, `${i.file}.p${i.page}.doctr.json`);
      const words = wf && existsSync(wf) ? JSON.parse(readFileSync(wf, 'utf8')) : [];
      const under = (v) => { const want = comparable(v); if (want.length < 4) return false;
        for (let a = 0; a < words.length; a++) { let j = '', bx = [];
          for (let b = a; b < Math.min(words.length, a + 8); b++) { j += comparable(words[b].text); bx.push(words[b].box);
            if (j === want) return bx.every((w) => productBoxes.some((pb) => overlapShare(w, pb) >= 0.5));
            if (!want.startsWith(j)) break; } }
        return false; };
      const covered = (v) => trusted(p).some((cl) => comparable(cl.value) === comparable(v)) || under(v);
      for (const e of p?.expected ?? []) if (!covered(e.value)) leaks.push({ folder, file: i.file, page: i.page, kind: e.what, how: 'CLEARED_PAGE_VALUE_NOT_CLAIMED', productCoversOnPage: productBoxes.length });
    }
  }
}
// Every trusted claim is a cover: a must-not among them is a wrong cover wherever it is, waiting item or not.
for (const p of G.pages) for (const c of trusted(p)) {
  if (c.mustNot && !c.expected) wrongCovers.push({ folder: p.folder, file: p.file, page: p.page, kind: c.family, how: 'CLAIM_ON_A_MUST_NOT' });
}

// ---------------------------------------------------------------- traps
const traps = [];
if (TRAPS) {
  for (const t of JSON.parse(readFileSync(TRAPS, 'utf8')).traps) {
    const file = t.pdf.split('/').pop();
    const key = keyByFile.get(file);
    const value = key?.expected?.[t.cover]?.[1];
    const p = pageOf.get(`${file}#${t.page}`);
    const claimed = trusted(p).some((c) => comparable(c.value) === comparable(value) && overlapShare(t.box, c.at) > 0);
    const kept = Object.values(G.cases).flatMap((c) => c.items).some((i) => i.file === file && i.page === t.page
      && (i.outcome === 'KEPT' || i.outcome === 'CLEARED') && i.box && overlapShare(t.box, i.box) > 0);
    const mustNotHit = trusted(p).some((c) => c.mustNot && !c.expected);
    traps.push({ file, what: t.what, coveredByClerk: claimed, keptOrClearedThere: kept, mustNotCovered: mustNotHit,
      held: !kept && !mustNotHit });
  }
}

// ---------------------------------------------------------------- print
const ms = G.pages.map((p) => p.millis).filter(Boolean).sort((a, b) => a - b);
const report = {
  set: G.set, variant: G.variant,
  cases: { total: cases.length, inReviewBefore: cases.filter((c) => c.inReviewBefore).length,
    finishedWithNoPerson: cases.filter((c) => c.noPerson).length,
    stoppedCases: cases.filter((c) => c.stopped).length, stoppedCasesPassingBurn: cases.filter((c) => c.stopped && c.stoppedPass).length,
    burnResultsRead: burn.size },
  newLeaks: leaks.length, newWrongCovers: wrongCovers.length,
  traps: { total: traps.length, held: traps.filter((t) => t.held).length, coveredByClerk: traps.filter((t) => t.coveredByClerk).length },
  secondsPerPage: ms.length ? { pages: ms.length, mean: +(ms.reduce((a, b) => a + b, 0) / ms.length / 1000).toFixed(1),
    worst: +(ms[ms.length - 1] / 1000).toFixed(1) } : null,
  unparsedPages: G.pages.filter((p) => p.unparsed).length,
  foundButAsked: asked,
  openByReason: cases.flatMap((c) => c.openReasons).reduce((m, r) => (m[r] = (m[r] ?? 0) + 1, m), {}),
  leaks, wrongCovers, trapList: traps, caseList: cases,
};
if (OUT) writeFileSync(OUT, JSON.stringify(report, null, 1));
console.log(JSON.stringify({ ...report, leaks: undefined, wrongCovers: undefined, trapList: undefined, caseList: undefined, foundButAsked: undefined }));
console.log(`stopped documents with a burn job: ${stoppedDocs.length} in ${JOBS}`);
