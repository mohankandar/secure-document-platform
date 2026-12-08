/**
 * Task 0107: the words of the case-field check in Review (owner-approved screen "Review · case-field mismatch"). Pure
 * functions, so the words are tested without the app.
 * Task 0156 (owner 30 Nov, D19 and D20): each document's result (Matches, Close, Different, Not printed) with where it
 * was read (typed text or a scan), how many documents agree with each value, "Use this value" only for a value cleaned
 * to the field's format that a typed document shows, a reason filled in by either button, a confirmation before a
 * contract number changes, and "Match 1 of N" only with two matches or more.
 */

import { shortFileName } from './reviewRules.ts';

export interface FieldCheckPlace { documentId: string; page: number; fieldKey?: string }

/** Task 0156: one document's result for a field. */
export interface FieldCheckResult {
  documentId: string;
  result: 'MATCHES' | 'CLOSE' | 'DIFFERENT' | 'NOT_PRINTED' | 'NOT_READ' | string;
  source: 'TYPED' | 'OCR' | string | null;
  page: number | null;
  found: string | null;
}

/** Task 0156: a value the documents show, with how many agree; {@code offered} only for a typed value that fits the field. */
export interface FieldCheckValue {
  value: string;
  cleaned: string | null;
  entered: boolean;
  documents: number;
  typed: number;
  scanned: number;
  offered: boolean;
  firstDocumentId: string | null;
  firstPage: number | null;
  /**
   * Design chat 18:06 (F-c), task 0264's shape: for a value only scans show, whether both readings read exactly the same
   * characters there (null for typed and entered values). The server then sets `offered`; a missing answer counts as
   * false (fail closed).
   */
  readersAgree?: boolean | null;
}

/** Task 0156: a highlight on the page, as fractions of it. */
export interface FieldCheckBox { left: number; top: number; width: number; height: number }

export interface FieldCheckField {
  key: string;
  label: string;
  type: string;
  required: boolean;
  primary: boolean;
  sensitive: boolean;
  hidden: boolean;
  notPrinted: boolean;
  correctable: boolean;
  outcome: 'MATCHES' | 'DIFFERENT' | 'CLOSE_UNCONFIRMED' | 'NOT_PRINTED' | 'NOT_READ' | 'LOOKS_ALIKE' | 'NOT_FOUND' | 'NOT_CHECKED' | 'MISSING' | string;
  entered: string | null;
  found: string | null;
  documentsWithValue: number;
  documentsRead: number;
  places: FieldCheckPlace[];
  results?: FieldCheckResult[];
  values?: FieldCheckValue[];
}

export interface FieldCheckDocument { documentId: string; fileName: string; pageCount: number }

export interface FieldCheck {
  state: string;
  batchNumber: number;
  nextStep: 'APPROVAL' | 'EXPORT' | string;
  fields: FieldCheckField[];
  documents: FieldCheckDocument[];
  /** Task 0268 part 5: the other open case the Primary field's printed value belongs to (read only), else null. */
  otherCase?: string | null;
}

