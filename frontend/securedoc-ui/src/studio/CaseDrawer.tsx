import { useState, type ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import useSWR from 'swr';
import { Check, FileText, X } from 'lucide-react';
import { apiClient } from '../api/client';
import type { CaseBatch, FocusedReviewItem, PackageDetail, PackageLifecycleSummary, TechnicalExceptionDetail } from '../types';
import { EARLIER_FILES_DELETED, LINK_VERSION_WORDS, batchHeading, batchSummary, hasNewVersion, possibleVersions, showsHistory } from './batchRules';
import { ConfirmDialog } from './admin/shared';
import {
  CAP, LIFECYCLE, SOURCE_LABEL, caseActions, caseTitle, formatBytes, humanize, isReprocessing,
  errorMessage, relativeTime, stageLabel, stageOf, statusInfo, useCaseBatches, useCaseExport, useDerivedDeliveries, usePackage,
  useIdentifierDefinitions, usePackageLifecycle, useTechnicalException, type CaseAction, type CaseActionKind, type StageKey,
  useCaseReviewItems, useFieldCheck, useHeldFieldChecks,
} from './data';
import { FIELD_CHECK_WORDS, fieldCheckWaitingHeading } from './fieldCheckRules';
import { valueName } from './identity';
import {
  CASE_EXPORT_WORDS, DESTINATION_CODE_LABEL, destinationCodeOf, exportStateOf, internalReasonOf, exportStatusLabel, isExporting, jobForState, pausedBody, pausedHeading, refusedHeading,
  refusedWhen, type ExportJobView, type ExportState, type ExportTimings,
} from './exportRules';
import { useToast } from './toast';
import { RejectCase } from './RejectCase';
import { isRejectionCode, rejectStep, rejectionName } from './rejectRules';
import { CodeLabel, Notice, Spinner, StageChip } from './atoms';
import { useEntityZone } from './EntityZoneContext';
import { CONFIRM_COPY, useCaseActionRunner } from './caseActionRunner';
import { TechnicalDetails } from './failure';
import CasePriority from './CasePriority';
import CaseInstructions from './CaseInstructions';
import { CASE_TAGS, PRIORITY_FIELD, priorityName, CASE_SECTIONS, PROCESSING_STEP_LINE, SIGNATURE_REMOVED_LINE, STAGE_NAMES, caseSensitivityLine, destinationName, documentSensitivityNote, fieldNameInSentence, runsLeft } from './words';
import { closedDeletionNote, deliveryLabel, deliverySendAction, filesDeletedLine, itToldLine, manualActionShown, processingStepOf } from './caseRules';
import { lvCodeFor, lvLabel } from './lvCodes';
import { technicalProblemText, technicalReasonCode } from './support/supportRules';
import { LvText } from './help/LvCodeLink';

export default function CaseDrawer({ packageId, caps, onClose }: {
  packageId: string; caps: string[]; onClose: () => void;
}) {
  const { data: pkg, error, mutate } = usePackage(packageId);
  // Task 0186 (0158): the panel loads its own case's open findings, all of them, not the Review list's first ones.
  const { data: ownQueue } = useCaseReviewItems(caps.includes(CAP.review) && (pkg?.status === 'PENDING_REVIEW' || pkg?.status === 'IN_REVIEW') ? packageId : null);
  const openFindings: FocusedReviewItem[] = ownQueue?.items ?? [];
  const canDesk = caps.includes(CAP.desk);
  // Task 0113 (U10): a dropdown value shows its display name (the definitions need DOCUMENT_INTAKE).
  const { data: definitions } = useIdentifierDefinitions(caps.includes(CAP.intake));
  const manualEligibility = useSWR(pkg?.status === 'FAILED' && caps.includes(CAP.review)
    ? ['manual-fallback-eligibility', packageId] : null,
    () => apiClient.getManualFallbackEligibility(packageId),
    { revalidateOnFocus: false, shouldRetryOnError: false });
  const { data: life, mutate: mutateLife } = usePackageLifecycle(packageId, canDesk);
  const technical = useTechnicalException(packageId, pkg?.status === 'FAILED' && caps.includes(CAP.technicalView));
  // The runner and confirmation words of caseActionRunner.
  const runner = useCaseActionRunner(packageId, () => Promise.all([mutate(), mutateLife()]));
  const [confirming, setConfirming] = useState<CaseActionKind | null>(null);

  const run = async (kind: CaseActionKind) => {
    if (await runner.run(kind)) setConfirming(null);
  };

  // Task 0029: the case's export jobs; while one is open the case shows "Exporting · …" instead of its review status.
  const caseExport = useCaseExport(packageId, canDesk);
  const exportState = exportStateOf(caseExport.data?.exportState);
  const exporting = isExporting(exportState);
  // Task 0049 step 0: the panel waits for the case's export state before it draws the stage strip and the next step,
  // so an exporting case never shows "Redacting" for a moment and then jumps to "Exporting" under the user.
  // A failed export answer does not hold the panel: it then reads as not exporting, as before.
  const exportKnown = !canDesk || caseExport.data !== undefined || caseExport.error !== undefined;

  const title = pkg ? caseTitle(pkg.businessIdentifiers) : null;
  const reprocessing = pkg ? isReprocessing(pkg.status, life) : false;
  const stage: StageKey | null = pkg ? (exporting ? 'delivered' : reprocessing ? 'redacting' : stageOf(pkg.status)) : null;
  // Task 0132 (D1): a case whose case field check waits for a person says so, with a button to that check in Review.
  const canReview = caps.includes(CAP.review);
  const { data: heldChecks } = useHeldFieldChecks(canReview);
  const fieldCheckHeld = Boolean(pkg && canReview && (pkg.status === 'PENDING_REVIEW' || pkg.status === 'IN_REVIEW') && heldChecks?.includes(packageId));
  const { data: fieldCheck } = useFieldCheck(fieldCheckHeld ? packageId : undefined);
  const fieldCheckLine = fieldCheckHeld ? fieldCheckWaitingHeading(fieldCheck?.fields ?? []) : null;
  const openCheck: CaseAction = { kind: 'review', label: FIELD_CHECK_WORDS.openCheck, primary: true };
  const actions = pkg ? [...caseActions(pkg.status, caps, life, reprocessing, openFindings.length),
    ...(fieldCheckHeld && openFindings.length === 0 ? [openCheck] : [])]
    .filter(action => manualActionShown(action.kind, manualEligibility.data)) : [];
  // Task 0048: which processing step the case is at (Text, Find, Review, Redact, Exporting), in words.
  const step = pkg ? processingStepOf(pkg.status, pkg.documents.map(d => d.status), exporting,
    caps.includes(CAP.review) ? openFindings.length : undefined) : null;

  return (
    <aside className="cf-drawer" aria-label="Case panel">
      <div className="cf-drawer-head">
        <div className="cf-drawer-title">
          <span className="cf-eyebrow">Case</span>
          <h2 className="cf-mono">{title?.primary ?? '…'}</h2>
          {title?.secondary && <p>{title.secondary}</p>}
        </div>
        <button type="button" className="cf-btn" data-variant="ghost" data-size="icon" onClick={onClose} aria-label="Close case">
          <X size={18} />
        </button>
      </div>

      {error && <Notice tone="danger">This case could not be loaded. It may have been removed or you may no longer have access.</Notice>}
      {(!pkg || !exportKnown) && !error && <div className="cf-center"><Spinner label="Opening case" /></div>}

      {pkg && stage && exportKnown && (
        <div className="cf-drawer-body">
          {stage !== 'unknown' && <Timeline stage={stage} status={pkg.status} exporting={exporting} />}
          {step && (
            <p className="cf-muted cf-small" data-testid="case-processing-step" data-step={step.key} title={PROCESSING_STEP_LINE.hint}>
              {PROCESSING_STEP_LINE.label} <StageChip stage={step.chipStage} label={step.label} />
            </p>
          )}

          {exporting && caseExport.data ? (
            <ExportStep state={exportState} jobs={caseExport.data.jobs} timings={caseExport.data.timings ?? null} caps={caps} onChanged={() => Promise.all([caseExport.mutate(), mutate()])} />
          ) : <NextStep
            pkg={pkg}
            life={life}
            technical={technical.data}
            itTold={itToldLine(pkg.status, manualEligibility.data?.itReference)}
            stage={stage}
            status={pkg.status}
            reprocessing={reprocessing}
            caps={caps}
            packageId={packageId}
            openFindings={openFindings.length}
            fieldCheckLine={fieldCheckLine}
            actions={actions}
            busy={runner.busy}
            confirming={confirming}
            onAction={(a) => (CONFIRM_COPY[a.kind] ? setConfirming(a.kind) : run(a.kind))}
            onConfirm={() => confirming && run(confirming)}
            onCancel={() => setConfirming(null)}
          />}
          {!exporting && rejectStep(pkg.status, caps) && (
            <div className="cf-next-action">
              <RejectCase packageId={packageId} caseName={title?.primary ?? 'this case'} step={rejectStep(pkg.status, caps)!}
                onRejected={() => Promise.all([mutate(), mutateLife()])} />
            </div>
          )}
          {runner.error && <Notice tone="danger">{runner.error}</Notice>}
          {pkg.status === 'FAILED' && caps.includes(CAP.review) && manualEligibility.data?.eligible === false && (
            <Notice tone="neutral">Continuing manually is not possible: {manualEligibility.data.reason}</Notice>
          )}
          {pkg.status === 'FAILED' && caps.includes(CAP.review) && manualEligibility.error && (
            <Notice tone="neutral">Whether this case can be continued manually could not be checked. Automatic recovery remains available.</Notice>
          )}

          {pkg.status === 'FAILED' && caps.includes(CAP.technicalView) && <TechnicalDetail data={technical.data} error={technical.error} isLoading={technical.isLoading} />}

          {/* Task 0021: one read-only line. The level limits nothing here and nobody can change it in LexaVault.
              Task 0022 (A1): the case's own level as sent, not the highest level in the case. */}
          <p className="cf-muted cf-small" data-testid="case-sensitivity">
            {caseSensitivityLine(pkg.sensitivityLevel)}
          </p>
          {pkg.signatureRemoved && <p className="cf-muted cf-small" data-testid="case-signature-removed">{SIGNATURE_REMOVED_LINE}</p>}

          {caps.includes(CAP.review)
            ? <CasePriority packageId={packageId} priority={pkg.priority} onChanged={() => mutate()} />
            : <p className="cf-muted cf-small" data-testid="case-priority">{PRIORITY_FIELD.label}: {priorityName(pkg.priority)}</p>}

          {caps.includes(CAP.review) && <CaseInstructions key={packageId} packageId={packageId} />}

          <DocumentsSection pkg={pkg} openFindings={openFindings} />

          <HistorySection packageId={packageId} documents={pkg.documents} mayLink={caps.includes(CAP.review)} />

          {life && life.successfulExportCycles > 0 && life.lastExportedAt && (
            <details className="cf-disclosure">
              <summary>{CASE_SECTIONS.sentTo}</summary>
              <p className="cf-disclosure-lead">
                {capitalize(destinationName(life.lastDestinationType))} · <time dateTime={life.lastExportedAt}>{formatDate(life.lastExportedAt)}</time>
              </p>
            </details>
          )}

          {caps.includes(CAP.approve) && life && life.successfulExportCycles > 0 && <DeliveriesSection packageId={packageId} documents={pkg.documents} />}

          {life && <RetentionSection life={life} />}

          <details className="cf-disclosure">
            <summary>{CASE_SECTIONS.details}</summary>
            <dl className="cf-facts">
              {pkg.businessIdentifiers.map((id) => (
                <div key={id.key}>
                  <dt>{id.label}</dt>
                  <dd className={id.primary ? 'cf-mono' : undefined}>{id.value ? shownValue(definitions, id.key, id.value) : '—'}</dd>
                </div>
              ))}
              <div><dt>Source</dt><dd>{SOURCE_LABEL[pkg.packageType] ?? humanize(pkg.packageType)}</dd></div>
              <div><dt>Opened</dt><dd><time dateTime={pkg.createdAt}>{relativeTime(pkg.createdAt)}</time></dd></div>
              <div><dt>Last activity</dt><dd><time dateTime={pkg.updatedAt}>{relativeTime(pkg.updatedAt)}</time></dd></div>
            </dl>
            <TechnicalDetails>
              <dl className="cf-tech-defs">
                <div><dt>Case ID</dt><dd className="cf-mono">{pkg.packageId}</dd></div>
                <div><dt>Status code</dt><dd className="cf-mono">{pkg.status}</dd></div>
              </dl>
            </TechnicalDetails>
          </details>
        </div>
      )}
    </aside>
  );
}

/**
 * The stage bar. Every label is a full stage name ("Stopped", "Rejected"), never a technical status. Task 0029: the bar
 * ends with an Exporting step; it reads "Exported" once the case is exported (task 0030: one word for finished cases).
 */
function Timeline({ stage, status, exporting }: { stage: StageKey; status: string; exporting: boolean }) {
  const stopped = stage === 'stopped';
  const currentIndex = stopped ? (status === 'REJECTED' ? 0 : 1) : LIFECYCLE.indexOf(stage);
  const delivered = stage === 'delivered' && !exporting;
  return (
    <ol className="cf-timeline" aria-label="Stages">
      {LIFECYCLE.map((key, index) => {
        const state = index < currentIndex ? 'done' : index === currentIndex ? (stopped ? 'stopped' : key === 'delivered' && !exporting ? 'done' : 'current') : 'next';
        const label = index === currentIndex && stopped ? statusInfo(status).label
          : key === 'delivered' && !delivered ? CASE_EXPORT_WORDS.stage : stageLabel(key);
        return (
          <li key={key} data-stage={key} data-state={state} data-exporting={key === 'delivered' && exporting ? 'true' : undefined} aria-current={index === currentIndex ? 'step' : undefined}>
            <span className="cf-timeline-dot" aria-hidden="true">{state === 'done' && <Check size={11} strokeWidth={3} />}</span>
            <span className="cf-timeline-label">{label}</span>
          </li>
        );
      })}
    </ol>
  );
}

function NextStep({ pkg, life, technical, itTold, stage, status, reprocessing, caps, packageId, openFindings, fieldCheckLine, actions, busy, confirming, onAction, onConfirm, onCancel }: {
  pkg: PackageDetail; life: PackageLifecycleSummary | undefined; technical: TechnicalExceptionDetail | undefined;
  /** Task 0151: "IT has been told (reference R-...)" for a stopped case, or null. */
  itTold: string | null;
  stage: StageKey; status: string; reprocessing: boolean; caps: string[]; packageId: string; openFindings: number;
  /** Task 0132 (D1): the waiting case field check in words ("Contract number doesn't match the documents"), or null. */
  fieldCheckLine: string | null;
  actions: CaseAction[]; busy: CaseActionKind | null; confirming: CaseActionKind | null;
  onAction: (a: CaseAction) => void; onConfirm: () => void; onCancel: () => void;
}) {
  const navigate = useNavigate();
  const info = statusInfo(status, reprocessing);
  const actionable = actions.some((a) => a.primary);
  const tone: 'mark' | 'neutral' | 'danger' | 'ok' = stage === 'stopped' ? 'danger' : stage === 'delivered' ? 'ok' : actionable ? 'mark' : 'neutral';
  const settled = stage === 'delivered' || status === 'REJECTED';
  const checkOnly = fieldCheckLine !== null && openFindings === 0;
  const heading = status === 'REJECTED' && isRejectionCode(pkg.rejectionCode) ? `Rejected: ${rejectionName(pkg.rejectionCode!).toLowerCase()}`
    : checkOnly ? fieldCheckLine : headingFor(stage, status, openFindings, actionable, reprocessing, life);
  const waitingOn = !actionable ? waitingCopy(stage, status, caps) : null;
  // With findings open as well, the check comes after them (Review shows the findings first).
  const afterFindings = fieldCheckLine && !checkOnly
    ? ` ${FIELD_CHECK_WORDS.panelAfterFindings} ${/^[A-Z][a-z]/.test(fieldCheckLine) ? fieldCheckLine.charAt(0).toLowerCase() + fieldCheckLine.slice(1) : fieldCheckLine}.` : '';
  const body = checkOnly ? FIELD_CHECK_WORDS.panelBody : bodyFor(status, info.detail, life, technical) + (waitingOn ? ` ${waitingOn}` : '') + afterFindings;
  const confirmCopy = confirming ? CONFIRM_COPY[confirming] : null;
  const title = caseTitle(pkg.businessIdentifiers);
  const primaryField = pkg.businessIdentifiers.find((i) => i.primary) ?? pkg.businessIdentifiers[0];
  const canStartNew = status === 'REJECTED' && caps.includes(CAP.intake) && Boolean(primaryField?.value);

  return (
    <section className="cf-next" data-tone={tone} aria-label="Next step">
      <div className="cf-next-text">
        <span className="cf-eyebrow">{settled ? 'Done' : 'Next step'} · {info.label}{stage === 'stopped' && status === 'FAILED' && <> · <span data-testid="with-it">{CASE_TAGS.withIt}</span></>}</span>
        <p className="cf-next-heading">{heading}</p>
        <p className="cf-next-body">{body}</p>
        {itTold && <p className="cf-next-body" data-testid="it-told">{itTold}</p>}
      </div>

      {stage === 'redacting' && <span className="cf-next-pulse" aria-hidden="true" />}

      {confirmCopy ? (
        <div className="cf-confirm" role="group" aria-label={confirmCopy.title}>
          <p className="cf-confirm-title">{confirmCopy.title}</p>
          <p className="cf-confirm-body">{confirmCopy.body}</p>
          <div className="cf-next-action">
            <button type="button" className="cf-btn" data-variant="mark" onClick={onConfirm} disabled={busy !== null} autoFocus>
              {busy ? <Spinner label="Working" /> : <Check size={16} aria-hidden="true" />} Confirm
            </button>
            <button type="button" className="cf-btn" data-variant="ghost" onClick={onCancel} disabled={busy !== null}>Cancel</button>
          </div>
        </div>
      ) : actions.length > 0 && (
        <div className="cf-next-action">
          {actions.map((a) => a.kind === 'review' ? (
            <Link key={a.kind} to={`/review?case=${packageId}`} className="cf-btn" data-variant="mark" data-wide="">
              {a.label}
            </Link>
          ) : (
            <span key={a.kind} className="cf-next-choice">
              <button type="button" className="cf-btn" data-variant={a.primary ? 'solid' : undefined} onClick={() => onAction(a)} disabled={busy !== null}>
                {a.label}
              </button>
              {a.kind === 'reprocess' && life && (
                <span className="cf-next-hint">Runs redaction again on the kept original. {runsLeft(life.successfulExportCycles, life.maximumExportCycles)}.</span>
              )}
            </span>
          ))}
        </div>
      )}

      {!confirmCopy && canStartNew && primaryField && (
        <div className="cf-next-action">
          <span className="cf-next-choice">
            <button type="button" className="cf-btn" onClick={() => navigate(`/intake?id=${encodeURIComponent(primaryField.value)}`)}>
              Start a new case for {title.primary}
            </button>
            <span className="cf-next-hint">Opens New case with the {fieldNameInSentence(primaryField.label)} filled in.</span>
          </span>
        </div>
      )}
    </section>
  );
}

/**
 * Task 0029: the next step while the case is exporting. Waiting for you: who refused it, why ("Title · code"), when, and
 * one "Resend this case" (EXPORT_RESEND only); the destination's own answer stays under Technical details.
 */
function ExportStep({ state, jobs, timings, caps, onChanged }: {
  state: ExportState; jobs: ExportJobView[]; timings: ExportTimings | null; caps: string[]; onChanged: () => Promise<unknown>;
}) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const job = jobForState(jobs, state);
  const destination = job?.destinationName;
  const waiting = state === 'WAITING_FOR_YOU';
  const tone = waiting ? 'mark' : state === 'NEEDS_IT' ? 'danger' : 'neutral';
  const canResend = waiting && caps.includes(CAP.exportResend);

  async function resend() {
    const ids = jobs.filter((j) => j.status === 'WAITING_FOR_YOU').map((j) => j.jobId);
    if (!ids.length) return;
    setBusy(true);
    setProblem(null);
    try {
      const results = await apiClient.resendExportJobs(ids);
      const again = results.find((r) => r.status === 'NEEDS_IT');
      const refused = results.find((r) => !r.saved);
      if (again) setProblem(`${CASE_EXPORT_WORDS.refusedAgain} · ${again.lvCode ?? 'LV-DLV-015'}`);
      else if (refused) setProblem(errorMessage({ code: refused.lvCode, message: 'This case is no longer waiting to be sent again' }));
      else toast(CASE_EXPORT_WORDS.resent);
      await onChanged();
    } catch (e) {
      setProblem(errorMessage(e, 'The case could not be sent again.'));
    } finally {
      setBusy(false);
    }
  }

  let heading: string;
  let body: ReactNode;
  if (waiting) {
    heading = refusedHeading(destination);
    body = <>{refusedWhen(job?.since)} {CASE_EXPORT_WORDS.afterRefusal}</>;
  } else if (state === 'DESTINATION_PAUSED') {
    heading = pausedHeading(destination);
    body = pausedBody(timings);
  } else if (state === 'NEEDS_IT') {
    heading = CASE_EXPORT_WORDS.itHeading;
    body = CASE_EXPORT_WORDS.itBody;
  } else {
    heading = CASE_EXPORT_WORDS.readyHeading;
    body = CASE_EXPORT_WORDS.readyBody;
  }

  return (
    <>
      <section className="cf-next cf-export-step" data-tone={tone} aria-label="Next step">
        <div className="cf-next-text">
          <span className="cf-eyebrow">{waiting ? CASE_EXPORT_WORDS.waitingEyebrow : exportStatusLabel(state)}</span>
          <p className="cf-next-heading">{heading}</p>
          {(waiting || state === 'NEEDS_IT') && job?.lvCode && <p className="cf-next-reason" data-testid="export-reason"><CodeLabel code={job.lvCode} /></p>}
          <p className="cf-next-body">{body}</p>
        </div>
        {state === 'READY' && <span className="cf-next-pulse" aria-hidden="true" />}
        {canResend && (
          <div className="cf-next-action">
            <button type="button" className="cf-btn" data-variant="solid" onClick={resend} disabled={busy}>
              {busy && <Spinner label="Sending" />}{CASE_EXPORT_WORDS.resendThis}
            </button>
          </div>
        )}
      </section>
      {problem && <Notice tone="danger">{problem}</Notice>}
      {job && (
        <TechnicalDetails>
          <dl className="cf-tech-defs" data-testid="export-technical">
            {internalReasonOf(job.detail) && <div><dt>Reason</dt><dd className="cf-mono">{internalReasonOf(job.detail)}</dd></div>}
            {destinationCodeOf(job.detail) && <div data-testid="export-destination-code"><dt>{DESTINATION_CODE_LABEL}</dt><dd className="cf-mono">{destinationCodeOf(job.detail)}</dd></div>}
            <div><dt>Attempts</dt><dd>{job.attempts}</dd></div>
            <div><dt>Export job</dt><dd className="cf-mono">{job.jobId}</dd></div>
          </dl>
        </TechnicalDetails>
      )}
    </>
  );
}

