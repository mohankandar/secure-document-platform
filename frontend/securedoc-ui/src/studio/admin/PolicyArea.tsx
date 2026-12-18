import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent as ReactKeyboardEvent } from 'react';
import { createPortal } from 'react-dom';
import { apiClient } from '../../api/client';
import type { BusinessAdminConfiguration, CasePageSettings, BusinessReviewMode, ReportingConfiguration } from '../../types';
import { Notice, Spinner } from '../atoms';
import { onArrowKeys } from '../arrowKeys';
import { SettingsCard, Toggle, Loading, useBusinessAdmin, DurationField } from './shared';
import { HOUR_UNITS, KEEP_AT_MOST_HOURS, MINUTE_UNITS, durationText, keepPeriodError } from './adminRules';
import { ErrorBoundary, checked, isRecord } from '../failure';
import useSWR from 'swr';
import { RETENTION_WORDS, retentionPlaceholder, retentionValueError, type RetentionSettings } from '../exportRules';
import { HelpTip } from './HelpTip';
import KindsSection from './KindsSection';
import {
  RECORD_RETENTION_WORDS, dueSentence, isRecordRetention, isRecordRetentionDue, needsDueCheck, saveBlocked, yearsError, yearsHint,
  type RecordRetention, type RecordRetentionDue,
} from './recordRetentionRules';
import { KINDS_WORDS } from './kindsRules';
import { MAX_MINUTES_PER_PAGE, MIN_MINUTES_PER_PAGE, MINUTES_PER_PAGE_ERROR, TIME_SAVED_SETTING_IS_NEW, minutesPerPageError } from '../reports/timeSavedRules';
import { sensitiveTypeName, SEARCHABLE_PAGES_WORDS, DOCUMENT_CONTEXT_WORDS, FINAL_CHECK_WORDS, SECOND_CHECK_WORDS, VISION_WORDS } from '../words';
import {
  MODE_WORDS, PRESETS, PREVIEW_WORDS, applyPreset, confirmWords, estimateQuery, estimateRunner, needsConfirm, presetOf, previewHeadline,
  previewTiles, reviewChanged, saveLabel, type ConfirmWords, type EstimateRunner, type PolicyEstimate,
} from './policyRules';

/** The one name for a sensitive type (words.ts), shared with Review, the case panel and Continue manually. */
export const typeName = sensitiveTypeName;

type SensitiveDataPolicy = BusinessAdminConfiguration['sensitiveDataPolicy'];

/** Task 0322: the kinds list's answer, as far as this screen reads it. */
const isKindsList = (v: unknown) => isRecord(v) && typeof v.listVersion === 'string' && Array.isArray(v.kinds)
  && Array.isArray(v.groups) && Array.isArray(v.presets);

/** The estimate is used for the confirm step only when it answers for these saved and edited values. */
const estimateKey = (saved: SensitiveDataPolicy, draft: SensitiveDataPolicy) =>
  JSON.stringify([estimateQuery(saved), estimateQuery(draft)]);

/**
 * UI task U023: the "Sensitive data" card with presets, a preview of what changes, and a confirm step when fewer
 * findings would go to a person. Presets set only the review mode and the threshold (policyRules.ts).
 */
