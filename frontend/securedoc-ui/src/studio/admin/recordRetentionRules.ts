/**
 * How many years the entity keeps the records about the work (cases, audit, intake; never document content) after a
 * case ends. The Business admin sets 1 to 30 (7 until set); fewer years make older records due, so the card says how
 * many before it lets the change be saved. IT reads the years only.
 */

export interface RecordRetention { years: number; minYears: number; maxYears: number; defaultYears: number }
export interface RecordRetentionDue { years: number; cases: number; auditRows: number; intakeRows: number }

export const RECORD_RETENTION_WORDS = {
  title: 'Keeping records about the work',
  description: 'How long LexaVault keeps the records of each case after it ends: the case, its findings and deliveries, the audit trail and what was taken in. Documents themselves go within days.',
  field: 'Keep records for',
  saved: 'Keeping records saved.',
  acknowledge: 'I understand these records will be erased and can’t be brought back.',
  readOnly: 'Records about the work are kept for',
  checking: 'Checking what fewer years would erase…',
} as const;

export function isRecordRetention(v: unknown): v is RecordRetention {
  if (typeof v !== 'object' || v === null) return false;
  const r = v as Record<string, unknown>;
  return ['years', 'minYears', 'maxYears', 'defaultYears'].every((k) => typeof r[k] === 'number');
}

export function isRecordRetentionDue(v: unknown): v is RecordRetentionDue {
  if (typeof v !== 'object' || v === null) return false;
  const r = v as Record<string, unknown>;
  return ['years', 'cases', 'auditRows', 'intakeRows'].every((k) => typeof r[k] === 'number');
}

export function yearsText(years: number): string {
  return `${years} ${years === 1 ? 'year' : 'years'}`;
}

/** Null when the years can be saved; otherwise what is wrong, in the field's own words. */
export function yearsError(years: number, min: number, max: number): string | null {
  if (!Number.isInteger(years) || years < min || years > max) return `Enter a whole number of years from ${min} to ${max}.`;
  return null;
}

/** Only fewer years can make records due; the same or more years erase nothing earlier. */
export function needsDueCheck(savedYears: number, draftYears: number): boolean {
  return Number.isInteger(draftYears) && draftYears < savedYears;
}

export function dueTotal(due: RecordRetentionDue): number {
  return due.cases + due.auditRows + due.intakeRows;
}

function count(n: number, one: string, many: string): string {
  return `${n.toLocaleString('en-US')} ${n === 1 ? one : many}`;
}

/** The warning shown before fewer years are saved. */
export function dueSentence(due: RecordRetentionDue): string {
  if (dueTotal(due) === 0) return `With ${yearsText(due.years)}, nothing is old enough to be erased yet.`;
  const parts = [
    due.cases > 0 ? count(due.cases, 'case with all its records', 'cases with all their records') : null,
    due.auditRows > 0 ? count(due.auditRows, 'audit entry', 'audit entries') : null,
    due.intakeRows > 0 ? count(due.intakeRows, 'intake record', 'intake records') : null,
  ].filter((p): p is string => p !== null);
  const list = parts.length === 1 ? parts[0] : `${parts.slice(0, -1).join(', ')} and ${parts[parts.length - 1]}`;
  return `With ${yearsText(due.years)}, the next daily clean-up erases ${list}.`;
}

/** Save waits for the check, and for the Business admin's yes when the check found anything. */
export function saveBlocked(savedYears: number, draftYears: number, due: RecordRetentionDue | undefined, acknowledged: boolean): boolean {
  if (!needsDueCheck(savedYears, draftYears)) return false;
  if (!due || due.years !== draftYears) return true;
  return dueTotal(due) > 0 && !acknowledged;
}

/** The hint under the field. */
export function yearsHint(r: RecordRetention): string {
  return `${r.minYears} to ${r.maxYears} years after a case ends. Default: ${yearsText(r.defaultYears)}.`;
}
