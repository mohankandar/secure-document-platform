import { Fragment, forwardRef, useEffect, useImperativeHandle, useMemo, useRef, useState } from 'react';
import useSWR, { useSWRConfig } from 'swr';
import { apiClient } from '../api/client';
import { Kbd, Notice, PageLoader } from './atoms';
import { errorMessage } from './data';
import { PageFailed, useObjectUrl } from './pageImage';
import { useToast } from './toast';
import { useUnsavedWork } from './unsavedWork';
import { openingZoom } from './reviewRules';
import { ExpandButton, ZoomControls, boxStyle, usePageViewer, type Zoom } from './pageViewer';
import {
  FIELD_CHECK_WORDS, UNDO_SECONDS, belongsElsewhereLine, canUsePrinted, changedToLine, changedValues, changesPrimary, fieldCheckTitle,
  firstPlace, foundLine, foundWhere, matchCounter, matchPlaces, needsPerson, offeredValues, outcomeLabel, pageCaption,
  printedBlockedByScan, FIELD_CHECK_REASONS, OTHER_REASON, fieldCheckReasonText,
  type FieldCheck as Check, type FieldCheckField, type FieldCheckPlace, type FieldCheckReason,
} from './fieldCheckRules';

/**
 * Task 0107 (owner-approved screen "Review · case-field mismatch"): before export, the case's entered fields against what
 * its documents show. Use the printed number or keep the case number, with a reason; the case then moves on. Never
 * corrected by LexaVault itself.
 * Task 0156 (owner 30 Nov, D20): a printed number is offered only when a typed document shows it in the field's format;
 * a contract number changes only after "Change contract X to Y?".
 * Task 0258 (U4, canvas 0ac6c1d0 Main): this is Review's right panel: the field cards, the Reason, then the two buttons,
 * which unlock once a reason is picked; the redacted page is in the centre ({@link RedactedPage}).
 * Owner 6 Dec 18:06 (F-a, F-b): the reason is picked from four; 'Use printed value' asks nothing: 'Changed to <value>. Undo'
 * shows for UNDO_SECONDS and the change is sent when they pass (or at once when the panel closes: another case, leaving
 * Review). Undo in that time cancels it, so nothing was changed.
 */
/** Task 0186: Review's keys R and V drive the check through this. */
export interface FieldCheckActions { usePrinted: () => void; keep: () => void }

