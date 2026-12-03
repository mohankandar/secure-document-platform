/**
 * Task 0107: the words of the case-field check in Review (owner-approved screen "Review · case-field mismatch"). Pure
 * functions, so the words are tested without the app.
 * Task 0156 (owner 30 Nov, D19 and D20): each document's result (Matches, Close, Different, Not printed) with where it
 * was read (typed text or a scan), how many documents agree with each value, "Use this value" only for a value cleaned
 * to the field's format that a typed document shows, a reason filled in by either button, a confirmation before a
 * contract number changes, and "Match 1 of N" only with two matches or more.
 */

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
  outcome: 'MATCHES' | 'DIFFERENT' | 'CLOSE_UNCONFIRMED' | 'NOT_PRINTED' | 'NOT_READ' | 'LOOKS_ALIKE' | 'NOT_FOUND' | 'NOT_CHECKED' | string;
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
}

export const FIELD_CHECK_WORDS = {
  eyebrow: 'Case field check',
  /** Task 0186 (mock-up): under the field check's two buttons. */
  documentsStay: 'The documents stay in this case whatever you choose.',
  lead: 'Checked before export. Use the number printed in the documents, or keep the case number; either way the case then moves on to its next step. Nothing changes on its own, and the documents stay in this case.',
  columns: ['Case field', 'Entered', 'Found in the documents', 'Check'] as const,
  useFound: 'Use this value',
  reason: 'Reason (required for either choice · goes to the audit trail)',
  // Task 0186 (owner design 1 Dec): the two choices, as the Review item names them.
  save: 'Use printed number',
  keep: 'Keep case number',
  needsReason: 'Write a reason first: it goes to the audit trail with your choice.',
  nothingCorrected: 'No printed number to use. Change a field, or choose Keep case number.',
  // Task 0186: documents never move from Review; a number that belongs to another open case is refused.
  belongsElsewhere: 'That number belongs to another open case, and documents never move from Review. Keep the case number, or reject this case.',
  hiddenValue: 'Sensitive · hidden',
  redactedCopy: 'Redacted copy',
  previous: '‹ Previous',
  nextMatch: 'Next match ›',
  noPages: 'No page to show: the documents have no redacted copy yet.',
  queueTitle: 'Case field checks',
  decidedGoesOn: 'Saved. The case moves on to its next step.',
  decidedWaits: 'Saved. The case goes on once its findings are decided.',
  // Task 0132 (D1): how an admin stops checking a field (on the check itself), the case panel's words and the Cases row.
  howToStop: "To stop checking a field, turn off 'Printed in documents' for it in Business Admin.",
  businessAdmin: 'Business Admin',
  openCheck: 'Open the case field check',
  rowStage: 'Field check',
  panelBody: 'The case waits until a person corrects the field or keeps what was entered. Nothing changes on its own.',
  panelAfterFindings: 'Then the case field check:',
  // Task 0156 (D20).
  documentsHeading: 'Each document',
  scanOnlyNotOffered: 'Read only from a scan: not offered as a correction.',
  notOfferedFormat: "Doesn't fit the field's format: not offered.",
  confirmChangeConsequence: 'The case number changes; the documents stay in this case. The change and your reason go to the audit trail.',
  confirmChangeLabel: 'Change it',
} as const;

/**
 * Task 0132 (D1): the case panel's heading for a case whose field check waits: the fields concerned by name
 * ("Contract number doesn't match the documents", "Contract number and member number don't match the documents"), or
 * the count from three fields on. Never a value.
 */
export function fieldCheckWaitingHeading(fields: Pick<FieldCheckField, 'label' | 'outcome'>[]): string {
  const open = fields.filter((f) => needsPerson(f.outcome)).map((f) => f.label.trim()).filter(Boolean);
  if (open.length === 0) return 'A case field check waits for a person';
  if (open.length > 2) return fieldCheckHeading(fields);
  const names = open.map((n, i) => (i === 0 ? sentenceStart(n) : inSentence(n)));
  return open.length === 1 ? `${names[0]} doesn't match the documents` : `${names[0]} and ${names[1]} don't match the documents`;
}
/** "Contract Number" in a sentence is "contract number"; a word in capitals (an acronym, "SSN") keeps them. */
const inSentence = (name: string) => name.split(/\s+/).map((w) => (w.length > 1 && w === w.toUpperCase() ? w : w.toLowerCase())).join(' ');
const sentenceStart = (name: string) => { const s = inSentence(name); return s.charAt(0).toUpperCase() + s.slice(1); };

/** "1 case field doesn't match the documents". */
export function fieldCheckHeading(fields: Pick<FieldCheckField, 'outcome'>[]): string {
  const open = fields.filter((f) => needsPerson(f.outcome)).length;
  if (open === 0) return 'Every case field matches the documents';
  return `${open} case field${open === 1 ? " doesn't" : "s don't"} match the documents`;
}

