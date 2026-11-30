import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import useSWR, { useSWRConfig } from 'swr';
import { Minus, MousePointerSquareDashed, Plus, X } from 'lucide-react';
import { apiClient } from '../api/client';
import type { FocusedReviewItem, FocusedReviewQueue, ReviewBoundingBox, ReviewFoundText } from '../types';
import { CAP, caseTitle, errorMessage, useFieldCheck, useHeldFieldChecks, usePackages, useReviewQueue } from './data';
import FieldCheck from './FieldCheck';
import { FIELD_CHECK_WORDS } from './fieldCheckRules';
import { FINAL_CHECK_WORDS, NAV, REVIEW_WORDS, SECOND_CHECK_WORDS, UNREAD_PAGE, UNREAD_PAGE_WORDS, finalCheckReason, finalCheckWhy, foundByText, pageCheckLabel, pageCheckWhy, isFinalCheck, secondCheckBanner, sensitiveTypeName, whyAsked } from './words';
import { PREVIEW_PIXELS_PER_CSS_PIXEL, alreadyDecidedText, bulkButtonText, bulkConfirmBody, bulkConfirmTitle, bulkPlan, bulkResultText, bulkUnplacedNote, bulkWaitingText, heldCheckNotice, heldChecksInView, isAlreadyDecided, maskFoundText, nextZoom, fitWidth, OWN_FIELD_CHECK_LINE } from './reviewRules';
import { Kbd, Notice, Spinner } from './atoms';
import { PageFailed, sameImage, useObjectUrl } from './pageImage';
import { ConfirmDialog } from './admin/shared';
import { useToast } from './toast';
import { RejectCase } from './RejectCase';
import { useUnsavedWork } from './unsavedWork';
import { REVIEW_KEY_ZONE, TYPING_OR_DIALOG } from './shortcuts';

/** Task 0111 (U9): why Redact is unavailable on a finding that has no place yet. */
const REDACT_NEEDS_BOX = 'Draw the box first.';

type Zoom = 'fit' | number;

/** The found text only when the server sent a usable one; anything else hides the row (fail closed). */
function foundTextOf(item: FocusedReviewItem): ReviewFoundText | null {
  const value = item.foundText;
  if (!value || typeof value.text !== 'string' || !value.text.trim()) return null;
  return {
    text: value.text,
    before: typeof value.before === 'string' ? value.before : '',
    after: typeof value.after === 'string' ? value.after : '',
  };
}

