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
  FIELD_CHECK_WORDS, UNDO_SECONDS, belongsElsewhereLine, canUsePrinted, changedToLine, changedValues, changesPrimary, enterable, fieldCheckTitle,
  missingLine, missingValues, decisionSteps, stepCounter, firstEmptyStep, otherCaseLine,
  firstPlace, foundLine, foundWhere, matchCounter, matchPlaces, needsPerson, offeredValues, outcomeLabel, pageCaption,
  printedBlockedByScan, REASON_GROUPS, USE_REASONS, KEEP_REASONS, fieldCheckReasonText, isOtherReason, reasonChoice, suggestedReason,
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
 * Task 0268 (owner 20:57): a field required at export with no value is Missing: its card offers the printed value, or,
 * when none can be used, a box to enter it from the documents (the field's own rules are checked when it is saved).
 * Keep case value is refused while a field is missing.
 * Task 0268 part 4 (owner 11:24): with several fields to decide, one is shown at a time ("Field 1 of 3", Previous and
 * Next); Reason and the button stay pinned, and one decision is sent for all of them.
 * Task 0268 part 5: when the Primary field's printed value belongs to another open case, that is said before the person
 * decides (nothing moves; saving still refuses it as before).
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
}>(function FieldCheck({ packageId, check, onDecided, caseNumber, footer, onBusy }, ref) {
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
  // F-b: the change waiting out its Undo time; the documents never move.
  // 0269 (owner 22:59): Keep waits out the same Undo time as a change.
  const [pending, setPending] = useState<{ choice: 'SAVE' | 'KEEP'; values: Record<string, string>; reason: string; line: string } | null>(null);
  const pendingNow = useRef(pending);
  pendingNow.current = pending;
  // A waiting change is decided (it is sent on close), so leaving does not ask about it; a pre-pick alone is no work.
  useUnsavedWork(((picked !== null && picked !== suggestion?.reason) || Object.values(typed).some((v) => v.trim() !== ''))
    && pending === null);
  const choice = reasonChoice(picked);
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
      if (!closed) { setPicked(null); setOther(''); setTyped({}); }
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

  /** `withReason`: the keys R and V decide with their group's first reason (owner 22:59). */
  const send = (choice: 'SAVE' | 'KEEP', withReason?: string) => {
    if (busy || pending) return;
    const why = withReason ?? reason;
    if (!why) { setFailure(FIELD_CHECK_WORDS.needsReason); return; }
    if (choice === 'KEEP') {
      // Task 0268: there is nothing to keep for a missing field.
      if (missing) { setFailure(missing); return; }
      setFailure(null);
      setPending({ choice, values: {}, reason: why, line: FIELD_CHECK_WORDS.kept });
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
    // F-b: no question; the change waits out its Undo time.
    setFailure(null);
    setPending({ choice, values, reason: why, line: changedToLine(check.fields, values) });
  };
  const pick = (reasonPicked: typeof USE_REASONS[number] | typeof KEEP_REASONS[number]) => { setPicked(reasonPicked); setOther(''); };

  useEffect(() => {
    if (!pending) return undefined;
    const timer = window.setTimeout(() => { setPending(null); void commit(pending.choice, pending.values, pending.reason); }, UNDO_SECONDS * 1000);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- the timer belongs to this one pending change
  }, [pending]);
  // The panel closes (another case, leaving Review) with a change still waiting: it is sent now, never dropped.
  useEffect(() => () => {
    const left = pendingNow.current;
    if (left) void commit(left.choice, left.values, left.reason, true);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- on close only
  }, []);
  const undo = () => { setPending(null); toast(FIELD_CHECK_WORDS.undone); };

  useImperativeHandle(ref, () => ({
    usePrinted: () => { if (busy || pending) return; pick(USE_REASONS[0]); send('SAVE', USE_REASONS[0]); },
    keep: () => { if (busy || pending) return; pick(KEEP_REASONS[0]); send('KEEP', KEEP_REASONS[0]); },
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
            typed={typed[f.key] ?? ''} disabled={busy || pending !== null} onKeyDown={enterDecides}
            onType={(v) => { setFailure(null); setTyped((t) => ({ ...t, [f.key]: v })); }} />
        ))}
      </ul>

      {elsewhere && <div data-testid="other-case"><Notice>{elsewhere}</Notice></div>}
      {/* Owner's test 22:56 (0269): the reason is one dropdown, every option on one line (the radio rows wrapped). */}
      <div className="cf-fc-reason">
        <label htmlFor="cf-fc-reason">{FIELD_CHECK_WORDS.reasonLabel} <span className="cf-muted">{FIELD_CHECK_WORDS.reasonNote}</span></label>
        <select id="cf-fc-reason" className="cf-fc-select" required value={picked ?? ''} title={picked ?? undefined}
          disabled={busy || pending !== null} onKeyDown={enterDecides} aria-describedby={suggestion && picked === suggestion.reason ? 'cf-fc-hint' : undefined}
          onChange={(e) => { setFailure(null); setPicked((e.target.value || null) as FieldCheckReason | null); }}>
          <option value="" disabled>{FIELD_CHECK_WORDS.reasonPick}</option>
          {REASON_GROUPS.map((g) => (
            <optgroup key={g.label} label={g.label}>{g.reasons.map((r) => <option key={r} value={r}>{r}</option>)}</optgroup>
          ))}
        </select>
        {suggestion && picked === suggestion.reason && <span id="cf-fc-hint" className="cf-fc-hint" data-testid="reason-hint">{suggestion.hint}</span>}
        {isOtherReason(picked) && (
          <input type="text" className="cf-fc-other" aria-label={FIELD_CHECK_WORDS.otherLabel} maxLength={200} autoFocus
            disabled={busy || pending !== null} onKeyDown={enterDecides}
            placeholder={FIELD_CHECK_WORDS.otherPlaceholder} value={other} onChange={(e) => { setFailure(null); setOther(e.target.value); }} />
        )}
      </div>

      {/* V6: a refusal or failure shows here, between the reason and the buttons, in the pinned part of the panel (V2). */}
      {failure && <Notice tone="danger">{failure}</Notice>}
      {/* Owner's test 22:56 (0269): while a change waits, the Undo line stands where the buttons were, so nothing looks greyed. */}
      {pending ? (
        <div className="cf-fc-undo" data-testid="field-check-undo">
          <Notice tone="mark">
            <span className="cf-mono">{pending.line}</span>
            <button type="button" className="cf-btn" data-size="sm" onClick={undo}>{FIELD_CHECK_WORDS.undo}</button>
          </Notice>
        </div>
      ) : (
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
      )}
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
