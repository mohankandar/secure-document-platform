import { useEffect, useMemo, useState } from 'react';
import useSWR, { useSWRConfig } from 'swr';
import { apiClient } from '../api/client';
import { Notice, Spinner } from './atoms';
import { errorMessage, useCaseBrief, caseTitle } from './data';
import { PageFailed, useObjectUrl } from './pageImage';
import { useToast } from './toast';
import { useUnsavedWork } from './unsavedWork';
import { ConfirmDialog } from './admin/shared';
import {
  FIELD_CHECK_WORDS, changedValues, fieldCheckHeading, fieldHint, firstPlace, foundLine, matchPlaces, needsPerson,
  nextStepLine, outcomeLabel, pageCaption, type FieldCheck as Check, type FieldCheckPlace,
} from './fieldCheckRules';

/**
 * Task 0107 (owner-approved screen "Review · case-field mismatch"): before export, the case's entered fields against what
 * its documents show, with the redacted copy beside them. Save (corrected values) or Keep as entered, a reason for
 * either; the case then moves on. Never corrected by LexaVault itself.
 */
export default function FieldCheck({ packageId, check, onDecided }: {
  packageId: string; check: Check; onDecided: () => void;
}) {
  const toast = useToast();
  const { mutate } = useSWRConfig();
  const [edits, setEdits] = useState<Record<string, string>>({});
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const [move, setMove] = useState<{ otherCaseId: string } | null>(null);
  const changed = useMemo(() => changedValues(check.fields, edits), [check.fields, edits]);
  useUnsavedWork(Object.keys(changed).length > 0 || reason.trim().length > 0);

  const send = async (choice: 'SAVE' | 'KEEP', confirmMove = false) => {
    if (busy) return;
    if (!reason.trim()) { setFailure(FIELD_CHECK_WORDS.needsReason); return; }
    if (choice === 'SAVE' && Object.keys(changed).length === 0) { setFailure(FIELD_CHECK_WORDS.nothingCorrected); return; }
    setBusy(true);
    setFailure(null);
    try {
      const result = await apiClient.decideFieldCheck(packageId, {
        choice, values: choice === 'SAVE' ? changed : undefined, reason: reason.trim(), confirmMove,
      });
      if (result.kind === 'MOVE_NEEDED' && result.otherCaseId) {
        setMove({ otherCaseId: result.otherCaseId });
        return;
      }
      setMove(null);
      setEdits({});
      setReason('');
      toast(result.kind === 'MOVED' ? 'The documents were moved to the other case.'
        : result.resumed ? FIELD_CHECK_WORDS.decidedGoesOn : FIELD_CHECK_WORDS.decidedWaits, 'mark');
      mutate('field-checks-held');
      mutate('packages');
      onDecided();
    } catch (err) {
      setFailure(errorMessage(err, 'The decision could not be saved. Nothing was changed — try again.'));
    } finally {
      setBusy(false);
    }
  };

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
          {check.fields.map((f) => {
            const pill = outcomeLabel(f.outcome);
            const value = edits[f.key] ?? f.entered ?? '';
            const editable = f.correctable && !f.hidden;
            const inputId = `cf-fc-${f.key}`;
            return (
              <div key={f.key} className="cf-fc-row" role="row" data-outcome={f.outcome}>
                <label htmlFor={editable ? inputId : undefined} className="cf-fc-label" role="cell">
                  {f.label}<span className="cf-fc-hint">{fieldHint(f)}</span>
                </label>
                <span role="cell">
                  {editable ? (
                    <input id={inputId} className="cf-fc-input cf-mono" value={value} disabled={busy}
                      aria-label={`${f.label}, entered`} aria-invalid={needsPerson(f.outcome) || undefined}
                      onChange={(e) => { setFailure(null); setEdits({ ...edits, [f.key]: e.target.value }); }} />
                  ) : (
                    <span className="cf-fc-static cf-mono">{f.hidden ? FIELD_CHECK_WORDS.hiddenValue : f.entered}</span>
                  )}
                </span>
                <span role="cell" className="cf-fc-found">
                  {f.outcome === 'LOOKS_ALIKE' && f.found ? (
                    <>
                      <span className="cf-fc-alike cf-mono">{f.found}</span>
                      {editable && (
                        <button type="button" className="cf-btn" data-size="sm" disabled={busy}
                          onClick={() => setEdits({ ...edits, [f.key]: f.found as string })}>{FIELD_CHECK_WORDS.useFound}</button>
                      )}
                    </>
                  ) : f.outcome === 'MATCHES' ? (
                    <span className="cf-fc-static cf-mono cf-muted">{f.hidden ? FIELD_CHECK_WORDS.hiddenValue : f.entered}</span>
                  ) : <span className="cf-muted">—</span>}
                  <span className="cf-fc-hint">{foundLine(f)}</span>
                </span>
                <span role="cell"><span className="cf-fc-pill" data-tone={pill.tone}><i aria-hidden="true" />{pill.text}</span></span>
              </div>
            );
          })}
        </div>

        <label className="cf-fc-reason">{FIELD_CHECK_WORDS.reason}
          <textarea rows={2} value={reason} disabled={busy} onChange={(e) => { setFailure(null); setReason(e.target.value); }} />
        </label>
        {failure && <Notice tone="danger">{failure}</Notice>}
        <div className="cf-fc-actions">
          <button type="button" className="cf-btn" data-variant="solid" disabled={busy} onClick={() => void send('SAVE')}>{FIELD_CHECK_WORDS.save}</button>
          <button type="button" className="cf-btn" disabled={busy} onClick={() => void send('KEEP')}>{FIELD_CHECK_WORDS.keep}</button>
          <span className="cf-muted">{nextStepLine(check.nextStep)}</span>
        </div>
        <p className="cf-fc-note">{FIELD_CHECK_WORDS.moveNote}</p>
        {move && <MoveDialog otherCaseId={move.otherCaseId} busy={busy}
          onCancel={() => setMove(null)} onConfirm={() => void send('SAVE', true)} />}
      </section>
      <RedactedPage packageId={packageId} check={check} />
    </div>
  );
}