function SensitiveDataCard({ data, mutate, entityName }: { data: BusinessAdminConfiguration; mutate: (d: BusinessAdminConfiguration) => unknown; entityName: string }) {
  const sdp = data.sensitiveDataPolicy;
  const savedPreset = presetOf(sdp.reviewMode, sdp.autoRedactThreshold);
  const kinds = useSWR('GET /business-admin/kinds', () => checked('GET /business-admin/kinds', apiClient.getKindsList(), isKindsList));
  const radioName = useId();
  const saveButton = useRef<HTMLButtonElement>(null);
  const [runner] = useState(() => estimateRunner((query, signal) => apiClient.sensitiveDataPolicyEstimate(query, signal)));
  useEffect(() => () => runner.drop(), [runner]);
  const [confirm, setConfirm] = useState<{ words: ConfirmWords; save: () => Promise<void>; reset: () => void } | null>(null);
  // Task 0020 A1: Save waits for an estimate that is on its way; meanwhile the card is locked and Save does nothing.
  const [waiting, setWaiting] = useState(false);
  const waitingNow = useRef(false);

  // "Fine-tune by hand" is closed by default and opens by itself when the saved policy is Custom.
  const [fineTune, setFineTune] = useState(savedPreset === 'CUSTOM');
  const [seen, setSeen] = useState(sdp);
  if (seen !== sdp) { setSeen(sdp); if (savedPreset === 'CUSTOM') setFineTune(true); }

  const focusSave = () => requestAnimationFrame(() => saveButton.current?.focus());

  async function requestSave(draft: SensitiveDataPolicy, save: () => Promise<void>, reset: () => void) {
    if (waitingNow.current) return;
    if (!reviewChanged(sdp, draft)) { void save(); return; }
    const key = estimateKey(sdp, draft);
    let result = runner.answer(key);
    if (!result) {
      waitingNow.current = true;
      setWaiting(true);
      try { result = await runner.now(key, estimateQuery(draft)); } finally { waitingNow.current = false; setWaiting(false); }
    }
    // Only an answer for exactly these values counts; if they changed meanwhile, nothing is saved.
    if (result.status === 'dropped') return;
    if (result.status === 'ready' && needsConfirm(result.estimate)) setConfirm({ words: confirmWords(sdp, draft, result.estimate), save, reset });
    else void save();
  }

  return (
    <>
    <SettingsCard
      title="Sensitive data"
      help="sensitiveData"
      description="Which values are found and redacted, and when a person has to look."
      value={sdp}
      savedMessage="Redaction policy saved. New cases use it immediately."
      onSave={async (d) => {
        if (d.enabledEntityTypes.length === 0) throw new Error('Enable at least one sensitive-data category.');
        return mutate(await apiClient.updateSensitiveDataPolicy(d));
      }}
      footer={({ draft, dirty, saving, save, reset }) => {
        // Task 0322: until the entity saves once, saving our suggestions as they are counts as its review.
        const off = (!dirty && sdp.policyReviewed !== false) || saving || waiting;
        return (
          <>
            <button type="button" className="cf-btn cf-sp-action" disabled={!dirty || saving || waiting} onClick={reset}>Reset</button>
            {/* aria-disabled, not disabled, so focus can come back here after the confirm step. */}
            <button ref={saveButton} type="button" className="cf-btn cf-sp-action" data-variant="solid" aria-disabled={off || undefined}
              aria-busy={waiting || undefined} onClick={() => { if (!off) void requestSave(draft, save, reset); }}>
              {saving && <Spinner label="Saving" />}{waiting ? 'Working out…' : sdp.policyReviewed === false && !reviewChanged(sdp, draft) ? KINDS_WORDS.saveFirst : saveLabel(sdp, draft)}
            </button>
          </>
        );
      }}
    >
      {(d, set) => {
        const chosen = presetOf(d.reviewMode, d.autoRedactThreshold);
        return (
        <fieldset className="cf-sp-lock" disabled={waiting}>
          {sdp.policyReviewed === false && <Notice tone="mark">{KINDS_WORDS.reviewNotice}</Notice>}
          <fieldset className="cf-ad-fieldset" aria-labelledby={`${radioName}-presets`}>
            <legend className="cf-ad-title"><span id={`${radioName}-presets`}>How much should a person check?</span><HelpTip topic="presets" /></legend>
            <div className="cf-sp-presets">
              {PRESETS.map((p) => (
                <label key={p.key} className="cf-sp-preset" data-chosen={chosen === p.key || undefined}>
                  <input type="radio" name={radioName} checked={chosen === p.key} onChange={() => set(applyPreset(d, p.key))} />
                  <span>
                    <b>{p.name}</b>
                    {savedPreset === p.key && <> <span className="cf-sp-inuse">In use</span></>}
                    {' '}<span className="cf-sp-line">{p.line}</span>
                  </span>
                </label>
              ))}
            </div>
            <p className="cf-sp-hint" data-custom={chosen === 'CUSTOM' || undefined}>
              {chosen === 'CUSTOM'
                ? <><b>Custom</b>: these settings match no preset. Below the threshold, a finding always goes to a person; nothing is skipped.</>
                : <>Changing the numbers below by hand shows <b>Custom</b>. Below the threshold, a finding always goes to a person; nothing is skipped.</>}
            </p>
          </fieldset>
          {reviewChanged(sdp, d) && (
            <EstimatePreview runner={runner} estimateKey={estimateKey(sdp, d)} draft={d} entityName={entityName} />
          )}
          <details className="cf-disclosure cf-sp-section" open={fineTune} onToggle={(e) => setFineTune(e.currentTarget.open)}>
            <summary>Fine-tune by hand</summary>
            <div className="cf-sp-fine">
          <fieldset className="cf-ad-fieldset" aria-labelledby={`${radioName}-review`}>
            <legend className="cf-ad-title"><span id={`${radioName}-review`}>Send to review</span><HelpTip topic="fineTune" /></legend>
            <div className="cf-segment" role="radiogroup" aria-label="Review mode" onKeyDown={onArrowKeys}>
              {(['UNCERTAIN_ONLY', 'REVIEW_ALL'] as BusinessReviewMode[]).map((m) => (
                <button key={m} type="button" role="radio" aria-checked={d.reviewMode === m} tabIndex={d.reviewMode === m ? 0 : -1} className={d.reviewMode === m ? 'is-active' : ''} onClick={() => set({ ...d, reviewMode: m })}>
                  {MODE_WORDS[m].button}
                </button>
              ))}
            </div>
          </fieldset>
          <div className="cf-ad-threshold">
            <label htmlFor="cf-threshold">Auto-redact when confidence is at least <strong>{Math.round(d.autoRedactThreshold * 100)}%</strong></label>
            <input id="cf-threshold" type="range" min={50} max={99} step={1} value={Math.round(d.autoRedactThreshold * 100)} onChange={(e) => set({ ...d, autoRedactThreshold: Number(e.target.value) / 100 })} />
            <p className="cf-ad-hint">{MODE_WORDS[d.reviewMode].hint}</p>
          </div>
            </div>
          </details>
          <div className="cf-sp-section">
          <h3 className="cf-sp-heading">What is redacted <span>· not changed by presets</span></h3>
          {/* Task 0322: presets and kinds drawn from the kinds list; without it no kind can be changed (fail closed). */}
          {kinds.data ? <KindsSection list={kinds.data} values={d} set={set} />
            : <Loading error={kinds.error} retry={() => kinds.mutate()} label="What is redacted" request="GET /business-admin/kinds" />}
          {d.enabledEntityTypes.length === 0 && <p className="cf-ad-warn">Enable at least one category. The policy cannot be saved empty.</p>}
          <p className="cf-ad-hint">
            Detection works on single values, not document types. Each finding blacks out only that value, signature or
            photo on the page. A copy of a driver’s license, for example, is not blacked out as a whole: its number is found
            only when Driver’s license number is on, and an SSN or date of birth printed on it is found like any other.
          </p>
          <Toggle label="Treat labeled last-four SSNs as sensitive" hint="When on, a last-four value is also redacted, but only when it is explicitly labeled SSN." checked={d.maskSsnLastFour} disabled={!d.enabledEntityTypes.includes('SSN')} onChange={(v) => set({ ...d, maskSsnLastFour: v })} />
          <Toggle label={SEARCHABLE_PAGES_WORDS.label} hint={SEARCHABLE_PAGES_WORDS.hint} checked={d.searchableRedactedPages !== false} onChange={(v) => set({ ...d, searchableRedactedPages: v })} />
          <Toggle label={VISION_WORDS.label} hint={VISION_WORDS.hint} checked={d.visionEnabled !== false} onChange={(v) => set({ ...d, visionEnabled: v })} />
          <div className="cf-ad-threshold">
            <label htmlFor="cf-vision-threshold">{VISION_WORDS.threshold} <strong>{Math.round((d.visionOcrThreshold ?? 0.85) * 100)}%</strong></label>
            <input id="cf-vision-threshold" type="range" min={50} max={99} step={1} value={Math.round((d.visionOcrThreshold ?? 0.85) * 100)} onChange={(e) => set({ ...d, visionOcrThreshold: Number(e.target.value) / 100 })} />
          </div>
          <Toggle label={FINAL_CHECK_WORDS.rereadToggle} hint={FINAL_CHECK_WORDS.rereadHint} checked={d.finalCheckRereadEnabled !== false} onChange={(v) => set({ ...d, finalCheckRereadEnabled: v })} />
          <Toggle label={SECOND_CHECK_WORDS.toggle} hint={SECOND_CHECK_WORDS.toggleHint} checked={d.secondCheckEnabled === true} onChange={(v) => set({ ...d, secondCheckEnabled: v })} />
          <Toggle label={DOCUMENT_CONTEXT_WORDS.toggle} hint={DOCUMENT_CONTEXT_WORDS.toggleHint} checked={d.documentContextEnabled === true} onChange={(v) => set({ ...d, documentContextEnabled: v })} />
          </div>
        </fieldset>
        );
      }}
    </SettingsCard>
    {confirm && (
      <FewerChecksDialog words={confirm.words} anchor={saveButton.current}
        onKeep={() => { confirm.reset(); setConfirm(null); focusSave(); }}
        onSave={() => { const { save } = confirm; setConfirm(null); focusSave(); void save().finally(focusSave); }} />
    )}
    </>
  );
}