export const FIELD_CHECK_WORDS = {
  eyebrow: 'Case field check',
  // Owner 6 Dec 18:06 (F-b): the two choices, generic (no number), so they fit names too.
  save: 'Use printed value',
  keep: 'Keep case value',
  needsReason: 'Pick a reason first: it goes to the audit trail with your choice.',
  nothingCorrected: 'No printed value to use. Change a field, or choose Keep case value.',
  // Task 0186: documents never move from Review; a number that belongs to another open case is refused.
  belongsElsewhere: 'That number belongs to another open case, and documents never move from Review. Keep the case number, or reject this case.',
  hiddenValue: 'Sensitive · hidden',
  redactedCopy: 'Redacted copy',
  previous: '‹ Previous',
  nextMatch: 'Next match ›',
  noPages: 'No page to show: the documents have no redacted copy yet.',
  queueTitle: 'Case field checks',
  decidedWaits: 'Saved. The case goes on once its findings are decided.',
  // Task 0132 (D1): how an admin stops checking a field (on the check itself), the case panel's words and the Cases row.
  howToStop: "To stop checking a field, turn off 'Checked in documents' for it in Business Admin.",
  businessAdmin: 'Business Admin',
  openCheck: 'Open the case field check',
  rowStage: 'Field check',
  panelBody: 'The case waits until a person corrects the field or keeps what was entered. Nothing changes on its own.',
  panelAfterFindings: 'Then the case field check:',
  // Task 0258 (U4, canvas 0ac6c1d0 Main): the right panel of the field check.
  panelEyebrow: 'Field check · before export',
  enteredByUser: 'Entered by the user',
  inDocument: 'In document',
  where: 'Where',
  value: 'Value',
  reasonLabel: 'Reason',
  reasonNote: '(required · goes to the audit trail)',
  reasonPick: 'Pick a reason',
  kept: 'Case value kept.',
  // 0269 (artboard ReviewR10FieldCheck): the note under the one button.
  buttonNote: 'Its label follows the reason. Saved when pressed. The documents stay in this case either way.',
  // Owner 6 Dec 18:06 (F-a): the reason is picked; only Other asks for a short text.
  otherLabel: 'Other reason',
  otherPlaceholder: 'A few words',
  // Owner 6 Dec 18:06 (F-c): a scan value is used only when both readings read the same characters; else this.
  scanBlocked: 'The readers disagree on this value. Check the page, or keep the case value.',
  // Task 0268 (owner 20:57): a field required at export that has no value.
  missing: 'Missing',
  notEntered: 'Not entered. Needed before export.',
  notFound: 'Not found in the documents.',
  enterIt: 'Enter it',
  missingUsePrinted: 'This field is needed before export: use the printed value, or reject the case.',
  missingEnter: 'This field is needed before export: enter it from the documents, or reject the case.',
  missingHidden: 'This field is sensitive: a person who may see sensitive values enters it. Or reject the case.',
  // Task 0268 part 4 (owner 11:24): several fields to decide are shown one at a time.
  stepPrevious: '‹ Previous field',
  stepNext: 'Next field ›',
} as const;

/**
 * Task 0258 (U4, canvas 0ac6c1d0 Main): the field check's title in the right panel and its row in the left list:
 * "Contract number doesn't match", "Contract number and member number don't match", "3 case fields don't match".
 */
export function fieldCheckTitle(fields: Pick<FieldCheckField, 'label' | 'outcome'>[]): string {
  const missing = missingTitle(fields, '');
  if (missing) return missing;
  const open = fields.filter((f) => needsPerson(f.outcome)).map((f) => f.label.trim()).filter(Boolean);
  if (open.length === 0) return fieldCheckHeading(fields);
  if (open.length > 2) return `${open.length} case fields don't match`;
  const names = open.map((n, i) => (i === 0 ? sentenceStart(n) : inSentence(n)));
  return open.length === 1 ? `${names[0]} doesn't match` : `${names[0]} and ${names[1]} don't match`;
}

/** Task 0258 (U4 5): where a value was found, on one line: "note.pdf · page 1 · typed". */
export function foundWhere(value: Pick<FieldCheckValue, 'firstDocumentId' | 'firstPage' | 'typed' | 'documents'>,
                           documents: FieldCheckDocument[], caseNumber?: string | null): string {
  const doc = documents.find((d) => d.documentId === value.firstDocumentId);
  const parts = [doc ? shortFileName(doc.fileName, caseNumber) : 'A document'];
  if (value.firstPage) parts.push(`page ${value.firstPage}`);
  parts.push(value.typed > 0 ? 'typed' : 'scan');
  if (value.documents > 1) parts.push(`${value.documents} documents`);
  return parts.join(' · ');
}

/**
 * Task 0258 (U8), F-c: "Use printed value" is off because the only printed value was read from a scan and the readings
 * do not agree on it (or have not said so); the button says so.
 */
