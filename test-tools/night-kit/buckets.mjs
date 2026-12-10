// Task 0299: the night kit's reconciliation rules. Every dropped document lands in exactly one bucket; anything
// that cannot be placed is UNACCOUNTED, and anything taken in twice is a DOUBLE. Pure functions over rows the
// collector (reconcile.mjs) reads from the test database and the watched folder. Counts and codes only, never a value.

export const DELIVERED = 'delivered';
export const IN_REVIEW = 'in Review';
export const STOPPED = 'stopped';
export const REFUSED = 'refused at intake';
export const CLOSED = 'closed by a person';
export const WORKING = 'still working';
export const UNACCOUNTED = 'UNACCOUNTED';
export const BUCKETS = [DELIVERED, IN_REVIEW, STOPPED, REFUSED, CLOSED, WORKING, UNACCOUNTED];

const REVIEW_STATUSES = new Set(['PENDING_REVIEW', 'IN_REVIEW', 'PENDING_FINAL_APPROVAL']);
const WORKING_STATUSES = new Set(['CREATED', 'SUBMITTED', 'PROCESSING']);
const OPEN_JOB = new Set(['READY', 'RUNNING', 'WAITING_RETRY']);

/** The watched-folder drop id of a case folder: as WatchedFolderDropReference (folder key, the first 12 hex of SHA-256). */
export async function dropReference(folderName, folderKey = 'installed') {
  const { createHash } = await import('node:crypto');
  return `${folderKey}/${createHash('sha256').update(folderName, 'utf8').digest('hex').slice(0, 12)}`;
}

/**
 * Where one case (its package) stands. Returns { bucket, code } for the whole case; documents inherit it.
 * A COMPLETED case counts as delivered only with an export record: a case marked done that never reached the
 * destination is unaccounted, never delivered.
 */
export function caseState(pkg, jobs, exports, incidents) {
  const open = jobs.filter((j) => OPEN_JOB.has(j.status));
  if (pkg.status === 'COMPLETED') {
    return exports.length > 0 ? { bucket: DELIVERED } : { bucket: UNACCOUNTED, code: 'COMPLETED without an export record' };
  }
  if (REVIEW_STATUSES.has(pkg.status)) return { bucket: IN_REVIEW };
  if (pkg.status === 'FAILED') {
    const stopped = jobs.filter((j) => j.lvCode).sort((a, b) => String(b.updatedAt).localeCompare(String(a.updatedAt)));
    const code = stopped[0]?.lvCode ?? incidents.map((i) => i.reason).filter(Boolean).sort().at(-1);
    return { bucket: STOPPED, code: code ?? 'no code recorded' };
  }
  if (pkg.status === 'REJECTED' || pkg.status === 'CANCELLED') return { bucket: CLOSED, code: pkg.status };
  if (WORKING_STATUSES.has(pkg.status) || open.length > 0) return { bucket: WORKING, code: pkg.status };
  return { bucket: UNACCOUNTED, code: `status ${pkg.status}` };
}

/**
 * Reconciles the drops against the database.
 * drops: [{ case, drop (the folder name dropped; the case name when left out), reference, files: [name] }]
 * db: { observations: [{ reference, status, packageId, code }], packages: [{ id, status }],
 *       documents: [{ packageId, fileName }], jobs: [{ packageId, status, lvCode, updatedAt }],
 *       exports: [{ packageId, cycle }], incidents: [{ packageId, reason }], jobDoubles: number }
 * folders: { processing: [folder name], incoming: [folder name] }: what is still in _processing and in the root.
 */
