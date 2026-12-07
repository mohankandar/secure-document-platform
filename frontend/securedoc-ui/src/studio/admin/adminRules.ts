/**
 * UI task U007: the plain-word rules of Admin › Redaction & retention and Case fields (UI spec findings 11, 12, 13,
 * 17, 23). Kept free of React so they run under `node --test`.
 */

// ---------------------------------------------------------------- durations

export interface Unit { name: string; one: string; factor: number }

/** Units for a value stored in hours. */
export const HOUR_UNITS: readonly Unit[] = [
  { name: 'hours', one: 'hour', factor: 1 },
  { name: 'days', one: 'day', factor: 24 },
];

/** Units for a value stored in minutes. */
export const MINUTE_UNITS: readonly Unit[] = [
  { name: 'minutes', one: 'minute', factor: 1 },
  { name: 'hours', one: 'hour', factor: 60 },
  { name: 'days', one: 'day', factor: 1440 },
];

/** The largest unit the stored value is a whole number of; the smallest unit otherwise. */
export function pickUnit(base: number, units: readonly Unit[]): Unit {
  const fits = units.filter((u) => Number.isInteger(base) && base >= u.factor && base % u.factor === 0);
  return fits.length ? fits[fits.length - 1] : units[0];
}

/**
 * What the person typed, in the stored unit. NaN when it is not a whole number of the stored unit (for example
 * 1.3 hours stored in minutes is 78 minutes and fine; 0.5 hours stored in hours is not), so it can never be
 * rounded into something the person did not enter.
 */
export function toBase(value: number, unit: Unit): number {
  if (!Number.isFinite(value)) return Number.NaN;
  const base = value * unit.factor;
  const rounded = Math.round(base);
  return Math.abs(base - rounded) < 1e-9 ? rounded : Number.NaN;
}

/** "72 hours", "1 day", "30 days", "90 minutes". */
export function durationText(base: number, units: readonly Unit[]): string {
  const u = pickUnit(base, units);
  const v = base / u.factor;
  return `${v} ${v === 1 ? u.one : u.name}`;
}

// ---------------------------------------------------------------- case field rules

export interface FieldRuleInput {
  validationType: string;
  exactLength?: number | null;
  minLength?: number | null;
  maxLength?: number | null;
  caseNormalization: string;
  stripSeparators: boolean;
  allowedValues: string[];
  customPattern?: string | null;
  currency?: string | null;
  sensitive?: boolean;
  multiValue?: boolean;
}

const TYPE_WORDS: Record<string, string> = {
  TEXT: 'Text',
  NUMBER: 'Whole number',
  DECIMAL: 'Number with decimals',
  MONEY: 'Amount',
  DATE: 'Date',
  DATE_TIME: 'Date and time',
  EMAIL: 'Email address',
  UUID: 'System ID',
  ADDRESS: 'US address',
  CUSTOM_PATTERN: 'Must match a set pattern',
};

/** "Numbers only" and "Letters and numbers" are a type with a pattern (the same texts as identity.ts). */
export function fieldKind(i: Pick<FieldRuleInput, 'validationType' | 'customPattern'>): string {
  if (i.validationType === 'NUMBER' && i.customPattern === '[0-9]+') return 'DIGITS';
  if (i.validationType === 'TEXT' && i.customPattern === '[A-Za-z0-9]+') return 'LETTERS_DIGITS';
  return i.validationType;
}
const KIND_WORDS: Record<string, string> = { ...TYPE_WORDS, DIGITS: 'Numbers only', LETTERS_DIGITS: 'Letters and numbers' };

const characters = (n: number) => `${n} character${n === 1 ? '' : 's'}`;