export function printedBlockedByScan(check: Pick<FieldCheck, 'fields'>): boolean {
  // Task 0268: a missing field has its own line (enter it, or use the printed value).
  const open = check.fields.filter((f) => needsPerson(f.outcome) && f.outcome !== 'MISSING' && !f.hidden && f.correctable);
  if (open.some((f) => offeredValues(f).length > 0)) return false;
  return open.some((f) => (f.values ?? []).some((v) => !v.entered && v.typed === 0 && v.scanned > 0 && v.readersAgree !== true));
}

/** "Use printed number" can fill in a value: a field that needs a person shows a typed value that fits its format. */
export function canUsePrinted(check: Pick<FieldCheck, 'fields'>): boolean {
  return check.fields.some((f) => needsPerson(f.outcome) && offeredValues(f).length > 0);
}

/**
 * Task 0132 (D1): the case panel's heading for a case whose field check waits: the fields concerned by name
 * ("Contract number doesn't match the documents", "Contract number and member number don't match the documents"), or
 * the count from three fields on. Never a value.
 */
export function fieldCheckWaitingHeading(fields: Pick<FieldCheckField, 'label' | 'outcome'>[]): string {
  const missing = missingTitle(fields, ': needed before export');
  if (missing) return missing;
  const open = fields.filter((f) => needsPerson(f.outcome)).map((f) => f.label.trim()).filter(Boolean);
  if (open.length === 0) return 'A case field check waits for a person';
  if (open.length > 2) return fieldCheckHeading(fields);
  const names = open.map((n, i) => (i === 0 ? sentenceStart(n) : inSentence(n)));
  return open.length === 1 ? `${names[0]} doesn't match the documents` : `${names[0]} and ${names[1]} don't match the documents`;
}
/**
 * Task 0268: a check with a missing field is named by what is missing ("Branch is missing", "Branch and region are
 * missing", "3 case fields are missing"); with missing and differing fields together, "3 case fields need a person".
 * Null when nothing is missing (the "doesn't match" words stay).
 */
function missingTitle(fields: Pick<FieldCheckField, 'label' | 'outcome'>[], after: string): string | null {
  const open = fields.filter((f) => needsPerson(f.outcome));
  const missing = open.filter((f) => f.outcome === 'MISSING').map((f) => f.label.trim()).filter(Boolean);
  if (missing.length === 0) return null;
  if (missing.length < open.length) return `${open.length} case fields need a person`;
  if (missing.length > 2) return `${missing.length} case fields are missing${after}`;
  const names = missing.map((n, i) => (i === 0 ? sentenceStart(n) : inSentence(n)));
  return missing.length === 1 ? `${names[0]} is missing${after}` : `${names[0]} and ${names[1]} are missing${after}`;
}

/** "Contract Number" in a sentence is "contract number"; a word in capitals (an acronym, "SSN") keeps them. */
const inSentence = (name: string) => name.split(/\s+/).map((w) => (w.length > 1 && w === w.toUpperCase() ? w : w.toLowerCase())).join(' ');
const sentenceStart = (name: string) => { const s = inSentence(name); return s.charAt(0).toUpperCase() + s.slice(1); };

/** "1 case field doesn't match the documents". */
export function fieldCheckHeading(fields: Pick<FieldCheckField, 'outcome'>[]): string {
  const open = fields.filter((f) => needsPerson(f.outcome)).length;
  if (open === 0) return 'Every case field matches the documents';
  const missing = fields.filter((f) => f.outcome === 'MISSING').length;
  if (missing === open) return `${open} case field${open === 1 ? ' is' : 's are'} missing`;
  if (missing > 0) return `${open} case fields need a person`;
  return `${open} case field${open === 1 ? " doesn't" : "s don't"} match the documents`;
}

/** The outcomes that hold a case (task 0156's, and those of checks recorded before it). */
export function needsPerson(outcome: string): boolean {
  return outcome === 'DIFFERENT' || outcome === 'CLOSE_UNCONFIRMED' || outcome === 'NOT_READ'
    || outcome === 'LOOKS_ALIKE' || outcome === 'NOT_FOUND' || outcome === 'MISSING';
}

