// Task 0183 (owner 3 Dec 09:50): what each benchmark report must show, per set and in total: leaks and over-redaction,
// each with the finding at the value's place (detector, reason); the cases to Review and what each reason code and
// detector costs (the cases it alone sends to Review); the run time and the FIND/VISION waits. Pure functions over what
// owner-run scored: no database, no files. Values are matched in memory by the caller and never reach these results.

/** Page boxes are [left, top, width, height] as shares of the page (0..1), as findings store them. */
export function overlaps(a, b, margin = 0.002) {
  if (!a || !b) return false;
  return a[0] - margin < b[0] + b[2] && b[0] - margin < a[0] + a[2] && a[1] - margin < b[1] + b[3] && b[1] - margin < a[1] + a[3];
}

const condense = (s) => String(s ?? '').toLowerCase().replace(/[^a-z0-9]/g, '');

/**
 * The place of a value among a page's OCR words ({text, box}, in reading order): the shortest run of at most six words
 * whose letters and digits, run together, hold the value's. Null when OCR did not read it (a short value, under 4
 * letters and digits, is never placed: it would match too much).
 */
export function placeOfValue(words, value) {
  const v = condense(value);
  if (v.length < 4 || !words?.length) return null;
  let best = null;
  for (let i = 0; i < words.length; i++) {
    let joined = '';
    for (let j = i; j < Math.min(words.length, i + 6); j++) {
      joined += condense(words[j].text);
      if (!joined.includes(v)) continue;
      // A run with extra words before the value is longer than the one that starts later: the shortest wins.
      const run = words.slice(i, j + 1);
      if (!best || run.length < best.length) best = run;
      break;
    }
  }
  if (!best) return null;
  const left = Math.min(...best.map((w) => w.box[0]));
  const top = Math.min(...best.map((w) => w.box[1]));
  const right = Math.max(...best.map((w) => w.box[0] + w.box[2]));
  const bottom = Math.max(...best.map((w) => w.box[1] + w.box[3]));
  return [left, top, right - left, bottom - top];
}

/**
 * Task 0199 (design chat 4 Dec 04:24): the place of a value inside the one OCR word that holds it, by its share of the
 * word's letters and digits: a passport's machine-readable line is one word in fixed-width type, so the number's place is
 * its own part of the line, not the whole line. A value over several words: {@link placeOfValue}. Null when not read.
 */
export function placeInWord(words, value) {
  const v = condense(value);
  if (v.length < 4 || !words?.length) return null;
  const one = words.find((x) => condense(x.text).includes(v));
  if (!one) return placeOfValue(words, value);
  // Each place of the word counts, fillers ("<") and marks too: they take their width in fixed-width type.
  const raw = String(one.text);
  const kept = [];
  for (let i = 0; i < raw.length; i++) if (/[a-z0-9]/i.test(raw[i])) kept.push(i);
  const at = condense(raw).indexOf(v);
  const first = kept[at];
  const last = kept[at + v.length - 1];
  const [l, t, w, h] = one.box;
  return [l + (w * first) / raw.length, t, (w * (last - first + 1)) / raw.length, h];
}

/**
 * Task 0203 (design chat 4 Dec 08:47): the place of a value on the original page, for judging over-redaction by place.
 * As {@link placeInWord}; when OCR read none of the page's runs exactly, a run of at most six words that holds the value
 * with one character read wrong, dropped or added (a stamp across "(563)" read "(663)", across "555" read "§55"), for values of 7 or more letters and digits, and
 * only when exactly one place on the page matches so (two candidates: null, the caller keeps its reading test).
 */
export function placeNear(words, value) {
  const exact = placeInWord(words, value);
  if (exact) return exact;
  const v = condense(value);
  if (v.length < 7 || !words?.length) return null;
  const runs = [];
  for (let i = 0; i < words.length; i++) {
    let joined = '';
    for (let j = i; j < Math.min(words.length, i + 6); j++) {
      joined += condense(words[j].text);
      if (joined.length >= v.length - 1 && oneOff(joined, v)) { runs.push([i, j]); break; }
    }
  }
  // A run that holds a shorter matching run is that run, with words before it.
  const minimal = runs.filter(([i, j]) => !runs.some(([a, b]) => (a > i && b <= j) || (a >= i && b < j)));
  if (minimal.length !== 1) return null;
  const run = words.slice(minimal[0][0], minimal[0][1] + 1);
  const left = Math.min(...run.map((w) => w.box[0]));
  const top = Math.min(...run.map((w) => w.box[1]));
  const right = Math.max(...run.map((w) => w.box[0] + w.box[2]));
  const bottom = Math.max(...run.map((w) => w.box[1] + w.box[3]));
  return [left, top, right - left, bottom - top];
}

