import { Fragment, forwardRef, useEffect, useImperativeHandle, useMemo, useRef, useState } from 'react';
import useSWR, { useSWRConfig } from 'swr';
import { apiClient } from '../api/client';
import { Kbd, Notice, Spinner } from './atoms';
import { errorMessage } from './data';
import { PageFailed, useObjectUrl } from './pageImage';
import { useToast } from './toast';
import { useUnsavedWork } from './unsavedWork';
import { ConfirmDialog } from './admin/shared';
import { PREVIEW_PIXELS_PER_CSS_PIXEL, fitWidth } from './reviewRules';
import { ZoomControls, boxStyle, type Zoom } from './pageViewer';
import {
  FIELD_CHECK_WORDS, canUsePrinted, changedValues, changesPrimary, contractChangeQuestion, fieldChangeQuestion, fieldCheckTitle,
  firstPlace, foundLine, foundWhere, matchCounter, matchPlaces, needsPerson, offeredValues, outcomeLabel, pageCaption,
  printedBlockedByScan, type FieldCheck as Check, type FieldCheckField, type FieldCheckPlace,
} from './fieldCheckRules';

/**
 * Task 0107 (owner-approved screen "Review · case-field mismatch"): before export, the case's entered fields against what
 * its documents show. Use the printed number or keep the case number, with a reason; the case then moves on. Never
 * corrected by LexaVault itself.
 * Task 0156 (owner 30 Nov, D20): a printed number is offered only when a typed document shows it in the field's format;
 * a contract number changes only after "Change contract X to Y?".
 * Task 0258 (U4, canvas 0ac6c1d0 Main): this is Review's right panel: the field cards, the Reason, then the two buttons,
 * which unlock once a reason is typed; the redacted page is in the centre ({@link RedactedPage}).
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
  const [reason, setReason] = useState('');
  const [chosen, setChosen] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  // Task 0186: every change of a number is confirmed first; the documents never move.
  const [confirmChange, setConfirmChange] = useState<{ title: string; facts: [string, string][] } | null>(null);
  useUnsavedWork(reason.trim().length > 0);
  const hasReason = reason.trim().length > 0;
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

  const send = async (choice: 'SAVE' | 'KEEP', confirmed = false) => {
    if (busy) return;
    if (!hasReason) { setFailure(FIELD_CHECK_WORDS.needsReason); return; }
    const values = choice === 'SAVE' ? (confirmed ? chosen : printed()) : {};
    if (choice === 'SAVE' && Object.keys(values).length === 0) { setFailure(FIELD_CHECK_WORDS.nothingCorrected); return; }
    if (choice === 'SAVE' && !confirmed) {
      // The contract number by name, else the fields that change.
      const primaryKey = changesPrimary(check.fields, values);
      const facts = check.fields.filter((f) => values[f.key] !== undefined).map((f): [string, string] => [f.label, values[f.key]]);
      setChosen(values);
      setConfirmChange({
        title: primaryKey ? contractChangeQuestion(check.fields.find((f) => f.key === primaryKey)?.entered ?? null, values[primaryKey])
          : fieldChangeQuestion(facts.length),
        facts,
      });
      return;
    }
    setConfirmChange(null);
    setBusy(true);
    onBusy?.(true);
    setFailure(null);
    try {
      const result = await apiClient.decideFieldCheck(packageId, {
        choice, values: choice === 'SAVE' ? values : undefined, reason: reason.trim(), confirmMove: false,
      });
      if (result.kind === 'MOVE_NEEDED') {
        setFailure(FIELD_CHECK_WORDS.belongsElsewhere);
        return;
      }
      setReason('');
      toast(result.resumed ? FIELD_CHECK_WORDS.decidedGoesOn : FIELD_CHECK_WORDS.decidedWaits, 'mark');
      mutate('field-checks-held');
      mutate('packages');
      onDecided();
    } catch (err) {
      setFailure(errorMessage(err, 'The decision could not be saved. Nothing was changed — try again.'));
    } finally {
      setBusy(false);
      onBusy?.(false);
    }
  };

  useImperativeHandle(ref, () => ({ usePrinted: () => { if (printedOk) void send('SAVE'); }, keep: () => void send('KEEP') }));

  return (
    <aside className="cf-decision cf-fc-panel" aria-label="Decision">
      <p className="cf-eyebrow">{FIELD_CHECK_WORDS.panelEyebrow}</p>
      <h2 className="cf-decision-entity" id="cf-fc-title">{fieldCheckTitle(check.fields)}</h2>
      <ul className="cf-fc-cards" aria-labelledby="cf-fc-title">
        {check.fields.map((f) => <FieldCard key={f.key} field={f} check={check} caseNumber={caseNumber} />)}
      </ul>

      <div className="cf-fc-reason">
        <label htmlFor="cf-fc-reason">{FIELD_CHECK_WORDS.reasonLabel} <span className="cf-muted">{FIELD_CHECK_WORDS.reasonNote}</span></label>
        <textarea id="cf-fc-reason" rows={3} value={reason} disabled={busy} placeholder={FIELD_CHECK_WORDS.reasonPlaceholder}
          onChange={(e) => { setFailure(null); setReason(e.target.value); }} />
      </div>

      <div className="cf-decision-actions" data-testid="decision-actions">
        <button type="button" className="cf-btn cf-decide" data-variant="redact" disabled={busy || !hasReason || !printedOk}
          title={scanBlocked ? FIELD_CHECK_WORDS.scanBlocked : undefined} aria-describedby={scanBlocked ? 'cf-fc-scan' : undefined}
          onClick={() => void send('SAVE')}>{FIELD_CHECK_WORDS.save} <Kbd>R</Kbd></button>
        {scanBlocked && <span id="cf-fc-scan" className="cf-decision-why" data-testid="scan-blocked">{FIELD_CHECK_WORDS.scanBlocked}</span>}
        <button type="button" className="cf-btn cf-decide" data-variant="ghost" disabled={busy || !hasReason}
          onClick={() => void send('KEEP')}>{FIELD_CHECK_WORDS.keep} <Kbd>V</Kbd></button>
      </div>
      <p className="cf-muted cf-small">{FIELD_CHECK_WORDS.unlockNote}</p>
      {failure && <Notice tone="danger">{failure}</Notice>}
      {footer}
      {confirmChange && (
        <ConfirmDialog open title={confirmChange.title}
          facts={confirmChange.facts.map(([label, value]) => [label, <span className="cf-mono" key={label}>{value}</span>] as [string, React.ReactNode])}
          consequence={FIELD_CHECK_WORDS.confirmChangeConsequence} confirmLabel={FIELD_CHECK_WORDS.confirmChangeLabel}
          busy={busy} onCancel={() => setConfirmChange(null)} onConfirm={() => void send('SAVE', true)} />
      )}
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
export function RedactedPage({ packageId, check, caseNumber, header }: {
  packageId: string; check: Check; caseNumber?: string | null; header?: React.ReactNode;
}) {
  const matches = useMemo(() => matchPlaces(check.fields), [check.fields]);
  const [place, setPlace] = useState<FieldCheckPlace | null>(() => firstPlace(check));
  useEffect(() => { setPlace(firstPlace(check)); }, [check]);
  const [zoom, setZoom] = useState<Zoom>('fit');
  const [naturalWidth, setNaturalWidth] = useState(0);
  const [shownWidth, setShownWidth] = useState(0);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const doc = check.documents.find((d) => d.documentId === place?.documentId);
  const { data: blob, error, isLoading, mutate } = useSWR(place ? ['field-check-page', packageId, place.documentId, place.page] : null,
    () => apiClient.getFieldCheckPage(packageId, place!.documentId, place!.page), { revalidateOnFocus: false, shouldRetryOnError: false });
  const { data: marks } = useSWR(place?.fieldKey ? ['field-check-marks', packageId, place.documentId, place.page, place.fieldKey] : null,
    () => apiClient.getFieldCheckMarks(packageId, place!.documentId, place!.page, place!.fieldKey as string),
    { revalidateOnFocus: false, shouldRetryOnError: false });
  const url = useObjectUrl(blob);
  const at = place ? matches.findIndex((m) => m.documentId === place.documentId && m.page === place.page) : -1;
  const counter = matchCounter(at, matches.length);

  useEffect(() => {
    const surface = surfaceRef.current;
    if (!surface) return undefined;
    const observer = new ResizeObserver(() => setShownWidth(surface.clientWidth));
    observer.observe(surface);
    return () => observer.disconnect();
  }, [url]);
  const actualWidth = naturalWidth / PREVIEW_PIXELS_PER_CSS_PIXEL;
  const percent = zoom === 'fit'
    ? (actualWidth > 0 && shownWidth > 0 ? Math.round((shownWidth / actualWidth) * 100) : null)
    : zoom;
  const fit = zoom === 'fit' ? fitWidth(actualWidth) : null;
  const pageStyle: React.CSSProperties | undefined = zoom !== 'fit' && actualWidth > 0
    ? { width: `${Math.round((actualWidth * zoom) / 100)}px`, maxWidth: 'none' }
    : fit ? { width: fit } : undefined;
  const caption = pageCaption(doc, place?.page ?? 1, caseNumber);

  return (
    <section className="cf-fc-page cf-viewer" aria-label={FIELD_CHECK_WORDS.redactedCopy}>
      <div className="cf-viewer-bar">
        {header}
        <span className="cf-doc-meta cf-fc-caption" title={doc?.fileName}>{caption}</span>
        <div className="cf-viewer-tools"><ZoomControls percent={percent} zoom={zoom} onZoom={setZoom} /></div>
      </div>
      <div className="cf-viewer-canvas" tabIndex={0} role="group" aria-label={`${caption}, scroll with the arrow keys`}>
        {!place && <p className="cf-muted">{FIELD_CHECK_WORDS.noPages}</p>}
        {place && isLoading && <div className="cf-center"><Spinner label="Loading the page" /></div>}
        {place && error && <PageFailed onRetry={() => void mutate()} />}
        {url && (
          <div ref={surfaceRef} className="cf-page" style={pageStyle}>
            <img className="cf-fc-img" src={url} alt={caption} draggable={false}
              onLoad={(e) => setNaturalWidth(e.currentTarget.naturalWidth)} />
            {(Array.isArray(marks) ? marks : []).map((box, n) => <span key={n} className="cf-box" data-kind="detected" style={boxStyle(box)} aria-hidden="true" />)}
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