const FieldCheck = forwardRef<FieldCheckActions, {
  packageId: string; check: Check; onDecided: () => void;
  /** The case's number, so file names drop it (U3). */
  caseNumber?: string | null;
  /** Under the buttons: the keys, the Reject link. */
  footer?: React.ReactNode;
  onBusy?: (busy: boolean) => void;
}>(function FieldCheck({ packageId, check, onDecided, caseNumber, footer, onBusy }, ref) {
  const toast = useToast();
  const { mutate } = useSWRConfig();
  // Owner 6 Dec 18:06 (F-a): the reason is picked from four; only Other asks for a short text.
  const [picked, setPicked] = useState<FieldCheckReason | null>(null);
  const [other, setOther] = useState('');
  const reason = fieldCheckReasonText(picked, other);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  // F-b: the change waiting out its Undo time; the documents never move.
  const [pending, setPending] = useState<{ values: Record<string, string>; reason: string; line: string } | null>(null);
  const pendingNow = useRef(pending);
  pendingNow.current = pending;
  // A waiting change is decided (it is sent on close), so leaving does not ask about it.
  useUnsavedWork(picked !== null && pending === null);
  const hasReason = reason !== null;
  const printedOk = canUsePrinted(check);
  const scanBlocked = printedBlockedByScan(check);

  /** "Use printed number": the printed value offered for each field that needs a person. */
  const printed = (): Record<string, string> => {
    const taken: Record<string, string> = {};
    for (const f of check.fields) {
      const offer = needsPerson(f.outcome) ? offeredValues(f)[0] : undefined;
      if (offer?.cleaned) taken[f.key] = offer.cleaned;
    }
    return changedValues(check.fields, taken);
  };

  /**
   * Sends the decision. `closed`: the panel has gone (another case, leaving Review), so a refusal or failure is said in a
   * toast instead of in the panel.
   */
  const commit = async (choice: 'SAVE' | 'KEEP', values: Record<string, string>, reasonText: string, closed = false) => {
    const refuse = (text: string) => (closed ? toast(text, 'danger') : setFailure(text));
    if (!closed) { setBusy(true); onBusy?.(true); setFailure(null); }
    try {
      const result = await apiClient.decideFieldCheck(packageId, {
        choice, values: choice === 'SAVE' ? values : undefined, reason: reasonText, confirmMove: false,
      });
      if (result.kind === 'MOVE_NEEDED') {
        // Owner's test 17:59 (V6): said in view (above the buttons), with the number tried; nothing was changed.
        const primaryKey = changesPrimary(check.fields, values);
        refuse(belongsElsewhereLine(primaryKey ? values[primaryKey] : Object.values(values)[0] ?? null));
        return;
      }
      if (result.kind !== 'DECIDED' && result.kind !== 'MOVED') {
        refuse('The answer could not be read. Nothing was changed — try again.');
        return;
      }
      if (!closed) { setPicked(null); setOther(''); }
      toast(result.resumed ? FIELD_CHECK_WORDS.decidedGoesOn : FIELD_CHECK_WORDS.decidedWaits, 'mark');
      mutate('field-checks-held');
      mutate('packages');
      onDecided();
    } catch (err) {
      refuse(errorMessage(err, 'The decision could not be saved. Nothing was changed — try again.'));
    } finally {
      if (!closed) { setBusy(false); onBusy?.(false); }
    }
  };

  const send = (choice: 'SAVE' | 'KEEP') => {
    if (busy || pending) return;
    if (!reason) { setFailure(FIELD_CHECK_WORDS.needsReason); return; }
    if (choice === 'KEEP') { void commit('KEEP', {}, reason); return; }
    const values = printed();
    if (Object.keys(values).length === 0) { setFailure(FIELD_CHECK_WORDS.nothingCorrected); return; }
    // F-b: no question; the change waits out its Undo time.
    setFailure(null);
    setPending({ values, reason, line: changedToLine(check.fields, values) });
  };

  useEffect(() => {
    if (!pending) return undefined;
    const timer = window.setTimeout(() => { setPending(null); void commit('SAVE', pending.values, pending.reason); }, UNDO_SECONDS * 1000);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- the timer belongs to this one pending change
  }, [pending]);
  // The panel closes (another case, leaving Review) with a change still waiting: it is sent now, never dropped.
  useEffect(() => () => {
    const left = pendingNow.current;
    if (left) void commit('SAVE', left.values, left.reason, true);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- on close only
  }, []);
  const undo = () => { setPending(null); toast(FIELD_CHECK_WORDS.undone); };

  useImperativeHandle(ref, () => ({ usePrinted: () => { if (printedOk) send('SAVE'); }, keep: () => send('KEEP') }));

  return (
    <aside className="cf-decision cf-fc-panel" aria-label="Decision">
      <p className="cf-eyebrow">{FIELD_CHECK_WORDS.panelEyebrow}</p>
      <h2 className="cf-decision-entity" id="cf-fc-title">{fieldCheckTitle(check.fields)}</h2>
      {/* V2: the cards scroll above the pinned reason and buttons, so the list takes focus (WCAG 2.1.1, axe scrollable-region-focusable). */}
      <ul className="cf-fc-cards" aria-labelledby="cf-fc-title" tabIndex={0}>
        {check.fields.map((f) => <FieldCard key={f.key} field={f} check={check} caseNumber={caseNumber} />)}
      </ul>

      <fieldset className="cf-fc-reason" disabled={busy || pending !== null}>
        <legend>{FIELD_CHECK_WORDS.reasonLabel} <span className="cf-muted">{FIELD_CHECK_WORDS.reasonNote}</span></legend>
        {FIELD_CHECK_REASONS.map((r) => (
          <label key={r} className="cf-fc-reason-option">
            <input type="radio" name="cf-fc-reason" value={r} checked={picked === r} required
              onChange={() => { setFailure(null); setPicked(r); }} />
            <span>{r}</span>
          </label>
        ))}
        {picked === OTHER_REASON && (
          <input type="text" className="cf-fc-other" aria-label={FIELD_CHECK_WORDS.otherLabel} maxLength={200} autoFocus
            placeholder={FIELD_CHECK_WORDS.otherPlaceholder} value={other} onChange={(e) => { setFailure(null); setOther(e.target.value); }} />
        )}
      </fieldset>

      {/* V6: a refusal or failure shows here, between the reason and the buttons, in the pinned part of the panel (V2). */}
      {failure && <Notice tone="danger">{failure}</Notice>}
      {pending && (
        <div className="cf-fc-undo" data-testid="field-check-undo">
          <Notice tone="mark">
            <span className="cf-mono">{pending.line}</span>
            <button type="button" className="cf-btn" data-size="sm" onClick={undo}>{FIELD_CHECK_WORDS.undo}</button>
          </Notice>
        </div>
      )}
      <div className="cf-decision-actions" data-testid="decision-actions">
        <button type="button" className="cf-btn cf-decide" data-variant="redact" disabled={busy || pending !== null || !hasReason || !printedOk}
          title={scanBlocked ? FIELD_CHECK_WORDS.scanBlocked : undefined} aria-describedby={scanBlocked ? 'cf-fc-scan' : undefined}
          onClick={() => send('SAVE')}>{FIELD_CHECK_WORDS.save} <Kbd>R</Kbd></button>
        {scanBlocked && <span id="cf-fc-scan" className="cf-decision-why" data-testid="scan-blocked">{FIELD_CHECK_WORDS.scanBlocked}</span>}
        <button type="button" className="cf-btn cf-decide" data-variant="ghost" disabled={busy || pending !== null || !hasReason}
          onClick={() => send('KEEP')}>{FIELD_CHECK_WORDS.keep} <Kbd>V</Kbd></button>
      </div>
      {footer}
    </aside>
  );
});