export default function Review({ caps }: { caps: string[] }) {
  const [params, setParams] = useSearchParams();
  const caseFilter = params.get('case');
  const toast = useToast();
  const { mutate: mutateGlobal } = useSWRConfig();
  const { data: queue, error, isLoading, mutate } = useReviewQueue(true);
  const { data: packages } = usePackages(caps.includes(CAP.desk));
  // Task 0107: cases whose case-field check waits for a person. One Review: they are shown here with the findings.
  const { data: heldChecks, mutate: mutateHeld } = useHeldFieldChecks(true);

  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [draft, setDraft] = useState<ReviewBoundingBox | null>(null);
  // Task 0074: the boxes drawn on a page to check, and its confirmation. Kept per finding, so a refresh loses nothing.
  const [marks, setMarks] = useState<{ findingId: string; boxes: ReviewBoundingBox[]; reviewed: boolean }>({ findingId: '', boxes: [], reviewed: false });
  useUnsavedWork(draft !== null || marks.boxes.length > 0);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const [decided, setDecided] = useState(0);
  const [zoom, setZoom] = useState<Zoom>('fit');
  const [confirmingBulk, setConfirmingBulk] = useState(false);

  const titles = useMemo(() => {
    const map = new Map<string, string>();
    for (const p of packages ?? []) map.set(p.packageId, caseTitle(p.businessIdentifiers).primary);
    return map;
  }, [packages]);

  /** The queue's case line: the same words as the Cases row, main ID then the other displayable fields (owner, U015 answer 3). */
  const queueTitles = useMemo(() => {
    const map = new Map<string, string>();
    for (const p of packages ?? []) {
      const t = caseTitle(p.businessIdentifiers);
      map.set(p.packageId, t.secondary ? `${t.primary} · ${t.secondary}` : t.primary);
    }
    return map;
  }, [packages]);

  const items = useMemo(
    () => (queue?.items ?? []).filter((i) => !caseFilter || i.packageId === caseFilter),
    [queue, caseFilter],
  );
  const selected = items.find((i) => i.findingId === selectedId) ?? items[0] ?? null;
  const index = selected ? items.indexOf(selected) : -1;
  const pageCheck = selected?.entityType === UNREAD_PAGE;
  const pageMarks = pageCheck && marks.findingId === selected?.findingId ? marks : { findingId: selected?.findingId ?? '', boxes: [], reviewed: false };
  const found = selected ? foundTextOf(selected) : null;
  const bulk = useMemo(() => (selected?.entityType === UNREAD_PAGE ? null : bulkPlan(items, selected, draft !== null)), [items, selected, draft]);

  const select = useCallback((item: FocusedReviewItem | undefined) => {
    if (!item) return;
    setSelectedId(item.findingId);
    setDraft(null);
    setFailure(null);
    document.getElementById(`cf-q-${item.findingId}`)?.scrollIntoView({ block: 'nearest' });
  }, []);

  const removeFromQueue = useCallback((ids: Set<string>) => mutate(
    (current: FocusedReviewQueue | undefined) => current && {
      ...current,
      items: current.items.filter((i) => !ids.has(i.findingId)),
      totalItems: Math.max(0, current.totalItems - ids.size),
    },
    { revalidate: true },
  ), [mutate]);

  /** The next finding to show after `gone` leave the queue: the first one after the current place, else before it. */
  const nextAfter = useCallback((gone: Set<string>) => {
    const later = items.slice(index + 1).find((i) => !gone.has(i.findingId));
    return later ?? [...items.slice(0, Math.max(0, index))].reverse().find((i) => !gone.has(i.findingId));
  }, [index, items]);

  /** Task 0023 D5: the page preview says someone else already decided this finding. Take it off and move on. */
  const alreadyDecidedOnPreview = useCallback(async (findingId: string) => {
    const gone = new Set([findingId]);
    const next = nextAfter(gone);
    await removeFromQueue(gone);
    toast(alreadyDecidedText(!!next));
    if (next) { setSelectedId(next.findingId); setDraft(null); }
  }, [nextAfter, removeFromQueue, toast]);

  const announceResumed = useCallback((packageId: string) => {
    mutateGlobal('packages');
    toast(`${titles.get(packageId) ?? 'Case'} is fully reviewed and back in processing.`, 'mark');
  }, [mutateGlobal, titles, toast]);

  const decide = useCallback(async (kind: 'redact' | 'keep') => {
    if (!selected || busy) return;
    if (pageCheck && (kind === 'keep' || !pageMarks.reviewed)) {
      setFailure(UNREAD_PAGE_WORDS.needsTick);
      return;
    }
    if (!pageCheck && kind === 'redact' && !selected.hasBoundingBox && !draft) {
      setFailure(`${REDACT_NEEDS_BOX} Drag across the page to mark what should be redacted.`);
      return;
    }
    setBusy(true);
    setFailure(null);
    const gone = new Set([selected.findingId]);
    const next = nextAfter(gone);
    try {
      const result = pageCheck
        ? await apiClient.checkReviewPage(selected.findingId, pageMarks.boxes)
        : kind === 'redact'
        ? await apiClient.confirmReviewItem(selected.findingId, draft ?? undefined)
        : await apiClient.dismissReviewItem(selected.findingId);
      setDecided((n) => n + 1);
      if (pageCheck) setMarks({ findingId: '', boxes: [], reviewed: false });
      await removeFromQueue(gone);
      if (result.processingResumed) announceResumed(result.packageId);
      if (next) { setSelectedId(next.findingId); setDraft(null); }
    } catch (err) {
      // Task 0023 D5 (#160): someone else already decided it (409 REVIEW_ALREADY_DECIDED). Move on, in fixed words.
      if (isAlreadyDecided(err)) {
        await removeFromQueue(gone);
        toast(alreadyDecidedText(!!next));
        if (next) { setSelectedId(next.findingId); setDraft(null); }
      } else {
        setFailure(errorMessage(err, 'The decision could not be saved. Nothing was changed — try again.'));
      }
    } finally {
      setBusy(false);
    }
  }, [announceResumed, busy, draft, nextAfter, pageCheck, pageMarks, removeFromQueue, selected, toast]);

  /**
   * "Redact all like this": each finding is confirmed through its own call, so each one is audited as its own
   * decision. Findings whose place was not found are skipped and stay in the queue.
   */
  const redactAllLikeThis = useCallback(async () => {
    if (!selected || !bulk || busy) return;
    setBusy(true);
    setFailure(null);
    const gone = new Set<string>();
    let redacted = 0;
    let failed = 0;
    let alreadyDecided = 0;
    const resumed = new Set<string>();
    try {
      for (const item of bulk.toRedact) {
        const box = item.findingId === selected.findingId ? draft ?? item.boundingBox ?? undefined : item.boundingBox ?? undefined;
        try {
          const result = await apiClient.confirmReviewItem(item.findingId, box);
          redacted += 1;
          gone.add(item.findingId);
          if (result.processingResumed) resumed.add(result.packageId);
        } catch (err) {
          if (isAlreadyDecided(err)) { gone.add(item.findingId); alreadyDecided += 1; } // decided by someone else (0023 D5)
          else failed += 1;
        }
      }
    } finally {
      setDecided((n) => n + redacted);
      const next = gone.has(selected.findingId) ? nextAfter(gone) : selected;
      if (gone.size > 0) await removeFromQueue(gone);
      resumed.forEach(announceResumed);
      toast(bulkResultText(redacted, bulk.skipped.length, failed, alreadyDecided), failed > 0 ? undefined : 'mark');
      if (next && next.findingId !== selected.findingId) { setSelectedId(next.findingId); setDraft(null); }
      setBusy(false);
    }
  }, [announceResumed, bulk, busy, draft, nextAfter, removeFromQueue, selected, toast]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.metaKey || event.ctrlKey || event.altKey || event.repeat || confirmingBulk) return;
      const target = event.target as HTMLElement;
      if (target.closest(TYPING_OR_DIALOG)) return;
      // U027 (WCAG 2.1.4): the keys work only while focus is in the queue, the page viewer or the decision panel.
      if (!target.closest(REVIEW_KEY_ZONE) && event.key !== 'Escape') return;
      const key = event.key.toLowerCase();
      // U026: in the page viewer the arrow keys scroll the page; J and K still move through the queue.
      const inViewer = target.closest('.cf-viewer-canvas') !== null;
      if (inViewer && (event.key === 'ArrowDown' || event.key === 'ArrowUp')) return;
      if (key === 'r' && event.shiftKey) { event.preventDefault(); if (bulk && bulk.toRedact.length > 0 && !busy) setConfirmingBulk(true); }
      else if (key === 'r') { event.preventDefault(); decide('redact'); }
      else if (key === 'v') { event.preventDefault(); decide('keep'); }
      else if (key === 'j' || event.key === 'ArrowDown') { event.preventDefault(); select(items[index + 1]); }
      else if (key === 'k' || event.key === 'ArrowUp') { event.preventDefault(); select(items[index - 1]); }
      else if (event.key === 'Escape' && draft) setDraft(null);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [bulk, busy, confirmingBulk, decide, draft, index, items, select]);

  // U027: Review opens with focus on the current finding in the queue, so the keys work straight away. Afterwards
  // focus follows the current finding while it is in the queue, or when it was lost (the decided finding's button
  // left the page, or Redact was disabled while saving), so the next key still lands in the queue.
  const openedWithFocus = useRef(false);
  const selectedFindingId = selected?.findingId ?? null;
  useEffect(() => {
    if (!selectedFindingId) return;
    const button = document.getElementById(`cf-q-${selectedFindingId}`);
    if (!button) return;
    const active = document.activeElement;
    const lost = !active || active === document.body;
    const inQueue = !!active && !!active.closest('.cf-queue');
    if (!openedWithFocus.current || lost || inQueue) {
      openedWithFocus.current = true;
      if (active !== button) button.focus({ preventScroll: true });
    }
  }, [selectedFindingId]);

  const grouped = useMemo(() => {
    const map = new Map<string, FocusedReviewItem[]>();
    for (const item of items) map.set(item.packageId, [...(map.get(item.packageId) ?? []), item]);
    return [...map.entries()];
  }, [items]);

  const remaining = items.length;
  // Task 0148 (D17): with ?case= only that case's own check counts; never another case's.
  const held = heldChecksInView(heldChecks ?? [], caseFilter);
  const notice = heldCheckNotice(held, caseFilter);
  const checkCase = caseFilter && held.includes(caseFilter) && items.length === 0 ? caseFilter
    : !selected && !caseFilter && held.length > 0 ? held[0] : null;
  const progress = decided + remaining === 0 ? 0 : decided / (decided + remaining);
  const needsMark = !!selected && !pageCheck && !selected.hasBoundingBox && !draft;

  return (
    <div className="cf-review">
      <header className="cf-page-head cf-review-head">
        <div>
          <h1 className="cf-title">Review</h1>
          <p className="cf-lede">
            {isLoading ? 'Loading the queue…' : remaining === 0 ? (checkCase ? <><mark className="cf-mark-text">{held.length} case field {held.length === 1 ? 'check' : 'checks'}</mark> need a decision</> : 'The queue is clear.') : (
              <><mark className="cf-mark-text">{remaining} {remaining === 1 ? 'finding' : 'findings'}</mark> need a decision{caseFilter ? ' in this case' : ''}</>
            )}
          </p>
        </div>
        {/* U019: no meter while there is nothing to review. */}
        {remaining > 0 && (
          <div className="cf-review-meter" aria-label={`${decided} decided this session`}>
            <span className="cf-doc-meta">{decided} decided this session</span>
            <span className="cf-meter" aria-hidden="true"><span style={{ width: `${progress * 100}%` }} /></span>
          </div>
        )}
      </header>

      {caseFilter && (
        <p className="cf-filter-pill">
          Showing <span className="cf-mono">{titles.get(caseFilter) ?? 'one case'}</span>
          <button type="button" onClick={() => setParams({}, { replace: true })} aria-label="Show all cases"><X size={13} /></button>
        </p>
      )}

      {selected && (
        <div className="cf-review-reject">
          <RejectCase key={selected.packageId} packageId={selected.packageId} step="review" small
            caseName={titles.get(selected.packageId) ?? queueTitles.get(selected.packageId) ?? 'this case'} />
        </div>
      )}
      {error && <Notice tone="danger">The review queue couldn&apos;t be loaded.</Notice>}
      {isLoading && <div className="cf-center"><Spinner label="Loading queue" /></div>}

      {checkCase && (
        <FieldCheckArea packageId={checkCase} title={titles.get(checkCase) ?? queueTitles.get(checkCase) ?? 'Case'}
          others={held.filter((id) => id !== checkCase)} titles={queueTitles} onDecided={() => void mutateHeld()}
          canEditFields={caps.includes(CAP.identifiers)} />
      )}
      {selected && notice?.kind === 'own' && <Notice tone="mark">{OWN_FIELD_CHECK_LINE}</Notice>}
      {selected && notice?.kind === 'list' && (
        <Notice tone="mark">{FIELD_CHECK_WORDS.queueTitle} waiting: {notice.ids.map((id, n) => (
          <span key={id}>{n > 0 ? ', ' : ''}<Link to={`/review?case=${id}`}>{queueTitles.get(id) ?? 'a case'}</Link></span>
        ))}</Notice>
      )}

      {!isLoading && !selected && !checkCase && (
        <div className="cf-empty cf-empty-large">
          <span className="cf-empty-bars" aria-hidden="true"><span /><span /><span /></span>
          <p className="cf-empty-title">Nothing left to decide</p>
          <p className="cf-empty-text">
            {decided > 0 ? `You cleared ${decided} ${decided === 1 ? 'finding' : 'findings'}. Reviewed cases are already back in processing.` : 'New findings land here when LexaVault is unsure.'}
          </p>
          {caps.includes(CAP.desk) && <Link to="/" className="cf-btn" data-variant="ghost">Back to {NAV.cases}</Link>}
        </div>
      )}

      {selected && (
        <div className="cf-review-grid">
          <nav className="cf-queue" aria-label="Findings queue">
            {grouped.map(([packageId, list]) => (
              <div key={packageId} className="cf-queue-case">
                {!caseFilter && <p className="cf-queue-case-title cf-mono">{queueTitles.get(packageId) ?? 'Case'}</p>}
                <ul>
                  {list.map((item) => {
                    const masked = maskFoundText(foundTextOf(item)?.text);
                    return (
                      <li key={item.findingId}>
                        <button
                          type="button"
                          id={`cf-q-${item.findingId}`}
                          className="cf-queue-item"
                          aria-current={item.findingId === selected.findingId ? 'true' : undefined}
                          onClick={() => select(item)}
                        >
                          <span className="cf-queue-entity">{sensitiveTypeName(item.entityType)}</span>
                          <span className="cf-queue-meta">
                            {!item.hasBoundingBox && item.entityType !== UNREAD_PAGE ? `${REVIEW_WORDS.placeNotFound} · ` : masked ? <><span className="cf-queue-found" aria-label="Text found, masked">{masked}</span> · </> : null}
                            p.{item.pageNumber}{item.entityType === UNREAD_PAGE ? '' : ` · ${Math.round(item.confidence * 100)}%`}
                          </span>
                        </button>
                      </li>
                    );
                  })}
                </ul>
              </div>
            ))}
          </nav>

          <PageStage key={selected.findingId} item={selected} draft={pageCheck ? null : draft}
            onDraft={pageCheck ? (box) => { if (box) setMarks({ ...pageMarks, boxes: [...pageMarks.boxes, box] }); } : setDraft}
            boxes={pageCheck ? pageMarks.boxes : undefined} zoom={zoom} onZoom={setZoom}
            onAlreadyDecided={() => void alreadyDecidedOnPreview(selected.findingId)} />

          <aside className="cf-decision" aria-label="Decision">
            <span className="cf-eyebrow">Finding {index + 1} of {remaining}</span>
            <h2 className="cf-decision-entity">{sensitiveTypeName(selected.entityType)}</h2>

            {found && (
              <div className="cf-found">
                <span className="cf-found-label">{REVIEW_WORDS.textFound}</span>
                <span className="cf-found-value cf-mono">{found.text}</span>
                {(found.before || found.after) && (
                  <span className="cf-found-context">“{found.before}<strong>{found.text}</strong>{found.after}”</span>
                )}
              </div>
            )}

            {pageCheck && <p className="cf-page-unreadable"><strong>{secondCheckBanner(selected.secondCheck, selected.pageNumber) ?? pageCheckLabel(selected.pageCheck)}</strong></p>}
            <p className="cf-decision-reason">{selected.entityType === UNREAD_PAGE ? (isFinalCheck(selected.secondCheck) ? finalCheckWhy(selected.secondCheck) : selected.secondCheck ? SECOND_CHECK_WORDS.why : pageCheckWhy(selected.pageCheck)) : whyAsked(selected.reason, selected.confidence, queue?.autoRedactThreshold)}</p>

            <dl className="cf-facts">
              <div><dt>Case</dt><dd className="cf-mono">{titles.get(selected.packageId) ?? '—'}</dd></div>
              <div><dt>Document</dt><dd>{selected.fileName}, page {selected.pageNumber}</dd></div>
              {foundByText(selected.foundBy) && <div><dt>Found by</dt><dd>{isFinalCheck(selected.secondCheck) ? FINAL_CHECK_WORDS.foundBy : selected.secondCheck ? SECOND_CHECK_WORDS.foundBy : foundByText(selected.foundBy)}</dd></div>}
            </dl>
            {finalCheckReason(selected.secondCheck) && (
              <details className="cf-disclosure">
                <summary>Technical details</summary>
                <dl className="cf-facts">
                  <div><dt>{FINAL_CHECK_WORDS.reason}</dt><dd className="cf-mono">{finalCheckReason(selected.secondCheck)}</dd></div>
                </dl>
              </details>
            )}

            {pageCheck && (
              <>
                <p className="cf-decision-hint"><MousePointerSquareDashed size={15} aria-hidden="true" /> {UNREAD_PAGE_WORDS.hint}</p>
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
                <label className="cf-page-reviewed">
                  <input type="checkbox" checked={pageMarks.reviewed} disabled={busy} onChange={(e) => { setFailure(null); setMarks({ ...pageMarks, reviewed: e.target.checked }); }} /> {UNREAD_PAGE_WORDS.reviewed}
                </label>
              </>
            )}
            {needsMark && (
              <p className="cf-decision-hint"><MousePointerSquareDashed size={15} aria-hidden="true" /> {'Location unknown. Drag across the page to mark it before redacting.'}</p>
            )}
            {draft && (
              <p className="cf-decision-hint"><MousePointerSquareDashed size={15} aria-hidden="true" /> Your mark will be redacted instead of the detected area. <Kbd>Esc</Kbd> clears it.</p>
            )}
            {failure && <Notice tone="danger">{failure}</Notice>}

            <div className="cf-decision-actions">
              <button type="button" className="cf-btn cf-decide" data-variant="redact" onClick={() => decide('redact')} disabled={busy || needsMark || (pageCheck && !pageMarks.reviewed)}
                aria-describedby={needsMark ? 'cf-redact-why' : undefined} title={needsMark ? REDACT_NEEDS_BOX : undefined}>
                {pageCheck ? UNREAD_PAGE_WORDS.done(pageMarks.boxes.length) : 'Redact'} <Kbd>R</Kbd>
              </button>
              {needsMark && <span id="cf-redact-why" className="cf-decision-why" data-testid="redact-why">{REDACT_NEEDS_BOX}</span>}
              {!pageCheck && <button type="button" className="cf-btn cf-decide" data-variant="ghost" onClick={() => decide('keep')} disabled={busy}>
                Keep visible <Kbd>V</Kbd>
              </button>}
            </div>

            {bulk && (
              <div className="cf-bulk">
                <p>{bulkWaitingText(bulk)}</p>
                {bulk.skipped.length > 0 && (
                  <p className="cf-bulk-note">{bulkUnplacedNote(bulk.skipped.length)}</p>
                )}
                <button type="button" className="cf-btn" data-size="sm" onClick={() => setConfirmingBulk(true)} disabled={busy || bulk.toRedact.length === 0}>
                  {bulkButtonText(bulk)} <Kbd>Shift R</Kbd>
                </button>
                <ConfirmDialog
                  open={confirmingBulk}
                  title={bulkConfirmTitle(bulk)}
                  facts={[['Case', <span className="cf-mono" key="c">{titles.get(selected.packageId) ?? '—'}</span>]]}
                  consequence={bulkConfirmBody(bulk)}
                  confirmLabel="Redact"
                  busy={busy}
                  onCancel={() => setConfirmingBulk(false)}
                  onConfirm={async () => { await redactAllLikeThis(); setConfirmingBulk(false); }}
                />
              </div>
            )}

            <p className="cf-hint"><Kbd>J</Kbd><Kbd>K</Kbd> next / previous</p>
          </aside>
        </div>
      )}
    </div>
  );
}