/**
 * The preview: what the edited review mode and threshold would have meant over the last 30 days. Asks again about
 * 300 ms after the values stop changing; only the latest answer counts; on failure it says so once, no retry loop.
 */
function EstimatePreview({ runner, estimateKey: key, draft, entityName }: {
  runner: EstimateRunner; estimateKey: string; draft: SensitiveDataPolicy; entityName: string;
}) {
  const query = JSON.stringify(estimateQuery(draft));
  const [answer, setAnswer] = useState<{ status: 'loading' | 'ready' | 'failed'; estimate?: PolicyEstimate }>({ status: 'loading' });

  // The card's runner asks (only the latest values count); this box only shows what it answers for this key.
  useEffect(() => {
    setAnswer((a) => ({ status: 'loading', estimate: a.estimate }));
    const off = runner.subscribe((k, r) => {
      if (k !== key) return;
      if (r.status === 'ready') setAnswer({ status: 'ready', estimate: r.estimate });
      else if (r.status === 'failed') setAnswer({ status: 'failed' });
    });
    runner.request(key, JSON.parse(query));
    return () => { off(); runner.drop(key); };
  }, [runner, key, query]);

  const loading = answer.status === 'loading';
  const shown = answer.estimate;
  return (
    <div className="cf-sp-preview" role="status" aria-busy={loading || undefined} data-state={answer.status}>
      {answer.status === 'failed' && <p className="cf-sp-preview-text">{PREVIEW_WORDS.failed}</p>}
      {loading && <p className="cf-sp-preview-text cf-sp-preview-loading">{PREVIEW_WORDS.loading}</p>}
      {/* While loading, the last answer stays in place unseen, so the box keeps its height. */}
      {shown && answer.status !== 'failed' && (
        <div className="cf-sp-preview-body" aria-hidden={loading || undefined}>
          <EstimateBody draft={draft} estimate={shown} entityName={entityName} />
        </div>
      )}
    </div>
  );
}

function EstimateBody({ draft, estimate, entityName }: { draft: SensitiveDataPolicy; estimate: PolicyEstimate; entityName: string }) {
  const tiles = previewTiles(estimate);
  return (
    <>
      <p className="cf-sp-preview-head">{previewHeadline(draft, estimate, entityName)}</p>
      {tiles ? (
        <>
          <div className="cf-sp-tiles">
            {tiles.map((t) => (
              <div key={t.label} className="cf-sp-tile">
                <div className="cf-sp-tile-label">{t.label}</div>
                <div className="cf-sp-tile-nums">
                  <span className="cf-sp-now">{t.current}</span>
                  <span aria-hidden="true">→</span><span className="sr-only">to</span>
                  <b className="cf-sp-next">{t.proposed}</b>
                  <span className="cf-sp-change" data-direction={t.change.direction}>{t.change.text}</span>
                </div>
              </div>
            ))}
          </div>
          <p className="cf-sp-preview-note">{PREVIEW_WORDS.note}</p>
        </>
      ) : <p className="cf-sp-preview-text">{PREVIEW_WORDS.notEnough}</p>}
    </>
  );
}

