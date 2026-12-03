import { forwardRef, useEffect, useImperativeHandle, useMemo, useRef, useState } from 'react';
import useSWR, { useSWRConfig } from 'swr';
import { apiClient } from '../api/client';
import { Notice, Spinner } from './atoms';
import { errorMessage } from './data';
import { PageFailed, useObjectUrl } from './pageImage';
import { useToast } from './toast';
import { useUnsavedWork } from './unsavedWork';
import { ConfirmDialog } from './admin/shared';
import { PREVIEW_PIXELS_PER_CSS_PIXEL, fitWidth } from './reviewRules';
import { ZoomControls, boxStyle, type Zoom } from './pageViewer';
import {
  FIELD_CHECK_WORDS, agreementLine, changedValues, changesPrimary, contractChangeQuestion, correctedReason, fieldChangeQuestion,
  fieldCheckHeading, fieldHint, firstPlace, foundLine, keptReason, matchCounter, matchPlaces, needsPerson, nextStepLine,
  notOfferedWhy, offeredValues, outcomeLabel, pageCaption, resultLabel,
  type FieldCheck as Check, type FieldCheckField, type FieldCheckPlace,
} from './fieldCheckRules';

/**
 * Task 0107 (owner-approved screen "Review · case-field mismatch"): before export, the case's entered fields against what
 * its documents show, with the redacted copy beside them. Save (corrected values) or Keep as entered, a reason for
 * either; the case then moves on. Never corrected by LexaVault itself.
 * Task 0156 (owner 30 Nov, D20): each document's result and where it was read; "Use this value" only for a value cleaned
 * to the field's format that a typed document shows; both buttons fill in the reason; a contract number changes only
 * after "Change contract X to Y?"; the page viewer is the Review screen's, with the value highlighted.
 */
/** Task 0186: the Review panel's two buttons drive the check through this. */
export interface FieldCheckActions { usePrinted: () => void; keep: () => void }

