import { Fragment, forwardRef, useEffect, useImperativeHandle, useMemo, useState } from 'react';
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
  FIELD_CHECK_WORDS, belongsElsewhereLine, canUsePrinted, changedValues, changesPrimary, enterable, fieldCheckTitle,
  missingLine, missingValues, decisionSteps, stepCounter, firstEmptyStep, otherCaseLine,
  firstPlace, foundLine, foundWhere, matchCounter, matchPlaces, needsPerson, offeredValues, outcomeLabel, pageCaption,
  printedBlockedByScan, reasonGroups, usePrintedBlocked, USE_REASONS, KEEP_REASONS, fieldCheckReasonText, isOtherReason, reasonChoice, suggestedReason,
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
 * Owner 6 Dec 18:06 (F-a): the reason is picked from four; 'Use printed value' asks nothing. Task 0280 (owner 7 Dec 13:13):
 * no wait and no confirm, the decision is saved at once (F-b's 10 s Undo time is gone; there is no Undo, owner 7 Dec 15:01).
 * Task 0268 (owner 20:57): a field required at export with no value is Missing: its card offers the printed value, or,
 * when none can be used, a box to enter it from the documents (the field's own rules are checked when it is saved).
 * Keep case value is refused while a field is missing.
 * Task 0268 part 4 (owner 11:24): with several fields to decide, one is shown at a time ("Field 1 of 3", Previous and
 * Next); Reason and the button stay pinned, and one decision is sent for all of them.
 * Task 0268 part 5: when the Primary field's printed value belongs to another open case, that is said before the person
 * decides (nothing moves; saving still refuses it as before).
 * Task 0286 (owner's test 8 Dec 08:35): then it is said once (the grey line above Reason, never again in red), the "Use the
 * printed value" reasons are greyed in the dropdown, and "Document shows an older or related value" is pre-picked, so
 * the button reads Keep case value. Reject case stays.
 */
/** Task 0186: Review's keys R and V drive the check through this. */
export interface FieldCheckActions { usePrinted: () => void; keep: () => void; /** 0269: Enter presses the one button. */ decide: () => void }

const FieldCheck = forwardRef<FieldCheckActions, {
  packageId: string; check: Check; onDecided: () => void;
  /** The case's number, so file names drop it (U3). */
  caseNumber?: string | null;
  /** Under the buttons: the keys, the Reject link. */
  footer?: React.ReactNode;
  onBusy?: (busy: boolean) => void;
  /** Owner's test 7 Dec 12:40 (D2): a reason was picked; the page beside it goes back to the value. */
  onReasonPicked?: () => void;
}>(function FieldCheck({ packageId, check, onDecided, caseNumber, footer, onBusy, onReasonPicked }, ref) {
  const toast = useToast();
  const { mutate } = useSWRConfig();
  // Owner 6 Dec 18:06 (F-a): the reason is picked from four; only Other asks for a short text.
  // Owner 23:03 (0269): the likely reason is pre-picked, with a hint; the audit says whether it was left as suggested.
  const suggestion = useMemo(() => suggestedReason(check), [check]);
  const [picked, setPicked] = useState<FieldCheckReason | null>(() => suggestion?.reason ?? null);
  const [other, setOther] = useState('');
  // Task 0268: what the reviewer typed for each missing field that can be entered.
  const [typed, setTyped] = useState<Record<string, string>>({});
  const missing = missingLine(check);
  const elsewhere = otherCaseLine(check);
  // Part 4: the fields to decide, one at a time when there are two or more.
  const steps = useMemo(() => decisionSteps(check.fields), [check]);
  const [step, setStep] = useState(0);
  const stepping = steps.length >= 2;
  const at = Math.min(step, Math.max(steps.length - 1, 0));
  const shownCards = stepping
    ? [steps[at], ...check.fields.filter((f) => !steps.includes(f))]
    : check.fields;
  const reason = fieldCheckReasonText(picked, other, suggestion?.reason);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  // Task 0280 (owner 7 Dec 13:13, 2): no wait and no confirm: a decision is saved at once (replaces F-b's Undo time).
  // A pre-pick alone is no work, so leaving does not ask about it.
  useUnsavedWork((picked !== null && picked !== suggestion?.reason) || Object.values(typed).some((v) => v.trim() !== ''));
  const choice = reasonChoice(picked);
  const printedOk = canUsePrinted(check);
  const scanBlocked = printedBlockedByScan(check);
  // 0286: the printed value belongs to another open case: using it would be refused, so it is not offered.
  const useBlocked = usePrintedBlocked(check);
  const groups = useMemo(() => reasonGroups(check), [check]);

  /** "Use printed number": the printed value offered for each field that needs a person. */
  const printed = (): Record<string, string> => {
    const taken: Record<string, string> = {};
    for (const f of check.fields) {
      const offer = needsPerson(f.outcome) ? offeredValues(f)[0] : undefined;
      if (offer?.cleaned) taken[f.key] = offer.cleaned;
    }
    return changedValues(check.fields, taken);
  };

  /** Sends the decision; a refusal or failure is said in the panel and nothing was changed. */
  const commit = async (choice: 'SAVE' | 'KEEP', values: Record<string, string>, reasonText: string) => {
    const refuse = (text: string) => setFailure(text);
    setBusy(true); onBusy?.(true); setFailure(null);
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
      setPicked(null); setOther(''); setTyped({});
      // Task 0286 (b): when the case moves on, Review says so once (its Done card, or from the Review tab one toast).
      if (!result.resumed) toast(FIELD_CHECK_WORDS.decidedWaits, 'mark');
      mutate('field-checks-held');
      mutate('packages');
      onDecided();
    } catch (err) {
      refuse(errorMessage(err, 'The decision could not be saved. Nothing was changed — try again.'));
    } finally {
      setBusy(false); onBusy?.(false);
    }
  };

  /** `withReason`: the keys R and V decide with their group's first reason (owner 22:59). */
  const send = (choice: 'SAVE' | 'KEEP', withReason?: string) => {
    if (busy) return;
    const why = withReason ?? reason;
    if (!why) { setFailure(FIELD_CHECK_WORDS.needsReason); return; }
    // 0286: not offered; the grey line above Reason already says why (the key V lands here).
    if (choice === 'SAVE' && useBlocked) return;
    if (choice === 'KEEP') {
      // Task 0268: there is nothing to keep for a missing field.
      if (missing) { setFailure(missing); return; }
      void commit(choice, {}, why);
      return;
    }
    // Task 0268: every missing field gets a value: the printed one, or the one typed in.
    const filled = missingValues(check, typed);
    if (missing && filled.empty) {
      // Part 4: show the field still to be entered.
      const empty = firstEmptyStep(check, typed);
      if (empty !== null) setStep(empty);
      setFailure(missing);
      return;
    }
    // Never greyed (owner 22:57): with no value to use, it says why.
    if (!printedOk && !missing) { setFailure(scanBlocked ? FIELD_CHECK_WORDS.scanBlocked : FIELD_CHECK_WORDS.nothingCorrected); return; }
    const values = { ...printed(), ...filled.values };
    if (Object.keys(values).length === 0) { setFailure(FIELD_CHECK_WORDS.nothingCorrected); return; }
    // 0280 (2): no question and no wait; saved at once.
    void commit(choice, values, why);
  };
  const pick = (reasonPicked: typeof USE_REASONS[number] | typeof KEEP_REASONS[number]) => { setPicked(reasonPicked); setOther(''); };

  useImperativeHandle(ref, () => ({
    // 0286: not offered while the printed value belongs to another open case; the key changes nothing.
    usePrinted: () => { if (busy || useBlocked) return; pick(USE_REASONS[0]); send('SAVE', USE_REASONS[0]); },
    keep: () => { if (busy) return; pick(KEEP_REASONS[0]); send('KEEP', KEEP_REASONS[0]); },
    decide: () => { if (choice) send(choice); },
  }));
  const enterDecides = (e: React.KeyboardEvent) => { if (e.key === 'Enter' && choice) { e.preventDefault(); send(choice); } };

  return (
    <aside className="cf-decision cf-fc-panel" aria-label="Decision">
      <p className="cf-eyebrow">{FIELD_CHECK_WORDS.panelEyebrow}</p>
      <h2 className="cf-decision-entity" id="cf-fc-title">{fieldCheckTitle(check.fields)}</h2>
      {/* V2: the cards scroll above the pinned reason and buttons, so the list takes focus (WCAG 2.1.1, axe scrollable-region-focusable). */}
      {stepping && (
        <nav className="cf-fc-steps" aria-label="Fields to decide" data-testid="field-steps">
          <button type="button" className="cf-btn" data-size="sm" disabled={at === 0}
            onClick={() => setStep(at - 1)}>{FIELD_CHECK_WORDS.stepPrevious}</button>
          <span className="cf-fc-step" aria-live="polite" data-testid="field-step">{stepCounter(at, steps.length)}</span>
          <button type="button" className="cf-btn" data-size="sm" disabled={at === steps.length - 1}
            onClick={() => setStep(at + 1)}>{FIELD_CHECK_WORDS.stepNext}</button>
        </nav>
      )}
      <ul className="cf-fc-cards" aria-labelledby="cf-fc-title" tabIndex={0}>
        {shownCards.map((f) => (
          <FieldCard key={f.key} field={f} check={check} caseNumber={caseNumber}
            typed={typed[f.key] ?? ''} disabled={busy} onKeyDown={enterDecides}
            onType={(v) => { setFailure(null); setTyped((t) => ({ ...t, [f.key]: v })); }} />
        ))}
      </ul>

      {elsewhere && <div data-testid="other-case"><Notice>{elsewhere}</Notice></div>}
      {/* Owner's test 22:56 (0269): the reason is one dropdown, every option on one line (the radio rows wrapped). */}
      <div className="cf-fc-reason">
        <label htmlFor="cf-fc-reason">{FIELD_CHECK_WORDS.reasonLabel} <span className="cf-muted">{FIELD_CHECK_WORDS.reasonNote}</span></label>
        <select id="cf-fc-reason" className="cf-fc-select" required value={picked ?? ''} title={picked ?? undefined}
          disabled={busy} onKeyDown={enterDecides} aria-describedby={suggestion && picked === suggestion.reason ? 'cf-fc-hint' : undefined}
          onChange={(e) => { setFailure(null); setPicked((e.target.value || null) as FieldCheckReason | null); onReasonPicked?.(); }}>
          <option value="" disabled>{FIELD_CHECK_WORDS.reasonPick}</option>
          {groups.map((g) => (
            <optgroup key={g.choice} label={g.label} disabled={g.disabled}>{g.reasons.map((r) => <option key={r} value={r} disabled={g.disabled}>{r}</option>)}</optgroup>
          ))}
        </select>
        {suggestion && picked === suggestion.reason && <span id="cf-fc-hint" className="cf-fc-hint" data-testid="reason-hint">{suggestion.hint}</span>}
        {isOtherReason(picked) && (
          <input type="text" className="cf-fc-other" aria-label={FIELD_CHECK_WORDS.otherLabel} maxLength={200} autoFocus
            disabled={busy} onKeyDown={enterDecides}
            placeholder={FIELD_CHECK_WORDS.otherPlaceholder} value={other} onChange={(e) => { setFailure(null); setOther(e.target.value); }} />
        )}
      </div>

      {/* V6: a refusal or failure shows here, between the reason and the buttons, in the pinned part of the panel (V2). */}
      {/* 0286: the other case is said once, in the grey line above Reason, never again here. */}
      {failure && failure !== elsewhere && <Notice tone="danger">{failure}</Notice>}
      <div className="cf-decision-actions" data-testid="decision-actions">
        {/* Owner 22:59 (0269): one button; its label follows the picked reason. Before a pick it is plain text, not a greyed button. */}
        {choice ? (
          <button type="button" className="cf-btn cf-decide" data-variant="redact" disabled={busy}
            title={choice === 'SAVE' && scanBlocked ? FIELD_CHECK_WORDS.scanBlocked : undefined}
            aria-describedby={choice === 'SAVE' && scanBlocked ? 'cf-fc-scan' : undefined}
            onClick={() => send(choice)}>
            {choice === 'SAVE' ? FIELD_CHECK_WORDS.save : FIELD_CHECK_WORDS.keep} <Kbd>Enter</Kbd>
          </button>
        ) : (
          <p className="cf-fc-pick" data-testid="pick-reason">{FIELD_CHECK_WORDS.reasonPick}</p>
        )}
        {scanBlocked && <span id="cf-fc-scan" className="cf-decision-why" data-testid="scan-blocked">{FIELD_CHECK_WORDS.scanBlocked}</span>}
        {missing && <span className="cf-decision-why" data-testid="missing-line">{missing}</span>}
        <span className="cf-fc-hint">{FIELD_CHECK_WORDS.buttonNote}</span>
      </div>
      {footer}
    </aside>
  );
});

export default FieldCheck;

/** Task 0258 (U4 5–7, canvas Main): one case field as a card: its name and result, the values boxed, one place line. */
function FieldCard({ field: f, check, caseNumber, typed, onType, disabled, onKeyDown }: {
  field: FieldCheckField; check: Check; caseNumber?: string | null;
  /** Task 0268: the box of a missing field that can be entered. */
  typed: string; onType: (value: string) => void; disabled: boolean; onKeyDown: (e: React.KeyboardEvent) => void;
}) {
  const pill = outcomeLabel(f.outcome, f.hidden ? null : f.entered);
  const found = (f.values ?? []).filter((v) => !v.entered);
  const differs = needsPerson(f.outcome);
  const isMissing = f.outcome === 'MISSING';
  const shown = (value: string | null) => (f.hidden ? FIELD_CHECK_WORDS.hiddenValue : value ?? '—');
  const note = f.outcome === 'MATCHES' ? null : differs && found.length > 0 ? null : foundLine(f);
  return (
    <li className="cf-fc-card" data-outcome={f.outcome} data-tone={pill.tone}>
      <p className="cf-fc-card-head"><strong>{f.label}</strong><span className="cf-fc-result">{pill.text}</span></p>
      <dl className="cf-fc-values">
        {differs ? (
          <>
            <dt>{FIELD_CHECK_WORDS.enteredByUser}</dt>
            <dd>{isMissing ? <span className="cf-fc-missing" data-testid="not-entered">{FIELD_CHECK_WORDS.notEntered}</span>
              : <span className="cf-fc-box cf-mono">{shown(f.entered)}</span>}</dd>
            {!f.hidden && found.map((v) => (
              <Fragment key={v.value}>
                <dt>{FIELD_CHECK_WORDS.inDocument}</dt>
                <dd><span className="cf-fc-box cf-fc-alike cf-mono">{v.value}</span></dd>
                <dt>{FIELD_CHECK_WORDS.where}</dt>
                <dd>{foundWhere(v, check.documents, caseNumber)}</dd>
              </Fragment>
            ))}
            {enterable(f) && (
              <>
                <dt><label htmlFor={`cf-fc-enter-${f.key}`}>{FIELD_CHECK_WORDS.enterIt}</label></dt>
                <dd>
                  <input id={`cf-fc-enter-${f.key}`} type="text" className="cf-fc-enter cf-mono" maxLength={512} autoComplete="off"
                    aria-label={`${f.label}: ${FIELD_CHECK_WORDS.enterIt.toLowerCase()} from the documents`}
                    inputMode={f.type === 'NUMBER' ? 'numeric' : undefined} value={typed} disabled={disabled}
                    onKeyDown={onKeyDown} onChange={(e) => onType(e.target.value)} />
                </dd>
              </>
            )}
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
export function RedactedPage({ packageId, check, caseNumber, header, expanded, onExpand, recentre }: {
  packageId: string; check: Check; caseNumber?: string | null; header?: React.ReactNode;
  /** D2: each new number brings the page back to the value (a reason was picked beside it). */
  recentre?: number;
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
  const { surfaceRef, canvasProps, percent, pageStyle } = usePageViewer({ zoom, onZoom: setZoom, focus, naturalWidth, url, mode: 'pan', recentre });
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