export function reconcile(drops, db, folders = { processing: [], incoming: [] }) {
  const by = (list, key) => list.reduce((m, r) => m.set(r[key], [...(m.get(r[key]) ?? []), r]), new Map());
  const obs = by(db.observations, 'reference');
  const pkgs = new Map(db.packages.map((p) => [p.id, p]));
  const docs = by(db.documents, 'packageId');
  const jobs = by(db.jobs, 'packageId');
  const exps = by(db.exports, 'packageId');
  const incs = by(db.incidents, 'packageId');
  const inProcessing = new Set(folders.processing ?? []);
  const inIncoming = new Set(folders.incoming ?? []);
  const cases = [];
  const doubles = [];
  for (const d of drops) {
    const seen = obs.get(d.reference) ?? [];
    const packageIds = [...new Set(seen.map((o) => o.packageId).filter(Boolean))];
    const one = (bucket, code) => ({ case: d.case, packageId: packageIds.length === 1 ? packageIds[0] : null, documents: d.files.length, bucket, code,
      intake: packageIds.length === 1 ? pkgs.get(packageIds[0])?.intakeType ?? null : null });
    let row;
    if (packageIds.length > 1) {
      doubles.push({ case: d.case, what: `${packageIds.length} cases for one drop` });
    }
    if (packageIds.length === 0) {
      const refused = seen.find((o) => o.status === 'REJECTED' || o.status === 'DUPLICATE');
      if (refused) row = one(REFUSED, refused.code ?? refused.status);
      else if (inProcessing.has(d.drop ?? d.case)) row = one(UNACCOUNTED, 'left in _processing');
      else if (seen.some((o) => o.status === 'WAITING_FOR_TRIGGER')) row = one(WORKING, 'waiting for its trigger file');
      else if (inIncoming.has(d.drop ?? d.case)) row = one(WORKING, 'not picked up yet');
      else row = one(UNACCOUNTED, 'never seen by intake');
    } else {
      const id = packageIds[0];
      const pkg = pkgs.get(id);
      if (!pkg) row = one(UNACCOUNTED, 'case missing');
      else {
        const state = caseState(pkg, jobs.get(id) ?? [], exps.get(id) ?? [], incs.get(id) ?? []);
        row = one(state.bucket, state.code);
        // Each dropped file must be exactly one document of the case; a missing one is unaccounted, unless the
        // case is still being taken in.
        const names = (docs.get(id) ?? []).map((x) => x.fileName);
        let missing = 0;
        for (const f of d.files) {
          const n = names.filter((x) => x === f).length;
          if (n === 0) missing++;
          if (n > 1) doubles.push({ case: d.case, what: `a file taken in ${n} times` });
        }
        const extra = names.filter((x) => !d.files.includes(x)).length;
        if (extra > 0) doubles.push({ case: d.case, what: `${extra} documents that were not dropped` });
        if (missing > 0 && state.bucket !== WORKING) row = { ...row, missing };
        const cycles = (exps.get(id) ?? []).map((e) => e.cycle);
        const twice = cycles.filter((c, i) => cycles.indexOf(c) !== i).length;
        if (twice > 0) doubles.push({ case: d.case, what: 'an export cycle recorded twice' });
      }
    }
    cases.push(row);
  }
  if (db.jobDoubles > 0) doubles.push({ case: '(all)', what: `${db.jobDoubles} stage jobs done twice` });
  return { ...summarise(cases, doubles), routingSkipped: db.routingSkipped ?? 0 };
}

function summarise(cases, doubles) {
  const totals = Object.fromEntries(BUCKETS.map((b) => [b, 0]));
  const byCode = {};
  let documentsIn = 0;
  for (const c of cases) {
    documentsIn += c.documents;
    // Documents missing from a finished case are unaccounted; the rest of the case keeps its bucket.
    const missing = c.missing ?? 0;
    totals[c.bucket] += c.documents - missing;
    totals[UNACCOUNTED] += missing;
    if (c.code && (c.bucket === STOPPED || c.bucket === REFUSED || c.bucket === UNACCOUNTED || c.bucket === WORKING)) {
      const key = `${c.bucket}|${c.code}`;
      byCode[key] = byCode[key] ?? { bucket: c.bucket, code: c.code, cases: 0, documents: 0 };
      byCode[key].cases++;
      byCode[key].documents += c.documents;
    }
  }
  // Task 0307 (R12): the same buckets for live and migration cases, when the app records the type.
  let byIntake = null;
  if (cases.some((c) => c.intake)) {
    byIntake = {};
    for (const c of cases) {
      const key = c.intake ?? 'NO_CASE';
      byIntake[key] = byIntake[key] ?? Object.fromEntries(BUCKETS.map((b) => [b, 0]));
      const missing = c.missing ?? 0;
      byIntake[key][c.bucket] += c.documents - missing;
      byIntake[key][UNACCOUNTED] += missing;
    }
  }
  const sum = BUCKETS.reduce((s, b) => s + totals[b], 0);
  if (sum !== documentsIn) throw new Error(`buckets add up to ${sum}, not ${documentsIn}`);
  return {
    cases: cases.length,
    documentsIn,
    totals,
    byIntake,
    byCode: Object.values(byCode).sort((a, b) => b.documents - a.documents || a.code.localeCompare(b.code)),
    doubles,
    perCase: cases,
    ok: totals[UNACCOUNTED] === 0 && doubles.length === 0,
  };
}