/**
 * {@code text} holds {@code v} with at most one edit: a character read wrong, dropped (a stamp's "§" for a digit, which
 * condensing removes) or added.
 */
function oneOff(text, v) {
  for (const len of [v.length, v.length - 1, v.length + 1]) {
    for (let s = 0; s + len <= text.length; s++) if (withinOneEdit(text.slice(s, s + len), v)) return true;
  }
  return false;
}

function withinOneEdit(a, b) {
  if (a === b) return true;
  if (Math.abs(a.length - b.length) > 1) return false;
  let i = 0;
  while (i < a.length && i < b.length && a[i] === b[i]) i++;
  if (a.length === b.length) return a.slice(i + 1) === b.slice(i + 1);
  return a.length > b.length ? a.slice(i + 1) === b.slice(i) : a.slice(i) === b.slice(i + 1);
}

/**
 * Task 0199: a covered finding (REDACTED, with a box) on the page lies over at least {@code share} of the place: the value
 * there was covered, whatever a reader of the delivered copy makes of the line around it.
 */
export function coveredAt(findings, { file, page, box }, share = 0.5) {
  if (!box) return false;
  const area = box[2] * box[3];
  if (area <= 0) return false;
  return (findings ?? []).some((f) => f.file === file && f.page === page && f.status === 'REDACTED' && f.box
    && (Math.max(0, Math.min(f.box[0] + f.box[2], box[0] + box[2]) - Math.max(f.box[0], box[0]))
      * Math.max(0, Math.min(f.box[1] + f.box[3], box[1] + box[3]) - Math.max(f.box[1], box[1]))) >= share * area);
}

/**
 * The finding at a value's place: a finding of the same file and page whose box overlaps the place, the value's own kind
 * first. Without a place, the findings of that kind on the page (for a leak: the one that should have covered it).
 * Returns { kind, detector, status, reason, by } or null; never a value.
 */
export function attribute(findings, { file, page, kind, box }) {
  const onPage = (findings ?? []).filter((f) => f.file === file && f.page === page);
  const pick = (list) => list.find((f) => f.kind === kind) ?? list[0];
  const describe = (f, by) => (f ? { kind: f.kind, detector: f.detector || '-', status: f.status, reason: f.reason || '', by } : null);
  if (box) return describe(pick(onPage.filter((f) => f.box && overlaps(f.box, box))), 'place');
  return describe(onPage.find((f) => f.kind === kind), 'kind on page');
}

/** One line for a listed leak or over-redaction: the finding there, or why none is named. */
export function findingText(item) {
  if (item.finding) {
    const f = item.finding;
    return `${f.kind} · ${f.detector} · ${f.status}${f.reason ? ` · ${f.reason}` : ''}${f.by === 'kind on page' ? ' (no place: same kind on the page)' : ''}`;
  }
  if (item.finding === undefined) return 'not attributed (a scorecard from before task 0183)';
  return item.placed === false ? 'no finding; value not placed by OCR' : 'no finding there';
}

const inReviewOf = (c) => ['PENDING_REVIEW', 'IN_REVIEW'].includes(c.status) || (c.findings?.toPerson ?? 0) > 0
  || c.fieldCheck?.state === 'HELD';

/**
 * Cases to Review and the cost of each reason. A cause is a reason code with its detector (a finding waiting for a
 * person), or the case field check holding the case. Per cause: the items, the cases it is in, and the cases it alone
 * sends to Review. A field-check hold trap (a case built to be held, {@code holdTraps}) held only by the field check is
 * listed apart and not counted; other field-check holds count, listed apart too.
 */