/** The plain body for the stopped, rejected and delivered states (UI spec finding 19); other states keep their detail. */
function bodyFor(status: string, detail: string, life: PackageLifecycleSummary | undefined, technical: TechnicalExceptionDetail | undefined): string {
  const deleted = filesDeletedLine(life);
  if (status === 'FAILED') {
    const reason = sentence(technical?.explanation?.trim() || 'Automatic processing could not finish this case.');
    // Task 0115: the case record says it was not delivered, why, and that nothing can be processed or sent again here.
    if (deleted) return `${deleted.status}. ${deleted.reason} Processing again and resending need its files, so they are not offered.`;
    if (life?.originalPurgedAt || life?.purgedAt) return `${reason} The original has been deleted, so the case cannot be finished here.`;
    const keptUntil = technical?.originalRetainedUntil ?? life?.technicalHoldUntil ?? life?.originalDeleteAt;
    return keptUntil
      ? `${reason} The original is kept until ${formatDay(keptUntil)}, so the case can still be finished.`
      : `${reason} The original is kept, so the case can still be finished.`;
  }
  if (status === 'REJECTED') {
    // Task 0071: a person rejected it; the reason is in the heading.
    return 'A person rejected this case. Nothing is exported, and its files are deleted when their keeping time ends.';
  }
  if (['COMPLETED', 'EXPORTED', 'DELIVERED'].includes(status) && life?.lastExportedAt) {
    const kept: string[] = [];
    if (life.redactedPurgedAt) kept.push('the redacted copy was deleted on schedule');
    else if (life.redactedDeleteAt) kept.push(`redacted copy kept here until ${formatDay(life.redactedDeleteAt)}`);
    if (life.originalPurgedAt || life.purgedAt) kept.push('the original was deleted on schedule');
    return kept.length ? `${formatDate(life.lastExportedAt)}. ${capitalize(kept.join('; '))}.` : `${formatDate(life.lastExportedAt)}.`;
  }
  return detail;
}