/** A case field's rule, spelled out: "Letters and numbers · 6–12 characters · saved in capitals · spaces and dashes removed". */
export function fieldRule(i: FieldRuleInput): string {
  const values = i.allowedValues.filter((v) => v.trim()).length;
  const valuesText = `one of ${values} allowed value${values === 1 ? '' : 's'}`;
  const out: string[] = [];
  if (i.validationType === 'DROPDOWN') out.push(valuesText);
  else out.push((KIND_WORDS[fieldKind(i)] ?? 'Text') + (i.validationType === 'MONEY' && i.currency ? ` in ${i.currency}` : ''));
  if (i.exactLength != null) out.push(`exactly ${characters(i.exactLength)}`);
  else if (i.minLength != null && i.maxLength != null) out.push(i.minLength === i.maxLength ? `exactly ${characters(i.minLength)}` : `${i.minLength}–${i.maxLength} characters`);
  else if (i.minLength != null) out.push(`at least ${characters(i.minLength)}`);
  else if (i.maxLength != null) out.push(`up to ${characters(i.maxLength)}`);
  if (i.multiValue) out.push('several values');
  if (i.caseNormalization === 'UPPER') out.push('saved in capitals');
  if (i.caseNormalization === 'LOWER') out.push('saved in lower case');
  if (i.stripSeparators) out.push('spaces and dashes removed');
  if (i.sensitive) out.push('sensitive');
  const text = out.join(' · ');
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/**
 * Task 0113 (U10): the allowed values as the Business Admin edits them, one per line: the code, or the code and its
 * display name as "000 = Club". The code stays what is stored, matched and searched.
 */
export function valueLines(codes: string[], names?: Record<string, string> | null): string[] {
  return codes.map((code) => (names?.[code] ? `${code} = ${names[code]}` : code));
}

/** Task 0113 (U10): the lines back to the codes, in order, and the names given (a line without "=" has none). */
export function splitValueLines(lines: string[]): { allowedValues: string[]; allowedValueNames: Record<string, string> } {
  const allowedValues: string[] = [];
  const allowedValueNames: Record<string, string> = {};
  for (const line of lines) {
    const at = line.indexOf('=');
    const code = (at < 0 ? line : line.slice(0, at)).trim();
    if (!code) continue;
    allowedValues.push(code);
    const name = at < 0 ? '' : line.slice(at + 1).trim();
    if (name) allowedValueNames[code] = name;
  }
  return { allowedValues, allowedValueNames };
}

/** Task 0115 (owner rule 2026-11-27): no file is kept longer than 7 days, delivered or not. */
export const KEEP_AT_MOST_HOURS = 7 * 24;

/** The keep period of originals against the 7-day rule; null when it is within it. Task 0141: no keep time for stopped cases. */
export function keepPeriodError(d: { originalRetentionHours: number }, limits: { maxOriginals: number }): string | null {
  if (d.originalRetentionHours > limits.maxOriginals) return `Originals can be kept for up to ${durationText(limits.maxOriginals, HOUR_UNITS)}.`;
  return null;
}
/** Task 0268 (owner 18:49/18:51): a case field's two "required" settings and whether the documents are checked for it. */
export interface RequiredInput {
  primary: boolean;
  required: boolean;
  requiredAtExport?: boolean;
  validationType: string;
  notPrintedInDocuments?: boolean;
  multiValue?: boolean;
}

/** Required at export: the main ID and every field required at intake always are. */
export function requiredAtExport(i: RequiredInput): boolean {
  return i.primary || i.required || !!i.requiredAtExport;
}

/** Checked in documents: a list code is never printed, so never checked. */
export function checkedInDocuments(i: RequiredInput): boolean {
  return i.validationType !== 'DROPDOWN' && !i.notPrintedInDocuments;
}

/** The note beside a locked "Required at export" box: "always" (main ID), "from intake", or none. */
export function exportNote(i: RequiredInput): 'always' | 'from intake' | null {
  if (i.primary) return 'always';
  return i.required ? 'from intake' : null;
}

/** Refused as the server refuses it: required at export only, but not checked in documents (design chat 20:47, answer 1). */
export function requiredAtExportIssue(i: RequiredInput & { label: string }): string | null {
  if (!requiredAtExport(i) || i.primary || i.required || checkedInDocuments(i)) return null;
  return `${i.label || 'Case field'}: required at export needs Checked in documents. LexaVault can only fill it from the documents. Make it required at intake instead, or tick Checked in documents.`;
}

/** Task 0268 (design chat 2026-12-07 01:12, Q3): Review can't take an address, a list or several values; as the server. */
export function enterableInReview(i: RequiredInput): boolean {
  return i.validationType !== 'ADDRESS' && i.validationType !== 'DROPDOWN' && !i.multiValue;
}

/** The second refusal, after requiredAtExportIssue: required at export only, for a field Review can't take. */
export function notEnterableIssue(i: RequiredInput & { label: string }): string | null {
  if (!requiredAtExport(i) || i.primary || i.required || enterableInReview(i)) return null;
  return `${i.label || 'Case field'}: can't be required at export only. An address, a list or a field with several values can't be entered in Review. Make it required at intake instead.`;
}