export function reviewCost(cases, holdTraps = []) {
  const causes = new Map();
  const inReview = [];
  const fieldCheckHolds = [];
  let counted = 0;
  for (const c of cases) {
    if (!inReviewOf(c)) continue;
    inReview.push(c.name);
    const keys = new Set();
    for (const f of (c.findings?.list ?? []).filter((x) => x.toPerson)) {
      const key = `${f.reason || 'no reason given'}\t${f.detector || '-'}`;
      keys.add(key);
      const k = causes.get(key) ?? { reason: f.reason || 'no reason given', detector: f.detector || '-', items: 0, cases: new Set(), alone: new Set() };
      k.items++;
      k.cases.add(c.name);
      causes.set(key, k);
    }
    const held = c.fieldCheck?.state === 'HELD';
    const trap = holdTraps.some((t) => c.name.startsWith(t));
    if (held) fieldCheckHolds.push({ drop: c.name, trap, only: keys.size === 0 });
    if (keys.size === 1 && !held) causes.get([...keys][0]).alone.add(c.name);
    if (!(held && trap && keys.size === 0)) counted++;
  }
  const rows = [...causes.values()].map((k) => ({ reason: k.reason, detector: k.detector, items: k.items,
    cases: [...k.cases].sort(), alone: [...k.alone].sort() }))
    .sort((a, b) => b.alone.length - a.alone.length || b.cases.length - a.cases.length || b.items - a.items
      || a.reason.localeCompare(b.reason) || a.detector.localeCompare(b.detector));
  return { cases: cases.length, inReview: inReview.length, counted, fieldCheckHolds, rows, names: inReview.sort() };
}

/**
 * The PIPELINE_STATUS lines of the app log (every 2 minutes while there is work): per stage the most jobs waiting at
 * once and the mean over the lines. Counts only.
 */
export function pipelineWaits(log) {
  const lines = [...String(log ?? '').matchAll(/PIPELINE_STATUS((?: \w+=waiting:\d+\/running:\d+)+)/g)].map((m) => m[1]);
  const byStage = {};
  for (const line of lines) {
    for (const [, stage, waiting] of line.matchAll(/(\w+)=waiting:(\d+)\/running:\d+/g)) {
      const s = (byStage[stage] ??= { max: 0, sum: 0, lines: 0 });
      s.max = Math.max(s.max, Number(waiting));
      s.sum += Number(waiting);
      s.lines++;
    }
  }
  return { lines: lines.length, byStage: Object.fromEntries(Object.entries(byStage)
    .map(([k, s]) => [k, { max: s.max, mean: Math.round((s.sum / s.lines) * 10) / 10 }])) };
}

/**
 * One set's benchmark figures from a round's scorecards: {@code before} (before review) and {@code proposed} (as
 * proposed, may be null). Leaks are the values still readable in a delivered file, before review and as proposed;
 * over-redaction the must-not values wrongly covered (sets with must-not values) or the controls flagged (sets with
 * controls).
 */
export function setFigures(before, proposed, holdTraps = []) {
  const leaksOf = (card) => (card?.files ?? []).flatMap((f) => (f.leaks ?? []).map((l) => ({ file: f.file, ...l })));
  const over = (card) => {
    const must = (card?.files ?? []).flatMap((f) => (f.v6?.mustNot ?? []).filter((m) => m.state === 'wrongly covered')
      .map((m) => ({ file: f.file, page: m.page, kind: m.what, finding: m.finding, placed: m.placed })));
    const controls = (card?.controls ?? []).flatMap((c) => c.flagged.map((x) => ({ file: c.file, page: x.page, kind: `${x.kind} (control: ${c.control})`,
      finding: { kind: x.kind, detector: x.detector || '-', status: x.status || '-', reason: x.reason || '', by: 'control' } })));
    return [...must, ...controls];
  };
  const cases = (before?.drops ?? []).filter((d) => d.packageId);
  const stage = (name) => before?.timing?.stages?.find((s) => s.stage === name) ?? null;
  return {
    set: before?.set ?? '?', round: before?.round ?? '?', commit: before?.commit ?? '?',
    leaksBefore: leaksOf(before), leaksProposed: proposed ? leaksOf(proposed) : null,
    overBefore: over(before), overProposed: proposed ? over(proposed) : null,
    review: reviewCost(cases, holdTraps),
    roundSeconds: before?.timing?.roundSeconds ?? null,
    find: stage('FIND'), vision: stage('VISION'), waits: before?.timing?.waits ?? null,
  };
}