function headingFor(stage: StageKey, status: string, openFindings: number, actionable: boolean, reprocessing: boolean, life?: PackageLifecycleSummary): string {
  if (reprocessing) return 'Processing the kept original again';
  switch (stage) {
    case 'intake': return 'Waiting for documents';
    case 'redacting': return 'LexaVault is redacting';
    case 'review':
      if (openFindings > 0) return `${openFindings} ${openFindings === 1 ? 'finding needs' : 'findings need'} a decision`;
      return 'No open findings';
    case 'approval': return actionable ? 'Ready for your sign-off' : 'Waiting for sign-off';
    case 'delivered': return life?.lastExportedAt ? `${STAGE_NAMES.delivered} to ${destinationName(life.lastDestinationType)}` : STAGE_NAMES.delivered;
    case 'stopped': return status === 'REJECTED' ? 'Case rejected' : status === 'CANCELLED' ? 'Case cancelled' : 'Processing stopped';
    default: return 'Status not recognised';
  }
}

function waitingCopy(stage: StageKey, status: string, caps: string[]): string | null {
  if (stage === 'review' && !caps.includes(CAP.review)) return 'A reviewer will pick this up.';
  if (stage === 'approval' && !caps.includes(CAP.approve)) return 'A supervisor needs to approve delivery.';
  if (status === 'FAILED' && !caps.includes(CAP.technicalRetry) && !caps.includes(CAP.review)) return 'Technical support has been notified.';
  return null;
}