/** The status pill of one row; tone follows the case colours (stopped red, delivered green). */
export function outcomeLabel(outcome: string, entered?: string | null): { text: string; tone: 'stopped' | 'delivered' | 'muted' } {
  // Task 0268 part 6 (owner): a name one or two letters off is a "Close match"; a person decides.
  if (outcome === 'CLOSE_UNCONFIRMED' && entered && /\p{L}/u.test(entered) && !/\d/.test(entered)) {
    return { text: 'Close match', tone: 'stopped' };
  }
  switch (outcome) {
    case 'DIFFERENT': return { text: "Doesn't match", tone: 'stopped' };
    case 'CLOSE_UNCONFIRMED': return { text: 'Close · check', tone: 'stopped' };
    case 'NOT_READ': return { text: 'Not read', tone: 'stopped' };
    case 'LOOKS_ALIKE': return { text: "Doesn't match", tone: 'stopped' };
    case 'NOT_FOUND': return { text: 'Not found', tone: 'stopped' };
    case 'MISSING': return { text: FIELD_CHECK_WORDS.missing, tone: 'stopped' };
    case 'MATCHES': return { text: 'Matches', tone: 'delivered' };
    case 'NOT_PRINTED': return { text: 'Not printed', tone: 'muted' };
    default: return { text: 'Not checked', tone: 'muted' };
  }
}

/**
 * Task 0156 (D20): the values "Use printed value" may fill in: offered by the server and cleaned to the field's format.
 * F-c (owner 6 Dec 18:06, task 0264): a value only scans show is offered only when both readings agree on it.
 */
export function offeredValues(field: Pick<FieldCheckField, 'values' | 'hidden' | 'correctable'>): FieldCheckValue[] {
  if (field.hidden || !field.correctable) return [];
  return (field.values ?? []).filter((v) => !v.entered && !!v.cleaned && v.offered);
}

/**
 * Owner's test 17:59 (V6): the number tried belongs to another open case. Said in view with the number, never silent.
 * Documents never move from Review (task 0186).
 */
export function belongsElsewhereLine(value: string | null): string {
  return value ? `${value} already belongs to another open case. Documents never move from Review: keep the case value, or reject this case.`
    : FIELD_CHECK_WORDS.belongsElsewhere;
}

/**
 * Task 0268 part 5 (owner 11:24): said before the person decides, when the Primary field's printed value belongs to
 * another open case: the same words as the refusal after saving. Null when it belongs to none.
 */
export function otherCaseLine(check: Pick<FieldCheck, 'fields' | 'otherCase'>): string | null {
  if (!check.otherCase) return null;
  const primary = check.fields.find((f) => f.primary && !f.hidden);
  return belongsElsewhereLine(primary ? offeredValues(primary)[0]?.cleaned ?? null : null);
}

/**
 * Owner 22:59 (0269, replaces F-a's four): the reasons in two groups; the group decides what the one button does.
 * Each "Other…" asks for a short note.
 */
export const USE_REASONS = ['Case was entered with a typo', 'Document shows the right value', 'Other… (use the printed value)'] as const;
export const KEEP_REASONS = ['Document shows an older or related value', 'Page was misread', 'Other… (keep the case value)'] as const;
export const FIELD_CHECK_REASONS = [...USE_REASONS, ...KEEP_REASONS] as const;
export type FieldCheckReason = typeof FIELD_CHECK_REASONS[number];
export const REASON_GROUPS = [
  { label: 'Use the printed value', choice: 'SAVE', reasons: USE_REASONS },
  { label: 'Keep the case value', choice: 'KEEP', reasons: KEEP_REASONS },
] as const;

/**
 * Task 0286 (owner's test 8 Dec 08:35): when the Primary field's printed value belongs to another open case, using it
 * would be refused (documents never move from Review), so the "Use the printed value" reasons are not offered: their
 * group is greyed in the dropdown and says why. Keep the case value and Reject case stay.
 */