const list = (items) => items.map((x) => `| ${x.file} | ${x.page ?? '?'} | ${x.kind} | ${x.by ? x.by.join(', ') : '-'} | ${findingText(x)} |`);

/** A set's figures as Markdown. */
export function setMarkdown(f, heading = `Set ${f.set}`) {
  const r = f.review;
  const lines = [`## ${heading} · round ${f.round} · commit \`${f.commit}\``, '',
    `Leaks: **${f.leaksBefore.length}** before review${f.leaksProposed ? `, **${f.leaksProposed.length}** as proposed` : ''}. `
      + `Over-redaction: **${f.overBefore.length}** before review${f.overProposed ? `, **${f.overProposed.length}** as proposed` : ''}. `
      + `Cases to Review: **${r.counted} of ${r.cases}**${r.inReview !== r.counted ? ` (${r.inReview - r.counted} field-check hold trap(s) not counted)` : ''}.`, ''];
  const leaks = f.leaksProposed ? [...f.leaksBefore, ...f.leaksProposed.filter((x) => !f.leaksBefore.some((y) => y.file === x.file && y.page === x.page && y.kind === x.kind))] : f.leaksBefore;
  if (leaks.length) lines.push('**Leaks** (value to cover still readable)', '', '| File | Page | Kind | Read by | Finding at its place (kind · detector · status · reason) |', '|---|---|---|---|---|', ...list(leaks), '');
  const over = f.overProposed ? [...f.overBefore, ...f.overProposed.filter((x) => !f.overBefore.some((y) => y.file === x.file && y.page === x.page && y.kind === x.kind))] : f.overBefore;
  if (over.length) lines.push('**Over-redaction** (must-not value covered)', '', '| File | Page | What | Read by | Finding at its place (kind · detector · status · reason) |', '|---|---|---|---|---|', ...list(over), '');
  lines.push('**Review cost** (before review; ranked by the cases each cause alone sends to Review)', '',
    '| Reason code | Detector | Items | Cases | Cases it alone sends to Review |', '|---|---|---|---|---|',
    ...r.rows.map((x) => `| ${x.reason} | ${x.detector} | ${x.items} | ${x.cases.length} | ${x.alone.length}${x.alone.length ? `: ${x.alone.join(', ')}` : ''} |`), '');
  if (r.fieldCheckHolds.length) {
    lines.push(`Field-check holds (apart): ${r.fieldCheckHolds.map((h) => `${h.drop}${h.trap ? ' (hold trap' + (h.only ? ', not counted)' : ', counted: it has findings too)') : ' (counted)'}`).join('; ')}.`, '');
  }
  const w = f.waits?.byStage ?? {};
  lines.push(`Time: first job queued to last job done ${f.roundSeconds ?? '-'} s. `
    + `FIND: ${f.find ? `${f.find.jobs} jobs, working ${f.find.working ?? '-'} s, waiting ${f.find.waiting ?? '-'} s` : '-'}`
    + `${w.FIND ? `, most waiting at once ${w.FIND.max} (mean ${w.FIND.mean})` : ''}. `
    + `VISION: ${f.vision ? `${f.vision.jobs} jobs, working ${f.vision.working ?? '-'} s, waiting ${f.vision.waiting ?? '-'} s` : '-'}`
    + `${w.VISION ? `, most waiting at once ${w.VISION.max} (mean ${w.VISION.mean})` : ''}.`
    + (f.waits ? ` (${f.waits.lines} PIPELINE_STATUS lines.)` : ''), '');
  return lines;
}

/**
 * The benchmark across sets: per set and in total, against the round-8 targets (owner 3 Dec 09:21 and 09:44): 0 leaks,
 * 0 over-redaction, at most 12% of the cases to Review (owner 4 Dec 20:11; 10% from 17:37, 1 in 100 before; field-check hold traps not
 * counted). A set marked {@code apart}
 * (design chat 4 Dec 17:15: `v6d-layered`, the same documents as v6d with a scanner's text layer) is scored and shown
 * on its own and left out of the totals, the targets and the summed review cost.
 */
