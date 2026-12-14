import { useCallback, useEffect, useMemo, useRef, useState, Fragment } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { markBackToCases } from './casesView';
import useSWR, { useSWRConfig } from 'swr';
import { MousePointerSquareDashed } from 'lucide-react';
import { apiClient } from '../api/client';
import type { FocusedReviewItem, FocusedReviewQueue, ReviewBoundingBox, ReviewCaseSummary } from '../types';
import {
  CAP, REVIEW_KEYS, caseTitle, errorMessage, statusInfo, tileOf, useCaseReviewItems, useFieldCheck, useHeldFieldChecks, usePackage, usePackages, useReviewCases,
} from './data';
import type { StageKey } from './data';
import FieldCheck, { RedactedPage, type FieldCheckActions } from './FieldCheck';
import { FIELD_CHECK_WORDS, fieldCheckTitle } from './fieldCheckRules';
import { CASE_TAGS, NAV, UNREAD_PAGE, UNREAD_PAGE_WORDS, foundSource, pageCheckLabel, reviewReason, secondCheckBanner, sensitiveTypeName } from './words';
import {
  alreadyDecidedText, caseAfter, caseCounts, finishConsequence, finishLabel, finishPlan, finishResultText,
  finishTitle, isAlreadyDecided, maskFoundText, NOTHING_ELSE_READABLE, pageGroups, pageHeading, pageKey, reviewHeadline, shortFileName,
  adjustBox, boxChanged, markStateText, noValueHere, numberMarks, openingZoom, pageStepEyebrow, remainingLabel, type BoxHandle, type MarkState,
} from './reviewRules';
import { Kbd, Notice, PageLoader } from './atoms';
import { ExpandButton, ZoomControls, boxStyle, usePageViewer, type Zoom } from './pageViewer';
import { PageFailed, sameImage, useObjectUrl } from './pageImage';
import { ConfirmDialog } from './admin/shared';
import { useToast } from './toast';
import { RejectCase } from './RejectCase';
import { useUnsavedWork } from './unsavedWork';
import { REVIEW_KEY_ZONE, REVIEW_TYPING_OR_DIALOG } from './shortcuts';

/** Task 0111 (U9): why Redact is unavailable on a finding that has no place yet. */
const REDACT_NEEDS_BOX = 'Draw the box first.';
/** Task 0186: the key of the case field check among the open case's items (a finding id is a UUID). */
const FIELD_CHECK = 'field-check';
/** Task 0258 (safety rule): why Keep visible waits on a finding with no place. */
const NEEDS_BOX_OR_TICK = 'Draw a box around the value, or tick that you checked and there is none.';
/** Task 0258 (U6): the edges and corners of the box Redact covers. */
const HANDLES: readonly BoxHandle[] = ['n', 's', 'e', 'w', 'ne', 'nw', 'se', 'sw'];
/** Task 0280 (owner 13:13, 5): from the Review tab, how long a case's Done card shows before the next case opens. */

/** Task 0258 (U2): a finding decided on the open page in this sitting, kept so the page keeps its numbers. */
interface DecidedMark {
  findingId: string; entityType: string; box: ReviewBoundingBox | null; state: 'redacted' | 'kept';
  documentId: string; pageNumber: number; meta: string;
}
/** A finding of the page as the viewer and the right panel show it. */
interface NumberedMark { findingId: string; entityType: string; box: ReviewBoundingBox | null; state: MarkState; number: number; meta: string }

/**
 * Task 0186 (owner design 1 Dec, with 0158): Review lists the cases in Review, 50 a page, Urgent first, then the oldest.
 * Only the open case shows its items, under a heading per page; the others are one line with their counts. Every value
 * is decided once (Redact or Keep visible); a page finishes by itself after its last decision, and "Finish this page"
 * covers what is still open on it. The case field check is the case's last item. No percentage, no bulk keep.
 */
