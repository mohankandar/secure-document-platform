/**
 * Task 0107: the words of the case-field check in Review (owner-approved screen "Review · case-field mismatch"). Pure
 * functions, so the words are tested without the app.
 */

export interface FieldCheckPlace { documentId: string; page: number }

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
  outcome: 'MATCHES' | 'LOOKS_ALIKE' | 'NOT_FOUND' | 'NOT_CHECKED' | string;
  entered: string | null;
  found: string | null;
  documentsWithValue: number;
  documentsRead: number;
  places: FieldCheckPlace[];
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
  lead: 'Checked before export. Correct a field (or take the value found) and save, or keep what was entered; either way the case then moves on to its next step. Nothing changes on its own.',
  columns: ['Case field', 'Entered', 'Found in the documents', 'Check'] as const,
  useFound: 'Use this value',
  reason: 'Reason (required for either choice · goes to the audit trail)',
  save: 'Save',
  keep: 'Keep as entered',
  needsReason: 'Write a reason first: it goes to the audit trail with your choice.',
  nothingCorrected: 'Nothing was corrected. Change a field, or choose Keep as entered.',
  moveNote: 'If a corrected number belongs to another open case, LexaVault shows that case before saving and moves the documents there when you confirm.',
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

export function needsPerson(outcome: string): boolean {
  return outcome === 'LOOKS_ALIKE' || outcome === 'NOT_FOUND';
}

/** The status pill of one row; tone follows the case colours (stopped red, delivered green). */
export function outcomeLabel(outcome: string): { text: string; tone: 'stopped' | 'delivered' | 'muted' } {
  switch (outcome) {
    case 'LOOKS_ALIKE': return { text: "Doesn't match", tone: 'stopped' };
    case 'NOT_FOUND': return { text: 'Not found', tone: 'stopped' };
    case 'MATCHES': return { text: 'Matches', tone: 'delivered' };
    default: return { text: 'Not checked', tone: 'muted' };
  }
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
  if (field.outcome === 'NOT_FOUND') {
    return field.documentsRead === 0 ? 'The case has no readable document'
      : `Not in any of the ${field.documentsRead} document${field.documentsRead === 1 ? '' : 's'}`;
  }
  if (field.outcome === 'LOOKS_ALIKE') {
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

/** Where the page viewer starts: the first look-alike's page, else the first document's first page. */
export function firstPlace(check: Pick<FieldCheck, 'fields' | 'documents'>): FieldCheckPlace | null {
  for (const field of check.fields) {
    if (field.outcome === 'LOOKS_ALIKE' && field.places.length > 0) return field.places[0];
  }
  const doc = check.documents[0];
  return doc ? { documentId: doc.documentId, page: 1 } : null;
}

/** Every look-alike place in order, for "Next match". */
export function matchPlaces(fields: Pick<FieldCheckField, 'outcome' | 'places'>[]): FieldCheckPlace[] {
  const out: FieldCheckPlace[] = [];
  for (const field of fields) {
    if (field.outcome !== 'LOOKS_ALIKE') continue;
    for (const p of field.places) {
      if (!out.some((o) => o.documentId === p.documentId && o.page === p.page)) out.push(p);
    }
  }
  return out;
}

/** The line above the page: "Redacted copy · 01-loan-application.pdf · page 1 of 2". */
export function pageCaption(doc: FieldCheckDocument | undefined, page: number): string {
  if (!doc) return FIELD_CHECK_WORDS.redactedCopy;
  return `${FIELD_CHECK_WORDS.redactedCopy} · ${doc.fileName} · page ${page}${doc.pageCount > 0 ? ` of ${doc.pageCount}` : ''}`;
}