export default FieldCheck;

/** Task 0258 (U4 5–7, canvas Main): one case field as a card: its name and result, the values boxed, one place line. */
function FieldCard({ field: f, check, caseNumber }: { field: FieldCheckField; check: Check; caseNumber?: string | null }) {
  const pill = outcomeLabel(f.outcome);
  const found = (f.values ?? []).filter((v) => !v.entered);
  const differs = needsPerson(f.outcome);
  const shown = (value: string | null) => (f.hidden ? FIELD_CHECK_WORDS.hiddenValue : value ?? '—');
  const note = f.outcome === 'MATCHES' ? null : differs && found.length > 0 ? null : foundLine(f);
  return (
    <li className="cf-fc-card" data-outcome={f.outcome} data-tone={pill.tone}>
      <p className="cf-fc-card-head"><strong>{f.label}</strong><span className="cf-fc-result">{pill.text}</span></p>
      <dl className="cf-fc-values">
        {differs ? (
          <>
            <dt>{FIELD_CHECK_WORDS.enteredByUser}</dt>
            <dd><span className="cf-fc-box cf-mono">{shown(f.entered)}</span></dd>
            {!f.hidden && found.map((v) => (
              <Fragment key={v.value}>
                <dt>{FIELD_CHECK_WORDS.inDocument}</dt>
                <dd><span className="cf-fc-box cf-fc-alike cf-mono">{v.value}</span></dd>
                <dt>{FIELD_CHECK_WORDS.where}</dt>
                <dd>{foundWhere(v, check.documents, caseNumber)}</dd>
              </Fragment>
            ))}
          </>
        ) : (
          <>
            <dt>{FIELD_CHECK_WORDS.value}</dt>
            <dd><span className="cf-fc-box cf-mono">{shown(f.entered)}</span></dd>
          </>
        )}
      </dl>
      {note && <p className="cf-fc-note">{note}</p>}
    </li>
  );
}

/**
 * Task 0156 (D20): the redacted page in the Review screen's viewer (zoom −/+, Fit), the value highlighted on it.
 * Task 0258 (U4 11): in Review's centre; the bar starts with the case header and names the file without the case number.
 */