const FieldCheck = forwardRef<FieldCheckActions, {
  packageId: string; check: Check; onDecided: () => void;
  /** Task 0186: the buttons are in the Review panel, at the same spot as every item's; the form keeps the rest. */
  hideActions?: boolean;
  onBusy?: (busy: boolean) => void;
}>(function FieldCheck({ packageId, check, onDecided, hideActions = false, onBusy }, ref) {
  const toast = useToast();
  const { mutate } = useSWRConfig();
  const [edits, setEdits] = useState<Record<string, string>>({});
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  // Task 0186: every change of a number is confirmed first; the documents never move.
  const [confirmChange, setConfirmChange] = useState<{ title: string; facts: [string, string][] } | null>(null);
  const reasonRef = useRef<HTMLTextAreaElement>(null);
  const changed = useMemo(() => changedValues(check.fields, edits), [check.fields, edits]);
  useUnsavedWork(Object.keys(changed).length > 0 || reason.trim().length > 0);

  const fillReason = (text: string) => {
    setReason(text);
    setFailure(null);
    reasonRef.current?.focus();
  };

  /** "Use printed number" with nothing typed: the printed value offered for each field that needs a person. */
  const printed = (): Record<string, string> => {
    const taken: Record<string, string> = {};
    for (const f of check.fields) {
      const offer = needsPerson(f.outcome) ? offeredValues(f)[0] : undefined;
      if (offer?.cleaned) taken[f.key] = offer.cleaned;
    }
    return taken;
  };

  /** The confirmation before any number changes: the contract number by name, else the fields that change. */
  const askToChange = (values: Record<string, string>) => {
    const primaryKey = changesPrimary(check.fields, values);
    const facts = check.fields.filter((f) => values[f.key] !== undefined)
      .map((f): [string, string] => [f.label, f.hidden ? FIELD_CHECK_WORDS.hiddenValue : values[f.key]]);
    setConfirmChange({
      title: primaryKey ? contractChangeQuestion(check.fields.find((f) => f.key === primaryKey)?.entered ?? null, values[primaryKey])
        : fieldChangeQuestion(facts.length),
      facts,
    });
  };

  const send = async (choice: 'SAVE' | 'KEEP', confirmed = false) => {
    if (busy) return;
    if (choice === 'SAVE' && Object.keys(changed).length === 0) {
      // "Use printed number": the printed values offered, the reason filled in, then the confirmation.
      const taken = printed();
      const first = check.fields.find((f) => taken[f.key] !== undefined);
      if (first) {
        const next = { ...edits, ...taken };
        setEdits(next);
        const offer = offeredValues(first)[0];
        if (!reason.trim() && offer) fillReason(correctedReason(offer, check.documents));
        askToChange(changedValues(check.fields, next));
        return;
      }
    }
    if (choice === 'KEEP' && !reason.trim()) {
      // D20: Keep as entered fills in the reason when a document supports what was entered; the person checks it.
      const kept = keptReason(check.fields, check.documents);
      if (kept) { fillReason(kept); setNote(`Check the reason, then choose ${FIELD_CHECK_WORDS.keep} again.`); return; }
    }
    if (!reason.trim()) { setFailure(FIELD_CHECK_WORDS.needsReason); return; }
    if (choice === 'SAVE' && Object.keys(changed).length === 0) { setFailure(FIELD_CHECK_WORDS.nothingCorrected); return; }
    if (choice === 'SAVE' && !confirmed) {
      askToChange(changed);
      return;
    }
    setConfirmChange(null);
    setBusy(true);
    onBusy?.(true);
    setFailure(null);
    setNote(null);
    try {
      const result = await apiClient.decideFieldCheck(packageId, {
        choice, values: choice === 'SAVE' ? changed : undefined, reason: reason.trim(), confirmMove: false,
      });
      if (result.kind === 'MOVE_NEEDED') {
        setFailure(FIELD_CHECK_WORDS.belongsElsewhere);
        return;
      }
      setEdits({});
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

  useImperativeHandle(ref, () => ({ usePrinted: () => void send('SAVE'), keep: () => void send('KEEP') }));

  return (
    <div className="cf-fc">
      <section className="cf-fc-form" aria-labelledby="cf-fc-title">
        <span className="cf-eyebrow">{FIELD_CHECK_WORDS.eyebrow}</span>
        <h2 id="cf-fc-title" className="cf-fc-title">{fieldCheckHeading(check.fields)}</h2>
        <p className="cf-fc-lead">{FIELD_CHECK_WORDS.lead}</p>
        <div className="cf-fc-grid" role="table" aria-label="Case fields against the documents">
          <div className="cf-fc-row cf-fc-head" role="row">
            {FIELD_CHECK_WORDS.columns.map((c) => <span key={c} role="columnheader">{c}</span>)}
          </div>
          {check.fields.map((f) => (
            <FieldRow key={f.key} field={f} check={check} busy={busy} value={edits[f.key] ?? f.entered ?? ''}
              onEdit={(v) => { setFailure(null); setEdits({ ...edits, [f.key]: v }); }}
              onUse={(cleaned, why) => { setEdits({ ...edits, [f.key]: cleaned }); fillReason(why); }} />
          ))}
        </div>

        <label className="cf-fc-reason">{FIELD_CHECK_WORDS.reason}
          <textarea ref={reasonRef} rows={2} value={reason} disabled={busy}
            onChange={(e) => { setFailure(null); setNote(null); setReason(e.target.value); }} />
        </label>
        {note && <Notice>{note}</Notice>}
        {failure && <Notice tone="danger">{failure}</Notice>}
        <div className="cf-fc-actions">
          {!hideActions && <button type="button" className="cf-btn" data-variant="solid" disabled={busy} onClick={() => void send('SAVE')}>{FIELD_CHECK_WORDS.save}</button>}
          {!hideActions && <button type="button" className="cf-btn" disabled={busy} onClick={() => void send('KEEP')}>{FIELD_CHECK_WORDS.keep}</button>}
          <span className="cf-muted">{nextStepLine(check.nextStep)}</span>
        </div>
        {confirmChange && (
          <ConfirmDialog open title={confirmChange.title}
            facts={confirmChange.facts.map(([label, value]) => [label, <span className="cf-mono" key={label}>{value}</span>] as [string, React.ReactNode])}
            consequence={FIELD_CHECK_WORDS.confirmChangeConsequence} confirmLabel={FIELD_CHECK_WORDS.confirmChangeLabel}
            busy={busy} onCancel={() => setConfirmChange(null)} onConfirm={() => void send('SAVE', true)} />
        )}
      </section>
      <RedactedPage packageId={packageId} check={check} />
    </div>
  );
});

export default FieldCheck;

function FieldRow({ field: f, check, busy, value, onEdit, onUse }: {
  field: FieldCheckField; check: Check; busy: boolean; value: string;
  onEdit: (value: string) => void; onUse: (cleaned: string, reason: string) => void;
}) {
  const pill = outcomeLabel(f.outcome);
  const editable = f.correctable && !f.hidden;
  const inputId = `cf-fc-${f.key}`;
  const offered = offeredValues(f);
  const found = (f.values ?? []).filter((v) => !v.entered);
  const fileName = (documentId: string) => check.documents.find((d) => d.documentId === documentId)?.fileName ?? 'A document';
  return (
    <div className="cf-fc-row" role="row" data-outcome={f.outcome}>
      <label htmlFor={editable ? inputId : undefined} className="cf-fc-label" role="cell">
        {f.label}<span className="cf-fc-hint">{fieldHint(f)}</span>
      </label>
      <span role="cell">
        {editable ? (
          <input id={inputId} className="cf-fc-input cf-mono" value={value} disabled={busy}
            aria-label={`${f.label}, entered`} aria-invalid={needsPerson(f.outcome) || undefined}
            onChange={(e) => onEdit(e.target.value)} />
        ) : (
          <span className="cf-fc-static cf-mono">{f.hidden ? FIELD_CHECK_WORDS.hiddenValue : f.entered}</span>
        )}
        {!f.hidden && (f.values ?? []).filter((v) => v.entered).map((v) => (
          <span key="entered" className="cf-fc-hint">{agreementLine(v)}</span>
        ))}
      </span>
      <span role="cell" className="cf-fc-found">
        {f.hidden ? <span className="cf-muted">{FIELD_CHECK_WORDS.hiddenValue}</span>
          : found.length > 0 ? found.map((v) => {
            const why = notOfferedWhy(v);
            const offer = offered.find((o) => o.value === v.value);
            return (
              <span key={v.value} className="cf-fc-value">
                <span className="cf-fc-alike cf-mono">{v.value}</span>
                <span className="cf-fc-hint">{agreementLine(v)}</span>
                {offer && editable && offer.cleaned && (
                  <button type="button" className="cf-btn" data-size="sm" disabled={busy}
                    onClick={() => onUse(offer.cleaned as string, correctedReason(offer, check.documents))}>{FIELD_CHECK_WORDS.useFound}</button>
                )}
                {why && <span className="cf-fc-hint">{why}</span>}
              </span>
            );
          })
          : f.outcome === 'LOOKS_ALIKE' && f.found ? <span className="cf-fc-alike cf-mono">{f.found}</span>
          : f.outcome === 'MATCHES' ? <span className="cf-fc-static cf-mono cf-muted">{f.entered}</span>
          : <span className="cf-muted">—</span>}
        <span className="cf-fc-hint">{foundLine(f)}</span>
        {!f.hidden && f.results && f.results.length > 0 && needsPerson(f.outcome) && (
          <ul className="cf-fc-docs" aria-label={`${f.label}: ${FIELD_CHECK_WORDS.documentsHeading.toLowerCase()}`}>
            {f.results.map((r) => (
              <li key={r.documentId} data-result={r.result}>
                <span>{fileName(r.documentId)}{r.page ? ` · page ${r.page}` : ''}</span>
                <span className="cf-fc-hint">{resultLabel(r)}</span>
              </li>
            ))}
          </ul>
        )}
      </span>
      <span role="cell"><span className="cf-fc-pill" data-tone={pill.tone}><i aria-hidden="true" />{pill.text}</span></span>
    </div>
  );
}

/** Task 0156 (D20): the redacted page in the Review screen's viewer (zoom −/+, Fit), the value highlighted on it. */
function RedactedPage({ packageId, check }: { packageId: string; check: Check }) {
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
  const caption = pageCaption(doc, place?.page ?? 1);

  return (
    <section className="cf-fc-page cf-viewer" aria-label={FIELD_CHECK_WORDS.redactedCopy}>
      <div className="cf-viewer-bar">
        <span className="cf-doc-meta cf-fc-caption">{caption}</span>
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
            {(marks ?? []).map((box, n) => <span key={n} className="cf-box" data-kind="detected" style={boxStyle(box)} aria-hidden="true" />)}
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