function TechnicalDetail({ data, error, isLoading }: { data?: TechnicalExceptionDetail; error?: unknown; isLoading: boolean }) {
  return (
    <details className="cf-disclosure">
      <summary>{CASE_SECTIONS.whatWentWrong}</summary>
      {isLoading && <Spinner label="Loading details" />}
      {Boolean(error) && <p className="cf-muted">The details are not available right now.</p>}
      {data && (
        <>
          {/* Task 0025: the problem as "title · LV code"; the internal reason stays under Technical details. */}
          <p className="cf-disclosure-lead" data-testid="case-problem"><strong>{technicalProblemText(data)}</strong></p>
          <p className="cf-disclosure-lead">{data.explanation}</p>
          <dl className="cf-facts">
            <div><dt>Can be retried</dt><dd>{data.retryable ? 'Yes' : 'No'}</dd></div>
            <div><dt>Stopped</dt><dd><time dateTime={data.failedAt}>{relativeTime(data.failedAt)}</time></dd></div>
            {data.originalRetainedUntil && <div><dt>Original kept until</dt><dd><time dateTime={data.originalRetainedUntil}>{formatDate(data.originalRetainedUntil)}</time></dd></div>}
          </dl>
          <TechnicalDetails>
            <dl className="cf-tech-defs">
              <div><dt>Step</dt><dd className="cf-mono">{data.failedStage}</dd></div>
              <div><dt>Category</dt><dd className="cf-mono">{data.failureCategory}</dd></div>
              {technicalReasonCode(data) && <div><dt>Reason</dt><dd className="cf-mono">{technicalReasonCode(data)}</dd></div>}
              {data.correlationId && <div><dt>Reference</dt><dd className="cf-mono">{data.correlationId}</dd></div>}
            </dl>
          </TechnicalDetails>
        </>
      )}
    </details>
  );
}