function PageStage({ item, draft, onDraft, boxes, zoom, onZoom, onAlreadyDecided }: {
  item: FocusedReviewItem;
  draft: ReviewBoundingBox | null;
  onDraft: (box: ReviewBoundingBox | null) => void;
  /** Task 0074: every mark drawn on a page to check. */
  boxes?: readonly ReviewBoundingBox[];
  zoom: Zoom;
  onZoom: (zoom: Zoom) => void;
  onAlreadyDecided: () => void;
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

  const canvasRef = useRef<HTMLDivElement>(null);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const origin = useRef<{ x: number; y: number } | null>(null);
  const [live, setLive] = useState<ReviewBoundingBox | null>(null);
  const [naturalWidth, setNaturalWidth] = useState(0);
  const [shownWidth, setShownWidth] = useState(0);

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

  const shown = live ?? draft;
  const detected = item.hasBoundingBox ? item.boundingBox : null;
  const focus = draft ?? detected ?? null;

  const actualWidth = naturalWidth / PREVIEW_PIXELS_PER_CSS_PIXEL;
  const percent = zoom === 'fit'
    ? (actualWidth > 0 && shownWidth > 0 ? Math.round((shownWidth / actualWidth) * 100) : null)
    : zoom;
  // "Fit" fills the viewer's width, up to 150% (U020); until the page has loaded, the stylesheet's width applies.
  const fit = zoom === 'fit' ? fitWidth(actualWidth) : null;
  const pageStyle: React.CSSProperties | undefined = zoom !== 'fit' && actualWidth > 0
    ? { width: `${Math.round((actualWidth * zoom) / 100)}px`, maxWidth: 'none' }
    : fit ? { width: fit } : undefined;

  useEffect(() => {
    const surface = surfaceRef.current;
    if (!surface) return undefined;
    const observer = new ResizeObserver(() => setShownWidth(surface.clientWidth));
    observer.observe(surface);
    return () => observer.disconnect();
  }, [url]);

  // Keep the finding in view whenever the page size changes. Depends on the numbers, not the object, so the
  // queue's 5-second refresh does not pull the page back while the person scrolls.
  const fx = focus ? focus.left + focus.width / 2 : null;
  const fy = focus ? focus.top + focus.height / 2 : null;
  useLayoutEffect(() => {
    const canvas = canvasRef.current;
    const surface = surfaceRef.current;
    if (!canvas || !surface || fx === null || fy === null || shownWidth === 0) return;
    // The page's place inside the scrolling viewer (offsetTop would count from the document, not the viewer; U021).
    const page = surface.getBoundingClientRect();
    const view = canvas.getBoundingClientRect();
    const x = page.left - view.left + canvas.scrollLeft + fx * surface.clientWidth;
    const y = page.top - view.top + canvas.scrollTop + fy * surface.clientHeight;
    canvas.scrollTo({ left: Math.max(0, x - canvas.clientWidth / 2), top: Math.max(0, y - canvas.clientHeight / 2) });
  }, [fx, fy, shownWidth]);

  const step = (direction: 1 | -1) => { if (percent !== null) onZoom(nextZoom(percent, direction)); };

  return (
    <section className="cf-viewer" aria-label={`Page ${item.pageNumber} of ${item.fileName}`}>
      <div className="cf-viewer-bar">
        <span className="cf-doc-meta">{item.fileName} · page {item.pageNumber}{boxes ? ` · ${secondCheckBanner(item.secondCheck, item.pageNumber) ?? pageCheckLabel(item.pageCheck)}` : ''}</span>
        <div className="cf-viewer-tools">
          {draft && <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => onDraft(null)}>Clear mark</button>}
          <div className="cf-zoom" role="group" aria-label="Zoom">
            <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => step(-1)} disabled={percent === null} aria-label="Zoom out"><Minus size={14} aria-hidden="true" /></button>
            <span className="cf-zoom-value cf-mono" aria-live="polite">{percent === null ? '—' : `${percent}%`}</span>
            <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => step(1)} disabled={percent === null} aria-label="Zoom in"><Plus size={14} aria-hidden="true" /></button>
            <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => onZoom('fit')} aria-pressed={zoom === 'fit'}>Fit</button>
          </div>
        </div>
      </div>
      {/* U026 (WCAG 2.1.1): the page can be scrolled by keyboard when zoomed in. */}
      <div className="cf-viewer-canvas" ref={canvasRef} tabIndex={0} role="group" aria-label={`Page ${item.pageNumber}, scroll with the arrow keys`}>
        {failed && <PageFailed onRetry={retry} />}
        {!failed && (!url || broken) && <Spinner label="Rendering page" />}
        {url && !broken && !failed && (
          <div
            ref={surfaceRef}
            className="cf-page"
            style={pageStyle}
            data-needs-mark={!item.hasBoundingBox || undefined}
            onPointerCancel={() => { origin.current = null; setLive(null); }}
            onPointerDown={(e) => { e.currentTarget.setPointerCapture(e.pointerId); origin.current = point(e); setLive(null); }}
            onPointerMove={(e) => { if (origin.current) setLive(boxFrom(origin.current, point(e))); }}
            onPointerUp={(e) => {
              if (origin.current) {
                const box = boxFrom(origin.current, point(e));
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
            {detected && !draft && <span className="cf-box" data-kind="detected" style={boxStyle(detected)} aria-hidden="true" />}
            {boxes?.map((box, n) => <span key={n} className="cf-box" data-kind="drawn" style={boxStyle(box)} aria-hidden="true" />)}
            {shown && <span className="cf-box" data-kind="drawn" style={boxStyle(shown)} aria-hidden="true" />}
          </div>
        )}
      </div>
    </section>
  );
}

function boxStyle(box: ReviewBoundingBox): React.CSSProperties {
  return { left: `${box.left * 100}%`, top: `${box.top * 100}%`, width: `${box.width * 100}%`, height: `${box.height * 100}%` };
}

/** Task 0107: the case-field check of one held case, with links to the other held cases. */
function FieldCheckArea({ packageId, title, others, titles, onDecided, canEditFields }: {
  packageId: string; title: string; others: string[]; titles: Map<string, string>; onDecided: () => void;
  /** Task 0132 (D1): may change case fields (Business Admin > Case fields), so the line links there. */
  canEditFields: boolean;
}) {
  const { data: check, error, isLoading, mutate } = useFieldCheck(packageId);
  return (
    <div className="cf-fc-area">
      <div className="cf-fc-case">
        <span className="cf-mono">{title}</span>
        <span className="cf-fc-pill" data-tone="review"><i aria-hidden="true" />Before export · case field check</span>
        <RejectCase key={packageId} packageId={packageId} step="review" small caseName={title} />
      </div>
      {isLoading && <div className="cf-center"><Spinner label="Reading the documents" /></div>}
      {error && <Notice tone="danger">The case field check couldn&apos;t be loaded.</Notice>}
      {check && <FieldCheck packageId={packageId} check={check}
        onDecided={() => { void mutate(); onDecided(); }} />}
      {/* Task 0132 (D1): the owner-approved way to stop checking a field is its "Printed in documents" switch. */}
      {check && (
        <p className="cf-muted cf-small" data-testid="field-check-how-to-stop">
          {canEditFields ? <>{FIELD_CHECK_WORDS.howToStop.replace(`${FIELD_CHECK_WORDS.businessAdmin}.`, '')}<Link to="/admin/fields">{FIELD_CHECK_WORDS.businessAdmin}</Link>.</>
            : FIELD_CHECK_WORDS.howToStop}
        </p>
      )}
      {others.length > 0 && (
        <p className="cf-muted">Also waiting: {others.map((id, n) => (
          <span key={id}>{n > 0 ? ', ' : ''}<Link to={`/review?case=${id}`}>{titles.get(id) ?? 'a case'}</Link></span>
        ))}</p>
      )}
    </div>
  );
}
