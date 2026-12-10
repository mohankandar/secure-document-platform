/**
 * Task 0294 (R7): the redaction record's screen rules, kept free of React so they run under `node --test`. The record is
 * the server's (written once at delivery); this only puts its codes into plain words. It never holds a value.
 */

import { sensitiveTypeName } from '../words.ts';
import { presetName } from '../admin/kindsRules.ts';

export const REDACTION_RECORD_CAP = 'REDACTION_RECORD_VIEW';

export interface RecordItem {
  page: number;
  kind: string;
  outcome: 'HIDDEN' | 'NOT_HIDDEN' | 'REMOVED_BY_PERSON' | string;
  shown?: string | null;
  foundBy?: string | null;
  placed?: string | null;
  decidedBy: 'AUTOMATIC' | 'PERSON' | 'NOT_RECORDED' | string;
  rule?: string | null;
  person?: string | null;
  personId?: string | null;
  decidedAt?: string | null;
  heldReason?: string | null;
}

export interface RecordCheck {
  check: string;
  result: string;
  at?: string | null;
  facts?: Record<string, string>;
}

export interface RecordBody {
  items: RecordItem[];
  pagesFinished: { page: number | null; person?: string | null; personId?: string | null; at?: string | null }[];
  checks: RecordCheck[];
  /** Task 0317: the kinds list that searched the case (absent before 0317). */
  kindsListVersion?: string | null;
  /** Task 0322: the kinds and presets on, by key, when the case was delivered (absent when not recorded). */
  settings?: { kindsOn: string[]; presetsOn: string[] } | null;
}

export interface RedactionRecordView {
  packageId: string;
  documentId: string;
  exportCycle: number;
  pageCount: number | null;
  fileChecksum: string;
  fileChecksumAlgorithm: string;
  fileSize: number;
  destination: string;
  deliveredAt: string;
  formatVersion: number;
  recordSha256: string;
  body: RecordBody;
}

export interface RedactionRecordsOfDocument {
  recorded: boolean;
  records: RedactionRecordView[];
}

export interface RedactionRecordOfCase {
  documentId: string;
  exportCycle: number;
  deliveredAt: string;
  recordSha256: string;
}

const WORDS: Record<string, string> = {
  REMOVE_FULLY: 'blacked out',
  KEEP_LAST_FOUR: 'last four kept',
  HIDDEN: 'Hidden',
  NOT_HIDDEN: 'Not hidden',
  REMOVED_BY_PERSON: 'Box removed by a person',
  CONFIDENCE_POLICY: "the entity's confidence rule",
  SYSTEM: 'the system',
  LOW_CONFIDENCE: 'low confidence',
  LOCATION_UNCERTAIN: 'place uncertain',
  POLICY_REVIEW: 'policy says review',
  PAGE_UNREADABLE: 'page could not be read',
  DOCUMENT_REDACTION_VERIFIED: 'Redacted file verified',
  DOCUMENT_FINAL_CHECK: 'Final pattern check',
  DOCUMENT_SECOND_CHECK: 'Second check',
  SUCCESS: 'passed',
  TEXT: "the page's text",
  SIGNATURE: 'the signature finder',
  VISION: 'the AI reading the page picture',
  PAGE_CHECK: 'a person, on a page that could not be read',
};

/** A code in plain words; an unknown code is shown as it is, never hidden. */
export function words(code: string | null | undefined): string {
  if (!code) return '';
  return WORDS[code] ?? code;
}

/** "Page 2 · Social Security number · Hidden (last four kept)". */
export function itemTitle(item: RecordItem): string {
  const shown = item.outcome === 'NOT_HIDDEN' || !item.shown ? '' : ` (${words(item.shown)})`;
  return `Page ${item.page} · ${sensitiveTypeName(item.kind)} · ${words(item.outcome)}${shown}`;
}

/** "Found by the page's text, the AI reading the page picture" or "Found by: not recorded". */
export function foundByLine(item: RecordItem): string {
  const paths = (item.foundBy ?? '').split(',').map((p) => p.trim()).filter(Boolean);
  return paths.length ? `Found by ${paths.map(words).join(', ')}` : 'Found by: not recorded';
}

/** Who or what decided, when, and why a person was asked; "not recorded" for items from before records were kept. */
export function decidedLine(item: RecordItem): string {
  if (item.decidedBy === 'AUTOMATIC') return `Decided automatically by ${words(item.rule)}${item.decidedAt ? `, ${item.decidedAt}` : ''}`;
  if (item.decidedBy === 'PERSON') {
    const who = item.person?.trim() || (item.personId ? `a person (id ${item.personId})` : 'a person');
    const held = item.heldReason ? `; held because: ${words(item.heldReason)}` : '';
    return `Decided by ${who}${item.decidedAt ? `, ${item.decidedAt}` : ''}${held}`;
  }
  return 'Who decided: not recorded';
}

/** "pages 3 · expectedRedactions 2 · …", or empty. */
export function factsLine(check: RecordCheck): string {
  return Object.entries(check.facts ?? {}).map(([k, v]) => `${k} ${v}`).join(' · ');
}

/** Counts for the summary line. */
export function counts(body: RecordBody): { hidden: number; notHidden: number; byPerson: number; automatic: number; notRecorded: number } {
  let hidden = 0, notHidden = 0, byPerson = 0, automatic = 0, notRecorded = 0;
  for (const i of body.items) {
    if (i.outcome === 'NOT_HIDDEN') notHidden++; else hidden++;
    if (i.decidedBy === 'PERSON') byPerson++;
    else if (i.decidedBy === 'AUTOMATIC') automatic++;
    else notRecorded++;
  }
  return { hidden, notHidden, byPerson, automatic, notRecorded };
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** The id a person typed or pasted, trimmed; null when it is not an id (the server would refuse it). */
/**
 * Task 0322: the settings line, e.g. "3 kinds on (SSN, ITIN, Date of birth) · presets Financial (GLBA) · kinds list
 * 2026.12.1"; null when the record holds neither (a record from before 0322). Kinds are named, never shown as keys.
 */
export function settingsLine(body: RecordBody): string | null {
  const parts: string[] = [];
  const s = body.settings;
  if (s) {
    const kinds = s.kindsOn.map((k) => sensitiveTypeName(k));
    parts.push(kinds.length === 0 ? 'no kinds on' : `${kinds.length} ${kinds.length === 1 ? 'kind' : 'kinds'} on (${kinds.join(', ')})`);
    parts.push(s.presetsOn.length === 0 ? 'no presets' : `presets ${s.presetsOn.map(presetName).join(', ')}`);
  }
  if (body.kindsListVersion) parts.push(`kinds list ${body.kindsListVersion}`);
  return parts.length === 0 ? null : parts.join(' · ');
}

export function idOrNull(raw: string): string | null {
  const t = raw.trim();
  return UUID.test(t) ? t.toLowerCase() : null;
}
