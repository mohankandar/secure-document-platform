/**
 * Admin › Integrations in plain words (UI task U008, findings 16, 24, 25). Pure functions, so the words are tested
 * without a browser. Codes (provider, authentication, failure category) never reach the main view; they stay under
 * Technical details. Task 0025: a failure shows its LV code ("title · LV-…"), from the generated registry.
 */
import { lvCodeFor, lvLabel } from '../lvCodes.ts';
import { MAX_FILES_PER_CASE, MAX_PAGES_PER_FILE } from '../intakeRules.ts';
import type {
  DerivedDelivery,
  DerivedDeliveryChecks,
  IntegrationAcknowledgementMode,
  IntegrationAuthenticationType,
  IntegrationConnection,
  IntegrationProviderType,
  IntegrationPurpose,
  RoutingMarkerType,
  RoutingScanRegion,
  RuleScope,
  IntakeType,
  SourceIntakeType,
  WatchedFolderAdminStatus,
  EntityWatchedFolderStatus,
  MainDestinationNow,
} from '../../types';

export type View = IntegrationPurpose | 'ALL';

export const VIEWS: { id: View; label: string; title: string; note: string; empty: string }[] = [
  { id: 'INGESTION_SOURCE', label: 'Receiving', title: 'Receiving documents', note: 'Systems, folders and scanners that bring documents into LexaVault.', empty: 'Nothing is set up to receive documents yet.' },
  { id: 'DOCUMENT_STORE_DELIVERY', label: 'Sending to the main destination', title: 'Sending to the main destination', note: "Where this entity's full redacted case goes when it is delivered: its own document store or its own folder.", empty: 'This entity has no main destination of its own.' },
  { id: 'DERIVED_DOCUMENT_DELIVERY', label: 'Sending by barcode', title: 'Sending by barcode', note: 'Pages with a barcode or text marker are also sent, as separate files, to the place their rule names. The full redacted case still goes to the main destination.', empty: 'No places to send pages by barcode yet.' },
  { id: 'ALL', label: 'All', title: 'All connections', note: 'Every connection, receiving and sending.', empty: 'No connections are set up yet.' },
];

/** R27-C2 (design chat 18 Dec 08:45): only a switched-off main destination may be retired, and only once. */
export const mayRetire = (c: Pick<IntegrationConnection, 'purpose' | 'enabled' | 'retiredAt'>): boolean =>
  c.purpose === 'DOCUMENT_STORE_DELIVERY' && !c.enabled && !c.retiredAt;

/** R27-C2: what retiring a main destination does, said before it is done. */
export const RETIRE_CONSEQUENCE = "It is never used or switched on again. It stays in this list, marked Retired, for its history. Without another main destination, this entity's delivered cases go to the install's export folder if this install has one, and otherwise wait for IT.";

/** R27-C2: the line that says where this entity's delivered cases go now. */
export function mainDestinationNow(kind: MainDestinationNow['kind']): string {
  switch (kind) {
    case 'ENTITY_FOLDER': return "Delivered cases go to this entity's own folder.";
    case 'ENTITY_STORE': return "Delivered cases go to this entity's own document store.";
    case 'INSTALL_FOLDER': return "This entity has no main destination of its own, so delivered cases go to the install's export folder.";
    case 'SWITCHED_OFF': return "This entity's main destination is switched off. Delivered cases wait for IT until it is switched on again; they are never sent anywhere else.";
    case 'NOT_SET_UP': return 'Not set up: this entity has no main destination and this install has no export folder. Delivered cases wait for IT.';
  }
}

/* ---------- Time ---------- */

/** "just now", "14 min ago", "1 h ago", "3 days ago". */
export function ago(iso: string, now: number): string {
  const mins = Math.max(0, Math.round((now - new Date(iso).getTime()) / 60000));
  if (mins < 1) return 'just now';
  if (mins < 60) return `${mins} min ago`;
  const hours = Math.round(mins / 60);
  if (hours < 24) return `${hours} h ago`;
  const days = Math.round(hours / 24);
  return `${days} day${days === 1 ? '' : 's'} ago`;
}

/** "15 min", "hour", "2 h", "day": for "every …". */
export function everyText(minutes: number): string {
  if (minutes % 1440 === 0) return minutes === 1440 ? 'day' : `${minutes / 1440} days`;
  if (minutes % 60 === 0) return minutes === 60 ? 'hour' : `${minutes / 60} h`;
  return `${minutes} min`;
}

/* ---------- What a connection does ---------- */

