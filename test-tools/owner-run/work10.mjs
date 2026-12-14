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
const reasonOf = (f) => [f.detector, f.reason].filter(Boolean).join(' · ') || '-';

/**
 * @param before   the before-review card (drops with findings: Review is read before anyone touched the case)
 * @param proposed the as-proposed card of the same round (files with v6 values and must-nots)
 * @param idFiles  Set of ID card page file names (idFilesOf)
 */
export function workTen(before, proposed, idFiles) {
  const leaks = [];
  const wrong = [];
  for (const f of proposed?.files ?? []) {
    if (idFiles.has(f.file)) continue;
    for (const v of f.v6?.values ?? []) if (v.state === 'missed') leaks.push({ file: f.file, page: v.page, kind: v.kind });
    for (const m of f.v6?.mustNot ?? []) if (m.state === 'wrongly covered') wrong.push({ file: f.file, page: m.page, kind: m.what });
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
  const stops = (before?.drops ?? []).filter((d) => d.packageId && stopped(d)).map((d) => d.name);
  return {
    leaks, wrong, review, stops,
    nonIdLeaks: leaks.length, nonIdWrong: wrong.length, nonIdReviewContracts: nonIdContracts.size, idPagesToReview: idPages.size,
  };
}

/** The four numbers as the result block's lines. */
export function workTenBlock(w, markdown = false) {
  const rows = [
    ['Non-ID leaks as proposed', w.nonIdLeaks],
    ['Non-ID wrong covers as proposed', w.nonIdWrong],
    ['Contracts in system review for a non-ID reason', w.nonIdReviewContracts],
    ['ID pages to review (not counted)', w.idPagesToReview],
    ['Stopped (IT)', w.stops.length],
  ];
  return markdown ? ['| Measure (goal 0, 0, 0) | Result |', '|---|---|', ...rows.map(([a, b]) => `| ${a} | ${b} |`)]
    : rows.map(([a, b]) => `  ${a.padEnd(48)} ${b}`);
}
