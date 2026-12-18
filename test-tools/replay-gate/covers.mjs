// The replay gate's pure parts: a page trace becomes a value-free list of what Find decided, and two such
// lists are compared. A trace holds values; nothing written from here does.
import { createHash } from 'node:crypto';

/** A box that grew by more than this share of the page on any side is a changed cover. */
export const MOVE_TOLERANCE = 0.005;
/** The record's rounding: a box redrawn within it has not moved. */
const ROUNDING = 0.001;

const OUTCOMES = { COVER: 'cover', PERSON: 'person', DROP: 'visible' };

function round(n) {
  return Math.round(n * 1000) / 1000;
}

/** Rule, AI, both or vision: which reader backed the outcome. Model names and versions are left out on purpose. */
export function sourceOf(detector) {
  const d = String(detector ?? '');
  const ai = /(^|\+)ai:/.test(d);
  const rule = /rule/.test(d);
  if (ai && rule) return 'ai+rule';
  if (ai) return 'ai';
  if (/vision/.test(d)) return 'vision';
  return 'rule';
}

/** The reason inside a rule outcome's text ("Outcome[decision=DROP, reason=OTHER_LABEL, ...]"), or null. */
export function reasonOf(outcome) {
  const m = /reason=([A-Z_]+)/.exec(String(outcome ?? ''));
  return m ? m[1] : null;
}

/** A box, or for an item with no box of its own (a person item the page as a whole answers for), the whole page. */
function placeOfBox(box) {
  return Array.isArray(box) ? { box: box.map(round) } : { wholePage: true };
}

/**
 * One page's entries. Steps of the final check (prefix "finalCheck.") are Verify's, not Find's, and are left out.
 * Covers and person items come from "finding"; values left visible from the rules' DROP decisions (place = the
 * reading's offsets) and the vision proposals it dropped (place = box). Two more go to a person with no place of
 * their own: a whole identity page held for a person, and an AI value that could not be placed on the page.
 */
export function entriesOfPage(trace) {
  const entries = [];
  for (const { step, data } of trace.steps ?? []) {
    if (step === 'finding') {
      entries.push({
        kind: data.kind,
        outcome: OUTCOMES[data.decision] ?? String(data.decision).toLowerCase(),
        reason: data.reason ?? null,
        source: sourceOf(data.detector),
        ...placeOfBox(data.box),
      });
    } else if (step === 'rules.decision' && data.decision === 'DROP') {
      entries.push({ kind: data.kind, outcome: 'visible', reason: reasonOf(data.outcome), source: 'rule', at: data.at });
    } else if (step === 'vision.proposal' && data.decision === 'DROP') {
      entries.push({ kind: data.kind, outcome: 'visible', reason: null, source: 'vision', ...placeOfBox(data.box) });
    } else if (step === 'idPage.held') {
      entries.push({ kind: 'ID_PAGE', outcome: 'person', reason: data.reason ?? null, source: 'rule', wholePage: true });
    } else if (step === 'ai.notPlaced') {
      entries.push({ kind: data.kind, outcome: 'person', reason: 'NOT_PLACED', source: 'ai', wholePage: true });
    }
  }
  return entries.sort(byPlace);
}

/** A short fingerprint of the page's first reading, so a changed reading is told apart from a changed decision. */
export function readingOf(trace) {
  const reading = (trace.steps ?? []).find((s) => s.step === 'reading.ocr' || s.step === 'reading.textLayer');
  if (!reading) return null;
  return createHash('sha256').update(JSON.stringify(reading.data.rows ?? [])).digest('hex').slice(0, 12);
}

/** How many values of each kind the page has per outcome: Verify's "count in" for this page. */
export function countsOf(entries) {
  const counts = {};
  for (const e of entries) {
    counts[e.kind] ??= {};
    counts[e.kind][e.outcome] = (counts[e.kind][e.outcome] ?? 0) + 1;
  }
  return counts;
}

/** The kinds behind each code the final check holds a value under; "ID" stands for every identity number. */
export const CHECK_HOLD_KINDS = {
  SSN: ['SSN'], DOB: ['DATE_OF_BIRTH'], CARD: ['CREDIT_CARD_NUMBER'], CVV: ['CVV'], PIN: ['PIN'],
  SCORE: ['CREDIT_SCORE'], ACCOUNT: ['BANK_ACCOUNT_NUMBER'], ROUTING: ['BANK_ROUTING_NUMBER'],
  ID: ['ITIN', 'EIN', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'NATIONAL_ID_NUMBER'],
};

/**
 * The values the final check held for a person on the page, at any moment (once each per code and place). They are
 * kept apart from the entries: the gate compares what Find decided, and a hold is Verify's. A case that asks whether
 * a value reaches a person, or stays readable, needs them: a value the check holds is not left readable.
 */