export function RedactedPage({ packageId, check, caseNumber, header, expanded, onExpand }: {
  packageId: string; check: Check; caseNumber?: string | null; header?: React.ReactNode;
  /** Task 0258 (U5): Expand widens the viewer; Esc returns (Review's keys). */
  expanded?: boolean; onExpand?: (expanded: boolean) => void;
}) {
  const matches = useMemo(() => matchPlaces(check.fields), [check.fields]);
  const [place, setPlace] = useState<FieldCheckPlace | null>(() => firstPlace(check));
  useEffect(() => { setPlace(firstPlace(check)); }, [check]);
  const [zoom, setZoom] = useState<Zoom>('fit');
  const [naturalWidth, setNaturalWidth] = useState(0);
  const doc = check.documents.find((d) => d.documentId === place?.documentId);
  const { data: blob, error, isLoading, mutate } = useSWR(place ? ['field-check-page', packageId, place.documentId, place.page] : null,
    () => apiClient.getFieldCheckPage(packageId, place!.documentId, place!.page), { revalidateOnFocus: false, shouldRetryOnError: false });
  const { data: marks } = useSWR(place?.fieldKey ? ['field-check-marks', packageId, place.documentId, place.page, place.fieldKey] : null,
    () => apiClient.getFieldCheckMarks(packageId, place!.documentId, place!.page, place!.fieldKey as string),
    { revalidateOnFocus: false, shouldRetryOnError: false });
  const url = useObjectUrl(blob);
  const at = place ? matches.findIndex((m) => m.documentId === place.documentId && m.page === place.page) : -1;
  const counter = matchCounter(at, matches.length);

  // Task 0258 (U5, U4 item 10): the page opens zoomed to the field's value; pan, wheel and double-click as on Review.
  const shownMarks = Array.isArray(marks) ? marks : [];
  const focus = shownMarks[0] ?? null;
  const hasValue = focus !== null;
  useEffect(() => { setZoom(openingZoom(hasValue)); }, [place, hasValue]);
  // Owner's test 17:51 (V1): nothing is drawn on this page; the hand cursor, a drag pans.
  const { surfaceRef, canvasProps, percent, pageStyle } = usePageViewer({ zoom, onZoom: setZoom, focus, naturalWidth, url, mode: 'pan' });
  const caption = pageCaption(doc, place?.page ?? 1, caseNumber);

  return (
    <section className="cf-fc-page cf-viewer" aria-label={FIELD_CHECK_WORDS.redactedCopy}>
      <div className="cf-viewer-bar">
        {header}
        <span className="cf-doc-meta cf-fc-caption" title={doc?.fileName}>{caption}</span>
        <div className="cf-viewer-tools"><ZoomControls percent={percent} zoom={zoom} onZoom={setZoom} />{onExpand && <ExpandButton expanded={Boolean(expanded)} onExpand={onExpand} />}</div>
      </div>
      <div className="cf-viewer-canvas" {...canvasProps} tabIndex={0} role="group" aria-label={`${caption}, scroll with the arrow keys`}>
        {!place && <p className="cf-muted">{FIELD_CHECK_WORDS.noPages}</p>}
        {place && isLoading && <PageLoader label="Loading the page" />}
        {place && error && <PageFailed onRetry={() => void mutate()} />}
        {url && (
          <div ref={surfaceRef} className="cf-page" style={pageStyle}>
            <img className="cf-fc-img" src={url} alt={caption} draggable={false}
              onLoad={(e) => setNaturalWidth(e.currentTarget.naturalWidth)} />
            {shownMarks.map((box, n) => <span key={n} className="cf-box" data-kind="detected" style={boxStyle(box)} aria-hidden="true" />)}
          </div>
        )}
      </div>
      {counter && (
        <div className="cf-fc-pager">
          <button type="button" className="cf-btn" data-size="sm"
            onClick={() => setPlace(matches[(at - 1 + matches.length) % matches.length])}>{FIELD_CHECK_WORDS.previous}</button>
          <span className="cf-muted" aria-live="polite">{counter}</span>
          <button type="button" className="cf-btn" data-size="sm"
            onClick={() => setPlace(matches[(at + 1) % matches.length])}>{FIELD_CHECK_WORDS.nextMatch}</button>
        </div>
      )}
    </section>
  );
}