function DocumentsSection({ pkg, openFindings }: { pkg: PackageDetail; openFindings: FocusedReviewItem[] }) {
  return (
    <details className="cf-disclosure" open={openFindings.length > 0 || pkg.documents.length <= 3}>
      <summary>Documents <span className="cf-count">{pkg.documents.length}</span></summary>
      {pkg.documents.length === 0 ? (
        <p className="cf-muted">No documents yet.</p>
      ) : (
        <ul className="cf-docs">
          {pkg.documents.map((doc) => {
            const findings = openFindings.filter((f) => f.documentId === doc.documentId).length;
            const level = documentSensitivityNote(doc.sensitivityLevel, pkg.sensitivityLevel);
            return (
              <li key={doc.documentId} className="cf-doc">
                <FileText size={16} aria-hidden="true" className="cf-doc-icon" />
                <span className="cf-doc-name">
                  <span>{doc.fileName || 'Untitled document'}</span>
                  <span className="cf-doc-meta">
                    {formatBytes(doc.sizeBytes)}
                    {doc.status === 'FAILED' && <> · Stopped</>}
                    {level && <> · <span data-testid="document-sensitivity">{level}</span></>}
                    {findings > 0 && <> · <mark className="cf-mark-text">{findings} to review</mark></>}
                  </span>
                </span>
              </li>
            );
          })}
        </ul>
      )}
      <p className="cf-muted cf-small">Documents are processed and delivered through configured integrations; files cannot be downloaded here.</p>
    </details>
  );
}