function MoveDialog({ otherCaseId, busy, onCancel, onConfirm }: {
  otherCaseId: string; busy: boolean; onCancel: () => void; onConfirm: () => void;
}) {
  const { data: other } = useCaseBrief(otherCaseId);
  const name = other ? caseTitle(other.businessIdentifiers).primary : 'another case';
  return (
    <ConfirmDialog open title="The corrected values belong to another open case"
      facts={[['Other case', <span className="cf-mono" key="o">{name}</span>]]}
      consequence="The documents of this case join that case as its next batch, and this case is cancelled. The change and your reason go to the audit trail."
      confirmLabel="Move the documents" busy={busy} onCancel={onCancel} onConfirm={onConfirm} />
  );
}

function RedactedPage({ packageId, check }: { packageId: string; check: Check }) {
  const matches = useMemo(() => matchPlaces(check.fields), [check.fields]);
  const [place, setPlace] = useState<FieldCheckPlace | null>(() => firstPlace(check));
  useEffect(() => { setPlace(firstPlace(check)); }, [check]);
  const doc = check.documents.find((d) => d.documentId === place?.documentId);
  const { data: blob, error, isLoading, mutate } = useSWR(place ? ['field-check-page', packageId, place.documentId, place.page] : null,
    () => apiClient.getFieldCheckPage(packageId, place!.documentId, place!.page), { revalidateOnFocus: false, shouldRetryOnError: false });
  const url = useObjectUrl(blob);
  const at = place ? matches.findIndex((m) => m.documentId === place.documentId && m.page === place.page) : -1;

  const step = (delta: number) => {
    if (!place || !doc) return;
    const page = place.page + delta;
    if (page >= 1 && (doc.pageCount === 0 || page <= doc.pageCount)) { setPlace({ documentId: doc.documentId, page }); return; }
    const di = check.documents.indexOf(doc) + delta;
    const nextDoc = check.documents[di];
    if (nextDoc) setPlace({ documentId: nextDoc.documentId, page: delta > 0 ? 1 : Math.max(1, nextDoc.pageCount) });
  };

  return (
    <section className="cf-fc-page" aria-label={FIELD_CHECK_WORDS.redactedCopy}>
      <p className="cf-muted cf-fc-caption">{pageCaption(doc, place?.page ?? 1)}</p>
      {!place && <p className="cf-muted">{FIELD_CHECK_WORDS.noPages}</p>}
      {place && isLoading && <div className="cf-center"><Spinner label="Loading the page" /></div>}
      {place && error && <PageFailed onRetry={() => void mutate()} />}
      {url && <img className="cf-fc-img" src={url} alt={pageCaption(doc, place?.page ?? 1)} />}
      <div className="cf-fc-pager">
        <button type="button" className="cf-btn" data-size="sm" onClick={() => step(-1)} disabled={!place}>{FIELD_CHECK_WORDS.previous}</button>
        <button type="button" className="cf-btn" data-size="sm" disabled={matches.length === 0}
          onClick={() => setPlace(matches[(at + 1) % matches.length])}>{FIELD_CHECK_WORDS.nextMatch}</button>
      </div>
    </section>
  );
}