const DIALOG_FOCUSABLE = 'button:not([disabled]), [href], input:not([disabled]), [tabindex]:not([tabindex="-1"])';

/** The confirm step when fewer findings would go to a person. "Keep" is the main button; Esc keeps. */
function FewerChecksDialog({ words, anchor, onKeep, onSave }: { words: ConfirmWords; anchor: HTMLElement | null; onKeep: () => void; onSave: () => void }) {
  const id = useId();
  const dialog = useRef<HTMLElement>(null);
  const keep = useRef<HTMLButtonElement>(null);
  useEffect(() => { keep.current?.focus(); }, []);

  // Wherever focus is while the dialog is open, Esc and Tab belong to the dialog.
  const keepRef = useRef(onKeep);
  keepRef.current = onKeep;
  useEffect(() => {
    const onDocumentKey = (e: KeyboardEvent) => {
      if (!dialog.current || dialog.current.contains(document.activeElement)) return;
      if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); keepRef.current(); }
      else if (e.key === 'Tab') { e.preventDefault(); keep.current?.focus(); }
    };
    document.addEventListener('keydown', onDocumentKey, true);
    return () => document.removeEventListener('keydown', onDocumentKey, true);
  }, []);

  function onKeyDown(e: ReactKeyboardEvent<HTMLElement>) {
    if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); onKeep(); return; }
    if (e.key !== 'Tab' || !dialog.current) return;
    const items = [...dialog.current.querySelectorAll<HTMLElement>(DIALOG_FOCUSABLE)];
    const first = items[0];
    const last = items[items.length - 1];
    if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  }

  // Drawn at the Case File root, where the colour tokens live, above every page section.
  const host = (anchor?.closest('.cf') as HTMLElement | null) ?? document.body;
  return createPortal(
    <div className="cf-sp-scrim" onMouseDown={(e) => { if (e.target === e.currentTarget) e.preventDefault(); }}>
      <section ref={dialog} className="cf-sp-dialog" role="alertdialog" aria-modal="true" aria-labelledby={`${id}-title`} aria-describedby={`${id}-desc`} tabIndex={-1} onKeyDown={onKeyDown}>
        <h2 id={`${id}-title`}>A person would check fewer findings</h2>
        <p id={`${id}-desc`}>
          With <b>{words.newPhrase}</b>, about <b className="cf-sp-num">{words.fewerFindings}</b> fewer findings
          {words.fewerCases && <> and <b className="cf-sp-num">{words.fewerCases}</b> fewer cases</>} in the last {words.days} days would have had a person check them.
        </p>
        <div className="cf-sp-dialog-box">Those findings are still redacted, automatically, without a person looking first. Findings below {words.threshold} confidence still go to a person.</div>
        <p className="cf-sp-dialog-note">{words.auditLine}</p>
        <div className="cf-sp-dialog-foot">
          <button ref={keep} type="button" className="cf-btn cf-sp-action" data-variant="solid" onClick={onKeep}>{words.keepLabel}</button>
          <button type="button" className="cf-btn cf-sp-action" onClick={onSave}>{words.saveLabel}</button>
        </div>
      </section>
    </div>,
    host,
  );
}

function LifecycleCard({ data, mutate }: { data: BusinessAdminConfiguration; mutate: (d: BusinessAdminConfiguration) => unknown }) {
  const lc = data.lifecyclePolicy;
  // Task 0115: no file is kept longer than 7 days; the server's limits, or the rule's when an older server sends none.
  // Task 0141 (owner Q2): no "Keep stopped cases for": a case not delivered is kept until IT acts.
  const maxOriginals = lc.maximumOriginalRetentionHours ?? KEEP_AT_MOST_HOURS;
  return (
    <SettingsCard
      title="Keeping and deleting"
      help="keepingAndDeleting"
      description="How long LexaVault keeps copies, and what must happen before delivery."
      value={{ originalRetentionHours: lc.originalRetentionHours, redactedCacheHours: lc.redactedCacheHours, finalApprovalRequired: lc.finalApprovalRequired }}
      savedMessage="Keeping and deleting saved."
      onSave={async (d) => {
        if ([d.originalRetentionHours, d.redactedCacheHours].some((v) => !Number.isInteger(v) || v < 1)) throw new Error('Each time must be a whole number of hours, at least 1 hour.');
        if (d.redactedCacheHours > lc.maximumRedactedCacheHours) throw new Error(`Redacted copies can be kept for up to ${durationText(lc.maximumRedactedCacheHours, HOUR_UNITS)}.`);
        const keep = keepPeriodError(d, { maxOriginals });
        if (keep) throw new Error(keep);
        return mutate(await apiClient.updateLifecyclePolicy(d));
      }}
    >
      {(d, set) => (
        <>
          <div className="cf-ad-grid">
            <DurationField label="Keep originals for" help="keepOriginals" units={HOUR_UNITS} fixedUnit="hours" min={1} max={maxOriginals} value={d.originalRetentionHours}
              onChange={(v) => set({ ...d, originalRetentionHours: v })} hint={`Up to ${durationText(maxOriginals, HOUR_UNITS)}. After this, a case can't be processed again.`} />
            <DurationField label="Keep redacted copies for" help="keepRedacted" units={HOUR_UNITS} min={1} max={lc.maximumRedactedCacheHours} value={d.redactedCacheHours}
              onChange={(v) => set({ ...d, redactedCacheHours: v })} hint={`Up to ${durationText(lc.maximumRedactedCacheHours, HOUR_UNITS)}.`} />
          </div>
          <Toggle help="requireApproval" label="Require a supervisor's approval before delivery" hint="Cases wait in Approval until a supervisor signs off." checked={d.finalApprovalRequired} onChange={(v) => set({ ...d, finalApprovalRequired: v })} />
          <p className="cf-ad-hint">A case can be processed again at most {lc.maximumSuccessfulExportCycles} {lc.maximumSuccessfulExportCycles === 1 ? 'time' : 'times'} (set by LexaVault).</p>
        </>
      )}
    </SettingsCard>
  );
}