export function checkHoldsOfPage(trace) {
  const seen = new Set();
  const holds = [];
  for (const { step, data } of trace.steps ?? []) {
    if (step !== 'finalCheck.held') continue;
    const hold = { code: data.kind, kinds: CHECK_HOLD_KINDS[data.kind] ?? [], outcome: 'person',
      reason: data.reason ?? null, source: 'final-check', ...placeOfBox(data.box) };
    const key = JSON.stringify([hold.code, hold.box ?? null]);
    if (!seen.has(key)) { seen.add(key); holds.push(hold); }
  }
  return holds;
}

/**
 * The page checks detection ended the document with on this page (step "pageCheck": every one, whatever made it), once
 * each per reason and maker. Holds the final check or Verify make later are not among them. A page check sends the whole page to a person. Kept apart from the entries, so a record made
 * before page checks were recorded still compares entry by entry.
 */
export function pageChecksOfPage(trace) {
  const seen = new Set();
  const checks = [];
  for (const { step, data } of trace.steps ?? []) {
    if (step !== 'pageCheck') continue;
    const check = { kind: 'PAGE_CHECK', outcome: 'person', reason: data.reason ?? null, source: String(data.detector ?? ''),
      wholePage: true };
    const key = JSON.stringify([check.reason, check.source]);
    if (!seen.has(key)) { seen.add(key); checks.push(check); }
  }
  return checks;
}

/** Whether the document's trace says its tree records page checks (one marker per document, page checks or none). */
export function pageChecksTraced(documentTrace) {
  return (documentTrace?.steps ?? []).some((s) => s.step === 'pageChecksTraced');
}

/**
 * One page's record. Page checks are recorded only when the document's trace carries the marker: a tree that does not
 * trace them gives a record with none recorded, never one with zero.
 */
export function pageRecord(file, page, trace, documentTrace = null) {
  const entries = entriesOfPage(trace);
  const record = { file, page, reading: readingOf(trace), counts: countsOf(entries), entries,
    checkHolds: checkHoldsOfPage(trace) };
  if (pageChecksTraced(documentTrace)) record.pageChecks = pageChecksOfPage(trace);
  return record;
}

const hasPageChecks = (pages) => pages.some((p) => Array.isArray(p.pageChecks));
const pageCheckCount = (pages) => pages.reduce((n, p) => n + (p.pageChecks?.length ?? 0), 0);

/** When only one of two records has page checks recorded, they are not compared: this line says so; else null. */
export function pageChecksNote(before, after) {
  const was = hasPageChecks(before);
  const now = hasPageChecks(after);
  if (was === now) return null;
  const [missing, other, count] = was ? ['after', 'before', pageCheckCount(before)] : ['before', 'after', pageCheckCount(after)];
  return `page checks not compared: the ${missing} record has none recorded (${count} page check${count === 1 ? '' : 's'} ${other})`;
}

/** Page checks added or removed on one page, when both records have them recorded. */
function comparePageChecks(before, after) {
  if (!Array.isArray(before.pageChecks) || !Array.isArray(after.pageChecks)) return [];
  const key = (c) => JSON.stringify([c.reason, c.source]);
  const was = new Set(before.pageChecks.map(key));
  const now = new Set(after.pageChecks.map(key));
  return [
    ...before.pageChecks.filter((c) => !now.has(key(c))).map((c) => ({ change: 'removed', before: c })),
    ...after.pageChecks.filter((c) => !was.has(key(c))).map((c) => ({ change: 'added', after: c })),
  ];
}

function keyOf(e) {
  return [e.kind, e.outcome, e.source].join('|');
}

function sortPlace(e) {
  if (e.wholePage) return [-1, 0];
  return e.box ? [e.box[1], e.box[0]] : [Infinity, e.at?.[0] ?? 0];
}

function byPlace(a, b) {
  const pa = sortPlace(a);
  const pb = sortPlace(b);
  return pa[0] - pb[0] || pa[1] - pb[1] || keyOf(a).localeCompare(keyOf(b));
}

function edges([left, top, width, height]) {
  return [left, top, left + width, top + height];
}

/**
 * Whether the after-box still holds the whole before-box. A cover that shrinks or shifts, by however little, may
 * leave part of a value readable, so only growth is forgiven, up to the move tolerance.
 */
function covers(after, before) {
  const [al, at, aw, ah] = after;
  const [bl, bt, bw, bh] = before;
  return al <= bl + ROUNDING && at <= bt + ROUNDING && al + aw >= bl + bw - ROUNDING && at + ah >= bt + bh - ROUNDING;
}

