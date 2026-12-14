// Owner 9 Dec 01:19 and 01:22 (design chat 01:22, 01:24): Review counted two ways.
//  - true review: the case is held only on values the answer key marks not readable by a person
//    (not_human_readable: values the generator damaged on purpose). It is reported, not counted against us.
//  - system review: every other case in Review (anything a person could read, the field check, a reason without a
//    finding). This is the R3 target: at most 3 % of the contracts, 30 in 1,000 (owner 11 Dec 16:33; aim 0).
//  - stopped (task 0331, design chat 11 Dec 20:22): a case stopped for a person (failed or stuck) is counted apart,
//    "stopped: IT", never inside system review and never hidden.
// When in doubt a case is system review, so a doubtful case counts against us, never for us. Pure: no database, no
// files; places only, never values. Tested by review-split.test.mjs.
import { overlaps } from './review-cost.mjs';

/**
 * @param cases      [{ name, inReview, stopped, fieldHeld, findings: [{ toPerson, file, page, box }] }]
 * @param unreadable [{ file, page, box }] the answer key's not_human_readable places
 * @param eraOf      the era label of a case name (or null): counts per era beside the totals
 */
/** R3 (owner 11 Dec 16:33): system review at most 30 in 1,000 contracts. */
export const TARGET_PER_THOUSAND = 30;

export function reviewSplit(cases, unreadable, eraOf = () => null) {
  const isTrue = (c) => {
    if (!c.inReview || c.fieldHeld) return false;
    const held = (c.findings ?? []).filter((f) => f.toPerson);
    if (held.length === 0) return false;
    return held.every((f) => f.file && f.page && f.box
      && unreadable.some((u) => u.file === f.file && u.page === f.page && overlaps(f.box, u.box, 0.01)));
  };
  const total = { cases: cases.length, stopped: 0, review: 0, trueReview: 0, systemReview: 0 };
  const byEra = {};
  const trueCases = [];
  for (const c of cases) {
    const era = eraOf(c.name);
    const e = era ? (byEra[era] ??= { cases: 0, review: 0, trueReview: 0, systemReview: 0 }) : null;
    if (e) e.cases++;
    if (c.stopped) { total.stopped++; continue; }
    if (!c.inReview) continue;
    const t = isTrue(c);
    for (const x of [total, e].filter(Boolean)) {
      x.review++;
      x[t ? 'trueReview' : 'systemReview']++;
    }
    if (t) trueCases.push(c.name);
  }
  const pct = (n, of) => (of ? Math.round((1000 * n) / of) / 10 : 0);
  const perThousand = (n) => (total.cases ? Math.round((1000 * n) / total.cases) : 0);
  const systemPerThousand = perThousand(total.systemReview);
  return { ...total, systemPercent: pct(total.systemReview, total.cases), trueCases: trueCases.sort(),
    systemPerThousand, truePerThousand: perThousand(total.trueReview), stoppedPerThousand: perThousand(total.stopped),
    withinTarget: systemPerThousand <= TARGET_PER_THOUSAND,
    byEra: Object.fromEntries(Object.entries(byEra).sort().map(([k, v]) => [k, { ...v, systemPercent: pct(v.systemReview, v.cases) }])) };
}

/** One line for the console and the scorecard. */
export function splitLine(s) {
  return `System review ${s.systemReview} of ${s.cases} = ${s.systemPerThousand} per 1,000 (target at most ${TARGET_PER_THOUSAND}); `
    + `true review ${s.trueReview} = ${s.truePerThousand} per 1,000 (not counted); stopped: IT ${s.stopped} = ${s.stoppedPerThousand} per 1,000`;
}

/** The per-era table (markdown), when the set has eras. */
export function splitMarkdown(s) {
  const eras = Object.entries(s.byEra);
  const lines = ['**Review, two ways** (owner 9 Dec 01:19/01:22): true review = held only on values no person can read; '
    + 'system review = the rest, the R3 target at most 30 in 1,000 contracts; stopped: IT apart (0331).', '', splitLine(s) + '.'];
  if (eras.length) {
    lines.push('', '| Era | Cases | Review | True review | System review | System % |', '|---|---|---|---|---|---|',
      ...eras.map(([era, v]) => `| ${era} | ${v.cases} | ${v.review} | ${v.trueReview} | ${v.systemReview} | ${v.systemPercent} |`));
  }
  return lines;
}