function DeliveriesSection({ packageId, documents }: { packageId: string; documents: PackageDetail['documents'] }) {
  const { data, error, mutate } = useDerivedDeliveries(packageId, true);
  const toast = useToast();
  // Task 0117 (a): one delivery sent by hand; "Send again" asks first, in place.
  const [asking, setAsking] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [failed, setFailed] = useState<{ id: string; message: string } | null>(null);
  if (error || !data || data.length === 0) return null;
  const attention = data.filter((d) => d.status === 'ATTENTION_REQUIRED').length;
  const send = async (id: string, name: string) => {
    setBusy(id); setFailed(null);
    try {
      await apiClient.sendDerivedDelivery(packageId, id);
      toast(`${name}: sent.`);
      setAsking(null);
      await mutate();
    } catch (e) {
      setFailed({ id, message: errorMessage(e, 'Could not send it.') });
    } finally { setBusy(null); }
  };
  return (
    <details className="cf-disclosure" open={attention > 0}>
      <summary>Deliveries <span className="cf-count">{data.length}</span>{attention > 0 && <span className="cf-count" data-tone="danger">{attention} need attention</span>}</summary>
      <ul className="cf-docs">
        {data.map((d) => {
          const name = deliveryLabel(d, documents.find((doc) => doc.documentId === d.sourceDocumentId)?.documentType);
          const action = deliverySendAction(d.status);
          return (
            <li key={d.derivedDeliveryId} className="cf-doc">
              <span className="cf-doc-name">
                {/* Task 0023 B4: never the file name; the document type or a short document id instead. */}
                <span>{name}</span>
                <span className="cf-doc-meta">
                  {humanize(d.status)} · run {d.exportCycle}
                  {d.deliveredAt && <> · <time dateTime={d.deliveredAt}>{relativeTime(d.deliveredAt)}</time></>}
                  {d.failureCategory && <> · <LvText>{lvLabel(lvCodeFor(d.failureCategory, d.lvCode))}</LvText></>}
                </span>
              </span>
              {action && asking !== d.derivedDeliveryId && (
                <button type="button" className="cf-btn" data-size="sm" disabled={busy !== null}
                  aria-label={`${action === 'again' ? 'Send again' : 'Send now'}: ${name}`}
                  onClick={() => (action === 'again' ? setAsking(d.derivedDeliveryId) : void send(d.derivedDeliveryId, name))}>
                  {busy === d.derivedDeliveryId ? <Spinner label="Sending" /> : null}{action === 'again' ? 'Send again' : 'Send now'}
                </button>
              )}
              {asking === d.derivedDeliveryId && (
                <div className="cf-confirm" role="group" aria-label="Send it again?">
                  <p className="cf-confirm-title">Send it again?</p>
                  <p className="cf-confirm-body">{name} was delivered. The destination receives it a second time.</p>
                  <div className="cf-next-action">
                    <button type="button" className="cf-btn" data-variant="mark" autoFocus disabled={busy !== null} onClick={() => void send(d.derivedDeliveryId, name)}>
                      {busy === d.derivedDeliveryId ? <Spinner label="Sending" /> : <Check size={16} aria-hidden="true" />} Send again
                    </button>
                    <button type="button" className="cf-btn" data-variant="ghost" disabled={busy !== null} onClick={() => setAsking(null)}>Cancel</button>
                  </div>
                </div>
              )}
              {failed?.id === d.derivedDeliveryId && <Notice tone="danger">{failed.message}</Notice>}
            </li>
          );
        })}
      </ul>
    </details>
  );
}