interface RetentionDraft { masterHours: number | null; splits: Array<{ destinationId: string; name: string; hours: number | null; effective: number }> }

/**
 * Task 0029: the retention period per export destination (GET/PUT /business-admin/export-retention), next to
 * "Keeping and deleting". Empty means the default, shown as "Same as …". The API checks the range (LV-CFG-001) and its
 * message is shown as it is; the field marks a value out of range as it is typed.
 */
function ExportRetentionCard() {
  const { data, error, mutate } = useSWR<RetentionSettings>('export-retention',
    () => checked('GET /business-admin/export-retention', apiClient.getExportRetention(),
      (v) => isRecord(v) && isRecord(v.master) && Array.isArray(v.splitDestinations) && typeof v.minHours === 'number' && typeof v.maxHours === 'number'),
    { revalidateOnFocus: false });
  // SettingsCard starts again from `value` whenever it is a new object: one object per answer.
  const value = useMemo<RetentionDraft | null>(() => (data ? {
    masterHours: data.master.setHours ?? null,
    splits: data.splitDestinations.filter((s) => s.destinationId).map((s) => ({ destinationId: s.destinationId as string, name: s.name ?? 'Split destination', hours: s.setHours ?? null, effective: s.hours })),
  } : null), [data]);
  if (!data || !value) return <Loading error={error} retry={() => mutate()} label="Keeping exported copies" request="GET /business-admin/export-retention" />;
  const masterEffective = value.masterHours ?? data.masterDefaultHours;
  return (
    <SettingsCard
      title={RETENTION_WORDS.title}
      description={RETENTION_WORDS.description}
      value={value}
      savedMessage={RETENTION_WORDS.saved}
      onSave={async (d) => mutate(await apiClient.updateExportRetention({
        masterHours: d.masterHours,
        splitDestinations: d.splits.map((s) => ({ destinationId: s.destinationId, hours: s.hours })),
      }), { revalidate: false })}
    >
      {(d, set) => (
        <div className="cf-ad-grid" data-testid="export-retention">
          <HoursField label={`${RETENTION_WORDS.master}${data.master.name ? ` (${data.master.name})` : ''}`} value={d.masterHours} min={data.minHours} max={data.maxHours}
            defaultHours={data.masterDefaultHours} defaultText={retentionPlaceholder('master', data.masterDefaultHours)} onChange={(v) => set({ ...d, masterHours: v })} />
          {d.splits.map((s, i) => (
            <HoursField key={s.destinationId} label={s.name} value={s.hours} min={data.minHours} max={data.maxHours}
              defaultHours={d.masterHours ?? masterEffective} defaultText={retentionPlaceholder('split', d.masterHours ?? masterEffective)}
              onChange={(v) => set({ ...d, splits: d.splits.map((x, j) => (j === i ? { ...x, hours: v } : x)) })} />
          ))}
        </div>
      )}
    </SettingsCard>
  );
}

/**
 * The years the records about the work are kept after a case ends. Fewer years make older records due: the card asks the
 * server what the next daily clean-up would erase, says so, and saves only after the Business admin's yes.
 */
function RecordRetentionCard() {
  const { data, error, mutate } = useSWR<RecordRetention>('record-retention',
    () => checked('GET /business-admin/record-retention', apiClient.getRecordRetention(), isRecordRetention),
    { revalidateOnFocus: false });
  const value = useMemo(() => (data ? { years: data.years, acknowledged: false } : null), [data]);
  if (!data || !value) return <Loading error={error} retry={() => mutate()} label="Keeping records" request="GET /business-admin/record-retention" />;
  return (
    <SettingsCard
      title={RECORD_RETENTION_WORDS.title}
      description={RECORD_RETENTION_WORDS.description}
      value={value}
      savedMessage={RECORD_RETENTION_WORDS.saved}
      invalid={(d) => yearsError(d.years, data.minYears, data.maxYears) !== null}
      onSave={async (d) => {
        const wrong = yearsError(d.years, data.minYears, data.maxYears);
        if (wrong) throw new Error(wrong);
        if (needsDueCheck(data.years, d.years)) {
          const due = await checked(`GET /business-admin/record-retention/due`, apiClient.getRecordRetentionDue(d.years), isRecordRetentionDue);
          if (saveBlocked(data.years, d.years, due, d.acknowledged)) throw new Error(`${dueSentence(due)} Confirm below to go ahead.`);
        }
        return mutate(await apiClient.updateRecordRetention(d.years, d.acknowledged), { revalidate: false });
      }}
    >
      {(d, set) => (
        <div data-testid="record-retention">
          <div className="cf-ad-grid">
            <DurationField label={RECORD_RETENTION_WORDS.field} units={[{ name: 'years', one: 'year', factor: 1 }]} fixedUnit="years"
              min={data.minYears} max={data.maxYears} value={d.years} hint={yearsError(d.years, data.minYears, data.maxYears) ?? yearsHint(data)}
              onChange={(v) => set({ ...d, years: v, acknowledged: false })} />
          </div>
          {needsDueCheck(data.years, d.years) && yearsError(d.years, data.minYears, data.maxYears) === null
            ? <DuePreview years={d.years} acknowledged={d.acknowledged} onAcknowledge={(v) => set({ ...d, acknowledged: v })} />
            : null}
        </div>
      )}
    </SettingsCard>
  );
}