export const isPolling = (c: Pick<IntegrationConnection, 'purpose' | 'providerType'>) =>
  c.purpose === 'INGESTION_SOURCE' && c.providerType === 'HTTP_API';

/** The one tag beside a connection's name. */
export function connectionTag(c: Pick<IntegrationConnection, 'purpose' | 'providerType' | 'pollingScheduleType' | 'pollingIntervalMinutes' | 'pollingLocalTime'>): string {
  if (c.purpose === 'INGESTION_SOURCE') {
    if (c.providerType === 'PUSH_API') return 'Sends to LexaVault';
    if (c.providerType === 'HTTP_API') {
      if (c.pollingScheduleType === 'DAILY') return `LexaVault collects daily${c.pollingLocalTime ? ` at ${c.pollingLocalTime}` : ''}`;
      return c.pollingIntervalMinutes ? `LexaVault collects every ${everyText(c.pollingIntervalMinutes)}` : 'LexaVault collects';
    }
    if (c.providerType === 'WATCHED_FOLDER') return 'Folder';
    if (c.providerType === 'SCANNER') return 'Scanner';
  }
  if (c.purpose === 'DOCUMENT_STORE_DELIVERY') return c.providerType === 'FILE_SHARE' ? 'Folder (main destination)' : 'Document store';
  if (c.providerType === 'FILE_SHARE') return 'File share';
  if (c.providerType === 'HTTP_API') return 'Web address';
  return 'Connection';
}

/* ---------- Status line ---------- */

/**
 * Task 0025: a failure category (or a connection-test reason) as "title · LV code", from the generated registry, for
 * example "Destination can't be reached · LV-DLV-001". The server's lvCode wins when it sent one; a reason without an
 * LV code of its own reads as LV-SYS-001. The internal code stays under Technical details.
 */
export function failureReason(code: string | null | undefined, lvCode?: string | null): string {
  return lvLabel(lvCodeFor(code, lvCode));
}

/**
 * The answer of a test before saving, in words: "The connection works." or
 * "The connection didn't work: Destination can't be reached · LV-DLV-001. Check the address and sign-in, then test again."
 */
export function draftTestResult(r: { works: boolean; reasonCode: string | null; lvCode?: string | null }): { tone: 'ok' | 'danger'; text: string } {
  if (r.works) return { tone: 'ok', text: 'The connection works.' };
  const reason = `: ${failureReason(r.reasonCode, r.lvCode)}`;
  if (r.reasonCode === 'ADDRESS_NOT_ALLOWED') {
    return { tone: 'danger', text: `The connection didn't work${reason}. Cloud metadata addresses are always refused.` };
  }
  return { tone: 'danger', text: `The connection didn't work${reason}. Check the address and sign-in, then test again.` };
}

export type Tone = 'ok' | 'warn' | 'danger' | 'off';
export interface StatusLine { tone: Tone; word: string; rest: string[] }

/**
 * One plain status line: "Working · last worked 14 min ago", "Having problems · last try failed: Source system can't be reached · LV-INT-040",
 * "Switched off". Health comes from the connection's last operation (a collection, a delivery or a test).
 */
export function connectionStatus(c: Pick<IntegrationConnection, 'enabled' | 'healthStatus' | 'lastSuccessAt' | 'lastFailureAt' | 'lastFailureCategory' | 'purpose' | 'providerType' | 'retiredAt'>, now: number): StatusLine {
  if (c.retiredAt) return { tone: 'off', word: 'Retired', rest: [`not used since ${ago(c.retiredAt, now)}`] }; // R27-C2
  if (!c.enabled) return { tone: 'off', word: 'Switched off', rest: [] };
  const rest: string[] = [];
  const polling = isPolling(c);
  const waitsToBeSentTo = c.purpose === 'INGESTION_SOURCE' && !polling;
  if (c.lastSuccessAt) rest.push(`${polling ? 'last collected' : c.purpose === 'INGESTION_SOURCE' ? 'last worked' : 'last sent'} ${ago(c.lastSuccessAt, now)}`);
  const failedLast = !!c.lastFailureAt && (!c.lastSuccessAt || new Date(c.lastFailureAt).getTime() > new Date(c.lastSuccessAt).getTime());
  if (failedLast) rest.push(`last try failed: ${failureReason(c.lastFailureCategory)}`);
  switch (c.healthStatus) {
    case 'HEALTHY': return { tone: 'ok', word: 'Working', rest };
    case 'DEGRADED': return { tone: 'warn', word: 'Having problems', rest };
    case 'UNAVAILABLE': return { tone: 'danger', word: 'Not reachable', rest };
    case 'DISABLED': return { tone: 'off', word: 'Switched off', rest };
    case 'UNKNOWN':
      // A system that sends to LexaVault is not checked by LexaVault; it is ready as soon as it is switched on.
      return waitsToBeSentTo ? { tone: 'ok', word: 'Ready to receive', rest } : { tone: 'warn', word: 'Not checked yet', rest };
    default: return { tone: 'warn', word: 'Status not recognised', rest };
  }
}

