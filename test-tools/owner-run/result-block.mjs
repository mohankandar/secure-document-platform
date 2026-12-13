// Names (owner 12 Dec 15:44): first check = the clerk and assistants, second check = the manager; the manager's vision
// modes are "Flagged items" and "Full read" (today's), and its checklist (burn check, re-read, patterns) is always on.
// Owner 12 Dec 11:35 (design chat 11:38): one standard result block for every test run reported to him, per set:
//   Leaks · Wrong covers (over-redaction) · Covered · Review: system / true · Stopped (IT) ·
//   First check alone: Review + misses · With final check: Review + what it caught.
// "First check" is everything before the final check of the finished file; the final check's items carry the detector
// "final-check". A case in Review is counted for the first check when it holds at least one item from another detector
// or its case field check held it; a case held only by final-check items is the final check's.
// Misses of the first check alone can only be measured with the final check's vision re-read off
// (--final-check-vision off, task 0338: test licence only): then they are the leaks as scored.
// Pure: cards in, lines out. Places and counts only, never values. Tested by result-block.test.mjs.

export const FINAL_CHECK = 'final-check';

/**
 * The app's STARTUP_SETTINGS line in its log: null while it is not written yet, else { finalCheckVision } with the
 * value it names (on | off-for-tests), or null for a jar from before task 0338.
 */
export function finalCheckVisionOf(log) {
  const line = String(log).match(/STARTUP_SETTINGS[^"\n]*/);
  if (!line) return null;
  const m = line[0].match(/\bfinalCheckVision=([\w-]+)/);
  return { finalCheckVision: m ? m[1] : null };
}

const inReview = (d) => ['PENDING_REVIEW', 'IN_REVIEW', 'PENDING_FINAL_APPROVAL', 'APPROVED'].includes(d.status);
const stoppedOf = (d) => d.status === 'FAILED' || Boolean(d.stuck);

/**
 * @param before  the before-review card (drops with findings, v6 with reviewSplit, totals)
 * @param proposed the as-proposed card of the same round, or null
 * @param finalCheckVision 'on' or 'off' (the round's --final-check-vision)
 */
export function resultBlock(before, proposed = null, finalCheckVision = 'on') {
  const cases = (before?.drops ?? []).filter((d) => d.packageId);
  let firstReview = 0;
  let finalOnlyReview = 0;
  let finalItems = 0;
  for (const d of cases) {
    if (stoppedOf(d) || !inReview(d)) continue;
    const person = (d.findings?.list ?? []).filter((f) => f.toPerson);
    const final = person.filter((f) => f.detector === FINAL_CHECK);
    finalItems += final.length;
    const held = d.fieldCheck?.state === 'HELD';
    if (held || person.length > final.length) firstReview++;
    else if (final.length) finalOnlyReview++;
  }
  const split = before?.v6?.reviewSplit ?? null;
  const v = before?.v6 ?? null;
  const p = proposed?.v6 ?? null;
  const leaksBefore = before?.totals?.leaks ?? 0;
  const leaksProposed = proposed ? proposed.totals?.leaks ?? 0 : null;
  return {
    set: before?.set ?? '?', finalCheckVision,
    leaksBefore, leaksProposed,
    wrongBefore: v ? v.wronglyCovered : before?.totals?.controlsFlagged ?? null,
    wrongProposed: p ? p.wronglyCovered : proposed ? proposed.totals?.controlsFlagged ?? null : null,
    mustNot: v?.mustNot ?? null,
    coveredBefore: v?.covered ?? null, coveredProposed: p?.covered ?? null, values: v?.values ?? null,
    systemReview: split ? split.systemReview : null, trueReview: split ? split.trueReview : null,
    cases: cases.length,
    // Cards from before 0331's split have no stopped count: count the failed or stuck cases.
    stopped: split?.stopped ?? cases.filter(stoppedOf).length,
    firstReview, finalOnlyReview, finalItems,
    reviewAll: firstReview + finalOnlyReview,
    // With the vision re-read off, what the first check misses is what is left readable, as scored.
    misses: finalCheckVision === 'off' ? (leaksProposed ?? leaksBefore) : null,
  };
}

/** The block as plain lines (console) or Markdown (scorecard). */
export function resultBlockLines(b, markdown = false) {
  const both = (x, y) => `${x ?? '-'} before review${y == null ? '' : ` · ${y} as proposed`}`;
  const rows = [
    ['Leaks', both(b.leaksBefore, b.leaksProposed)],
    ['Wrong covers (over-redaction)', `${both(b.wrongBefore, b.wrongProposed)}${b.mustNot != null ? ` (of ${b.mustNot} must-not)` : ''}`],
    ['Covered', b.values != null ? `${b.coveredBefore} of ${b.values} before review${b.coveredProposed != null ? ` · ${b.coveredProposed} as proposed` : ''}` : '-'],
    ['Review: system / true', b.systemReview != null ? `${b.systemReview} / ${b.trueReview} of ${b.cases}` : `${b.reviewAll} of ${b.cases} (no answer key split)`],
    ['Stopped (IT)', String(b.stopped)],
    ['Clerk and assistants alone (first check)', b.finalCheckVision === 'off'
      ? `Review ${b.reviewAll} · misses ${b.misses} (the leaks as scored, vision re-read off)`
      : `Review ${b.firstReview} · misses: measured only with the manager's vision off`],
    ['With the manager (second check)', b.finalCheckVision === 'off'
      ? `manager's vision off in this test run · its checklist held ${b.finalItems} item(s), ${b.finalOnlyReview} case(s) alone`
      : `Review ${b.reviewAll} · it caught ${b.finalItems} item(s), sending ${b.finalOnlyReview} case(s) to Review alone`],
  ];
  const title = `Result block · set ${b.set} · manager's vision ${b.finalCheckVision === 'off' ? 'OFF (test run)' : 'Full read'}`;
  if (markdown) return [`**${title}**`, '', '| Measure | Result |', '|---|---|', ...rows.map(([k, x]) => `| ${k} | ${x} |`), ''];
  return [title, ...rows.map(([k, x]) => `  ${(k + ':').padEnd(42)}${x}`)];
}