/** What fewer years would erase, counts only, and the switch the Business admin turns on to go ahead. */
function DuePreview({ years, acknowledged, onAcknowledge }: { years: number; acknowledged: boolean; onAcknowledge: (v: boolean) => void }) {
  const { data, error } = useSWR<RecordRetentionDue>(['record-retention-due', years],
    () => checked('GET /business-admin/record-retention/due', apiClient.getRecordRetentionDue(years), isRecordRetentionDue),
    { revalidateOnFocus: false });
  if (error) return <Notice tone="danger">What fewer years would erase couldn't be checked. Saving checks again.</Notice>;
  if (!data) return <p className="cf-muted"><Spinner label="Checking" /> {RECORD_RETENTION_WORDS.checking}</p>;
  const anything = data.cases + data.auditRows + data.intakeRows > 0;
  return (
    <div data-testid="record-retention-due">
      <Notice tone={anything ? 'mark' : 'neutral'}>{dueSentence(data)}</Notice>
      {anything
        ? <Toggle label={RECORD_RETENTION_WORDS.acknowledge} checked={acknowledged} onChange={onAcknowledge} />
        : null}
    </div>
  );
}

/** Empty is the default: the box shows its hours greyed and the line under it says "Same as …". */
function HoursField({ label, value, min, max, defaultHours, defaultText, onChange }: {
  label: string; value: number | null; min: number; max: number; defaultHours: number; defaultText: string; onChange: (v: number | null) => void;
}) {
  const id = useId();
  const problem = retentionValueError(value, min, max);
  const hint = problem ?? (value === null ? `${defaultText}. ${min} to ${max} hours.` : `${min} to ${max} hours. Leave empty for the default.`);
  return (
    <div className="cf-field cf-ad-number" data-invalid={problem ? true : undefined}>
      <label htmlFor={id}><span>{label}</span></label>
      <span className="cf-ad-duration">
        <input id={id} type="number" inputMode="numeric" step={1} value={value ?? ''} placeholder={String(defaultHours)}
          aria-invalid={problem ? true : undefined} aria-describedby={`${id}-hint`}
          onChange={(e) => onChange(e.target.value === '' ? null : e.target.valueAsNumber)} />
        <span className="cf-ad-duration-unit">hours</span>
      </span>
      <span id={`${id}-hint`} className="cf-field-hint">{hint}</span>
    </div>
  );
}

/** Production rule: identifiers with 1–100 allowed values are the only eligible reporting dimensions. */
function eligibleDimensions(data: BusinessAdminConfiguration, rc: ReportingConfiguration) {
  const current = new Map(rc.dimensions.map((x) => [x.definitionId, x]));
  return data.identifiers
    .filter((i) => i.allowedValues.length > 0 && i.allowedValues.length <= 100 && !i.sensitive && !i.multiValue)
    .map((i, n) => ({ definitionId: i.id, key: i.key, label: i.label, enabled: current.get(i.id)?.enabled ?? false, displayOrder: current.get(i.id)?.displayOrder ?? n }));
}

/** A percentage typed inside a sentence. Marked, never clamped, when outside its range. */
function PercentInput({ label, value, onChange, min = 0 }: { label: string; value: number; onChange: (v: number) => void; min?: number }) {
  const errorId = useId();
  const invalid = !Number.isFinite(value) || value < min || value > 100;
  return (
    <>
      <span className="cf-ad-duration">
        <input type="number" inputMode="decimal" min={min} max={100} step={1} aria-label={label} aria-invalid={invalid || undefined} aria-describedby={invalid ? errorId : undefined}
          value={Number.isNaN(value) ? '' : value} onChange={(e) => onChange(e.target.valueAsNumber)} />
        <span className="cf-ad-duration-unit">%</span>
      </span>
      {invalid && <span id={errorId} className="cf-ad-sentence-error">{label}: enter a number from {min} to 100.</span>}
    </>
  );
}

/** U024 canvas "Report targets card with minutes per page": the minutes a person takes to check one page by hand. */
function MinutesPerPageField({ value, onChange }: { value: number | undefined; onChange: (v: number) => void }) {
  const errorId = useId();
  const error = value === undefined ? null : minutesPerPageError(value);
  return (
    <div className="cf-ad-timesaved">
      <div className="cf-ad-timesaved-title">
        Time saved estimate{TIME_SAVED_SETTING_IS_NEW && <span className="cf-ad-new-pill">New</span>}<HelpTip topic="minutesPerPage" />
      </div>
      <label className="cf-ad-timesaved-field">
        A person takes{' '}
        <input type="number" inputMode="decimal" min={MIN_MINUTES_PER_PAGE} max={MAX_MINUTES_PER_PAGE} step={0.5} className="cf-ad-minutes"
          value={value === undefined || Number.isNaN(value) ? '' : value} aria-invalid={error ? true : undefined}
          aria-describedby={error ? errorId : undefined} onChange={(e) => onChange(e.target.valueAsNumber)} />
        {' '}minutes to check one page by hand
      </label>
      {error && <p id={errorId} className="cf-ad-sentence-error">{error}</p>}
      <p className="cf-ad-hint">Used for "Review time saved" on Reports and in the compliance report. Default 1 minute: deliberately low, so the estimate never overclaims. Set it from your own team's experience; changing it is recorded in the audit trail.</p>
    </div>
  );
}