/**
 * Task 0023: the toast after "Check now" on the watched folder. The counts when this server checked it (SCANNED, or no
 * outcome from an older server); otherwise a plain line for why it did not. An unknown outcome is never read as checked.
 */
export function folderCheckResult(r: { accepted: number; rejected: number; duplicates: number; outcome?: string | null }): { text: string; tone: 'neutral' | 'danger' } {
  switch (r.outcome ?? 'SCANNED') {
    case 'SCANNED':
      return { text: `Folder checked: ${r.accepted} accepted, ${r.rejected} refused, ${r.duplicates} already received.`, tone: 'neutral' };
    case 'STANDBY':
      return { text: 'Not checked here: this LexaVault server is on standby, and another one checks the folder.', tone: 'neutral' };
    case 'NOT_CONFIGURED':
      return { text: 'Not checked: the watched folder isn’t set up in this installation.', tone: 'danger' };
    case 'COORDINATION_DEGRADED':
      return { text: 'Not checked: the LexaVault servers couldn’t agree which one checks the folder. Try again in a minute.', tone: 'danger' };
    default:
      return { text: 'The folder wasn’t checked.', tone: 'danger' };
  }
}

/** The watched folder's line: "Working · checked 1 min ago · 2 accepted, 1 waiting for its READY file". */
export function watchedFolderStatus(w: WatchedFolderAdminStatus, now: number): StatusLine {
  if (!w.enabled) return { tone: 'off', word: 'Switched off', rest: [] };
  const rest: string[] = [];
  rest.push(w.lastScanAt ? `checked ${ago(w.lastScanAt, now)}` : 'not checked since LexaVault started');
  const r = w.lastScanResult;
  if (r) {
    const counts = [`${r.accepted} accepted`];
    if (r.waitingForTrigger) counts.push(`${r.waitingForTrigger} waiting for ${r.waitingForTrigger === 1 ? 'its' : 'their'} ${w.triggerFileName || 'ready'} file`);
    if (r.rejected) counts.push(`${r.rejected} refused`);
    if (r.duplicates) counts.push(`${r.duplicates} already received`);
    rest.push(counts.join(', '));
  }
  const outcome = (w.lastScanOutcome ?? '').toUpperCase();
  const failed = outcome.includes('FAIL') || outcome.includes('ERROR');
  return { tone: failed ? 'warn' : 'ok', word: failed ? 'Having problems' : 'Working', rest };
}

export const statusText = (s: StatusLine) => [s.word, ...s.rest].join(' · ');

/* ---------- Sending by barcode ---------- */

const MARKER_WORDS: Record<RoutingMarkerType, string> = { BARCODE: 'barcode', QR_CODE: 'QR code', TEXT_PATTERN: 'text' };
const REGION_WORDS: Record<RoutingScanRegion, string> = { TOP_RIGHT: 'top right of the page', BOTTOM_LEFT: 'bottom left of the page', BOTH: 'top right or bottom left of the page' };

/**
 * "Title pages: barcode “TITLE-001”, top right of the page → Title team folder". A barcode or QR code must match the
 * value exactly; text is found anywhere in the region (PdfRoutingMarkerDetectionAdapter).
 */
export function ruleSentence(rule: { destinationLabel: string; markerType: RoutingMarkerType; markerValue: string; scanRegion: RoutingScanRegion; appliesTo?: RuleScope; alsoToDocumentStore?: boolean }, destinationName: string | undefined): string {
  const marker = rule.markerType === 'TEXT_PATTERN' ? `text “${rule.markerValue}”` : `${MARKER_WORDS[rule.markerType] ?? 'marker'} “${rule.markerValue}”`;
  return `${rule.destinationLabel}: ${marker}, ${REGION_WORDS[rule.scanRegion] ?? 'anywhere on the page'} → ${destinationName ?? 'a place that no longer exists'}${SCOPE_NOTES[rule.appliesTo ?? 'LIVE_ONLY']}${rule.alsoToDocumentStore ? ', and to the document store' : ''}`;
}