export default function Review({ caps }: { caps: string[] }) {
  const [params, setParams] = useSearchParams();
  const caseParam = params.get('case');
  const toast = useToast();
  const { mutate: mutateGlobal } = useSWRConfig();
  // The pages of the case list: the place of each page shown so far, so "Previous" goes back exactly.
  const [places, setPlaces] = useState<string[]>([]);
  const after = places.length > 0 ? places[places.length - 1] : null;
  const { data: list, error, isLoading } = useReviewCases(true, after);
  const { data: packages } = usePackages(caps.includes(CAP.desk));
  const { data: heldChecks, mutate: mutateHeld } = useHeldFieldChecks(true);
  const cases = useMemo(() => list?.cases ?? [], [list]);

  // Task 0280 (owner 7 Dec 13:13): the entry point decides the list. Opened from a case (`?case=`), Review shows only that
  // case and ends on its Done card. From the Review tab it lists every waiting case; task 0286 (owner 8 Dec 09:41): after
  // a case's last item there is no Done card, one short toast and the next waiting case at once. A case finished here is
  // not opened again in this visit, even while the server's list still names it.
  const [doneCase, setDoneCase] = useState<string | null>(null);
  const [finished, setFinished] = useState<ReadonlySet<string>>(() => new Set());
  const waiting = useMemo(() => cases.filter((c) => !finished.has(c.packageId)), [cases, finished]);
  const [chosenCase, setChosenCase] = useState<string | null>(null);
  const lastIndex = useRef(0);
  // The case decided on here stays open after the server's list drops it, until its Done card has shown.
  const hadWork = useRef<string | null>(null);
  const working = hadWork.current && !finished.has(hadWork.current) ? hadWork.current : null;
  const openCase = doneCase ?? caseParam ?? working ?? (chosenCase && waiting.some((c) => c.packageId === chosenCase) ? chosenCase
    : caseAfter(waiting, chosenCase ?? '', lastIndex.current)?.packageId ?? null);
  useEffect(() => {
    const at = cases.findIndex((c) => c.packageId === openCase);
    if (at >= 0) lastIndex.current = at;
  }, [cases, openCase]);

  const { data: queue, isLoading: loadingItems, mutate } = useCaseReviewItems(openCase);
  const items = useMemo(() => (queue?.items ?? []).filter((i) => i.packageId === openCase), [queue, openCase]);
  const fieldCheckHeld = !!openCase && ((heldChecks ?? []).includes(openCase)
    || !!cases.find((c) => c.packageId === openCase)?.fieldCheckHeld);
  const groups = useMemo(() => pageGroups(items), [items]);
  // The open case's items in the order they are shown: page by page, then its field check.
  const order = useMemo(() => [...groups.flatMap((g) => g.items.map((i) => i.findingId)), ...(fieldCheckHeld ? [FIELD_CHECK] : [])], [groups, fieldCheckHeld]);

  const [selectedId, setSelectedId] = useState<string | null>(null);
  const selectedKey = selectedId && order.includes(selectedId) ? selectedId : order[0] ?? null;
  const selected = selectedKey && selectedKey !== FIELD_CHECK ? items.find((i) => i.findingId === selectedKey) ?? null : null;
  const index = selectedKey ? order.indexOf(selectedKey) : -1;

  // The open case has nothing left: its items are loaded and empty and its field check is not held.
  const openCaseEmpty = !!openCase && !!list && heldChecks !== undefined && !!queue && !loadingItems
    && items.length === 0 && !fieldCheckHeld;
  // After its last decision made here: opened from the case, its Done card; from the Review tab (task 0286), one toast
  // and the next waiting case at once (D1: never "nothing" while others wait). One message only: the panels do not
  // also say it (0286 b). A case that had nothing from the start says so instead.
  if (openCase && order.length > 0) hadWork.current = openCase;
  useEffect(() => {
    if (!openCaseEmpty || doneCase || !openCase || hadWork.current !== openCase) return;
    setFinished((s) => new Set(s).add(openCase));
    if (caseParam) { setDoneCase(openCase); return; }
    toast(REVIEW_DONE_WORDS.movedOn(nameOf(openCase)), 'mark');
    hadWork.current = null;
    setChosenCase(openCase);
    setSelectedId(null);
  }, [openCaseEmpty, doneCase, openCase, caseParam]); // eslint-disable-line react-hooks/exhaustive-deps
  const linkedNothing = !!caseParam && !doneCase && openCaseEmpty && hadWork.current !== caseParam;

  const [draft, setDraft] = useState<ReviewBoundingBox | null>(null);
  // Task 0074: the marks drawn on a page to check, and its confirmation. Kept per finding, so a refresh loses nothing.
  const [marks, setMarks] = useState<{ findingId: string; boxes: ReviewBoundingBox[]; reviewed: boolean }>({ findingId: '', boxes: [], reviewed: false });
  useUnsavedWork(draft !== null || marks.boxes.length > 0);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const [zoom, setZoom] = useState<Zoom>('fit');
  // Task 0258 (U5): the viewer widened, the left list folded away; Esc returns.
  const [expanded, setExpanded] = useState(false);
  const [finishing, setFinishing] = useState(false);
  // Task 0371: "Nothing readable" asks for the same statement as finishing a page before it closes a page check.
  const [nothingReadableAsk, setNothingReadableAsk] = useState(false);
  const [markHint, setMarkHint] = useState(false);
  const [finishedPage, setFinishedPage] = useState<string | null>(null);
  // Task 0258 (safety rule): the tick "I checked, there is no <kind> here" for a finding with no place.
  const [checkedNone, setCheckedNone] = useState(false);
  // Task 0258 (U2): what was decided on the open case's pages in this sitting, so a page keeps its numbers and states.
  const [decided, setDecided] = useState<Record<string, DecidedMark>>({});
  useEffect(() => { setDecided({}); }, [openCase]);

  const pageCheck = selected?.entityType === UNREAD_PAGE;
  const fieldCheckOpen = selectedKey === FIELD_CHECK && !!openCase;
  const fieldCheckActions = useRef<FieldCheckActions>(null);
  // The mock-up's viewer: the other open values of the page, dashed and clickable.
  const onPage = useMemo(() => (selected ? items.filter((i) => i.documentId === selected.documentId && i.pageNumber === selected.pageNumber) : []),
    [items, selected]);
  const pageMarks = pageCheck && marks.findingId === selected?.findingId ? marks : { findingId: selected?.findingId ?? '', boxes: [], reviewed: false };
  const plan = useMemo(() => (draft ? null : finishPlan(items, selected)), [draft, items, selected]);
  // Task 0258 (U2): the page's findings, numbered top to bottom, open or decided here; the one shown now first in focus.
  const stepMarks = useMemo(() => {
    if (!selected) return [];
    const open = onPage.filter((i) => i.entityType !== UNREAD_PAGE).map((i) => ({
      findingId: i.findingId, entityType: i.entityType, box: i.hasBoundingBox ? i.boundingBox ?? null : null,
      state: (i.findingId === selected.findingId ? 'now' : 'open') as MarkState, meta: queueMeta(i),
    }));
    const done = Object.values(decided).filter((d) => d.documentId === selected.documentId && d.pageNumber === selected.pageNumber
      && !open.some((o) => o.findingId === d.findingId));
    return numberMarks([...open, ...done.map((d) => ({ findingId: d.findingId, entityType: d.entityType, box: d.box, state: d.state as MarkState, meta: d.meta }))]);
  }, [decided, onPage, selected]);
  // Task 0258 (U5): a finding with a place opens zoomed to it; one with no place, and a page to check, open at Fit.
  const opensPlaced = Boolean(selected && selected.entityType !== UNREAD_PAGE && selected.hasBoundingBox);
  useEffect(() => { setZoom(openingZoom(opensPlaced)); }, [selected?.findingId, opensPlaced]);
  const nowMark = stepMarks.find((m) => m.state === 'now');
  const pageChecksOnPage = onPage.filter((i) => i.entityType === UNREAD_PAGE);
  const listKey = selectedKey === FIELD_CHECK ? FIELD_CHECK : selected ? pageKey(selected) : null;

  const titles = useMemo(() => {
    const map = new Map<string, { primary: string; secondary: string }>();
    for (const p of packages ?? []) {
      const t = caseTitle(p.businessIdentifiers);
      map.set(p.packageId, { primary: t.primary, secondary: t.secondary });
    }
    return map;
  }, [packages]);
  const nameOf = (id: string | null) => (id && titles.get(id)?.primary) || 'Case';

  // Task 0280 (owner 13:19): opened from a case, the next return to Cases finds the page as it was left (casesView.ts).
  const navigate = useNavigate();
  const location = useLocation();
  useEffect(() => { if (caseParam) markBackToCases(sessionStorage); }, [caseParam]);
  /** Back to where Review was opened from: the browser's previous page when it is ours, else the case on Cases. */
  const goBack = useCallback(() => {
    if (!caseParam) return;
    if (location.key !== 'default') navigate(-1);
    else navigate(`/case/${caseParam}`, { state: { backFromReview: true } });
  }, [caseParam, location.key, navigate]);
  // Task 0258 (U3): the case's number and its other fields (member, entity) head the page view.
  const caseHeader = openCase ? <CaseHeader title={titles.get(openCase)} /> : null;
  const caseNumber = openCase ? titles.get(openCase)?.primary ?? null : null;
  const { data: openCheck } = useFieldCheck(fieldCheckHeld && openCase ? openCase : undefined);
  const reject = openCase ? <RejectCase key={openCase} packageId={openCase} step="review" link caseName={nameOf(openCase)} /> : null;

  const choose = useCallback((key: string | undefined) => {
    if (!key) return;
    setSelectedId(key);
    setDraft(null);
    setFailure(null);
    setMarkHint(false);
    setCheckedNone(false);
  }, []);

  const openOther = useCallback((packageId: string) => {
    if (caseParam) setParams({}, { replace: true });
    hadWork.current = null; // a case picked from the list replaces the one held open
    setChosenCase(packageId);
    setSelectedId(null);
    setDraft(null);
    setFailure(null);
  }, [caseParam, setParams]);

  /** Takes decided items off the open case at once; the server's lists follow. */
  const removeItems = useCallback(async (ids: Set<string>) => {
    await mutate((current: FocusedReviewQueue | undefined) => current && {
      ...current, items: current.items.filter((i) => !ids.has(i.findingId)), totalItems: Math.max(0, current.totalItems - ids.size),
    }, { revalidate: true });
    void mutateGlobal((key: unknown) => Array.isArray(key) && key[0] === 'review-cases');
  }, [mutate, mutateGlobal]);

  /** The item to show after `gone` leave: the next one in the open case, else the one before. */
  const nextAfter = useCallback((gone: Set<string>) => {
    // Task 0258 (U2): on the page, the next open finding by its number; then the queue's order.
    const open = stepMarks.filter((m) => m.state === 'open' && !gone.has(m.findingId));
    const onPageNext = open.find((m) => m.number > (nowMark?.number ?? 0)) ?? open[0];
    if (onPageNext) return onPageNext.findingId;
    const later = order.slice(index + 1).find((k) => !gone.has(k));
    return later ?? [...order.slice(0, Math.max(0, index))].reverse().find((k) => !gone.has(k));
  }, [index, nowMark, order, stepMarks]);

  /** A page whose last item was just decided finishes by itself: a short, calm line says so. */
  const noteFinishedPages = useCallback((gone: Set<string>) => {
    for (const g of groups) {
      if (g.items.length > 0 && g.items.every((i) => gone.has(i.findingId))) {
        setFinishedPage(`${pageHeading(g)} finished`);
        window.setTimeout(() => setFinishedPage(null), 2400);
      }
    }
  }, [groups]);

  const afterDecision = useCallback(async (gone: Set<string>, resumed: boolean) => {
    const next = nextAfter(gone);
    noteFinishedPages(gone);
    await removeItems(gone);
    // The case's last decision is said once, by the Done card or the toast above (task 0286 b), not here as well.
    if (resumed) mutateGlobal('packages');
    if (next) { setSelectedId(next); setDraft(null); setMarkHint(false); setCheckedNone(false); }
  }, [mutateGlobal, nextAfter, noteFinishedPages, removeItems]); // eslint-disable-line react-hooks/exhaustive-deps

  const alreadyDecidedOnPreview = useCallback(async (findingId: string) => {
    const gone = new Set([findingId]);
    const next = nextAfter(gone);
    await removeItems(gone);
    toast(alreadyDecidedText(!!next));
    if (next) { setSelectedId(next); setDraft(null); }
  }, [nextAfter, removeItems, toast]);

  const decide = useCallback(async (kind: 'redact' | 'keep', nothingReadableStated = false) => {
    if (!selected || busy) return;
    if (pageCheck && kind === 'keep') { setMarkHint(true); return; } // "Mark a value": the page takes the marks
    if (pageCheck && !pageMarks.reviewed) { setFailure(UNREAD_PAGE_WORDS.needsTick); return; }
    if (pageCheck && pageMarks.boxes.length === 0 && !nothingReadableStated) { setNothingReadableAsk(true); return; }
    if (!pageCheck && kind === 'redact' && !selected.hasBoundingBox && !draft) {
      setFailure(`${REDACT_NEEDS_BOX} Drag across the page to mark what should be redacted.`);
      return;
    }
    // Task 0258 (owner 6 Dec 09:06): a finding with no place is kept visible only with the tick; never in one click.
    const unplaced = !pageCheck && !selected.hasBoundingBox;
    if (unplaced && kind === 'keep' && !checkedNone) { setFailure(NEEDS_BOX_OR_TICK); return; }
    setBusy(true);
    setFailure(null);
    const gone = new Set([selected.findingId]);
    try {
      const result = pageCheck
        ? await apiClient.checkReviewPage(selected.findingId, pageMarks.boxes, nothingReadableStated)
        : kind === 'redact'
        ? await apiClient.confirmReviewItem(selected.findingId, draft ?? undefined)
        : await apiClient.dismissReviewItem(selected.findingId, undefined, unplaced && checkedNone);
      if (pageCheck) setMarks({ findingId: '', boxes: [], reviewed: false });
      else {
        // U2: the page keeps the decided finding, numbered, with its state.
        const box = kind === 'redact' ? draft ?? (selected.hasBoundingBox ? selected.boundingBox ?? null : null)
          : selected.hasBoundingBox ? selected.boundingBox ?? null : null;
        setDecided((d) => ({ ...d, [selected.findingId]: { findingId: selected.findingId, entityType: selected.entityType, box,
          state: kind === 'redact' ? 'redacted' : 'kept', documentId: selected.documentId, pageNumber: selected.pageNumber, meta: queueMeta(selected) } }));
      }
      await afterDecision(gone, result.processingResumed);
    } catch (err) {
      // Task 0023 D5 (#160): someone else already decided it (409 REVIEW_ALREADY_DECIDED). Move on, in fixed words.
      if (isAlreadyDecided(err)) {
        const next = nextAfter(gone);
        await removeItems(gone);
        toast(alreadyDecidedText(!!next));
        if (next) { setSelectedId(next); setDraft(null); }
      } else {
        setFailure(errorMessage(err, 'The decision could not be saved. Nothing was changed — try again.'));
      }
    } finally {
      setBusy(false);
    }
  }, [afterDecision, busy, checkedNone, draft, nextAfter, pageCheck, pageMarks, removeItems, selected, toast]);

  /**
   * Task 0258 (U2): "Redact the remaining N on this page": the page's open values that have a place, covered on the server
   * in one step, each audited on its own; a value with no place stays open. With a page check on the page, the
   * confirmation with its tick comes first (the check closes with the page).
   */
  const finishPage = useCallback(async () => {
    if (!plan || busy) return;
    setBusy(true);
    setFailure(null);
    const ids = [...plan.toCover, ...plan.pageChecks].map((i) => i.findingId);
    const gone = new Set(ids);
    try {
      // The confirmation's tick is required when the page has a page check; F closes that check with the page.
      const result = await apiClient.finishReviewPage(plan.documentId, plan.pageNumber, ids, plan.pageChecks.length > 0);
      toast(finishResultText(result.covered, result.alreadyDecided, plan.pageNumber), 'mark');
      setDecided((d) => {
        const next = { ...d };
        for (const i of plan.toCover) {
          next[i.findingId] = { findingId: i.findingId, entityType: i.entityType, box: i.boundingBox ?? null, state: 'redacted',
            documentId: i.documentId, pageNumber: i.pageNumber, meta: queueMeta(i) };
        }
        return next;
      });
      setFinishing(false);
      await afterDecision(gone, result.processingResumed);
    } catch (err) {
      setFinishing(false);
      if (isAlreadyDecided(err)) { await removeItems(new Set()); toast(alreadyDecidedText(false)); }
      else setFailure(errorMessage(err, 'The page could not be finished. Nothing was changed — try again.'));
    } finally {
      setBusy(false);
    }
  }, [afterDecision, busy, plan, removeItems, toast]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.metaKey || event.ctrlKey || event.altKey || event.repeat || finishing || nothingReadableAsk) return;
      const target = event.target as HTMLElement;
      if (target.closest(REVIEW_TYPING_OR_DIALOG)) return;
      // U027 (WCAG 2.1.4): the keys work only while focus is in the list, the page viewer or the decision panel.
      if (!target.closest(REVIEW_KEY_ZONE) && event.key !== 'Escape') return;
      const key = event.key.toLowerCase();
      // U026: in the page viewer the arrow keys scroll the page; J and K still move through the items.
      const inViewer = target.closest('.cf-viewer-canvas') !== null;
      if (inViewer && (event.key === 'ArrowDown' || event.key === 'ArrowUp')) return;
      if (event.shiftKey) return;
      // 0269 (owner 23:11): Enter presses the field check's one button (a focused button or link keeps its own Enter).
      if (event.key === 'Enter' && fieldCheckOpen && !target.closest('button, a, [role="button"]')) { event.preventDefault(); fieldCheckActions.current?.decide(); }
      else if (key === 'r' && fieldCheckOpen) { event.preventDefault(); fieldCheckActions.current?.usePrinted(); }
      else if (key === 'v' && fieldCheckOpen) { event.preventDefault(); fieldCheckActions.current?.keep(); }
      else if (key === 'r' && selected) { event.preventDefault(); void decide('redact'); }
      else if (key === 'v' && selected) { event.preventDefault(); void decide('keep'); }
      else if (key === 'j' || event.key === 'ArrowDown') { event.preventDefault(); choose(order[index + 1]); }
      else if (key === 'k' || event.key === 'ArrowUp') { event.preventDefault(); choose(order[index - 1]); }
      else if (event.key === 'Escape' && draft) setDraft(null);
      else if (event.key === 'Escape' && expanded) setExpanded(false);
      // 0280 (owner 13:19): with nothing else open, Esc takes the same step back as the back link and the browser's Back.
      else if (event.key === 'Escape' && caseParam) { event.preventDefault(); goBack(); }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [caseParam, choose, decide, draft, expanded, fieldCheckOpen, finishing, goBack, index, nothingReadableAsk, order, selected]);

  // U027: Review opens with focus on the current item in the list, so the keys work straight away. Afterwards focus
  // follows the current item while it is in the list, or when it was lost (the decided item's button left the page).
  const openedWithFocus = useRef(false);
  useEffect(() => {
    if (!listKey) return;
    const button = document.getElementById(`cf-q-${listKey}`);
    if (!button) return;
    const active = document.activeElement;
    const lost = !active || active === document.body;
    const inQueue = !!active && !!active.closest('.cf-queue');
    if (!openedWithFocus.current || lost || inQueue) {
      openedWithFocus.current = true;
      if (active !== button) button.focus({ preventScroll: true });
    }
    button.scrollIntoView({ block: 'nearest' });
  }, [listKey, selectedKey]);

  const caseDone = !!doneCase || linkedNothing;
  // 0280 (1): opened from a case, the header counts that case only, as its list does.
  const headline = caseParam ? (caseDone ? null : reviewHeadline(items.length, fieldCheckHeld ? 1 : 0))
    : list ? reviewHeadline(list.totalFindings, list.totalFieldChecks) : null;
  const needsMark = !!selected && !pageCheck && !selected.hasBoundingBox && !draft;
  const unplacedNow = !!selected && !pageCheck && !selected.hasBoundingBox;
  const listed = caseParam ? [] : waiting;
  const openInList = listed.some((c) => c.packageId === openCase);
  const openSummary: ReviewCaseSummary | null = !openCase ? null
    : caseDone ? { packageId: openCase, priority: cases.find((c) => c.packageId === openCase)?.priority ?? 'NORMAL', openFindings: 0, fieldCheckHeld: false }
    : cases.find((c) => c.packageId === openCase) ?? { packageId: openCase, priority: 'NORMAL', openFindings: items.length, fieldCheckHeld };
  // D1, 0280 (5): "All clear" only from the Review tab and only when no case waits; while the next one opens, the loader.
  const nothing = !caseParam && !caseDone && !isLoading && !loadingItems && !selectedKey && waiting.length === 0 && !list?.next;
  const openingNext = !caseParam && !caseDone && !isLoading && !selectedKey && !nothing && !loadingItems;
  // Owner's test 17:51 (V4, V5): while the next case loads, the list stays and only the page area shows the loader.
  const loadingCase = !!openCase && loadingItems && !selectedKey;

  // Task 0258 (U3, U4 1): the open case's own row is the header (number in bold, its counts); its pages under it, indented,
  // named without the case number (the full name on hover); the field check is one row named by what doesn't match.
  const openCaseBlock = openSummary && (
    <div key={openSummary.packageId} className="cf-queue-case" data-open="true">
      <p className="cf-queue-case-head">
        <strong className="cf-mono">{titles.get(openSummary.packageId)?.primary ?? 'Case'}</strong>
        {openSummary.priority === 'URGENT' && <span className="cf-queue-tag">{CASE_TAGS.urgent}</span>}
        <span className="cf-queue-meta">{caseCounts(openSummary.openFindings, openSummary.fieldCheckHeld)}</span>
      </p>
      {/* Task 0258 (U2, U3): one row per page; its findings are in the right panel and on the page. */}
      <ul className="cf-queue-page">
        {groups.map((g) => (
          <li key={g.key}>
            <button type="button" id={`cf-q-${g.key}`} className="cf-queue-item cf-queue-page-title" title={pageHeading(g)}
              aria-current={listKey === g.key ? 'true' : undefined} onClick={() => choose(g.items[0]?.findingId)}>
              <span className="cf-queue-entity"><PageHeading text={pageHeading({ ...g, fileName: shortFileName(g.fileName, caseNumber) })} /></span>{' '}
              <span className="cf-queue-meta">{g.items.length}</span>
            </button>
          </li>
        ))}
      </ul>
      {fieldCheckHeld && (
        <ul className="cf-queue-page">
          <li>
            <button type="button" id={`cf-q-${FIELD_CHECK}`} className="cf-queue-item"
              aria-current={selectedKey === FIELD_CHECK ? 'true' : undefined} onClick={() => choose(FIELD_CHECK)}>
              <span className="cf-queue-entity">{openCheck ? fieldCheckTitle(openCheck.fields) : FIELD_CHECK_WORDS.eyebrow}</span>
            </button>
          </li>
        </ul>
      )}
    </div>
  );

  return (
    <div className="cf-review">
      <header className="cf-page-head cf-review-head">
        <div>
          {/* Task 0280 (owner 13:19): opened from a case, the way back: Cases, or Cases with this case's panel open. */}
          {caseParam && (
            <nav className="cf-backlink" aria-label="Back">
              <Link to="/" state={{ backFromReview: true }}>← {NAV.cases}</Link>
              <span aria-hidden="true"> › </span>
              <Link to={`/case/${caseParam}`} state={{ backFromReview: true }} className="cf-mono">{nameOf(caseParam)}</Link>
            </nav>
          )}
          <h1 className="cf-title">Review</h1>
          <p className="cf-lede">
            {isLoading ? 'Loading the cases…' : headline ? <mark className="cf-mark-text">{headline}</mark>
              : caseParam ? REVIEW_DONE_WORDS.caseClear : 'The queue is clear.'}
          </p>
        </div>
      </header>

      {error && <Notice tone="danger">The review list couldn&apos;t be loaded.</Notice>}
      {isLoading && <PageLoader label="Loading the cases" />}
      <p className="sr-only" aria-live="polite">{finishedPage ?? ''}</p>

      {nothing && (
        <div className="cf-empty cf-empty-large">
          <span className="cf-empty-bars" aria-hidden="true"><span /><span /><span /></span>
          <p className="cf-empty-title">{REVIEW_DONE_WORDS.allClear}</p>
          <p className="cf-empty-text">New findings land here when LexaVault is unsure. Reviewed cases go back to processing by themselves.</p>
          {caps.includes(CAP.desk) && <Link to="/" className="cf-btn" data-variant="ghost">Back to {NAV.cases}</Link>}
        </div>
      )}

      {openingNext && <PageLoader label="Opening the next case" />}

      {(selectedKey || loadingCase || caseDone) && (
        <div className="cf-review-grid" data-item={caseDone ? 'done' : selectedKey === FIELD_CHECK ? 'field-check' : 'finding'} data-expanded={expanded || undefined}>
          <nav className="cf-queue" aria-label="Cases in Review">
            {!openInList && openCaseBlock}
            {listed.map((c) => (c.packageId === openCase ? openCaseBlock : (
              <button key={c.packageId} type="button" className="cf-queue-case-line" onClick={() => openOther(c.packageId)}>
                <span className="cf-mono">{titles.get(c.packageId)?.primary ?? 'Case'}</span>
                {c.priority === 'URGENT' && <span className="cf-queue-tag">{CASE_TAGS.urgent}</span>}
                <span className="cf-queue-meta">{caseCounts(c.openFindings, c.fieldCheckHeld)}</span>
              </button>
            )))}
            {finishedPage && <p className="cf-queue-finished" aria-hidden="true">{finishedPage}</p>}
            {!caseParam && (places.length > 0 || list?.next) && (
              <div className="cf-queue-pager">
                <button type="button" className="cf-btn" data-size="sm" disabled={places.length === 0}
                  onClick={() => setPlaces((p) => p.slice(0, -1))}>Previous 50</button>
                <button type="button" className="cf-btn" data-size="sm" disabled={!list?.next}
                  onClick={() => { const next = list?.next; if (next) setPlaces((p) => [...p, next]); }}>Next 50</button>
              </div>
            )}
          </nav>

          {caseDone && openCase && (
            <DoneCard packageId={openCase} title={titles.get(openCase)?.primary ?? 'Case'} decided={!!doneCase}
              canOpenCases={caps.includes(CAP.desk)} />
          )}

          {loadingCase && (
            <section className="cf-viewer" aria-label="Page">
              <div className="cf-viewer-canvas"><PageLoader label="Loading the case" /></div>
            </section>
          )}

          {fieldCheckOpen && openCase && (
            <FieldCheckArea key={openCase} packageId={openCase} actions={fieldCheckActions} header={caseHeader} caseNumber={caseNumber}
              onDecided={() => { void mutateHeld(); void mutateGlobal(REVIEW_KEYS); }}
              canEditFields={caps.includes(CAP.identifiers)} reject={reject} expanded={expanded} onExpand={setExpanded} />
          )}

          {selected && (
            <>
              <PageStage key={selected.findingId} item={selected} draft={pageCheck ? null : draft} header={caseHeader} caseNumber={caseNumber}
                onDraft={pageCheck ? (box) => { if (box) setMarks({ ...pageMarks, boxes: [...pageMarks.boxes, box] }); } : setDraft}
                boxes={pageCheck ? pageMarks.boxes : undefined} zoom={zoom} onZoom={setZoom} expanded={expanded} onExpand={setExpanded}
                marks={pageCheck ? undefined : stepMarks} openOnPage={onPage.length} onChoose={choose}
                onAlreadyDecided={() => void alreadyDecidedOnPreview(selected.findingId)} />

              <aside className="cf-decision" aria-label="Decision">
                {/* Owner design: information first in a block of fixed height, so the buttons never move. */}
                <div className="cf-decision-info" data-testid="decision-info">
                  <p className="cf-eyebrow">{nowMark ? pageStepEyebrow(selected.pageNumber, nowMark.number, stepMarks.length) : `Item ${index + 1} of ${order.length}`}</p>
                  <h2 className="cf-decision-entity">{nowMark && <span className="cf-mark-no" data-state="now" aria-hidden="true">{nowMark.number}</span>}{pageCheck ? (secondCheckBanner(selected.secondCheck, selected.pageNumber) ?? pageCheckLabel(selected.pageCheck)) : sensitiveTypeName(selected.entityType)}</h2>
                  {!pageCheck && (
                    <p className="cf-found-line">
                      <span className="cf-found-label">Found</span>
                      <span className="cf-mono">{maskFoundText(selected.foundText?.text) ?? (selected.hasBoundingBox ? '—' : 'place not found')}</span>
                      {foundSource(selected.reader) && <span className="cf-muted">· {foundSource(selected.reader)}</span>}
                    </p>
                  )}
                  <p className="cf-decision-reason">{reviewReason(selected)}</p>
                </div>

                <div className="cf-decision-actions" data-testid="decision-actions">
                  <button type="button" className="cf-btn cf-decide" data-variant="redact" onClick={() => void decide('redact')}
                    disabled={busy || needsMark || (pageCheck && !pageMarks.reviewed)}
                    aria-describedby={needsMark ? 'cf-redact-why' : undefined} title={needsMark ? REDACT_NEEDS_BOX : undefined}>
                    {pageCheck ? (pageMarks.boxes.length === 0 ? 'Nothing readable' : UNREAD_PAGE_WORDS.done(pageMarks.boxes.length)) : 'Redact'} <Kbd>R</Kbd>
                  </button>
                  <button type="button" className="cf-btn cf-decide" data-variant="ghost" onClick={() => void decide('keep')}
                    disabled={busy || (unplacedNow && !checkedNone)}>
                    {pageCheck ? 'Mark a value' : 'Keep visible'} <Kbd>V</Kbd>
                  </button>
                  {pageCheck && (
                    <ConfirmDialog open={nothingReadableAsk} title={`Nothing readable on page ${selected.pageNumber}?`} facts={[]}
                      consequence="The page is delivered as it is, with nothing covered on it." confirmLabel="Nothing readable"
                      busy={busy} acknowledge={NOTHING_ELSE_READABLE}
                      onCancel={() => setNothingReadableAsk(false)}
                      onConfirm={() => { setNothingReadableAsk(false); void decide('redact', true); }} />
                  )}
                </div>
                {needsMark && <span id="cf-redact-why" className="cf-decision-why" data-testid="redact-why">{REDACT_NEEDS_BOX}</span>}
                {/* Task 0258 (owner 6 Dec 09:06): no one-click Keep for a finding the AI couldn't place. */}
                {unplacedNow && (
                  <label className="cf-page-reviewed" data-testid="no-value-here">
                    <input type="checkbox" checked={checkedNone} disabled={busy} onChange={(e) => { setFailure(null); setCheckedNone(e.target.checked); }} /> {noValueHere(selected.entityType)}
                  </label>
                )}

                {pageCheck && (
                  <>
                    <label className="cf-page-reviewed">
                      <input type="checkbox" checked={pageMarks.reviewed} disabled={busy} onChange={(e) => { setFailure(null); setMarks({ ...pageMarks, reviewed: e.target.checked }); }} /> {UNREAD_PAGE_WORDS.reviewed}
                    </label>
                    {(markHint || pageMarks.boxes.length > 0) && <p className="cf-decision-hint"><MousePointerSquareDashed size={15} aria-hidden="true" /> {UNREAD_PAGE_WORDS.hint}</p>}
                    {pageMarks.boxes.length > 0 && (
                      <ul className="cf-page-marks">
                        {pageMarks.boxes.map((box, n) => (
                          <li key={`${box.left}-${box.top}-${n}`}>Mark {n + 1}
                            <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" disabled={busy} aria-label={`${UNREAD_PAGE_WORDS.remove} ${n + 1}`}
                              onClick={(e) => {
                                // Task 0089: the button goes with its mark; focus goes to the confirmation, not to the page's start.
                                e.currentTarget.closest('.cf-decision')?.querySelector<HTMLElement>('.cf-page-reviewed input')?.focus();
                                setMarks({ ...pageMarks, boxes: pageMarks.boxes.filter((_, i) => i !== n) });
                              }}>{UNREAD_PAGE_WORDS.remove}</button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </>
                )}
                {needsMark && <p className="cf-decision-hint"><MousePointerSquareDashed size={15} aria-hidden="true" /> Location unknown. Drag across the page to mark it before redacting.</p>}
                {draft && <p className="cf-decision-hint"><MousePointerSquareDashed size={15} aria-hidden="true" /> Your mark will be redacted instead of the detected area. <Kbd>Esc</Kbd> clears it.</p>}
                {failure && <Notice tone="danger">{failure}</Notice>}

                {!pageCheck && stepMarks.length > 0 && (
                  <div className="cf-onpage" data-testid="on-this-page">
                    <p className="cf-onpage-title" id="cf-onpage-title">On this page</p>
                    <ul aria-labelledby="cf-onpage-title">
                      {stepMarks.map((m) => (
                        <li key={m.findingId}>
                          <button type="button" className="cf-onpage-item" data-state={m.state} aria-current={m.state === 'now' ? 'true' : undefined}
                            disabled={m.state === 'redacted' || m.state === 'kept'} onClick={() => choose(m.findingId)}>
                            <span className="cf-mark-no" data-state={m.state} aria-hidden="true">{m.number}</span>
                            <span className="cf-onpage-kind">{sensitiveTypeName(m.entityType)} <span className="cf-queue-meta">{m.meta}</span></span>
                            <span className="cf-onpage-state">{markStateText(m.state)}</span>
                          </button>
                        </li>
                      ))}
                      {pageChecksOnPage.map((i) => (
                        <li key={i.findingId}>
                          <button type="button" className="cf-onpage-item" data-state="open" onClick={() => choose(i.findingId)}>
                            <span className="cf-mark-no" aria-hidden="true">·</span>
                            <span className="cf-onpage-kind">Page check</span>
                            <span className="cf-onpage-state">open</span>
                          </button>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
                <div className="cf-finish">
                  {plan && plan.toCover.length > 1 && (
                    <button type="button" className="cf-plain-link cf-remaining" disabled={busy}
                      onClick={() => { if (plan.pageChecks.length > 0) setFinishing(true); else void finishPage(); }}>{remainingLabel(plan.toCover.length)}</button>
                  )}
                  {plan && (
                    <ConfirmDialog open={finishing} title={finishTitle(plan)}
                      facts={plan.toCover.map((i) => [sensitiveTypeName(i.entityType),
                        <span className="cf-mono" key={i.findingId}>{maskFoundText(i.foundText?.text) ?? '—'}</span>] as [string, React.ReactNode])}
                      consequence={finishConsequence(plan)} confirmLabel={finishLabel(plan)} busy={busy}
                      acknowledge={plan.pageChecks.length > 0 ? NOTHING_ELSE_READABLE : undefined}
                      onCancel={() => setFinishing(false)} onConfirm={() => void finishPage()} />
                  )}
                </div>

                <div className="cf-decision-foot">
                  <p className="cf-hint"><Kbd>J</Kbd><Kbd>K</Kbd> next / previous</p>
                  {reject}
                </div>
              </aside>
            </>
          )}
        </div>
      )}
    </div>
  );
}

/** Task 0186: a tap area of at least 44 × 44 px centred on a box of the page (sizes in per cent of the page). */
function hitStyle(box: ReviewBoundingBox): React.CSSProperties {
  const cx = (box.left + box.width / 2) * 100;
  const cy = (box.top + box.height / 2) * 100;
  const w = box.width * 100;
  const h = box.height * 100;
  return {
    left: `calc(${cx}% - max(22px, ${w / 2}%))`, top: `calc(${cy}% - max(22px, ${h / 2}%))`,
    width: `max(44px, ${w}%)`, height: `max(44px, ${h}%)`,
  };
}

/** A list line's detail: the masked value or "place not found"; a page check has none. */
function queueMeta(item: FocusedReviewItem): string {
  if (item.entityType === UNREAD_PAGE) return 'look over the page';
  if (!item.hasBoundingBox) return 'place not found';
  return maskFoundText(item.foundText?.text) ?? '';
}

function PageStage({ item, draft, onDraft, boxes, marks, openOnPage, onChoose, zoom, onZoom, onAlreadyDecided, header, caseNumber, expanded, onExpand }: {
  item: FocusedReviewItem;
  /** Task 0258 (U3): the case header at the start of the viewer's bar; the file named without the case number. */
  header?: React.ReactNode;
  caseNumber?: string | null;
  /**
   * Task 0258 (U2): every finding of the page, numbered: the one shown now bright, the other open ones dashed (a click
   * opens one), the decided ones with their state.
   */
  marks?: readonly NumberedMark[];
  openOnPage?: number;
  onChoose?: (findingId: string) => void;
  draft: ReviewBoundingBox | null;
  onDraft: (box: ReviewBoundingBox | null) => void;
  /** Task 0074: every mark drawn on a page to check. */
  boxes?: readonly ReviewBoundingBox[];
  zoom: Zoom;
  onZoom: (zoom: Zoom) => void;
  onAlreadyDecided: () => void;
  /** Task 0258 (U5): the viewer widened, the left list folded away. */
  expanded?: boolean;
  onExpand?: (expanded: boolean) => void;
}) {
  const { data, error, isValidating, mutate } = useSWR(['review-preview', item.findingId], () => apiClient.getReviewPagePreview(item.findingId), { revalidateOnFocus: false, compare: sameImage });
  const url = useObjectUrl(data?.blob);
  // Task 0101: the browser could not show the image it got.
  const [brokenUrl, setBrokenUrl] = useState<string | null>(null);
  const broken = url !== null && url === brokenUrl;
  const failed = (Boolean(error) || broken) && !isValidating;
  const retry = () => { void mutate(); };
  // Task 0023 D5: the preview answers 409 REVIEW_ALREADY_DECIDED when someone else decided this finding. Once only.
  const goneReported = useRef(false);
  useEffect(() => {
    if (!goneReported.current && isAlreadyDecided(error)) {
      goneReported.current = true;
      onAlreadyDecided();
    }
  }, [error, onAlreadyDecided]);

  const origin = useRef<{ x: number; y: number } | null>(null);
  // Task 0258 (U6): a drag that resizes or moves the proposed box (or the person's own), from where it started.
  const adjusting = useRef<{ handle: BoxHandle; from: { x: number; y: number }; box: ReviewBoundingBox } | null>(null);
  const [live, setLive] = useState<ReviewBoundingBox | null>(null);
  const [naturalWidth, setNaturalWidth] = useState(0);

  const point = (event: React.PointerEvent) => {
    const rect = surfaceRef.current!.getBoundingClientRect();
    return {
      x: Math.min(Math.max((event.clientX - rect.left) / rect.width, 0), 1),
      y: Math.min(Math.max((event.clientY - rect.top) / rect.height, 0), 1),
    };
  };
  const boxFrom = (a: { x: number; y: number }, b: { x: number; y: number }): ReviewBoundingBox => ({
    left: Math.min(a.x, b.x), top: Math.min(a.y, b.y), width: Math.abs(a.x - b.x), height: Math.abs(a.y - b.y),
  });

  const detected = item.hasBoundingBox ? item.boundingBox : null;
  // U6: the box Redact will cover, which the person can resize and move (not on a page check, which takes new marks).
  const editable = boxes ? null : draft ?? detected ?? null;
  const shown = live ?? (boxes ? null : editable);
  const now = marks?.find((m) => m.state === 'now');
  const focus = draft ?? detected ?? null;
  // Task 0258 (U5): pan, wheel, Ctrl+wheel and double-click zoom; the finding kept in view (`pageViewer.tsx`).
  const { surfaceRef, canvasProps, percent, pageStyle, pans } = usePageViewer({ zoom, onZoom, focus, naturalWidth, url });

  return (
    <section className="cf-viewer" aria-label={`Page ${item.pageNumber} of ${item.fileName}`}>
      <div className="cf-viewer-bar">
        {header}
        <span className="cf-doc-meta" title={item.fileName}>{shortFileName(item.fileName, caseNumber)} · page {item.pageNumber}{boxes ? ` · ${secondCheckBanner(item.secondCheck, item.pageNumber) ?? pageCheckLabel(item.pageCheck)}` : ''}{openOnPage ? ` · ${openOnPage} open on this page` : ''}</span>
        <div className="cf-viewer-tools">
          {draft && <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => onDraft(null)}>Clear mark</button>}
          <ZoomControls percent={percent} zoom={zoom} onZoom={onZoom} />
          {onExpand && <ExpandButton expanded={Boolean(expanded)} onExpand={onExpand} />}
        </div>
      </div>
      {/* U026 (WCAG 2.1.1): the page can be scrolled by keyboard when zoomed in. */}
      <div className="cf-viewer-canvas" {...canvasProps} tabIndex={0} role="group" aria-label={`Page ${item.pageNumber}, scroll with the arrow keys`}>
        {failed && <PageFailed onRetry={retry} />}
        {!failed && (!url || broken) && <PageLoader label="Rendering page" />}
        {url && !broken && !failed && (
          <div
            ref={surfaceRef}
            className="cf-page"
            style={pageStyle}
            data-needs-mark={!item.hasBoundingBox || undefined}
            onPointerCancel={() => { origin.current = null; adjusting.current = null; setLive(null); }}
            onPointerDown={(e) => {
              if (pans(e)) return; // V1: Space held, the viewer pans; otherwise a drag draws at any zoom
              e.currentTarget.setPointerCapture(e.pointerId);
              const handle = (e.target as HTMLElement).closest('[data-handle]')?.getAttribute('data-handle') as BoxHandle | null;
              if (handle && editable) { adjusting.current = { handle, from: point(e), box: editable }; origin.current = null; }
              else { origin.current = point(e); adjusting.current = null; }
              setLive(null);
            }}
            onPointerMove={(e) => {
              const p = point(e);
              const a = adjusting.current;
              if (a) setLive(adjustBox(a.box, a.handle, p.x - a.from.x, p.y - a.from.y));
              else if (origin.current) setLive(boxFrom(origin.current, p));
            }}
            onPointerUp={(e) => {
              const p = point(e);
              const a = adjusting.current;
              if (a) {
                adjusting.current = null;
                setLive(null);
                const box = adjustBox(a.box, a.handle, p.x - a.from.x, p.y - a.from.y);
                if (boxChanged(box, a.box)) onDraft(box);
              } else if (origin.current) {
                const box = boxFrom(origin.current, p);
                origin.current = null;
                setLive(null);
                if (box.width > 0.01 && box.height > 0.005) onDraft(box);
              }
            }}
          >
            <img
              src={url}
              alt={`Page ${item.pageNumber} of ${item.fileName}`}
              draggable={false}
              onLoad={(e) => setNaturalWidth(e.currentTarget.naturalWidth)}
              onError={() => setBrokenUrl(url)}
            />
            {marks?.filter((m) => m.state !== 'now' && m.box).map((m) => (
              <Fragment key={m.findingId}>
                <span className="cf-box" data-kind={m.state === 'open' ? 'other' : m.state} style={boxStyle(m.box!)} aria-hidden="true">
                  <span className="cf-mark-no" data-state={m.state}>{m.state === 'redacted' ? '✓' : m.number}</span>
                </span>
                {/* At least 44 px to tap on a tablet, centred on the value; the outline keeps the value's own size. */}
                {m.state === 'open' && (
                  <button type="button" className="cf-box-hit" style={hitStyle(m.box!)} tabIndex={-1}
                    aria-label={`Open ${m.number}, ${sensitiveTypeName(m.entityType)}`} title={sensitiveTypeName(m.entityType)}
                    onPointerDown={(e) => e.stopPropagation()} onClick={() => onChoose?.(m.findingId)} />
                )}
              </Fragment>
            ))}
            {boxes?.map((box, n) => <span key={n} className="cf-box" data-kind="drawn" style={boxStyle(box)} aria-hidden="true" />)}
            {boxes && live && <span className="cf-box" data-kind="drawn" style={boxStyle(live)} aria-hidden="true" />}
            {/* U6: the box Redact covers; its edges and corners resize it, its middle moves it. No extra clicks. */}
            {shown && (
              <span className="cf-box cf-box-edit" data-kind={draft || live ? 'drawn' : 'detected'} data-testid="box-edit" style={boxStyle(shown)} data-handle="move">
                {now && <span className="cf-mark-no" data-state="now" aria-hidden="true">{now.number}</span>}
                {HANDLES.map((h) => <span key={h} className="cf-handle" data-handle={h} aria-hidden="true" />)}
              </span>
            )}
          </div>
        )}
      </div>
    </section>
  );
}

/**
 * Task 0107/0186: the case field check, the last item of its case; never a gate, the documents never move.
 * Task 0258 (U4, canvas 0ac6c1d0 Main): the document in the centre, the fields, Reason and buttons in the right panel.
 */
function FieldCheckArea({ packageId, header, caseNumber, actions, onDecided, canEditFields, reject, expanded, onExpand }: {
  packageId: string; header: React.ReactNode; caseNumber: string | null; actions: React.RefObject<FieldCheckActions>;
  onDecided: () => void;
  /** Task 0132 (D1): may change case fields (Business Admin > Case fields), so the line links there. */
  canEditFields: boolean;
  reject: React.ReactNode;
  /** Task 0258 (U5): Expand, as on the findings page. */
  expanded: boolean;
  onExpand: (expanded: boolean) => void;
}) {
  const { data: check, error, isLoading, mutate } = useFieldCheck(packageId);
  // Owner's test 7 Dec 12:40 (D2): a wheel turned over the open Reason list can scroll the page behind it; each pick
  // brings the page back to the value.
  const [picks, setPicks] = useState(0);
  const footer = (
    <>
      {/* Task 0132 (D1): the owner-approved way to stop checking a field is its "Checked in documents" switch (named so since task 0268). */}
      <p className="cf-muted cf-small" data-testid="field-check-how-to-stop">
        {canEditFields ? <>{FIELD_CHECK_WORDS.howToStop.replace(`${FIELD_CHECK_WORDS.businessAdmin}.`, '')}<Link to="/admin/fields">{FIELD_CHECK_WORDS.businessAdmin}</Link>.</>
          : FIELD_CHECK_WORDS.howToStop}
      </p>
      <div className="cf-decision-foot">
        <p className="cf-hint"><Kbd>J</Kbd><Kbd>K</Kbd> next / previous</p>
        {reject}
      </div>
    </>
  );
  return (
    <>
      {check ? <RedactedPage packageId={packageId} check={check} caseNumber={caseNumber} header={header} expanded={expanded} onExpand={onExpand} recentre={picks} /> : (
        <section className="cf-viewer" aria-label={FIELD_CHECK_WORDS.eyebrow}>
          <div className="cf-viewer-bar">{header}</div>
          {isLoading && <PageLoader label="Reading the documents" />}
          {error && <Notice tone="danger">The case field check couldn&apos;t be loaded.</Notice>}
        </section>
      )}
      {check ? (
        <FieldCheck ref={actions} packageId={packageId} check={check} caseNumber={caseNumber} footer={footer}
          onDecided={() => { void mutate(); onDecided(); }} onReasonPicked={() => setPicks((n) => n + 1)} />
      ) : (
        <aside className="cf-decision" aria-label="Decision">
          <p className="cf-eyebrow">{FIELD_CHECK_WORDS.panelEyebrow}</p>
          {footer}
        </aside>
      )}
    </>
  );
}

/** Task 0280 (owner 13:13): the words of the Done card and of an empty Review. */
export const REVIEW_DONE_WORDS = {
  saved: (title: string) => `Case ${title}: decision saved.`,
  nothingHere: (title: string) => `Case ${title}: nothing waiting for you.`,
  caseClear: 'Nothing waiting in this case.',
  allClear: 'All clear: nothing waiting for you',
  follow: 'Follow this case',
  back: `Back to ${NAV.cases}`,
  status: 'Where the case is now',
  /** Task 0286 (owner 8 Dec 09:41): from the Review tab, after a case's last decision; the next case opens at once. */
  movedOn: (title: string) => `${title} saved · back in processing`,
} as const;

/** The case's way after Review, as the Done card follows it (owner: Moving on → Redacting → Exported ✓). */
export function doneSteps(stage: StageKey): { steps: string[]; now: number; stopped: boolean } {
  const steps = ['Moving on', 'Redacting', ...(stage === 'approval' ? ['Waiting for approval'] : []),
    ...(stage === 'exporting' ? ['Exporting'] : []), 'Exported ✓'];
  if (stage === 'stopped') return { steps, now: -1, stopped: true };
  const at = stage === 'redacting' ? 1 : stage === 'approval' ? steps.indexOf('Waiting for approval')
    : stage === 'exporting' ? steps.indexOf('Exporting') : stage === 'delivered' ? steps.length - 1 : 0;
  return { steps, now: at, stopped: false };
}

/**
 * Task 0280 (owner 13:13, 4): after a case's last decision the right side becomes this card: what was saved, a status
 * line that follows the case live, and the way on. No jump to another case from here.
 */
function DoneCard({ packageId, title, decided, canOpenCases }: { packageId: string; title: string; decided: boolean; canOpenCases: boolean }) {
  const { data: pkg } = usePackage(packageId);
  const way = doneSteps(pkg ? tileOf(pkg) : 'review');
  return (
    <section className="cf-review-done" aria-label="Case done" data-testid="review-done">
      <span className="cf-created-seal" aria-hidden="true"><span /><span /><span /></span>
      <h2 className="cf-title">{decided ? REVIEW_DONE_WORDS.saved(title) : REVIEW_DONE_WORDS.nothingHere(title)}</h2>
      <p className="cf-eyebrow">{REVIEW_DONE_WORDS.status}</p>
      {way.stopped ? (
        <p className="cf-done-status" role="status" data-testid="done-status">{statusInfo(pkg?.status ?? '').label}</p>
      ) : (
        <ol className="cf-done-steps" role="status" aria-live="polite" data-testid="done-status">
          {way.steps.map((step, n) => (
            <li key={step} data-state={n < way.now ? 'done' : n === way.now ? 'now' : 'next'} aria-current={n === way.now ? 'step' : undefined}>{step}</li>
          ))}
        </ol>
      )}
      {canOpenCases && (
        <div className="cf-created-actions">
          <Link to={`/case/${packageId}`} className="cf-btn" data-variant="solid">{REVIEW_DONE_WORDS.follow}</Link>
          <Link to="/" className="cf-btn" data-variant="ghost">{REVIEW_DONE_WORDS.back}</Link>
        </div>
      )}
    </section>
  );
}

/** Task 0258 (U3): the open case's number in bold, its member number and entity under it, at the start of the page view. */
function CaseHeader({ title }: { title?: { primary: string; secondary: string } }) {
  return (
    <span className="cf-view-case">
      <strong className="cf-mono">{title?.primary ?? 'Case'}</strong>
      {title?.secondary && <span className="cf-view-case-more">{title.secondary}</span>}
    </span>
  );
}

/** Task 0186 screen check: "{file} · page N"; a long file name may wrap, "page N" never splits. Same text. */
function PageHeading({ text }: { text: string }) {
  const at = text.lastIndexOf(' · page ');
  if (at < 0) return <>{text}</>;
  return <>{text.slice(0, at)} · <span className="cf-nowrap">{text.slice(at + 3)}</span></>;
}