function ReportingCard({ data, mutate }: { data: BusinessAdminConfiguration; mutate: (d: BusinessAdminConfiguration) => unknown }) {
  const breakdownId = useId();
  const rc = data.reportingConfiguration;
  const value = { ...rc, dimensions: eligibleDimensions(data, rc) };
  return (
    <SettingsCard
      title="Report targets"
      help="reportTargets"
      description="What Reports measures against."
      value={value}
      savedMessage="Report targets saved."
      invalid={(d) => d.minutesPerPage !== undefined && minutesPerPageError(d.minutesPerPage) !== null}
      onSave={async (d) => {
        if (d.minutesPerPage !== undefined && minutesPerPageError(d.minutesPerPage)) throw new Error(MINUTES_PER_PAGE_ERROR);
        if (!(d.deliveryTargetPercent >= 1 && d.deliveryTargetPercent <= 100)) throw new Error('The delivery target must be from 1% to 100%.');
        if (!(d.straightThroughTargetPercent >= 0 && d.straightThroughTargetPercent <= 100)) throw new Error('The no-review target must be from 0% to 100%.');
        if (!(Number.isInteger(d.reviewWaitTargetPercent) && d.reviewWaitTargetPercent >= 0 && d.reviewWaitTargetPercent <= 100)) throw new Error('The review target must be a whole number from 0% to 100%.');
        if (!(Number.isInteger(d.deliveryTargetMinutes) && d.deliveryTargetMinutes >= 1) || !(Number.isInteger(d.reviewWaitTargetMinutes) && d.reviewWaitTargetMinutes >= 1)) throw new Error('Each time must be a whole number of minutes, at least 1 minute.');
        return mutate(await apiClient.updateReportingConfiguration(d));
      }}
    >
      {(d, set) => (
        <>
          <div className="cf-ad-sentences">
            <div className="cf-ad-sentence">
              <span>Deliver within</span>
              <DurationField inline label="Deliver within" units={MINUTE_UNITS} min={1} value={d.deliveryTargetMinutes} onChange={(v) => set({ ...d, deliveryTargetMinutes: v })} />
              <span>for at least</span>
              <PercentInput label="Share of cases delivered in time" min={1} value={d.deliveryTargetPercent} onChange={(v) => set({ ...d, deliveryTargetPercent: v })} />
              <span>of cases</span>
            </div>
            <div className="cf-ad-sentence">
              <span>Cases needing no review: at least</span>
              <PercentInput label="Cases needing no review" value={d.straightThroughTargetPercent} onChange={(v) => set({ ...d, straightThroughTargetPercent: v })} />
            </div>
            <div className="cf-ad-sentence">
              <span>Pick up reviews within</span>
              <DurationField inline label="Pick up reviews within" units={MINUTE_UNITS} min={1} value={d.reviewWaitTargetMinutes} onChange={(v) => set({ ...d, reviewWaitTargetMinutes: v })} />
              <span>for at least</span>
              <PercentInput label="Share of reviews picked up in time" value={d.reviewWaitTargetPercent} onChange={(v) => set({ ...d, reviewWaitTargetPercent: v })} />
              <span>of reviews</span>
            </div>
          </div>
          <MinutesPerPageField value={d.minutesPerPage} onChange={(v) => set({ ...d, minutesPerPage: v })} />
          <fieldset className="cf-ad-fieldset" aria-labelledby={breakdownId}>
            <legend className="cf-ad-title"><span id={breakdownId}>Break reports down by</span><HelpTip topic="reportBreakdown" /></legend>
            {d.dimensions.length === 0
              ? <p className="cf-ad-hint">No case field can be used yet. A field with 1–100 allowed values (set in Case fields) can be used. Fields such as loan numbers cannot.</p>
              : (
                <div className="cf-ad-list">
                  {d.dimensions.map((dim) => (
                    <Toggle key={dim.definitionId} label={dim.label} hint={dim.enabled ? 'Shown in Reports' : 'Not used in Reports'} checked={dim.enabled}
                      onChange={(v) => set({ ...d, dimensions: d.dimensions.map((x) => (x.definitionId === dim.definitionId ? { ...x, enabled: v } : x)) })} />
                  ))}
                </div>
              )}
          </fieldset>
        </>
      )}
    </SettingsCard>
  );
}

export default function PolicyArea({ entityName }: { entityName: string }) {
  const { data, error, mutate } = useBusinessAdmin();
  if (!data) return <Loading error={error} retry={() => mutate()} label="Policy" />;
  const apply = (next: BusinessAdminConfiguration) => mutate(next, { revalidate: false });

  return (
    <div className="cf-ad-stack">
      <ErrorBoundary title="Sensitive data settings couldn't be shown" request="GET /business-admin/configuration"><SensitiveDataCard data={data} mutate={apply} entityName={entityName} /></ErrorBoundary>
      <div className="cf-ad-pair">
        <ErrorBoundary title="Keeping and deleting couldn't be shown" request="GET /business-admin/configuration"><LifecycleCard data={data} mutate={apply} /></ErrorBoundary>
        <ErrorBoundary title="Report targets couldn't be shown" request="GET /business-admin/configuration"><ReportingCard data={data} mutate={apply} /></ErrorBoundary>
      </div>
      <ErrorBoundary title="Keeping exported copies couldn't be shown" request="GET /business-admin/export-retention"><ExportRetentionCard /></ErrorBoundary>
      <ErrorBoundary title="Keeping records couldn't be shown" request="GET /business-admin/record-retention"><RecordRetentionCard /></ErrorBoundary>
      <ErrorBoundary title="Cases page settings couldn't be shown" request="GET /business-admin/case-page-settings"><CasePageCard /></ErrorBoundary>
      <ErrorBoundary title="Taking in documents couldn't be shown" request="GET /business-admin/configuration"><IntakeCard data={data} mutate={apply} /></ErrorBoundary>
    </div>
  );
}