/** Task 0312 (R13): the hint under "Also send to the main destination" (R27-C2: the entity's main destination, whatever kind). */
export const ALSO_TO_STORE_HINT = 'The split documents also go to the main destination, with the case’s documents, so they can be sent again from there. Off unless you switch it on.';

/* ---------- Live or migration (task 0307, R12) ---------- */

/** A Live-only rule (the default, and every rule before 0307) reads as before; the others say so. */
const SCOPE_NOTES: Record<RuleScope, string> = { LIVE_ONLY: '', MIGRATION_ONLY: ' (migration cases only)', BOTH: ' (live and migration cases)' };

export const RULE_SCOPES: [RuleScope, string][] = [
  ['LIVE_ONLY', 'Live cases only'],
  ['MIGRATION_ONLY', 'Migration cases only'],
  ['BOTH', 'Live and migration cases'],
];
export const RULE_SCOPE_HINT = 'Migration cases hold documents from the old system that were delivered years ago. A Live-only rule never sends them again.';

export const INTAKE_TYPES: [IntakeType, string][] = [['LIVE', 'Live'], ['MIGRATION', 'Migration']];
export const INTAKE_TYPE_FIELD = {
  label: 'What this source brings',
  hint: 'Migration: documents from the old system, already delivered years ago. Their cases go to the document store as usual but are sent by barcode only under rules for migration cases.',
};

/** The type a source has, or Live when it is not listed (today's behaviour). */
export const intakeTypeOf = (types: SourceIntakeType[] | undefined, sourceKey: string): IntakeType =>
  (Array.isArray(types) ? types.find((t) => t.sourceKey === sourceKey)?.intakeType : undefined) ?? 'LIVE';

/** "page 3", "pages 3–4", "pages 2, 5–7". */
export function pagesText(pages: number[]): string {
  if (!pages.length) return 'no pages';
  const sorted = [...new Set(pages)].sort((a, b) => a - b);
  const parts: string[] = [];
  let start = sorted[0];
  let prev = sorted[0];
  for (const p of [...sorted.slice(1), Number.NaN]) {
    if (p === prev + 1) { prev = p; continue; }
    parts.push(start === prev ? `${start}` : `${start}–${prev}`);
    start = p; prev = p;
  }
  return `${sorted.length === 1 ? 'page' : 'pages'} ${parts.join(', ')}`;
}

export type AttentionItem = DerivedDelivery;

/** "LN204812 · pages 3–4 → Title team folder · Destination can't be reached · LV-DLV-001 · tried 5 times". The case by its main ID, never the package id. */
export function attentionLine(d: AttentionItem): string {
  const parts = [d.primaryIdentifierValue?.trim() || 'Case without a main ID', pagesText(d.pageNumbers)];
  if (d.destinationLabel && d.markerType) parts[1] += ` → ${d.destinationLabel}`;
  // Task 0310 (R14): may have arrived: never sent again; IT checks the destination and closes it.
  parts.push(d.status === 'UNCONFIRMED' ? 'Maybe received: check the destination, then close it' : failureReason(d.failureCategory, d.lvCode));
  if (d.attemptCount > 0) parts.push(`tried ${d.attemptCount} time${d.attemptCount === 1 ? '' : 's'}`);
  return parts.join(' · ');
}

export const attentionTitle = (n: number) => `${n} file${n === 1 ? '' : 's'} couldn't be sent`;

/* ---------- Connection editor ---------- */

export type Method = 'PUSH' | 'POLL' | 'FOLDER' | 'SCANNER' | 'DOCUMENT_STORE' | 'MAIN_FOLDER' | 'BARCODE_WEB' | 'BARCODE_SHARE';

export const RECEIVE_METHODS: [Method, string][] = [
  ['PUSH', 'A system sends them to LexaVault'],
  ['POLL', 'LexaVault collects them on a schedule'],
  ['FOLDER', 'From a watched folder'],
  ['SCANNER', 'From a scanner'],
];
export const SEND_METHODS: [Method, string][] = [
  ['DOCUMENT_STORE', 'To a document store (the full redacted case)'],
  ['MAIN_FOLDER', 'To a folder (the full redacted case)'],
  ['BARCODE_WEB', 'Pages by barcode, to a web address'],
  ['BARCODE_SHARE', 'Pages by barcode, to a file share'],
];

