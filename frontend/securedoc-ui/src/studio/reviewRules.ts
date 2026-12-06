/**
 * Pure rules for Review (UI task U004; task 0186): the masked text, the page groups of the open case, "Finish this page",
 * the header line and zoom steps. No imports beyond words.ts, so node's test runner can check it directly. The backend
 * still enforces every rule.
 */
import { UNREAD_PAGE, sensitiveTypeName } from './words.ts';

/** The fields these rules read from a review item. */
export interface ReviewItemLike {
  findingId: string;
  packageId: string;
  entityType: string;
  hasBoundingBox: boolean;
  documentId: string;
  fileName: string;
  pageNumber: number;
}

const MASK = '••••';

/**
 * The found text as a queue item shows it (owner's decision, 2026-11-18): the last 4 characters only when the value
 * has 8 or more characters; a shorter value is masked in full. The mask has a fixed width so it does not reveal
 * the length.
 */
export const MIN_LENGTH_FOR_LAST_FOUR = 8;

export function maskFoundText(text: string | null | undefined): string | null {
  if (typeof text !== 'string') return null;
  const value = text.trim();
  if (!value) return null;
  if (value.length < MIN_LENGTH_FOR_LAST_FOUR) return MASK;
  return MASK + value.slice(-4);
}

/* ---------- Task 0186: the open case, grouped by page ---------- */

/** One page of the open case with its open items, in the server's order (document, page, finding). */
export interface PageGroup<T extends ReviewItemLike> {
  key: string;
  documentId: string;
  fileName: string;
  pageNumber: number;
  items: T[];
}

export function pageKey(item: Pick<ReviewItemLike, 'documentId' | 'pageNumber'>): string {
  return `${item.documentId}:${item.pageNumber}`;
}

/** The open case's items under a heading per page, pages in the order their first item comes. */
export function pageGroups<T extends ReviewItemLike>(items: readonly T[]): PageGroup<T>[] {
  const groups = new Map<string, PageGroup<T>>();
  for (const item of items) {
    const key = pageKey(item);
    const group = groups.get(key) ?? { key, documentId: item.documentId, fileName: item.fileName, pageNumber: item.pageNumber, items: [] };
    group.items.push(item);
    groups.set(key, group);
  }
  return [...groups.values()];
}

/** The heading of a page (owner mock-up): the document and the page. */
export function pageHeading(group: Pick<PageGroup<ReviewItemLike>, 'fileName' | 'pageNumber'>): string {
  return `${group.fileName} · page ${group.pageNumber}`;
}

/**
 * "Finish this page" (owner design 1 Dec, mock-up ReviewByPage): every open value of the page that has its place is
 * covered; a page check is closed too once the person confirms nothing else is readable; a value without a place stays
 * (the server refuses it). Null when the page has nothing it can finish.
 */
export interface FinishPlan<T extends ReviewItemLike> {
  documentId: string;
  pageNumber: number;
  fileName: string;
  toCover: T[];
  pageChecks: T[];
  staying: T[];
}

export function finishPlan<T extends ReviewItemLike>(items: readonly T[], selected: T | null | undefined): FinishPlan<T> | null {
  if (!selected) return null;
  const onPage = items.filter((i) => i.documentId === selected.documentId && i.pageNumber === selected.pageNumber);
  const toCover = onPage.filter((i) => i.entityType !== UNREAD_PAGE && i.hasBoundingBox);
  const pageChecks = onPage.filter((i) => i.entityType === UNREAD_PAGE);
  if (toCover.length === 0 && pageChecks.length === 0) return null;
  return {
    documentId: selected.documentId, pageNumber: selected.pageNumber, fileName: selected.fileName,
    toCover, pageChecks, staying: onPage.filter((i) => i.entityType !== UNREAD_PAGE && !i.hasBoundingBox),
  };
}

/** The line under the button (owner mock-up). */
export function finishNote(plan: FinishPlan<ReviewItemLike>): string {
  const n = plan.toCover.length;
  return `${n > 0 ? `Covers the ${n} open ${n === 1 ? 'finding' : 'findings'} on this page and records` : 'Records'} that you looked over the whole page. Shows its list first.`;
}

export function finishTitle(plan: FinishPlan<ReviewItemLike>): string {
  const page = `${plan.fileName} page ${plan.pageNumber}`;
  return plan.toCover.length > 0 ? `Finish ${page}: redact ${plan.toCover.length}?` : `Finish ${page}?`;
}

export function finishLabel(plan: FinishPlan<ReviewItemLike>): string {
  return plan.toCover.length > 0 ? `Redact ${plan.toCover.length} and finish` : 'Finish page';
}

/** The tick the confirmation asks for when the page has a page check (owner mock-up); null without one. */
export const NOTHING_ELSE_READABLE = 'I looked over the whole page; nothing else is readable';