/**
 * Task 0223 (owner 5 Dec): Accept duplicate documents, on by default for every entity. On: a file received before is
 * taken in again as a new arrival; off: it is refused as already received. Saved on its own, so it never rides along
 * with (or is undone by) the Sensitive data card's save.
 */
function IntakeCard({ data, mutate }: { data: BusinessAdminConfiguration; mutate: (d: BusinessAdminConfiguration) => unknown }) {
  const accept = data.intakeSettings?.acceptDuplicateDocuments ?? true;
  // Task 0227 (owner 5 Dec, on by default): a drop folder name used before; works only with duplicates accepted.
  const repeated = data.intakeSettings?.acceptRepeatedDropNames ?? true;
  return (
    <SettingsCard
      title="Taking in documents"
      description="What happens when a document arrives that LexaVault has received before."
      value={{ acceptDuplicateDocuments: accept, acceptRepeatedDropNames: repeated }}
      savedMessage="Taking in documents saved."
      onSave={async (d) => mutate(await apiClient.updateIntakeSettings(d))}
    >
      {(d, set) => (
        <div data-testid="intake-settings">
          <Toggle label="Accept duplicate documents" checked={d.acceptDuplicateDocuments}
            hint={d.acceptDuplicateDocuments
              ? 'A document received before is taken in again and processed. Default: on.'
              : 'A document received before is refused as already received.'}
            onChange={(v) => set({ ...d, acceptDuplicateDocuments: v })} />
          <Toggle label="Accept a drop folder with a name used before" checked={d.acceptRepeatedDropNames}
            disabled={!d.acceptDuplicateDocuments}
            hint={!d.acceptDuplicateDocuments
              ? 'Works only when duplicate documents are accepted.'
              : d.acceptRepeatedDropNames
                ? 'A folder dropped again under the same name is a new case once the earlier one was moved to the archive. Default: on.'
                : 'A folder dropped again under the same name with the same files is recorded as already received.'}
            onChange={(v) => set({ ...d, acceptRepeatedDropNames: v })} />
        </div>
      )}
    </SettingsCard>
  );
}

/**
 * Task 0108 (addendum 2) and 0111 question 1: the Cases page for this entity: when a waiting case turns amber and red
 * (Needs you), and after how many days a case that never received documents is closed as expired.
 */
function CasePageCard() {
  const { data, error, mutate } = useSWR<CasePageSettings>('case-page-settings',
    () => checked('GET /business-admin/case-page-settings', apiClient.getCasePageSettings(),
      (v) => isRecord(v) && typeof v.waitAmberMinutes === 'number' && typeof v.waitRedMinutes === 'number' && typeof v.emptyCaseExpiryDays === 'number'),
    { revalidateOnFocus: false });
  const value = useMemo(() => (data ? { waitAmberMinutes: data.waitAmberMinutes, waitRedMinutes: data.waitRedMinutes, emptyCaseExpiryDays: data.emptyCaseExpiryDays } : null), [data]);
  if (!data || !value) return <Loading error={error} retry={() => mutate()} label="Cases page" request="GET /business-admin/case-page-settings" />;
  return (
    <SettingsCard
      title="Cases page"
      description="When waiting cases change colour, and when an empty case is closed."
      value={value}
      savedMessage="Cases page settings saved."
      invalid={(d) => !(d.waitRedMinutes > d.waitAmberMinutes)}
      onSave={async (d) => {
        if (!(Number.isInteger(d.waitAmberMinutes) && d.waitAmberMinutes >= 1 && d.waitRedMinutes <= 10080)) throw new Error('Each time must be from 1 minute to 7 days.');
        if (!(d.waitRedMinutes > d.waitAmberMinutes)) throw new Error('Red must be later than amber.');
        if (!(Number.isInteger(d.emptyCaseExpiryDays) && d.emptyCaseExpiryDays >= 1 && d.emptyCaseExpiryDays <= 365)) throw new Error('The days must be a whole number from 1 to 365.');
        return mutate(await apiClient.saveCasePageSettings(d), { revalidate: false });
      }}
    >
      {(d, set) => (
        <div className="cf-ad-grid" data-testid="case-page-settings">
          <DurationField label="Waiting time turns amber after" units={MINUTE_UNITS} min={1} max={10080} value={d.waitAmberMinutes}
            hint="On Needs you, a case waiting this long shows its time in amber." onChange={(v) => set({ ...d, waitAmberMinutes: v })} />
          <DurationField label="and red after" units={MINUTE_UNITS} min={2} max={10080} value={d.waitRedMinutes}
            hint={d.waitRedMinutes > d.waitAmberMinutes ? 'Later than amber. Default: 4 hours and 8 hours.' : 'Red must be later than amber.'}
            onChange={(v) => set({ ...d, waitRedMinutes: v })} />
          <DurationField label="Close a case without documents after" units={[{ name: 'days', one: 'day', factor: 1 }]} fixedUnit="days" min={1} max={365}
            value={d.emptyCaseExpiryDays} hint={`It is closed as expired and stays in Reports. Default: ${data.defaultEmptyCaseExpiryDays} days.`}
            onChange={(v) => set({ ...d, emptyCaseExpiryDays: v })} />
        </div>
      )}
    </SettingsCard>
  );
}
