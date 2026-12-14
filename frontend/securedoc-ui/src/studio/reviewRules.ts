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

/**
 * Task 0286 (owner 8 Dec): the Review tab badge counts cases, as the Review tile and Needs you do, never findings plus
 * field checks. The page header keeps the breakdown (`reviewHeadline`). 0 while the list is not loaded.
 */
export function reviewBadgeCount(page: { totalCases?: unknown } | null | undefined): number {
  const n = page?.totalCases;
  return typeof n === 'number' && Number.isInteger(n) && n > 0 ? n : 0;
}

/** The badge's spoken words: "1 case waiting in Review", "13 cases waiting in Review". */
export function reviewBadgeLabel(cases: number): string {
  return `${cases} ${cases === 1 ? 'case' : 'cases'} waiting in Review`;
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

/* ---------- Task 0258 (U2, U6, safety rule): one page at a time, numbered boxes, the box tools ---------- */

/** A box on the page, as fractions of it. */
export interface Box { left: number; top: number; width: number; height: number }

/** Where a finding of the page stands: the one shown now, still open, or decided here. */
export type MarkState = 'now' | 'open' | 'redacted' | 'kept';

/** One finding of the page as the step-through shows it; {@code box} is null for a finding with no place. */
export interface PageMark { findingId: string; entityType: string; box: Box | null; state: MarkState }

/**
 * U2: the page's findings top to bottom (then left to right), numbered from 1; a finding with no place comes last. The
 * numbers stay while the page is open: a decided finding keeps its number and shows its state.
 */
export function numberMarks<T extends Pick<PageMark, 'findingId' | 'box'>>(marks: readonly T[]): (T & { number: number })[] {
  return [...marks]
    .sort((a, b) => {
      if (!a.box || !b.box) return a.box ? -1 : b.box ? 1 : a.findingId.localeCompare(b.findingId);
      const row = a.box.top - b.box.top;
      return Math.abs(row) > 0.005 ? row : (a.box.left - b.box.left) || a.findingId.localeCompare(b.findingId);
    })
    .map((mark, i) => ({ ...mark, number: i + 1 }));
}

/** U2: the right panel's eyebrow, "Page 1 · finding 1 of 3" (shown in capitals). */
export function pageStepEyebrow(pageNumber: number, at: number, count: number): string {
  return `Page ${pageNumber} · finding ${at} of ${count}`;
}

/** U2: the link under the page's list. */
export function remainingLabel(count: number): string {
  return `Redact the remaining ${count} on this page`;
}

/** U2: a finding's state in the page's list. */
export function markStateText(state: MarkState): string {
  return state === 'now' ? 'now' : state === 'redacted' ? '✓ redacted' : state === 'kept' ? 'kept' : 'open';
}

/** The round 10 safety rule (owner 6 Dec 09:06): the tick for a finding the AI couldn't place. */
export function noValueHere(entityType: string): string {
  const name = sensitiveTypeName(entityType);
  // A name whose every word is capitalised ("Social Security Number") or an acronym keeps its capitals.
  const proper = name.split(/\s+/).every((w) => /^[A-Z0-9]/.test(w));
  const inSentence = proper ? name : name.charAt(0).toLowerCase() + name.slice(1);
  return `I checked, there is no ${inSentence} here`;
}

/** Which part of the box a drag holds: an edge, a corner, or the whole box. */
export type BoxHandle = 'n' | 's' | 'e' | 'w' | 'ne' | 'nw' | 'se' | 'sw' | 'move';

/** The smallest box the tools leave (fractions of the page). */
export const MIN_BOX = { width: 0.01, height: 0.005 } as const;

/**
 * U6: the box after dragging {@code handle} by (dx, dy), fractions of the page. An edge or corner resizes, never past
 * the opposite side (a minimum size stays); "move" keeps the size. The box always stays on the page.
 */
export function adjustBox(box: Box, handle: BoxHandle, dx: number, dy: number): Box {
  const clamp = (v: number, lo: number, hi: number) => Math.min(Math.max(v, lo), hi);
  if (handle === 'move') {
    return { ...box, left: clamp(box.left + dx, 0, 1 - box.width), top: clamp(box.top + dy, 0, 1 - box.height) };
  }
  let left = box.left;
  let top = box.top;
  let right = box.left + box.width;
  let bottom = box.top + box.height;
  if (handle.includes('w')) left = clamp(left + dx, 0, right - MIN_BOX.width);
  if (handle.includes('e')) right = clamp(right + dx, left + MIN_BOX.width, 1);
  if (handle.includes('n')) top = clamp(top + dy, 0, bottom - MIN_BOX.height);
  if (handle.includes('s')) bottom = clamp(bottom + dy, top + MIN_BOX.height, 1);
  return { left, top, width: right - left, height: bottom - top };
}

/** U6: a box the person changed differs from the one proposed (a nudge below a pixel at any zoom is no change). */
export function boxChanged(a: Box | null | undefined, b: Box | null | undefined): boolean {
  if (!a || !b) return !!a !== !!b;
  const off = (x: number, y: number) => Math.abs(x - y) > 0.0005;
  return off(a.left, b.left) || off(a.top, b.top) || off(a.width, b.width) || off(a.height, b.height);
}

/** Task 0258 (U5): a finding with a place opens zoomed to it, at this per cent; one with no place opens at Fit. */
export const OPEN_ZOOM = 150;
/** U5: a double-click on the page zooms on that point to this per cent; another double-click returns to Fit. */
export const DOUBLE_CLICK_ZOOM = 200;

export function openingZoom(hasPlace: boolean): 'fit' | number {
  return hasPlace ? OPEN_ZOOM : 'fit';
}

/** U5: what a double-click does: from Fit (or anything below the double-click zoom), zoom in; when zoomed in, Fit. */
export function doubleClickZoom(zoom: 'fit' | number, percent: number | null): 'fit' | number {
  if (zoom === 'fit') return percent !== null && percent >= DOUBLE_CLICK_ZOOM ? 'fit' : DOUBLE_CLICK_ZOOM;
  return zoom >= DOUBLE_CLICK_ZOOM ? 'fit' : DOUBLE_CLICK_ZOOM;
}

/**
 * U5: the scroll that keeps a point of the page under the cursor after the page changed size. {@code pageX} / {@code pageY}
 * are where the page starts inside the scrolled content, {@code fx} / {@code fy} the point as fractions of the page,
 * {@code cx} / {@code cy} the cursor inside the viewer.
 */
export function anchorScroll(a: { pageX: number; pageY: number; width: number; height: number; fx: number; fy: number; cx: number; cy: number }): { left: number; top: number } {
  return { left: Math.max(0, a.pageX + a.fx * a.width - a.cx), top: Math.max(0, a.pageY + a.fy * a.height - a.cy) };
}