export const OTHER_CASE_GROUP_NOTE = '(belongs to another case)';
export function usePrintedBlocked(check: Pick<FieldCheck, 'otherCase'>): boolean {
  return Boolean(check.otherCase);
}
export function reasonGroups(check: Pick<FieldCheck, 'otherCase'>): { label: string; choice: 'SAVE' | 'KEEP'; reasons: readonly FieldCheckReason[]; disabled: boolean }[] {
  const blocked = usePrintedBlocked(check);
  return REASON_GROUPS.map((g) => {
    const off = blocked && g.choice === 'SAVE';
    return { label: off ? `${g.label} ${OTHER_CASE_GROUP_NOTE}` : g.label, choice: g.choice, reasons: g.reasons, disabled: off };
  });
}

/** 0269: what the one button does for the picked reason; null before a pick. */
export function reasonChoice(picked: FieldCheckReason | null): 'SAVE' | 'KEEP' | null {
  if (!picked) return null;
  return (USE_REASONS as readonly string[]).includes(picked) ? 'SAVE' : 'KEEP';
}

/** 0269: either group's "Other…", which asks for a short note. */
export function isOtherReason(picked: FieldCheckReason | null): boolean {
  return picked === USE_REASONS[2] || picked === KEEP_REASONS[2];
}

/**
 * The reason as it goes to the audit trail, or null while it is incomplete (nothing picked, or Other with no note).
 * Owner 23:03: a pre-picked reason the reviewer left as it was is marked "(suggested)"; one they changed is as picked.
 */
export function fieldCheckReasonText(picked: FieldCheckReason | null, other: string, suggested?: FieldCheckReason | null): string | null {
  if (!picked) return null;
  if (!isOtherReason(picked)) return picked === suggested ? `${picked} (suggested)` : picked;
  const text = other.trim();
  return text ? `Other: ${text}` : null;
}

/** Characters that differ between two values (letters and digits only, capitals ignored); Infinity when far apart. */
export function charactersApart(a: string, b: string): number {
  const x = a.replace(/[^0-9a-z]/gi, '').toUpperCase();
  const y = b.replace(/[^0-9a-z]/gi, '').toUpperCase();
  if (Math.abs(x.length - y.length) > 2) return Infinity;
  let row = Array.from({ length: y.length + 1 }, (_, j) => j);
  for (let i = 1; i <= x.length; i += 1) {
    const next = [i];
    for (let j = 1; j <= y.length; j += 1) next[j] = Math.min(row[j] + 1, next[j - 1] + 1, row[j - 1] + (x[i - 1] === y[j - 1] ? 0 : 1));
    row = next;
  }
  return row[y.length];
}

/**
 * Owner 23:03 (0269): the likely reason, pre-picked, with a one-line hint under the dropdown.
 * - A typed page shows a value one or two characters from the case value: "Case was entered with a typo".
 * - The value was read from a scan only and the readers did not both agree, or a scan one character off that nothing
 *   confirms: "Page was misread".
 * - Otherwise nothing is pre-picked. Hidden (sensitive) fields never suggest anything.
 * - Task 0286: the printed value belongs to another open case: "Document shows an older or related value" (keep), before
 *   anything else, since using the printed value would be refused.
 */
export function suggestedReason(check: Pick<FieldCheck, 'fields' | 'otherCase'>): { reason: FieldCheckReason; hint: string } | null {
  if (usePrintedBlocked(check)) return { reason: KEEP_REASONS[0], hint: 'Suggested: the printed value belongs to another open case.' };
  const open = check.fields.filter((f) => needsPerson(f.outcome) && !f.hidden);
  for (const f of open) {
    if (!f.entered) continue;
    for (const v of f.values ?? []) {
      if (v.entered || v.typed === 0) continue;
      const apart = charactersApart(v.cleaned ?? v.value, f.entered);
      if (apart === 1 || apart === 2) {
        const digits = /^[\d\s-]+$/.test(f.entered) && /^[\d\s-]+$/.test(v.value);
        const what = digits ? (apart === 1 ? 'one digit differs' : 'two digits differ') : (apart === 1 ? 'one character differs' : 'two characters differ');
        return { reason: USE_REASONS[0], hint: `Suggested: ${what} on a typed page.` };
      }
    }
  }
  for (const f of open) {
    const scanOnly = (f.values ?? []).some((v) => !v.entered && v.typed === 0 && v.scanned > 0 && v.readersAgree !== true);
    if (f.outcome === 'CLOSE_UNCONFIRMED' || scanOnly) {
      return { reason: KEEP_REASONS[1], hint: 'Suggested: the value was read from a scan, and the readers were not sure of it.' };
    }
  }
  return null;
}