/** The share of a benchmark's cases that may go to Review, in percent (owner 4 Dec 20:11; was 10). */
export const REVIEW_SHARE_PERCENT = 12;

export function benchmarkMarkdown(all, title = 'Benchmark') {
  const sets = all.filter((s) => !s.apart);
  const apart = all.filter((s) => s.apart);
  const sum = (fn) => sets.reduce((n, s) => n + fn(s), 0);
  const leaks = (s) => Math.max(s.leaksBefore.length, s.leaksProposed?.length ?? 0);
  const over = (s) => Math.max(s.overBefore.length, s.overProposed?.length ?? 0);
  const total = { leaks: sum(leaks), over: sum(over), review: sum((s) => s.review.counted), cases: sum((s) => s.review.cases),
    seconds: sum((s) => s.roundSeconds ?? 0) };
  // Owner 4 Dec 20:11: at most 12% of the cases (16 of 138); 10% from 17:37, 1 in 100 before.
  const allowed = Math.floor((total.cases * REVIEW_SHARE_PERCENT) / 100);
  const met = total.leaks === 0 && total.over === 0 && total.review <= allowed;
  // The cost across sets: the same cause summed.
  const causes = new Map();
  for (const s of sets) for (const r of s.review.rows) {
    const key = `${r.reason}\t${r.detector}`;
    const k = causes.get(key) ?? { reason: r.reason, detector: r.detector, items: 0, cases: [], alone: [] };
    k.items += r.items;
    k.cases.push(...r.cases);
    k.alone.push(...r.alone);
    causes.set(key, k);
  }
  const ranked = [...causes.values()].sort((a, b) => b.alone.length - a.alone.length || b.cases.length - a.cases.length || b.items - a.items);
  const lines = [`# ${title}`, '',
    `Targets (owner 3 Dec 09:21, 09:44; 4 Dec 17:37, 20:11): 0 leaks and 0 over-redaction on every set, before review and as proposed; at most ${REVIEW_SHARE_PERCENT}% of the cases to Review (field-check hold traps not counted); then speed.`, '',
    '| Set | Round | Cases | Leaks (before review / as proposed) | Over-redaction (before / as proposed) | To Review | Time (s) |', '|---|---|---|---|---|---|---|',
    ...sets.map((s) => `| ${s.set} | ${s.round} | ${s.review.cases} | ${s.leaksBefore.length} / ${s.leaksProposed?.length ?? '-'} | ${s.overBefore.length} / ${s.overProposed?.length ?? '-'} | ${s.review.counted} | ${s.roundSeconds ?? '-'} |`),
    `| **Total** | | **${total.cases}** | **${total.leaks}** | **${total.over}** | **${total.review}** (at most ${allowed}) | ${total.seconds} |`, '',
    `Targets: ${met ? '**met**' : '**not met**'} (leaks ${total.leaks}, over-redaction ${total.over}, to Review ${total.review} of ${total.cases}).`, '',
    '## Review cost, all sets', '', '| Reason code | Detector | Items | Cases | Cases it alone sends to Review |', '|---|---|---|---|---|',
    ...ranked.map((x) => `| ${x.reason} | ${x.detector} | ${x.items} | ${x.cases.length} | ${x.alone.length}${x.alone.length ? `: ${x.alone.join(', ')}` : ''} |`), ''];
  if (apart.length) {
    lines.push('## Reported apart (not in the totals or the targets)', '',
      '| Set | Round | Cases | Leaks (before review / as proposed) | Over-redaction (before / as proposed) | To Review | Time (s) |', '|---|---|---|---|---|---|---|',
      ...apart.map((s) => `| ${s.set} | ${s.round} | ${s.review.cases} | ${s.leaksBefore.length} / ${s.leaksProposed?.length ?? '-'} | ${s.overBefore.length} / ${s.overProposed?.length ?? '-'} | ${s.review.counted} | ${s.roundSeconds ?? '-'} |`), '');
  }
  for (const s of sets) lines.push(...setMarkdown(s));
  for (const s of apart) lines.push(...setMarkdown(s, `Set ${s.set} (apart)`));
  lines.push('Values are never shown here: files, pages, kinds, detectors and codes only.', '');
  return lines.join('\n');
}
