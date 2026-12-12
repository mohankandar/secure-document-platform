// Task 0331 (owner 11 Dec 16:33, first priority): "found but asked". An item sent to a person whose value LexaVault had
// already found and placed (the finding has a box on the page) should not need a person. Counted per item and per case
// (design chat 11 Dec 20:22: the owner reads per case, we fix per item), by kind, reason and truth:
//  - TRUE_VALUE: the box lies on a value the answer key says to cover;
//  - MUST_NOT:   the box lies on a value the key says must stay;
//  - NEITHER:    on neither (a label word such as "expiry", a value the key does not list).
// The same rule as A's 0329 baseline (QUEUE-A 11 Dec 17:34: an asked item with a box). Pure: places, kinds and reason
// codes only, never a value. Tested by found-but-asked.test.mjs.
import { overlaps } from './review-cost.mjs';

const MARGIN = 0.01;

/** The truth of one asked item's box, from the key's places on the same page ([left, top, width, height] shares). */
export function truthOf(box, truePlaces, mustNotPlaces) {
  if (truePlaces.some((p) => p && overlaps(box, p, MARGIN))) return 'TRUE_VALUE';
  if (mustNotPlaces.some((p) => p && overlaps(box, p, MARGIN))) return 'MUST_NOT';
  return 'NEITHER';
}

/** The asked items of one page: the waiting findings with a box there. */
export function askedOnPage(findings, file, page) {
  return findings.filter((f) => f.toPerson && f.box && f.file === file && f.page === page && f.kind !== 'UNREAD_PAGE');
}

/**
 * @param items [{ case, kind, reason, truth }]
 * @returns { items, cases, rows: [{ kind, reason, total, TRUE_VALUE, MUST_NOT, NEITHER }] } largest first
 */
export function foundButAsked(items) {
  const rows = new Map();
  for (const i of items) {
    const key = `${i.kind}\u0000${i.reason || 'no reason given'}`;
    const r = rows.get(key) ?? { kind: i.kind, reason: i.reason || 'no reason given', total: 0, TRUE_VALUE: 0, MUST_NOT: 0, NEITHER: 0 };
    r.total++; r[i.truth]++;
    rows.set(key, r);
  }
  return { items: items.length, cases: new Set(items.map((i) => i.case)).size,
    rows: [...rows.values()].sort((a, b) => b.total - a.total || a.kind.localeCompare(b.kind) || a.reason.localeCompare(b.reason)) };
}

/** One line for the console. */
export function askedLine(s) {
  return `Found but asked: ${s.items} items in ${s.cases} cases`;
}

/** The table for the scorecard (markdown). */
export function askedMarkdown(s) {
  const lines = ['**Found but asked** (owner 11 Dec 16:33, first priority): items sent to a person whose value was already '
    + 'found and placed. Truth from the answer key: true value / must-not / neither.', '', askedLine(s) + '.'];
  if (s.rows.length) {
    lines.push('', '| Kind | Reason | Items | True value | Must-not | Neither |', '|---|---|---|---|---|---|',
      ...s.rows.map((r) => `| ${r.kind} | ${r.reason} | ${r.total} | ${r.TRUE_VALUE} | ${r.MUST_NOT} | ${r.NEITHER} |`));
  }
  return lines;
}