/** Task 0156 (D20): the Primary field (the contract number) is about to change. */
export function changesPrimary(fields: Pick<FieldCheckField, 'key' | 'primary'>[], changed: Record<string, string>): FieldCheckField['key'] | null {
  return fields.find((f) => f.primary && changed[f.key] !== undefined)?.key ?? null;
}

/** Task 0156 (D20): "Match 1 of 3"; the pager is shown only with two matches or more. */
export function matchCounter(at: number, count: number): string | null {
  if (count < 2) return null;
  return `Match ${Math.max(0, at) + 1} of ${count}`;
}

/** The line under what was found: "2 of 4 documents · page 1, page 3" or "Not printed in documents · not checked". */
export function foundLine(field: FieldCheckField): string {
  if (field.outcome === 'NOT_CHECKED') return field.notPrinted ? 'Not printed in documents · not checked' : 'Not checked';
  if (field.outcome === 'NOT_PRINTED') return 'Not printed in the documents';
  if (field.outcome === 'MISSING' && field.places.length === 0) return FIELD_CHECK_WORDS.notFound;
  if (field.outcome === 'NOT_FOUND' || field.outcome === 'NOT_READ') {
    return field.documentsRead === 0 || field.outcome === 'NOT_READ' ? 'The case has no readable document'
      : `Not in any of the ${field.documentsRead} document${field.documentsRead === 1 ? '' : 's'}`;
  }
  if (field.outcome === 'LOOKS_ALIKE' || field.outcome === 'DIFFERENT' || field.outcome === 'CLOSE_UNCONFIRMED' || field.outcome === 'MISSING') {
    const docs = new Set(field.places.map((p) => p.documentId)).size;
    const pages = field.places.map((p) => `page ${p.page}`).join(', ');
    return `${docs} of ${field.documentsRead} document${field.documentsRead === 1 ? '' : 's'}${pages ? ` · ${pages}` : ''}`;
  }
  return `${field.documentsWithValue} of ${field.documentsRead} document${field.documentsRead === 1 ? '' : 's'}`;
}

/** The values to send with Save: only those changed from what was entered. */
export function changedValues(fields: Pick<FieldCheckField, 'key' | 'entered' | 'correctable' | 'hidden'>[],
                              edits: Record<string, string>): Record<string, string> {
  const out: Record<string, string> = {};
  for (const field of fields) {
    if (!field.correctable || field.hidden) continue;
    const edited = edits[field.key];
    if (edited === undefined) continue;
    if (edited.trim() !== (field.entered ?? '').trim()) out[field.key] = edited.trim();
  }
  return out;
}

const shownOutcome = (outcome: string) => outcome === 'LOOKS_ALIKE' || outcome === 'DIFFERENT' || outcome === 'CLOSE_UNCONFIRMED'
  || outcome === 'MISSING';

/**
 * Task 0268 (owner 20:57): a missing field the reviewer types in: only when no usable printed value was found, never a
 * hidden (sensitive) one, and only a field Review can take (an address, a list or several values can't be).
 */
export function enterable(field: Pick<FieldCheckField, 'outcome' | 'values' | 'hidden' | 'correctable'>): boolean {
  return field.outcome === 'MISSING' && !field.hidden && field.correctable && offeredValues(field).length === 0;
}

/**
 * Task 0268: the line under the button while a field is missing, which also refuses Keep case value: there is nothing to
 * keep. Null when nothing is missing.
 */