/** The outcomes that hold a case (task 0156's, and those of checks recorded before it). */
export function needsPerson(outcome: string): boolean {
  return outcome === 'DIFFERENT' || outcome === 'CLOSE_UNCONFIRMED' || outcome === 'NOT_READ'
    || outcome === 'LOOKS_ALIKE' || outcome === 'NOT_FOUND';
}

/** The status pill of one row; tone follows the case colours (stopped red, delivered green). */
export function outcomeLabel(outcome: string): { text: string; tone: 'stopped' | 'delivered' | 'muted' } {
  switch (outcome) {
    case 'DIFFERENT': return { text: "Doesn't match", tone: 'stopped' };
    case 'CLOSE_UNCONFIRMED': return { text: 'Close · check', tone: 'stopped' };
    case 'NOT_READ': return { text: 'Not read', tone: 'stopped' };
    case 'LOOKS_ALIKE': return { text: "Doesn't match", tone: 'stopped' };
    case 'NOT_FOUND': return { text: 'Not found', tone: 'stopped' };
    case 'MATCHES': return { text: 'Matches', tone: 'delivered' };
    case 'NOT_PRINTED': return { text: 'Not printed', tone: 'muted' };
    default: return { text: 'Not checked', tone: 'muted' };
  }
}

/** Task 0156: one document's result in words, with where it was read: "Different · typed text", "Close · scan". */
export function resultLabel(result: Pick<FieldCheckResult, 'result' | 'source'>): string {
  const from = result.source === 'TYPED' ? ' · typed text' : result.source === 'OCR' ? ' · scan' : '';
  switch (result.result) {
    case 'MATCHES': return `Matches${from}`;
    case 'CLOSE': return `Close${from}`;
    case 'DIFFERENT': return `Different${from}`;
    case 'NOT_READ': return 'Not read';
    default: return 'Not printed';
  }
}

/** Task 0156: how many documents show a value, and how they were read: "2 documents · 1 typed, 1 scan". */
export function agreementLine(value: Pick<FieldCheckValue, 'documents' | 'typed' | 'scanned'>): string {
  if (value.documents === 0) return 'No document';
  const parts = [value.typed > 0 ? `${value.typed} typed` : '', value.scanned > 0 ? `${value.scanned} scan${value.scanned === 1 ? '' : 's'}` : '']
    .filter(Boolean);
  return `${value.documents} document${value.documents === 1 ? '' : 's'}${parts.length ? ` · ${parts.join(', ')}` : ''}`;
}

/** Task 0156 (D20): the values "Use this value" may fill in: cleaned to the field's format, shown by a typed document. */
export function offeredValues(field: Pick<FieldCheckField, 'values' | 'hidden' | 'correctable'>): FieldCheckValue[] {
  if (field.hidden || !field.correctable) return [];
  return (field.values ?? []).filter((v) => !v.entered && v.offered && !!v.cleaned);
}

/** Task 0156 (D20): why a found value is not offered, or null when it is. */
export function notOfferedWhy(value: FieldCheckValue): string | null {
  if (value.entered || value.offered) return null;
  if (!value.cleaned) return FIELD_CHECK_WORDS.notOfferedFormat;
  if (value.typed === 0) return FIELD_CHECK_WORDS.scanOnlyNotOffered;
  return null;
}

/** Task 0156 (D20): the reason "Use this value" fills in: "Corrected to the number printed in note.pdf, page 2". */
export function correctedReason(value: Pick<FieldCheckValue, 'firstDocumentId' | 'firstPage'>, documents: FieldCheckDocument[]): string {
  const doc = documents.find((d) => d.documentId === value.firstDocumentId);
  if (!doc) return 'Corrected to the number printed in the documents';
  return `Corrected to the number printed in ${doc.fileName}${value.firstPage ? `, page ${value.firstPage}` : ''}`;
}

/**
 * Task 0156 (D20): the reason "Keep as entered" fills in when a document supports what was entered: "Kept as entered:
 * matches note.pdf (typed); the scanned page was read differently". Empty when no document supports it: the person
 * writes why (an override of the documents).
 */
export function keptReason(fields: FieldCheckField[], documents: FieldCheckDocument[]): string {
  const parts: string[] = [];
  for (const field of fields) {
    if (!needsPerson(field.outcome)) continue;
    const entered = (field.values ?? []).find((v) => v.entered);
    if (!entered || entered.documents === 0) return '';
    const doc = documents.find((d) => d.documentId === entered.firstDocumentId);
    const how = entered.typed > 0 ? 'typed' : 'scan';
    const scansDiffer = (field.results ?? []).some((r) => r.source === 'OCR' && (r.result === 'CLOSE' || r.result === 'DIFFERENT'));
    parts.push(`matches ${doc ? doc.fileName : 'a document'} (${how})${scansDiffer ? '; the scanned page was read differently' : ''}`);
  }
  return parts.length ? `Kept as entered: ${parts.join('; ')}` : '';
}

/** Task 0156 (D20): the question before a contract number changes: "Change contract 610050223890 to 610050223891?". */
export function contractChangeQuestion(from: string | null, to: string): string {
  return from ? `Change contract ${from} to ${to}?` : `Change the contract number to ${to}?`;
}

