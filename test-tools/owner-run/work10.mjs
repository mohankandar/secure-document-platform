// Owner 14 Dec 08:56 and design chat 09:05 (the working 10): every run of ts1w-work10 is judged on its non-ID pages only.
// ID card pages (the owner's install has the ID check flag off, so they go to manual review) stay in the 10, go to
// Review and are not counted. Per run, three numbers and one count:
//   non-ID leaks as proposed · non-ID wrong covers as proposed · contracts in system review for a non-ID reason ·
//   ID pages to review
// and every non-ID item behind them (file, page, kind, reason, trace), for queue/docs/work10/<round>.md.
// Pure: cards and the answer key's document types in, numbers and lines out. Kinds, places and reason codes only, never a
// value. Tested by work10.test.mjs.

/** An ID card page: a driver's licence, a passport data page or a national ID card, as the answer key types them. */
export function isIdType(type) {
  return /driver license copy|driving licence|passport data page|national ID card/i.test(String(type ?? ''));
}

/** file name -> true for ID card pages, from the answer key's documents. */
export function idFilesOf(expected) {
  const ids = new Set();
  for (const d of expected?.documents ?? []) if (isIdType(d.type)) ids.add(d.file);
  return ids;
}

const inReview = (d) => ['PENDING_REVIEW', 'IN_REVIEW', 'PENDING_FINAL_APPROVAL', 'APPROVED'].includes(d.status);
const stopped = (d) => d.status === 'FAILED' || Boolean(d.stuck);
export const idPageHold = (f) => f.reason === 'ID_PAGE_TO_PERSON' || f.detector === 'id-page-check';
const JUDGED = new Set(['covered', 'kept', 'missed', 'wrongly covered']);
// The contract number that starts a ts1w file name ("738613523485-01-ts-credit-app.pdf").
const contractOf = (file) => String(file).split('-')[0];
const reasonOf = (f) => [f.detector, f.reason].filter(Boolean).join(' · ') || '-';

/**
 * @param before   the before-review card (drops with findings: Review is read before anyone touched the case)
 * @param proposed the as-proposed card of the same round (files with v6 values and must-nots)
 * @param idFiles  Set of ID card page file names (idFilesOf)
 */
export function workTen(before, proposed, idFiles) {
  const leaks = [];
  const wrong = [];
  const notDelivered = new Set();
  const notScored = [];
  for (const f of proposed?.files ?? []) {
    if (idFiles.has(f.file)) continue;
    for (const v of f.v6?.values ?? []) if (v.state === 'missed') leaks.push({ file: f.file, page: v.page, kind: v.kind });
    for (const m of f.v6?.mustNot ?? []) {
      if (m.state === 'wrongly covered') wrong.push({ file: f.file, page: m.page, kind: m.what, box: m.box ?? null, finding: m.finding ?? null });
    }
    // Fail closed: a value or must-not the scorer could not judge (the file was not delivered as proposed, the reading
    // was unknown or differs) hides what it would have counted. Listed, never read as clean (B 14 Dec: run 1 hid
    // ts1w-25's 3 wrong covers by not delivering it).
    for (const x of [...(f.v6?.values ?? []), ...(f.v6?.mustNot ?? [])]) {
      if (JUDGED.has(x.state)) continue;
      if (x.state === 'not delivered') notDelivered.add(contractOf(f.file));
      else notScored.push({ file: f.file, page: x.page, kind: x.kind ?? x.what, state: x.state });
    }
  }
  const review = [];
  const idPages = new Set();
  const nonIdContracts = new Set();
  for (const d of before?.drops ?? []) {
    if (!d.packageId || stopped(d) || !inReview(d)) continue;
    for (const f of (d.findings?.list ?? []).filter((x) => x.toPerson)) {
      // A 09:37: the ID-page hold (fix/id-pages-to-person) is an ID page's own reason, wherever the key types the page.
      if (idFiles.has(f.file) || idPageHold(f)) { idPages.add(`${f.file}#${f.page}`); continue; }
      nonIdContracts.add(d.name);
      review.push({ contract: d.name, file: f.file ?? '-', page: f.page ?? '-', kind: f.kind, reason: reasonOf(f) });
    }
    // The case's field check is about the contract, never an ID page: a hold is a non-ID reason.
    if (d.fieldCheck?.state === 'HELD') {
      nonIdContracts.add(d.name);
      review.push({ contract: d.name, file: '-', page: '-', kind: 'field check', reason: 'case field check HELD' });
    }
  }
  // A contract that stops before review, or after every proposal was accepted (the check of the redacted copy, LV-RED-005),
  // is a stop: the second kind shows only in the as-proposed card.
  const stops = [...new Set([...(before?.drops ?? []), ...(proposed?.drops ?? [])]
    .filter((d) => d.packageId && stopped(d)).map((d) => d.name))].sort();
  return {
    leaks, wrong, review, stops, notDelivered: [...notDelivered].sort(), notScored,
    nonIdLeaks: leaks.length, nonIdWrong: wrong.length, nonIdReviewContracts: nonIdContracts.size, idPagesToReview: idPages.size,
  };
}