function samePlace(a, b) {
  if (a.wholePage || b.wholePage) return Boolean(a.wholePage && b.wholePage);
  if (a.box && b.box) {
    const before = edges(a.box);
    const after = edges(b.box);
    return covers(b.box, a.box) && before.every((v, i) => Math.abs(v - after[i]) <= MOVE_TOLERANCE);
  }
  if (a.at && b.at) return a.at[0] === b.at[0] && a.at[1] === b.at[1];
  return false;
}

function near(a, b) {
  if (a.wholePage || b.wholePage) return false;
  if (a.box && b.box) return Math.abs(a.box[0] - b.box[0]) < 0.05 && Math.abs(a.box[1] - b.box[1]) < 0.02;
  return Boolean(a.at && b.at);
}

/**
 * Every difference between two builds' records of the same page: added, removed, moved, or changed (outcome,
 * reason or reader). An entry is matched first exactly, then to a near one of the same kind.
 */
export function comparePage(before, after) {
  const changes = [];
  const left = [...before.entries];
  const right = [...after.entries];
  const take = (list, test) => {
    const i = list.findIndex(test);
    return i < 0 ? null : list.splice(i, 1)[0];
  };
  for (const a of [...left]) {
    const exact = take(right, (b) => keyOf(b) === keyOf(a) && b.reason === a.reason && samePlace(a, b));
    if (exact) left.splice(left.indexOf(a), 1);
  }
  for (const a of [...left]) {
    const b = take(right, (x) => x.kind === a.kind && (samePlace(a, x) || near(a, x)));
    if (!b) continue;
    left.splice(left.indexOf(a), 1);
    if (keyOf(a) !== keyOf(b) || a.reason !== b.reason) changes.push({ change: 'changed', before: a, after: b });
    else changes.push({ change: 'moved', before: a, after: b });
  }
  for (const a of left) changes.push({ change: 'removed', before: a });
  for (const b of right) changes.push({ change: 'added', after: b });
  changes.push(...comparePageChecks(before, after));
  const readingChanged = before.reading !== after.reading;
  return changes.map((c) => ({ file: before.file, page: before.page, readingChanged, ...c }));
}

/**
 * Files whose redacted copy failed its safety check, before and after: a stop that appears or goes away is a change.
 * Each stop is { file, code }.
 */
export function compareStops(before, after) {
  const key = (s) => `${s.file}|${s.code}`;
  const was = new Set(before.map(key));
  const now = new Set(after.map(key));
  return [
    ...before.filter((s) => !now.has(key(s))).map((s) => ({ file: s.file, page: null, change: `Verify no longer stops it (${s.code})` })),
    ...after.filter((s) => !was.has(key(s))).map((s) => ({ file: s.file, page: null, change: `Verify now stops it (${s.code})` })),
  ];
}

/** Compares two runs' page lists; a page in only one run is reported as missing there. */
export function compareRuns(before, after) {
  const id = (p) => `${p.file}#${p.page}`;
  const afterById = new Map(after.map((p) => [id(p), p]));
  const changes = [];
  for (const p of before) {
    const q = afterById.get(id(p));
    afterById.delete(id(p));
    if (!q) changes.push({ file: p.file, page: p.page, change: 'page missing after' });
    else changes.push(...comparePage(p, q));
  }
  for (const q of afterById.values()) changes.push({ file: q.file, page: q.page, change: 'page missing before' });
  return changes;
}

function describe(e) {
  if (!e) return '';
  const place = e.wholePage ? 'whole page' : e.box ? `box ${e.box.join(',')}` : `at ${e.at?.join('-')}`;
  return `${e.kind} ${e.outcome}${e.reason ? ` (${e.reason})` : ''} by ${e.source}, ${place}`;
}

/** The last line of a comparison: how many changes, and how many of them sit on pages whose reading changed. */
export function summaryOf(changes) {
  if (changes.length === 0) return 'no change';
  const fromReading = changes.filter((c) => c.readingChanged);
  const pages = new Set(fromReading.map((c) => `${c.file}#${c.page}`)).size;
  const tail = fromReading.length
    ? `, ${fromReading.length} of them on ${pages} page${pages === 1 ? '' : 's'} whose reading changed`
    : '';
  return `${changes.length} change${changes.length === 1 ? '' : 's'}${tail}`;
}

/** One line per change, for the gate's report. Holds kinds, outcomes and places only. */
export function lineOf(c) {
  const where = c.page == null ? c.file : `${c.file} p${c.page}`;
  const reading = c.readingChanged ? ' [reading changed]' : '';
  if (!c.before && !c.after) return `${where}: ${c.change}`;
  if (!c.before) return `${where}: added ${describe(c.after)}${reading}`;
  if (!c.after) return `${where}: removed ${describe(c.before)}${reading}`;
  return `${where}: ${c.change} ${describe(c.before)} -> ${describe(c.after)}${reading}`;
}