export function methodOf(d: { purpose: IntegrationPurpose; providerType: IntegrationProviderType }): Method {
  if (d.purpose === 'DOCUMENT_STORE_DELIVERY') return d.providerType === 'FILE_SHARE' ? 'MAIN_FOLDER' : 'DOCUMENT_STORE';
  if (d.purpose === 'DERIVED_DOCUMENT_DELIVERY') return d.providerType === 'FILE_SHARE' ? 'BARCODE_SHARE' : 'BARCODE_WEB';
  if (d.providerType === 'HTTP_API') return 'POLL';
  if (d.providerType === 'WATCHED_FOLDER') return 'FOLDER';
  if (d.providerType === 'SCANNER') return 'SCANNER';
  return 'PUSH';
}

export const AUTH_NAMES: [IntegrationAuthenticationType, string][] = [
  ['NONE', 'No sign-in'],
  ['API_KEY', 'API key'],
  ['BASIC', 'User name and password'],
  ['OAUTH2_CLIENT_CREDENTIALS', 'OAuth client credentials'],
  ['JWT', 'Signed token (JWT)'],
  ['MTLS', 'Client certificate (mutual TLS)'],
];

export const ACK_NAMES: [IntegrationAcknowledgementMode, string][] = [
  ['NONE', "Don't confirm"],
  ['HTTP_SUCCESS', 'A successful answer is enough'],
  ['DESTINATION_RECEIPT', 'Wait for a receipt from the destination'],
  ['DURABLE_FILE_WRITE', 'Confirm once the file is safely written'],
  ['SOURCE_PICKUP_ACK', 'Confirm pickup to the source'],
  ['SUBMISSION_ACK', 'The document store confirms it received the case'],
];

export const authName = (a: string) => AUTH_NAMES.find(([k]) => k === a)?.[1] ?? a;
export const ackName = (a: string) => ACK_NAMES.find(([k]) => k === a)?.[1] ?? a;

/** Task 0023 D3: the push and polling file size limit when none is saved, the same 50 MB as the backend (and its multipart limit). */
export const DEFAULT_MAX_PDF_SIZE_BYTES = 52_428_800;

/** "wait 30 s · try 5 times · finish incomplete cases within 24 h · up to 50 files, 50 MB, 500 pages · confirm pickup to the source" */
export function advancedSummary(d: { timeoutSeconds?: number; retryMaxAttempts?: number; incompleteWindowHours?: number; maxDocumentsPerIntake?: number; maxPdfSizeBytes?: number; maxPdfPages?: number; acknowledgementMode: IntegrationAcknowledgementMode; purpose: IntegrationPurpose }): string {
  const parts = [`wait ${d.timeoutSeconds ?? 60} s`, `try again up to ${d.retryMaxAttempts ?? 2} time${d.retryMaxAttempts === 1 ? '' : 's'}`];
  if (d.purpose === 'INGESTION_SOURCE') {
    parts.push(`finish incomplete cases within ${d.incompleteWindowHours ?? 24} h`);
    parts.push(`up to ${d.maxDocumentsPerIntake ?? MAX_FILES_PER_CASE} files, ${Math.round((d.maxPdfSizeBytes ?? DEFAULT_MAX_PDF_SIZE_BYTES) / 1048576)} MB, ${d.maxPdfPages ?? MAX_PAGES_PER_FILE} pages`);
  }
  parts.push(ackName(d.acknowledgementMode).toLowerCase());
  return parts.join(' · ');
}

/**
 * Task 0039: a receiving connection can't promise more than a case holds. The fields stop at these limits, which the
 * server also enforces (LV-CFG-001 on save), and say why.
 */
export const SOURCE_MAX_FILES = MAX_FILES_PER_CASE;
export const SOURCE_MAX_PAGES = MAX_PAGES_PER_FILE;
export const SOURCE_FILES_HINT = `A case holds up to ${MAX_FILES_PER_CASE} files.`;
export const SOURCE_PAGES_HINT = `A case takes PDFs of up to ${MAX_PAGES_PER_FILE} pages.`;

/** Task 0039: a value saved before the cap reads as the cap (the server sends it capped too). Missing stays missing. */
export function capToCaseLimits<T extends { maxDocumentsPerIntake?: number; maxPdfPages?: number }>(d: T): T {
  const cap = (v: number | undefined, max: number) => (v === undefined || Number.isNaN(v) ? v : Math.min(v, max));
  return { ...d, maxDocumentsPerIntake: cap(d.maxDocumentsPerIntake, SOURCE_MAX_FILES), maxPdfPages: cap(d.maxPdfPages, SOURCE_MAX_PAGES) };
}