/**
 * Design chat 14 Dec 18:59: "doubtful values left visible", reported beside leaks and never inside them. A value to cover
 * that the truth marks (T27, queue/docs/readability-truth-marks.json) call "doubtful", that no reader read exactly on the
 * delivered page (scored "covered"), and that no delivered cover lies over: a person could still partly read it. Found on
 * ts1w-50's WY p1 card (a13 delivered it visible; every reader got 3 of 15 digits wrong).
 * The k-th key value on a page is the k-th scored value of that file and page (the scorer keeps the key's order); a page
 * whose counts differ is listed as not matched, never guessed. Left visible: covers lie over less than half of the key's
 * place (VISIBLE_SHARE). A value without a key place can't be judged and is listed apart.
 */
export const VISIBLE_SHARE = 0.5;
export function doubtfulLeftVisible(proposed, key, marks, idFiles) {
  const doubtful = new Map();
  for (const m of marks?.values ?? []) if (m.list === 'expected' && m.readable === 'doubtful') doubtful.set(m.id, m);
  const findings = (proposed?.drops ?? []).flatMap((d) => d.findings?.list ?? []);
  const scored = new Map();
  for (const f of proposed?.files ?? []) for (const v of f.v6?.values ?? []) {
    const k = `${f.file}#${v.page}`;
    if (!scored.has(k)) scored.set(k, []);
    scored.get(k).push(v);
  }
  const visible = [];
  const noPlace = [];
  const notMatched = new Set();
  for (const d of key?.documents ?? []) {
    const stem = d.file.replace(/^(\d+-\d+).*$/, '$1');
    const place = (i) => (d.places ?? []).find((p) => p.list === 'expected' && p.i === i)?.value_box ?? null;
    d.expected.forEach(([label, , page], i) => {
      if (!doubtful.has(`E-${stem}-${i}`)) return;
      const onPage = d.expected.map((e, j) => [e, j]).filter(([e]) => e[2] === page);
      const list = scored.get(`${d.file}#${page}`);
      if (!list) return; // the file was not scored (not in this run's set)
      if (list.length !== onPage.length) { notMatched.add(`${d.file}#${page}`); return; }
      const v = list[onPage.findIndex(([, j]) => j === i)];
      if (v.state !== 'covered') return; // missed is a leak already; other states are counted elsewhere
      const box = place(i);
      const item = { file: d.file, page, kind: v.kind, label, id: idFiles?.has(d.file) ?? false };
      if (!box) { noPlace.push(item); return; }
      // The key gives a value printed twice the first place for both: one place, counted once.
      const same = visible.some((x) => x.file === d.file && x.page === page && x.kind === v.kind && String(x.box) === String(box));
      if (!same && !coveredShare(findings, { file: d.file, page, box }, VISIBLE_SHARE)) visible.push({ ...item, box });
    });
  }
  return { visible, noPlace, notMatched: [...notMatched].sort() };
}
/** A REDACTED finding of the file and page lies over at least `share` of the box. */
function coveredShare(findings, { file, page, box }, share) {
  const area = box[2] * box[3];
  return findings.some((f) => f.file === file && f.page === page && f.status === 'REDACTED' && f.box
    && Math.max(0, Math.min(f.box[0] + f.box[2], box[0] + box[2]) - Math.max(f.box[0], box[0]))
      * Math.max(0, Math.min(f.box[1] + f.box[3], box[1] + box[3]) - Math.max(f.box[1], box[1])) >= share * area);
}