/** Task 0186: the confirmation before a case field other than the contract number changes. */
export function fieldChangeQuestion(count: number): string {
  return count === 1 ? 'Change this case field?' : `Change these ${count} case fields?`;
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

/** The small line under a field's name: "Required · 12 characters", "Optional", "Required · list". */
export function fieldHint(field: Pick<FieldCheckField, 'required' | 'primary' | 'type' | 'entered'>): string {
  const need = field.required || field.primary ? 'Required' : 'Optional';
  if (field.type === 'DROPDOWN') return `${need} · list`;
  const length = field.entered?.replace(/\s/g, '').length ?? 0;
  if ((field.type === 'TEXT' || field.type === 'NUMBER' || field.type === 'CUSTOM_PATTERN') && length > 0 && /\d/.test(field.entered ?? '')) {
    return `${need} · ${length} character${length === 1 ? '' : 's'}`;
  }
  return need;
}

/** The line under what was found: "2 of 4 documents · page 1, page 3" or "Not printed in documents · not checked". */
export function foundLine(field: FieldCheckField): string {
  if (field.outcome === 'NOT_CHECKED') return field.notPrinted ? 'Not printed in documents · not checked' : 'Not checked';
  if (field.outcome === 'NOT_PRINTED') return 'Not printed in the documents';
  if (field.outcome === 'NOT_FOUND' || field.outcome === 'NOT_READ') {
    return field.documentsRead === 0 || field.outcome === 'NOT_READ' ? 'The case has no readable document'
      : `Not in any of the ${field.documentsRead} document${field.documentsRead === 1 ? '' : 's'}`;
  }
  if (field.outcome === 'LOOKS_ALIKE' || field.outcome === 'DIFFERENT' || field.outcome === 'CLOSE_UNCONFIRMED') {
    const docs = new Set(field.places.map((p) => p.documentId)).size;
    const pages = field.places.map((p) => `page ${p.page}`).join(', ');
    return `${docs} of ${field.documentsRead} document${field.documentsRead === 1 ? '' : 's'}${pages ? ` · ${pages}` : ''}`;
  }
  return `${field.documentsWithValue} of ${field.documentsRead} document${field.documentsRead === 1 ? '' : 's'}`;
}

/** "Next: export" or "Next: approval", beside the buttons. */
export function nextStepLine(nextStep: string): string {
  return nextStep === 'APPROVAL' ? 'Next: approval before export' : 'Next: export';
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

const shownOutcome = (outcome: string) => outcome === 'LOOKS_ALIKE' || outcome === 'DIFFERENT' || outcome === 'CLOSE_UNCONFIRMED';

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

/** The line above the page: "Redacted copy · 01-loan-application.pdf · page 1 of 2". */
export function pageCaption(doc: FieldCheckDocument | undefined, page: number): string {
  if (!doc) return FIELD_CHECK_WORDS.redactedCopy;
  return `${FIELD_CHECK_WORDS.redactedCopy} · ${doc.fileName} · page ${page}${doc.pageCount > 0 ? ` of ${doc.pageCount}` : ''}`;
}

/**
 * Task 0186 (owner mock-up ReviewByPage): the case field check as a Review item: its name, the "Found" line and the
 * reason, from the first field that needs a person. A hidden field names no value.
 */
export interface FieldCheckItem { kind: string; found: string; why: string; canUsePrinted: boolean }

export function fieldCheckItem(check: Pick<FieldCheck, 'fields' | 'documents'>): FieldCheckItem {
  const field = check.fields.find((f) => needsPerson(f.outcome)) ?? check.fields[0];
  const canUsePrinted = check.fields.some((f) => needsPerson(f.outcome) && offeredValues(f).length > 0);
  if (!field) return { kind: FIELD_CHECK_WORDS.eyebrow, found: '—', why: 'Decide once for the case.', canUsePrinted };
  const kind = `${FIELD_CHECK_WORDS.eyebrow}: ${field.label.charAt(0).toLowerCase()}${field.label.slice(1)}`;
  const printed = offeredValues(field)[0] ?? (field.values ?? []).find((v) => !v.entered);
  const doc = printed?.firstDocumentId ? check.documents.find((d) => d.documentId === printed.firstDocumentId)?.fileName : undefined;
  if (field.hidden || !printed) {
    return { kind, found: field.hidden ? FIELD_CHECK_WORDS.hiddenValue : 'not printed in the documents',
      why: field.hidden ? 'A sensitive case field differs from the documents. Decide once for the case.'
        : `No document prints the ${field.label.toLowerCase()} the case has. Decide once for the case.`, canUsePrinted };
  }
  const where = doc ?? 'A document';
  return {
    kind,
    found: `${where} prints ${printed.value}`,
    why: `${where} prints ${printed.value}; the case has ${field.entered ?? 'nothing'}. Decide once for the case.`,
    canUsePrinted,
  };
}
