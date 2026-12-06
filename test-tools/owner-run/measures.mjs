// Task 0166: the test strategy's measures (LV-Test-Strategy v2 §4) per set and kind, as one table the design chat can
// paste. Pure functions over what owner-run already scored: no database, no files, no values (kinds, counts, places).

/** Page boxes are [left, top, width, height] as shares of the page (0..1), as findings store them. */
export function boxOnValue(red, expected) {
  if (!red || !expected) return false;
  const [l, t, w, h] = expected;
  const [rl, rt, rw, rh] = red;
  const cx = l + w / 2;
  const cy = t + h / 2;
  const centre = cx >= rl && cx <= rl + rw && cy >= rt && cy <= rt + rh;
  const ix = Math.max(0, Math.min(l + w, rl + rw) - Math.max(l, rl));
  const iy = Math.max(0, Math.min(t + h, rt + rh) - Math.max(t, rt));
  return centre && ix * iy >= 0.5 * w * h;
}

/**
 * Box accuracy for the values that carry an expected box: a covered value is "on its value" when some redaction box of a
 * finding on the same file and page covers the expected box's centre and overlaps it by half; "off" otherwise. Values
 * without an expected box, or not covered, are not measured.
 */
export function boxAccuracy(values, findings) {
  const out = {};
  for (const v of values) {
    if (!v.box || v.state !== 'covered') continue;
    const k = (out[v.kind] ??= { on: 0, off: 0 });
    const boxes = findings.filter((f) => f.file === v.file && f.page === v.page && f.box).map((f) => f.box);
    if (boxes.some((b) => boxOnValue(b, v.box))) k.on++;
    else k.off++;
  }
  return out;
}

/**
 * Page checks on pages with nothing to find: a page check (UNREAD_PAGE) on a page that holds no expected value of a kind
 * turned on. Values without a page count on every page of their file.
 */
export function falsePageChecks(findings, values, kindsOn, expectedPageChecks = []) {
  const on = new Set(kindsOn);
  return findings.filter((f) => f.kind === 'UNREAD_PAGE').filter((f) => !values.some((v) => v.file === f.file
    && (v.page == null || v.page === f.page) && on.has(v.kind)))
    .filter((f) => !expectedPageChecks.some((e) => e.file === f.file && e.page === f.page)).length;
}

/** Findings sent to a person, by kind and reason (the finding's reason code where stored, else Review's reason). */
export function personReasons(findings) {
  const out = {};
  for (const f of findings.filter((x) => x.toPerson)) {
    const k = (out[f.kind] ??= {});
    const reason = f.reason || 'no reason given';
    k[reason] = (k[reason] ?? 0) + 1;
  }
  return out;
}

/** Task 0166: where the reasons to a person came from, counted (the column exists since 0105 but may be empty). */
export function reasonSourceOf(findings) {
  const toPerson = findings.filter((f) => f.toPerson);
  const own = toPerson.filter((f) => f.reasonFrom === 'finding').length;
  if (!toPerson.length) return 'no finding went to a person';
  if (own === toPerson.length) return "the finding's reason code";
  if (!own) return "Review's reason: the build stored no reason code on these findings";
  return `the finding's reason code for ${own}, Review's reason for ${toPerson.length - own}`;
}

const count = (list, test) => list.filter(test).length;

/**
 * The measures of one scorecard. {@code now}: the scorecard (files with leaks; v6 values with their state; findings);
 * {@code first}: the before-review scorecard of the same round when {@code now} is the as-proposed one, else null.
 * Returns rows per kind and the set's lines.
 */