/**
 * An address or folder cut into pieces that each end at a "/" or "\" (never between the two slashes of "://"), so the
 * summary can wrap only there (U020): "https://host/a/b" → ["https://", "host/", "a/", "b"].
 */
export function slashParts(address: string): string[] {
  return address.split(/(?<=[/\\])(?![/\\])/).filter(Boolean);
}

/** Task 0110 (hardening: outbound addresses limited): the allowed host names as typed, commas or spaces between them. */
export function hostList(text: string | undefined): string[] {
  return [...new Set((text ?? '').split(/[\s,;]+/).map((h) => h.trim().toLowerCase()).filter(Boolean))];
}

/** Task 0274: the status line of an entity's own watched folder. */
export function entityFolderStatus(w: EntityWatchedFolderStatus, now: number): StatusLine {
  if (!w.perEntitySwitchOn) return { tone: 'off', word: 'Not read', rest: ["an entity's own folder is switched off on this install"] };
  if (!w.enabled) return { tone: 'off', word: 'Switched off', rest: [] };
  if (w.refusal) return { tone: 'warn', word: 'Not read', rest: [w.refusal] };
  const rest: string[] = [];
  rest.push(w.lastRunAt ? `checked ${ago(w.lastRunAt, now)}` : 'not checked since LexaVault started');
  const r = w.lastResult;
  if (r && (w.lastOutcome ?? '').toUpperCase() === 'SUCCESS') {
    const counts = [`${r.accepted} accepted`];
    if (r.waitingForTrigger) counts.push(`${r.waitingForTrigger} waiting for ${r.waitingForTrigger === 1 ? 'its' : 'their'} ready file`);
    if (r.rejected) counts.push(`${r.rejected} refused`);
    if (r.duplicates) counts.push(`${r.duplicates} already received`);
    rest.push(counts.join(', '));
  }
  if ((w.role ?? '').toUpperCase() === 'STANDBY') rest.push('read by another server');
  const outcome = (w.lastOutcome ?? '').toUpperCase();
  const failed = outcome.includes('FAIL') || outcome.includes('ERROR') || outcome.includes('DEGRADED');
  return { tone: failed ? 'warn' : 'ok', word: failed ? 'Having problems' : 'Working', rest };
}

/** Task 0310 (R14): what the screen holds for a routed-document destination's checks. */
export interface ChecksDraft { expectContinue: boolean; presenceMethod: 'GET' | 'HEAD'; presencePath: string; presentText: string; absentText: string }

export const PRESENCE_ID = '{sourceDerivedDocumentId}';

export function checksDraft(c: DerivedDeliveryChecks | null | undefined): ChecksDraft {
  return {
    expectContinue: Boolean(c?.expectContinue),
    presenceMethod: c?.presence?.method ?? 'GET',
    presencePath: c?.presence?.path ?? '',
    presentText: (c?.presence?.present ?? [200]).join(', '),
    absentText: (c?.presence?.absent ?? [404]).join(', '),
  };
}

/** "200, 204" → [200, 204]; null when an entry is not a status between 200 and 499. */
export function statusList(text: string): number[] | null {
  const parts = text.split(/[\s,;]+/).filter(Boolean);
  if (!parts.every((p) => /^[2-4]\d\d$/.test(p))) return null;
  return [...new Set(parts.map(Number))].sort((a, b) => a - b);
}

/**
 * The checks to save, or the reason they can't be. No path: no presence check. The server checks the same rules
 * again (the path stays under the destination's address and names the document once).
 */
export function checksPayload(d: ChecksDraft): { checks: DerivedDeliveryChecks } | { problem: string } {
  const path = d.presencePath.trim();
  if (!path) return { checks: { expectContinue: d.expectContinue, presence: null } };
  if (!path.startsWith('/') || path.includes('..') || path.includes('//') || path.split(PRESENCE_ID).length !== 2) {
    return { problem: `The check's path starts with / and names ${PRESENCE_ID} once.` };
  }
  const present = statusList(d.presentText);
  const absent = statusList(d.absentText);
  if (!present?.length || !absent?.length) return { problem: 'Give the answers that mean "it is there" and "it is not there", for example 200 and 404.' };
  if (present.some((s) => absent.includes(s))) return { problem: 'An answer can\'t mean both "there" and "not there".' };
  return { checks: { expectContinue: d.expectContinue, presence: { method: d.presenceMethod, path, present, absent } } };
}