/** Task 0104: one case per contract. From its second batch on, the case shows every batch and what each file was. */
function HistorySection({ packageId, documents, mayLink }: {
  packageId: string; documents: PackageDetail['documents']; mayLink: boolean;
}) {
  const { data, mutate } = useCaseBatches(packageId);
  const toast = useToast();
  const [link, setLink] = useState<{ documentId: string; follows: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  if (!showsHistory(data)) return null;
  const batches = data as CaseBatch[];
  const nameOf = (id: string) => documents.find((d) => d.documentId === id)?.fileName ?? 'a document of this case';
  const confirm = async () => {
    if (!link || busy) return;
    setBusy(true);
    setFailure(null);
    try {
      await apiClient.linkAsVersion(packageId, link.documentId);
      setLink(null);
      toast(LINK_VERSION_WORDS.done, 'mark');
      void mutate();
    } catch (err) {
      setFailure(errorMessage(err, LINK_VERSION_WORDS.failed));
    } finally {
      setBusy(false);
    }
  };
  return (
    <details className="cf-disclosure" data-testid="case-history">
      <summary>
        History <span className="cf-count">{batches.length} batches</span>
        {hasNewVersion(batches) && <> <span className="cf-count" data-tone="mark" data-testid="new-version-badge">New version</span></>}
      </summary>
      <ul className="cf-docs">
        {batches.map((b) => (
          <li key={b.number} className="cf-doc">
            <span className="cf-doc-name">
              <span>{batchHeading(b)}</span>
              <span className="cf-doc-meta">
                <time dateTime={b.receivedAt}>{relativeTime(b.receivedAt)}</time> · {batchSummary(b)}
              </span>
              {b.earlierFilesDeleted && <span className="cf-doc-meta">{EARLIER_FILES_DELETED}</span>}
              {possibleVersions(b).map((p) => (
                <span key={p.documentId} className="cf-doc-meta" data-testid="possible-version">
                  {LINK_VERSION_WORDS.line(nameOf(p.documentId), nameOf(p.follows))}
                  {mayLink && <> <button type="button" className="cf-btn" data-size="sm" disabled={busy}
                    onClick={() => { setFailure(null); setLink(p); }}>{LINK_VERSION_WORDS.action}</button></>}
                </span>
              ))}
            </span>
          </li>
        ))}
      </ul>
      <ConfirmDialog open={link !== null} title={LINK_VERSION_WORDS.confirmTitle}
        facts={link ? [['Document', nameOf(link.documentId)], ['New version of', nameOf(link.follows)]] : []}
        consequence={LINK_VERSION_WORDS.consequence} confirmLabel={LINK_VERSION_WORDS.action} busy={busy} error={failure}
        onCancel={() => { setLink(null); setFailure(null); }} onConfirm={() => void confirm()} />
    </details>
  );
}

function RetentionSection({ life }: { life: PackageLifecycleSummary }) {
  const zone = useEntityZone();
  const now = Date.now();
  const redactedMs = life.redactedDeleteAt ? new Date(life.redactedDeleteAt).getTime() - now : null;
  const soon = redactedMs !== null && redactedMs > 0 && redactedMs < 24 * 3_600_000 && !life.redactedPurgedAt;
  const deleted = filesDeletedLine(life);
  return (
    <details className="cf-disclosure" open={soon}>
      <summary>
        {/* U019: the summary wraps only between phrases, never inside "in 18 hours". */}
        <span className="cf-phrase">{CASE_SECTIONS.keeping}</span>
        {soon && (
          <> <span className="cf-count" data-tone="mark">
            <span className="cf-phrase">Redacted copy expires</span>{' '}
            <span className="cf-phrase">{relativeFuture(life.redactedDeleteAt as string)}</span>
          </span></>
        )}
      </summary>
      <dl className="cf-facts">
        <div><dt>Runs used</dt><dd>{life.successfulExportCycles} of {life.maximumExportCycles}</dd></div>
        <div><dt>Final approval</dt><dd>{!life.finalApprovalRequired ? 'Not required' : life.finalApprovalGranted ? 'Granted' : 'Required'}</dd></div>
        <RetentionRow label="Redacted copy" deleteAt={life.redactedDeleteAt} purgedAt={life.redactedPurgedAt} />
        <RetentionRow label="Kept original" deleteAt={life.originalDeleteAt} purgedAt={life.originalPurgedAt ?? life.purgedAt} />
        {life.technicalHoldUntil && !life.purgedAt && <div><dt>Files deleted on</dt><dd><time dateTime={life.technicalHoldUntil}>{formatDate(life.technicalHoldUntil, zone)}</time> {closedDeletionNote(life.originalKeepHours)}</dd></div>}
        {deleted && life.purgedAt && (
          <div data-testid="files-deleted"><dt>Files</dt><dd>{deleted.status} on <time dateTime={life.purgedAt}>{formatDate(life.purgedAt, zone)}</time>. {deleted.reason}</dd></div>
        )}
      </dl>
    </details>
  );
}

function RetentionRow({ label, deleteAt, purgedAt }: { label: string; deleteAt?: string | null; purgedAt?: string | null }) {
  const zone = useEntityZone();
  let value: JSX.Element | string = 'No deletion scheduled';
  if (purgedAt) value = <>Deleted <time dateTime={purgedAt}>{relativeTime(purgedAt)}</time></>;
  else if (deleteAt) value = new Date(deleteAt).getTime() <= Date.now()
    ? 'Deletion pending'
    : <>Deleted <time dateTime={deleteAt} title={formatDate(deleteAt, zone)}>{relativeFuture(deleteAt)}</time></>;
  return <div><dt>{label}</dt><dd>{value}</dd></div>;
}

function sentence(text: string): string {
  const trimmed = text.trim();
  return /[.!?]$/.test(trimmed) ? trimmed : `${trimmed}.`;
}

function capitalize(text: string): string {
  return text.charAt(0).toUpperCase() + text.slice(1);
}

function formatDate(value: string, timeZone?: string) {
  return new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short', timeZone });
}

function formatDay(value: string) {
  return new Date(value).toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
}

function relativeFuture(value: string) {
  const ms = new Date(value).getTime() - Date.now();
  const hours = Math.round(ms / 3_600_000);
  if (hours < 1) return 'within the hour';
  if (hours < 48) return `in ${hours} hour${hours === 1 ? '' : 's'}`;
  return `in ${Math.round(hours / 24)} days`;
}

/** Task 0113 (U10): the value's display name where its field gives one, else the value as stored. */
function shownValue(definitions: { key: string; allowedValueNames?: Record<string, string> }[] | undefined, key: string,
                    value: string): string {
  const definition = definitions?.find((d) => d.key === key);
  return definition ? valueName(definition, value) : value;
}