export function measures({ now, first, kindsOn, values, findings, firstFindings, mustNot, traps, timing, cases, reasonSource,
  expectedPerson = [], expectedPageChecks = [] }) {
  const before = first ?? now;
  const beforeFindings = first ? firstFindings : findings;
  const kinds = [...new Set([...kindsOn, ...values.map((v) => v.kind), ...findings.map((f) => f.kind)])]
    .filter((k) => k !== 'UNREAD_PAGE').sort();
  const reasons = personReasons(beforeFindings);
  const boxes = boxAccuracy(values, findings);
  const leaksOf = (card, kind) => card.files.reduce((n, f) => n + count(f.leaks, (l) => l.kind === kind), 0);
  const valuesOf = (card) => card.files.flatMap((f) => f.v6?.values ?? []);
  const rows = kinds.map((kind) => {
    const on = kindsOn.includes(kind);
    const mine = values.filter((v) => v.kind === kind);
    const firstValues = valuesOf(before).filter((v) => v.kind === kind);
    const nowValues = valuesOf(now).filter((v) => v.kind === kind);
    return {
      kind, on, values: mine.length,
      leaksBefore: on ? leaksOf(before, kind) : null,
      leaksProposed: on && first ? leaksOf(now, kind) : null,
      coveredAutomatically: on && firstValues.length ? count(firstValues, (v) => v.state === 'covered') : null,
      toPerson: reasons[kind] ?? {},
      coveredWhileOff: !on && nowValues.length ? count(nowValues, (v) => v.state === 'covered') : null,
      box: boxes[kind] ?? null,
    };
  });
  const seconds = cases.map((c) => c.seconds).filter((s) => s != null).sort((a, b) => a - b);
  // Task 0166 (v7x): values that must reach a person (with the reason) and pages that must be checked, before review.
  const personHere = (e) => beforeFindings.some((f) => f.toPerson && f.file === e.file && f.page === e.page && f.kind === e.kind);
  const checkHere = (e) => beforeFindings.some((f) => f.kind === 'UNREAD_PAGE' && f.file === e.file && f.page === e.page);
  return {
    rows,
    expectedPerson: expectedPerson.length ? { total: expectedPerson.length, reached: count(expectedPerson, personHere),
      byReason: expectedPerson.reduce((o, e) => ({ ...o, [e.reason]: (o[e.reason] ?? 0) + 1 }), {}) } : null,
    expectedPageChecks: expectedPageChecks.length ? { total: expectedPageChecks.length, there: count(expectedPageChecks, checkHere) } : null,
    mustNot: mustNot ? { total: mustNot.length, wronglyCovered: count(mustNot, (m) => m.state === 'wrongly covered'),
      readingDiffers: count(mustNot, (m) => m.state === 'reading differs') } : null,
    falsePageChecks: falsePageChecks(beforeFindings, values, kindsOn, expectedPageChecks),
    pageChecks: count(beforeFindings, (f) => f.kind === 'UNREAD_PAGE'),
    traps: traps?.length ? { ok: count(traps, (t) => t.ok), total: traps.length } : null,
    visionPages: timing?.visionPages ?? null,
    roundSeconds: timing?.roundSeconds ?? null,
    caseMedianSeconds: seconds.length ? seconds[Math.floor(seconds.length / 2)] : null,
    reasonSource,
  };
}

const cell = (x) => (x == null ? '-' : String(x));
const reasonText = (r) => Object.entries(r).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).map(([k, n]) => `${k} ${n}`).join(', ') || '0';

/** The measures as Markdown: one table per kind, then the set's lines. */
export function measuresMarkdown(m, setName) {
  const lines = [`## Measures (task 0166, LV-Test-Strategy §4) · set ${setName}`, '',
    'Per kind. Leaks: values still readable in a delivered file, before review and as proposed (the stand-in reviewer). '
    + 'Covered automatically: before anyone touched the case. To a person: findings sent to Review, by reason '
    + `(${m.reasonSource}). Covered while off: values of a kind the entity has off that were covered anyway. `
    + 'Box: covered values whose redaction box sits on the value (centre covered, half overlapped) / not; "-" where the '
    + 'expected file has no boxes.', '',
    '| Kind | On | Values | Leaks before review | Leaks as proposed | Covered automatically | To a person (reason n) | Covered while off | Box on / off |',
    '|---|---|---|---|---|---|---|---|---|'];
  for (const r of m.rows) {
    lines.push(`| ${r.kind} | ${r.on ? 'yes' : 'no'} | ${r.values} | ${cell(r.leaksBefore)} | ${cell(r.leaksProposed)} | `
      + `${cell(r.coveredAutomatically)} | ${reasonText(r.toPerson)} | ${cell(r.coveredWhileOff)} | `
      + `${r.box ? `${r.box.on} / ${r.box.off}` : '-'} |`);
  }
  lines.push('', '| Set | |', '|---|---|',
    `| Must-not values wrongly covered | ${m.mustNot ? `${m.mustNot.wronglyCovered} of ${m.mustNot.total}` : '-'} |`,
    // Task 0235: its own row, never counted as kept silently.
    `| Must-not values kept, reading differs (placed nowhere, no cover, read only on the original) | ${m.mustNot ? `${m.mustNot.readingDiffers ?? 0} of ${m.mustNot.total}` : '-'} |`,
    `| False page checks (a page check on a page with no value of a kind turned on, none expected) | ${m.falsePageChecks} of ${m.pageChecks} page checks |`,
    ...(m.expectedPerson ? [`| Expected to reach a person (${reasonText(m.expectedPerson.byReason)}) | ${m.expectedPerson.reached} of ${m.expectedPerson.total} reached a person on their page |`] : []),
    ...(m.expectedPageChecks ? [`| Expected page checks | ${m.expectedPageChecks.there} of ${m.expectedPageChecks.total} there |`] : []),
    `| Field-check traps as expected | ${m.traps ? `${m.traps.ok} of ${m.traps.total}` : '-'} |`,
    `| Pages read by the vision model | ${cell(m.visionPages)} |`,
    `| Time: first job queued to last job done (s) | ${cell(m.roundSeconds)} |`,
    `| Time: median case, dropped to settled (s) | ${cell(m.caseMedianSeconds)} |`, '');
  return lines;
}