/** What the confirmation says happens: each value its own decision; a page check confirmed below; what stays. */
export function finishConsequence(plan: FinishPlan<ReviewItemLike>): string {
  const parts = ['Each value is covered and recorded in the audit as its own decision, by you.'];
  if (plan.pageChecks.length > 0) parts.push('This page has a page check: confirm below that nothing else is readable.');
  if (plan.staying.length > 0) {
    parts.push(`Still yours on this page: ${plan.staying.map((i) => `${sensitiveTypeName(i.entityType)} (no place yet)`).join(', ')}.`);
  }
  return parts.join(' ');
}

export function finishResultText(covered: number, alreadyDecided: number, pageNumber: number): string {
  const done = `Page ${pageNumber} finished${covered > 0 ? `: ${covered} ${covered === 1 ? 'value' : 'values'} covered` : ''}.`;
  return alreadyDecided > 0 ? `${done} ${alreadyDecided} ${alreadyDecided === 1 ? 'was' : 'were'} already decided by someone else.` : done;
}

/** The header line (owner 1 Dec): findings and case field checks together; null when nothing waits. */
export function reviewHeadline(findings: number, fieldChecks: number): string | null {
  const parts: string[] = [];
  if (findings > 0) parts.push(`${findings} ${findings === 1 ? 'finding' : 'findings'}`);
  if (fieldChecks > 0) parts.push(`${fieldChecks} field ${fieldChecks === 1 ? 'check' : 'checks'}`);
  if (parts.length === 0) return null;
  return `${parts.join(' · ')} ${findings + fieldChecks === 1 ? 'needs' : 'need'} a decision`;
}

/** A case's counts in the list (task 0258, U4 2: the same words everywhere): "3 findings · 1 field check". */
export function caseCounts(openItems: number, fieldCheckHeld: boolean): string {
  const parts: string[] = [];
  if (openItems > 0) parts.push(`${openItems} ${openItems === 1 ? 'finding' : 'findings'}`);
  if (fieldCheckHeld) parts.push('1 field check');
  return parts.length > 0 ? parts.join(' · ') : 'finishing';
}

/**
 * Task 0258 (U3): a file's name under its case, without the case number in front: "733420581099-04-card-auth.pdf"
 * under case 733420581099 is "04-card-auth.pdf". Any other name is shown as it is.
 */
export function shortFileName(fileName: string, caseNumber: string | null | undefined): string {
  const number = (caseNumber ?? '').trim();
  if (!number || typeof fileName !== 'string') return fileName; // an item with no file name is shown as it is
  for (const sep of ['-', '_', ' ']) {
    const prefix = `${number}${sep}`;
    if (fileName.startsWith(prefix) && fileName.length > prefix.length) return fileName.slice(prefix.length);
  }
  return fileName;
}

/** The case to open after `finished` leaves the list: the one now at its place, else the one before. */
export function caseAfter<T extends { packageId: string }>(cases: readonly T[], finished: string, lastIndex: number): T | null {
  const rest = cases.filter((c) => c.packageId !== finished);
  if (rest.length === 0) return null;
  return rest[Math.min(Math.max(lastIndex, 0), rest.length - 1)];
}

export const REVIEW_ALREADY_DECIDED = 'REVIEW_ALREADY_DECIDED';

/**
 * True only for HTTP 409 with errorCode exactly REVIEW_ALREADY_DECIDED. Anything else is an ordinary failure and the
 * finding stays in the queue (fail closed). The old check looked for a "CONFLICT" code no backend sends.
 */
export function isAlreadyDecided(error: unknown): boolean {
  if (!error || typeof error !== 'object') return false;
  const { httpStatus, errorCode } = error as { httpStatus?: unknown; errorCode?: unknown };
  return httpStatus === 409 && errorCode === REVIEW_ALREADY_DECIDED;
}

/** Fixed words, never the server's message. */
export function alreadyDecidedText(movedToNext: boolean): string {
  return movedToNext ? 'Someone else already decided this finding. Moved to the next one.' : 'Someone else already decided this finding.';
}

/* ---------- Zoom ---------- */

export const ZOOM_STEPS = [50, 75, 100, 125, 150, 200, 300] as const;

/** The next zoom step above (+1) or below (-1) the current percentage. */
export function nextZoom(current: number, direction: 1 | -1): number {
  if (direction > 0) return ZOOM_STEPS.find((step) => step > current + 0.5) ?? ZOOM_STEPS[ZOOM_STEPS.length - 1];
  return [...ZOOM_STEPS].reverse().find((step) => step < current - 0.5) ?? ZOOM_STEPS[0];
}

/** The preview is rendered at 144 DPI; CSS pixels are 96 per inch. 100% means the page at actual size. */
export const PREVIEW_PIXELS_PER_CSS_PIXEL = 144 / 96;

/** "Fit" fills the width of the viewer, but never past this size: a page larger than 150% is harder to read (U020). */
export const FIT_MAX_PERCENT = 150;

/** The CSS width of the page at "Fit": the viewer's width, up to FIT_MAX_PERCENT of the page's actual size. */
export function fitWidth(actualWidth: number): string | null {
  if (!Number.isFinite(actualWidth) || actualWidth <= 0) return null;
  return `min(100%, ${Math.round((actualWidth * FIT_MAX_PERCENT) / 100)}px)`;
}