export function missingLine(check: Pick<FieldCheck, 'fields'>): string | null {
  const missing = check.fields.filter((f) => f.outcome === 'MISSING');
  if (missing.length === 0) return null;
  if (missing.some((f) => f.hidden || (!enterable(f) && offeredValues(f).length === 0))) return FIELD_CHECK_WORDS.missingHidden;
  return missing.some(enterable) ? FIELD_CHECK_WORDS.missingEnter : FIELD_CHECK_WORDS.missingUsePrinted;
}

/**
 * Task 0268: what Save sends for the missing fields: the printed value where one is offered, else what was typed. A
 * missing field left empty is named (the server would refuse it too); never a value in that text.
 */
export function missingValues(check: Pick<FieldCheck, 'fields'>, typed: Record<string, string>):
    { values: Record<string, string>; empty: string | null } {
  const values: Record<string, string> = {};
  for (const f of check.fields.filter((x) => x.outcome === 'MISSING')) {
    const offer = offeredValues(f)[0]?.cleaned;
    const entered = (typed[f.key] ?? '').trim();
    if (offer) values[f.key] = offer;
    else if (enterable(f) && entered) values[f.key] = entered;
    else return { values: {}, empty: f.label };
  }
  return { values, empty: null };
}

/**
 * Task 0268 part 4 (owner 11:24, step-through): the fields a person decides, in order. With two or more, the panel shows
 * one at a time; the fields that need nobody stay listed under it. One decision is still sent for all of them.
 */
export function decisionSteps<T extends Pick<FieldCheckField, 'key' | 'outcome'>>(fields: T[]): T[] {
  return fields.filter((f) => needsPerson(f.outcome));
}

/** "Field 1 of 3"; null with fewer than two fields to decide (no step-through then). */
export function stepCounter(step: number, steps: number): string | null {
  if (steps < 2) return null;
  const at = Math.min(Math.max(step, 0), steps - 1);
  return `Field ${at + 1} of ${steps}`;
}

/** Task 0268 part 4: the step of the first missing field Save can't fill yet, so the panel shows it; else null. */
export function firstEmptyStep(check: Pick<FieldCheck, 'fields'>, typed: Record<string, string>): number | null {
  const steps = decisionSteps(check.fields);
  const at = steps.findIndex((f) => f.outcome === 'MISSING' && !offeredValues(f as FieldCheckField)[0]?.cleaned
    && (typed[f.key] ?? '').trim() === '');
  return at < 0 ? null : at;
}

/** Where the page viewer starts: the first difference's page, else the first document's first page. */
export function firstPlace(check: Pick<FieldCheck, 'fields' | 'documents'>): FieldCheckPlace | null {
  for (const field of check.fields) {
    if (shownOutcome(field.outcome) && field.places.length > 0) return { ...field.places[0], fieldKey: field.key };
  }
  const doc = check.documents[0];
  return doc ? { documentId: doc.documentId, page: 1 } : null;
}

/** Every place where a value differs, in order, for Previous / Next match ("Match 1 of N"). */
export function matchPlaces(fields: Pick<FieldCheckField, 'key' | 'outcome' | 'places'>[]): FieldCheckPlace[] {
  const out: FieldCheckPlace[] = [];
  for (const field of fields) {
    if (!shownOutcome(field.outcome)) continue;
    for (const p of field.places) {
      if (!out.some((o) => o.documentId === p.documentId && o.page === p.page)) out.push({ ...p, fieldKey: field.key });
    }
  }
  return out;
}

/** Task 0258 (U4 11): the line above the page: "01-note.pdf · page 1 of 2" (the full name on hover). */
export function pageCaption(doc: FieldCheckDocument | undefined, page: number, caseNumber?: string | null): string {
  if (!doc) return FIELD_CHECK_WORDS.redactedCopy;
  return `${shortFileName(doc.fileName, caseNumber)} · page ${page}${doc.pageCount > 0 ? ` of ${doc.pageCount}` : ''}`;
}


