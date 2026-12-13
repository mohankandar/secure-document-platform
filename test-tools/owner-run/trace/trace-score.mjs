// Design chat 13 Dec 10:47 item 2: the per-worker scorer. For every page of a traced run it matches what each worker
// proposed (PROPOSE), held (HOLD) and what the page ended with (FINAL) against the page's key (KEY lines at the top of
// the file, trace-key.mjs) by place, and counts per worker:
//   found       a value to cover that the worker proposed (its box on the value's place);
//   missed      a value to cover the worker did not propose (only for a worker that proposed anything on the page or
//               is a reader of it: a worker that never saw the page is not charged);
//   false hits  a proposal on a must-not value (the worker would have covered something that must stay);
//   other       a proposal on no key value (an unlisted value or noise: the design chat reads these).
// FINAL gives the page's result: leaks (a value to cover with no final cover), wrong covers (a must-not with one) and
// review items. Values without a place in the key are listed as unplaced and not counted either way.
import { parseBox } from './trace-lines.mjs';

/** Two boxes are the same place when they overlap by at least half of the smaller one. */
export function samePlace(a, b) {
  if (!a || !b) return false;
  const w = Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]);
  const h = Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]);
  if (w <= 0 || h <= 0) return false;
  return w * h >= 0.5 * Math.min(a[2] * a[3], b[2] * b[3]);
}

const READERS = new Set(['reader-python', 'reader-standard']);

/** One page: key = parseKey() events, events = parseTrace() events. */
export function scorePage(key, events) {
  const values = key.map((k) => ({ list: k.fields.list, kind: k.fields.kind, box: parseBox(k.fields.box) }));
  const cover = values.filter((v) => v.list === 'cover' && v.box);
  const mustNot = values.filter((v) => v.list === 'must-not' && v.box);
  const unplaced = values.filter((v) => v.list === 'cover' && !v.box).length;
  const itemBox = new Map();
  const workers = new Map();
  const of = (w) => {
    if (!workers.has(w)) workers.set(w, { found: 0, missed: 0, falseHits: 0, other: 0, proposals: 0, foundKinds: [], missedKinds: [], falseKinds: [] });
    return workers.get(w);
  };
  const hits = new Map();
  const note = (worker, box) => {
    if (!hits.has(worker)) hits.set(worker, []);
    hits.get(worker).push(box);
  };
  for (const e of events) {
    const box = parseBox(e.fields.box);
    if (e.verb === 'PROPOSE') {
      if (box) itemBox.set(e.fields.item, box);
      if (e.fields.worker && box) note(e.fields.worker, box);
    } else if (e.verb === 'HOLD' && e.fields.worker && box) {
      note(e.fields.worker, box);
    } else if (e.verb === 'READ' && READERS.has(e.fields.worker)) {
      of(e.fields.worker);
    }
  }
  for (const [worker, boxes] of hits) {
    const s = of(worker);
    s.proposals += boxes.length;
    for (const b of boxes) {
      const c = cover.find((v) => samePlace(v.box, b));
      const m = !c && mustNot.find((v) => samePlace(v.box, b));
      if (m) { s.falseHits += 1; s.falseKinds.push(m.kind); } else if (!c) s.other += 1;
    }
  }
  for (const [worker, s] of workers) {
    if (READERS.has(worker) && !hits.has(worker)) continue; // readers read words; they propose nothing
    const boxes = hits.get(worker) ?? [];
    for (const v of cover) {
      if (boxes.some((b) => samePlace(v.box, b))) { s.found += 1; s.foundKinds.push(v.kind); } else { s.missed += 1; s.missedKinds.push(v.kind); }
    }
  }
  const finalCover = [];
  const review = [];
  for (const e of events) {
    if (e.verb !== 'FINAL') continue;
    const box = parseBox(e.fields.box) ?? itemBox.get(e.fields.item);
    if (e.fields.outcome === 'cover' && box) finalCover.push(box);
    if (e.fields.outcome === 'review') review.push({ item: e.fields.item, reason: e.fields.reason ?? '' });
  }
  const leaks = cover.filter((v) => !finalCover.some((b) => samePlace(v.box, b))).map((v) => v.kind);
  const wrongCovers = mustNot.filter((v) => finalCover.some((b) => samePlace(v.box, b))).map((v) => v.kind);
  return { workers: Object.fromEntries(workers), leaks, wrongCovers, review, unplaced, coverValues: cover.length };
}

/** A run: pages = [{ case, document, page, key, events }] in the order the run listed them. */
export function scoreRun(pages, firstForLoop = 5) {
  const totals = {};
  const reviewCases = [];
  const leaks = [];
  const wrongCovers = [];
  let unplaced = 0;
  for (const p of pages) {
    const s = scorePage(p.key, p.events);
    unplaced += s.unplaced;
    for (const [w, c] of Object.entries(s.workers)) {
      const t = (totals[w] ??= { found: 0, missed: 0, falseHits: 0, other: 0, proposals: 0, pages: 0 });
      for (const k of ['found', 'missed', 'falseHits', 'other', 'proposals']) t[k] += c[k];
      t.pages += 1;
    }
    for (const kind of s.leaks) leaks.push({ case: p.case, document: p.document, page: p.page, kind });
    for (const kind of s.wrongCovers) wrongCovers.push({ case: p.case, document: p.document, page: p.page, kind });
    if (s.review.length && !reviewCases.includes(p.case)) reviewCases.push(p.case);
  }
  return { workers: totals, reviewCases, loop: reviewCases.slice(0, firstForLoop), leaks, wrongCovers, unplaced };
}

/** The scorer's text: per worker, then the Review cases (the first five marked for the loop). No values, kinds only. */
export function scoreText(run) {
  const rows = Object.entries(run.workers).sort(([a], [b]) => a.localeCompare(b));
  const out = ['Worker            found  missed  false hits  other', '----------------  -----  ------  ----------  -----'];
  for (const [w, t] of rows) {
    out.push(`${w.padEnd(16)}  ${String(t.found).padStart(5)}  ${String(t.missed).padStart(6)}  ${String(t.falseHits).padStart(10)}  ${String(t.other).padStart(5)}`);
  }
  out.push('', `Leaks: ${run.leaks.length}   Wrong covers: ${run.wrongCovers.length}   Values without a place in the key: ${run.unplaced}`);
  out.push('', `Review cases: ${run.reviewCases.length}`);
  run.reviewCases.forEach((c, i) => out.push(`  ${i < run.loop.length ? '*' : ' '} ${c}`));
  if (run.loop.length) out.push('  (* the first five, for the design chat\'s loop)');
  return out.join('\n');
}