/**
 * Owner 14 Dec 19:39: a page the truth marks call "not readable" (the owner's eye, or the blind marks) is truly unreadable:
 * its Review items are true review. A contract counts as true review when every one of its non-ID Review items lies on such a
 * page; the rest stay in "review left" (goal 0). Sets w.review[i].trueReview, w.trueReviewContracts and w.reviewLeftContracts.
 */
export function markTrueReview(w, marks) {
  const unreadable = new Set((marks?.pages ?? []).filter((p) => p.mark === 'not readable').map((p) => p.id));
  const byContract = new Map();
  for (const x of w.review) {
    x.trueReview = x.file !== '-' && unreadable.has(`${x.file}#p${x.page}`);
    if (!byContract.has(x.contract)) byContract.set(x.contract, []);
    byContract.get(x.contract).push(x.trueReview);
  }
  w.trueReviewContracts = [...byContract.values()].filter((t) => t.every(Boolean)).length;
  w.reviewLeftContracts = [...byContract.values()].filter((t) => !t.every(Boolean)).length;
  return w;
}

/** The four numbers as the result block's lines. */
export function workTenBlock(w, markdown = false) {
  const rows = [
    ['Non-ID leaks as proposed', w.nonIdLeaks],
    ...(w.doubtfulVisible != null ? [['Non-ID doubtful values left visible (apart, never inside 0)', w.doubtfulVisible]] : []),
    ['Non-ID wrong covers as proposed', w.nonIdWrong],
    ...(w.nonIdWrongScorer != null ? [['  scorer\'s count before the ink check (cover box touches the key place)', w.nonIdWrongScorer]] : []),
    ['Contracts in system review for a non-ID reason', w.nonIdReviewContracts],
    ...(w.trueReviewContracts != null ? [
      ['  of which true review (every item on a not-readable page)', w.trueReviewContracts],
      ['  review left (goal 0)', w.reviewLeftContracts]] : []),
    ['ID pages to review (not counted)', w.idPagesToReview],
    ['Stopped (IT)', w.stops.length],
    ['Contracts not delivered as proposed (not scored)', w.notDelivered.length],
    ['Non-ID items not scored (unknown, reading differs ...)', w.notScored.length],
  ];
  return markdown ? ['| Measure (goal 0, 0, 0) | Result |', '|---|---|', ...rows.map(([a, b]) => `| ${a} | ${b} |`)]
    : rows.map(([a, b]) => `  ${a.padEnd(56)} ${b}`);
}

/**
 * Design chat 14 Dec 12:10: the page trace's cover list (A's `redaction.targets`, one section per cover: moment, kind, box,
 * kept digits, step). Returns [{ moment, kind, step, box }]; never a value (the section holds none).
 */
export function coversOf(traceMd) {
  const out = [];
  for (const section of String(traceMd ?? '').split(/^## /m).slice(1)) {
    if (!/^redaction\.targets\b/.test(section)) continue;
    const field = (k) => (section.match(new RegExp(`^- \\*\\*${k}\\*\\*: (.*)$`, 'm')) ?? [])[1]?.trim() ?? null;
    const nums = (field('box') ?? '').match(/-?\d+(\.\d+)?(e-?\d+)?/gi)?.map(Number) ?? [];
    out.push({ moment: field('moment'), kind: field('kind'), step: field('step'), box: nums.length === 4 ? nums : null });
  }
  return out;
}

const overlap = (a, b) => a && b && a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];

/** The steps of the covers over a place, at the last moment the trace has (FINAL before BEFORE_REVIEW). */
export function stepsAt(covers, box) {
  if (!box) return [];
  const last = covers.some((c) => c.moment === 'FINAL') ? 'FINAL' : covers.at(-1)?.moment;
  return [...new Set(covers.filter((c) => c.moment === last && overlap(c.box, box)).map((c) => `${c.step} (${c.kind})`))];
}
