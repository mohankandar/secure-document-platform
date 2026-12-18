import { useState } from 'react';
import useSWR, { useSWRConfig } from 'swr';
import { apiClient } from '../../api/client';
import type {
  DerivedDelivery,
  DestinationProfile,
  IntegrationConnection,
  IntegrationConnectionRequest,
  IntegrationProviderType,
  IntegrationPurpose,
  PollingConnectionStatus,
  PlatformAdminOverview,
  MainDestinationNow,
  WatchedFolderAdminStatus,
  WatchedFolderSettings,
  EntityWatchedFolderStatus,
  IntakeType,
  SourceIntakeType,
} from '../../types';
import { errorMessage } from '../data';
import SourceBulk from './SourceBulk';
import TriggerFileSettings from './TriggerFileSettings';
import WorkLists from './WorkLists';
import { PRIORITIES, PRIORITY_FIELD, PRIORITY_NAMES, priorityChoice, type PriorityCode, SENSITIVITY_FIELD, SENSITIVITY_LEVELS, SENSITIVITY_NAMES, sensitivityChoice, sensitivityName, type SensitivityLevelCode } from '../words';
import { Notice, Spinner } from '../atoms';
import { useToast } from '../toast';
import { ConfirmDialog, DurationField, Loading, NumberField, SelectField, Sheet, TextField, Toggle, when } from './shared';
import { MINUTE_UNITS } from './adminRules';
import {
  ACK_NAMES, AUTH_NAMES, DEFAULT_MAX_PDF_SIZE_BYTES, INTAKE_TYPES, INTAKE_TYPE_FIELD, intakeTypeOf, RECEIVE_METHODS, SEND_METHODS, SOURCE_FILES_HINT, SOURCE_MAX_FILES, SOURCE_MAX_PAGES, SOURCE_PAGES_HINT, VIEWS,
  advancedSummary, attentionLine, attentionTitle, authName, capToCaseLimits,
  connectionStatus, connectionTag, draftTestResult, entityFolderStatus, failureReason, folderCheckResult, hostList, isPolling, mainDestinationNow, mayRetire, methodOf, RETIRE_CONSEQUENCE, slashParts, watchedFolderStatus,
  checksDraft, checksPayload, PRESENCE_ID,
  type ChecksDraft, type Method, type StatusLine, type View,
} from './integrationRules';
import RoutingRules from './RoutingRules';
import DestinationFields from './DestinationFields';
import { emptyDestination, signInsOf, toDestination, toSourceToken } from './destinationRules';
import SourceTokenFields from './SourceTokenFields';
import { useUnsavedWork } from '../unsavedWork';
import { HelpTip } from './HelpTip';
import type { HelpKey } from './helpTexts';
import { LvText } from '../help/LvCodeLink';
import ClientCertificatesPanel from './ClientCertificatesPanel';
import SenderCertificatesPanel from './SenderCertificatesPanel';
import { mayAlsoPresent, presentsClientCertificate, receivesFromSenders } from './clientCertificateRules';

type Draft = IntegrationConnectionRequest & { connectionId?: string; secretConfigured?: boolean; allowedHostsText?: string; checks?: ChecksDraft };

const MB = 1048576;

const baseDraft = (): Draft => ({
  name: '', description: '', purpose: 'INGESTION_SOURCE', direction: 'INBOUND', providerType: 'PUSH_API', authenticationType: 'NONE',
  clientPrincipal: '', endpoint: '', fileShareRoot: '', secretReference: '', timeoutSeconds: 60, retryMaxAttempts: 2,
  incompleteWindowHours: 24, maxDocumentsPerIntake: SOURCE_MAX_FILES, maxPdfSizeBytes: DEFAULT_MAX_PDF_SIZE_BYTES, maxPdfPages: SOURCE_MAX_PAGES,
  pollingScheduleType: undefined, pollingIntervalMinutes: undefined, pollingLocalTime: undefined, pollingTimeZone: undefined, pollingBatchLimit: undefined,
  acknowledgementMode: 'NONE', enabled: true,
});

const NO_POLLING = { pollingScheduleType: undefined, pollingIntervalMinutes: undefined, pollingLocalTime: undefined, pollingTimeZone: undefined, pollingBatchLimit: undefined };

/**
 * A method sets purpose, provider, direction and acknowledgement together, with the same rules the earlier editor
 * applied per purpose and provider (applyPurpose / applyProvider). Fields the method does not use are cleared.
 */
function applyMethod(cur: Draft, method: Method): Draft {
  const keep = { connectionId: cur.connectionId, secretConfigured: cur.secretConfigured, name: cur.name, description: cur.description, enabled: cur.enabled,
    timeoutSeconds: cur.timeoutSeconds, retryMaxAttempts: cur.retryMaxAttempts, authenticationType: cur.authenticationType, secretReference: cur.secretReference, clientCertificateAlso: cur.clientCertificateAlso };
  const base = { ...baseDraft(), ...keep };
  const receive = (providerType: IntegrationProviderType, extra: Partial<Draft> = {}): Draft => ({
    ...base, purpose: 'INGESTION_SOURCE', direction: 'INBOUND', providerType, acknowledgementMode: 'NONE', clientPrincipal: cur.clientPrincipal,
    incompleteWindowHours: cur.incompleteWindowHours, maxDocumentsPerIntake: cur.maxDocumentsPerIntake, maxPdfSizeBytes: cur.maxPdfSizeBytes, maxPdfPages: cur.maxPdfPages,
    ...NO_POLLING, ...extra,
  });
  switch (method) {
    case 'PUSH': return receive('PUSH_API');
    case 'FOLDER': return receive('WATCHED_FOLDER', { clientPrincipal: '' });
    case 'SCANNER': return receive('SCANNER', { maxDocumentsPerIntake: 1, maxPdfSizeBytes: 2147483648, maxPdfPages: SOURCE_MAX_PAGES });
    case 'POLL': return receive('HTTP_API', {
      direction: 'OUTBOUND', clientPrincipal: '', endpoint: cur.endpoint, acknowledgementMode: 'SOURCE_PICKUP_ACK',
      pollingScheduleType: cur.pollingScheduleType || 'INTERVAL', pollingIntervalMinutes: cur.pollingIntervalMinutes || 60,
      pollingLocalTime: cur.pollingLocalTime, pollingTimeZone: cur.pollingTimeZone, pollingBatchLimit: cur.pollingBatchLimit || 100,
      destination: cur.destination ?? emptyDestination(), // task 0309: its OAuth 2.0 token settings
    });
    case 'DOCUMENT_STORE': return { ...base, destination: cur.destination ?? emptyDestination(), purpose: 'DOCUMENT_STORE_DELIVERY', direction: 'OUTBOUND', providerType: 'HTTP_API', endpoint: cur.endpoint, acknowledgementMode: 'SUBMISSION_ACK' };
    // R27-C2: the entity's own folder as its main destination (written by LexaVault's own account; no sign-in).
    case 'MAIN_FOLDER': return { ...base, purpose: 'DOCUMENT_STORE_DELIVERY', direction: 'OUTBOUND', providerType: 'FILE_SHARE', authenticationType: 'NONE', fileShareRoot: cur.fileShareRoot, acknowledgementMode: 'DURABLE_FILE_WRITE' };
    case 'BARCODE_WEB': return { ...base, checks: cur.checks ?? checksDraft(null), purpose: 'DERIVED_DOCUMENT_DELIVERY', direction: 'OUTBOUND', providerType: 'HTTP_API', endpoint: cur.endpoint, acknowledgementMode: 'DESTINATION_RECEIPT' };
    case 'BARCODE_SHARE': return { ...base, purpose: 'DERIVED_DOCUMENT_DELIVERY', direction: 'OUTBOUND', providerType: 'FILE_SHARE', authenticationType: 'NONE', fileShareRoot: cur.fileShareRoot, acknowledgementMode: 'DURABLE_FILE_WRITE' };
  }
}

function toDraft(c: IntegrationConnection): Draft {
  return capToCaseLimits({
    connectionId: c.connectionId, name: c.name, description: c.description || '', purpose: c.purpose, direction: c.direction,
    providerType: c.providerType, authenticationType: c.authenticationType, clientPrincipal: c.clientPrincipal || '', endpoint: c.endpoint || '',
    allowedHostsText: (c.allowedHosts ?? []).join(', '),
    fileShareRoot: c.fileShareRoot || '', timeoutSeconds: c.timeoutSeconds, retryMaxAttempts: c.retryMaxAttempts,
    incompleteWindowHours: c.incompleteWindowHours, maxDocumentsPerIntake: c.maxDocumentsPerIntake, maxPdfSizeBytes: c.maxPdfSizeBytes,
    maxPdfPages: c.maxPdfPages, pollingScheduleType: c.pollingScheduleType || undefined, pollingIntervalMinutes: c.pollingIntervalMinutes || undefined,
    pollingLocalTime: c.pollingLocalTime || undefined, pollingTimeZone: c.pollingTimeZone || undefined, pollingBatchLimit: c.pollingBatchLimit || undefined,
    acknowledgementMode: c.acknowledgementMode, enabled: c.enabled,
    destination: (c.purpose === 'DOCUMENT_STORE_DELIVERY' && c.providerType === 'HTTP_API') || (c.purpose === 'INGESTION_SOURCE' && c.providerType === 'HTTP_API')
      ? { ...emptyDestination(), ...c.destination } : undefined, secretReference: '', secretConfigured: c.secretConfigured,
    clientCertificateAlso: !!c.clientCertificateAlso,
    checks: c.purpose === 'DERIVED_DOCUMENT_DELIVERY' && c.providerType === 'HTTP_API' ? checksDraft(c.derivedChecks) : undefined,
  });
}

function toPayload(d: Draft, profile?: DestinationProfile): IntegrationConnectionRequest {
  const polling = isPolling(d);
  const scanner = d.providerType === 'SCANNER';
  return {
    name: d.name.trim(),
    description: d.description || undefined,
    purpose: d.purpose,
    direction: d.direction,
    providerType: d.providerType,
    authenticationType: d.authenticationType,
    clientPrincipal: d.providerType === 'PUSH_API' || scanner ? d.clientPrincipal || undefined : undefined,
    endpoint: d.providerType === 'HTTP_API' ? d.endpoint || undefined : undefined,
    allowedHosts: d.providerType === 'HTTP_API' ? hostList(d.allowedHostsText) : undefined,
    fileShareRoot: d.providerType === 'FILE_SHARE' || d.providerType === 'WATCHED_FOLDER' ? d.fileShareRoot || undefined : undefined, // 0274: an entity's own folder
    secretReference: d.secretReference || undefined,
    timeoutSeconds: d.timeoutSeconds,
    retryMaxAttempts: d.retryMaxAttempts,
    incompleteWindowHours: d.incompleteWindowHours,
    maxDocumentsPerIntake: scanner ? 1 : d.maxDocumentsPerIntake,
    maxPdfSizeBytes: d.maxPdfSizeBytes,
    maxPdfPages: d.maxPdfPages,
    pollingScheduleType: polling ? d.pollingScheduleType : undefined,
    pollingIntervalMinutes: polling && d.pollingScheduleType === 'INTERVAL' ? d.pollingIntervalMinutes : undefined,
    pollingLocalTime: polling && d.pollingScheduleType === 'DAILY' ? d.pollingLocalTime : undefined,
    pollingTimeZone: polling && d.pollingScheduleType === 'DAILY' ? d.pollingTimeZone : undefined,
    pollingBatchLimit: polling ? d.pollingBatchLimit : undefined,
    acknowledgementMode: scanner ? 'NONE' : d.acknowledgementMode,
    enabled: d.connectionId ? undefined : Boolean(d.enabled),
    clientCertificateAlso: mayAlsoPresent(d) && Boolean(d.clientCertificateAlso), // task 0309
    // Without a profile nothing is sent: a stored one stays, and a new connection is saved switched off.
    destination: d.purpose === 'DOCUMENT_STORE_DELIVERY' && d.providerType === 'HTTP_API' && d.destination?.profileFile ? toDestination(d.destination, d.authenticationType, profile)
      // Task 0309: a polling source signing in with OAuth 2.0 keeps only its token settings.
      : polling && d.authenticationType === 'OAUTH2_CLIENT_CREDENTIALS' && d.destination ? toSourceToken(d.destination) : undefined,
    // Task 0310: a routed-document destination over HTTP sends its checks (a problem is shown before saving).
    derivedChecks: routedWeb(d) && d.checks ? checksOrNone(d.checks) : undefined,
  };
}

const routedWeb = (d: Pick<Draft, 'purpose' | 'providerType'>) => d.purpose === 'DERIVED_DOCUMENT_DELIVERY' && d.providerType === 'HTTP_API';

function checksOrNone(c: ChecksDraft) {
  const r = checksPayload(c);
  return 'checks' in r ? r.checks : undefined;
}

/** Which saved connections LexaVault can test: the ones it connects to itself. */
const testKind = (c: Pick<IntegrationConnection, 'purpose' | 'providerType'>): 'document-store' | 'derived' | 'polling' | null =>
  c.purpose === 'DOCUMENT_STORE_DELIVERY' ? 'document-store' // R27-C2: a folder too (a test file is written and deleted)
    : c.purpose === 'DERIVED_DOCUMENT_DELIVERY' ? 'derived'
      : isPolling(c) ? 'polling' : null;

const purposeOf = (v: View): IntegrationPurpose => (v === 'ALL' ? 'INGESTION_SOURCE' : v);

export default function IntegrationsArea() {
  const { mutate: globalMutate } = useSWRConfig();
  const conns = useSWR<IntegrationConnection[]>('integrations', () => apiClient.listIntegrationConnections(), { revalidateOnFocus: false });
  const [view, setView] = useState<View>('INGESTION_SOURCE');
  const showsReceiving = view === 'INGESTION_SOURCE' || view === 'ALL';
  const overview = useSWR<PlatformAdminOverview>('platform-overview', () => apiClient.getPlatformAdminOverview(), { revalidateOnFocus: false });
  const mainNow = useSWR<MainDestinationNow>(view === 'DOCUMENT_STORE_DELIVERY' ? 'main-destination' : null, () => apiClient.getMainDestination(), { revalidateOnFocus: false });
  const attention = useSWR<DerivedDelivery[]>('derived-attention', () => apiClient.listDerivedDeliveryAttention().catch(() => []), { revalidateOnFocus: false });
  const [draft, setDraft] = useState<Draft | null>(null);
  useUnsavedWork(draft !== null);
  const [toggling, setToggling] = useState<IntegrationConnection | null>(null);
  const [retiring, setRetiring] = useState<IntegrationConnection | null>(null);

  if (!conns.data) return <Loading error={conns.error} retry={() => conns.mutate()} label="Integrations" />;
  const all = [...conns.data].sort((a, b) => a.name.localeCompare(b.name));

  // The watched folder appears once (finding 16): on its connection when there is exactly one, else as its own row.
  const folder = overview.data?.watchedFolder;
  const folderConnections = all.filter((c) => c.providerType === 'WATCHED_FOLDER' && !c.fileShareRoot); // 0274: one with its own folder is not the installed one
  const folderOn = folderConnections.length === 1 ? folderConnections[0].connectionId : null;
  const folderRow = !!folder?.rootPath && folderOn === null;

  const inView = (v: View) => (v === 'ALL' ? all : all.filter((c) => c.purpose === v));
  const count = (v: View) => inView(v).length + (folderRow && (v === 'INGESTION_SOURCE' || v === 'ALL') ? 1 : 0);
  const visible = inView(view);
  const viewCfg = VIEWS.find((v) => v.id === view)!;
  const failed = (attention.data ?? []).filter((d) => d.status === 'ATTENTION_REQUIRED' || d.status === 'RETRY_PENDING' || d.status === 'UNCONFIRMED'); // 0310: a maybe waits for IT

  const refresh = async () => {
    await Promise.all([conns.mutate(), attention.mutate(), overview.mutate(), globalMutate('main-destination'), globalMutate('routing-destinations'), globalMutate('routing-rules'), globalMutate((k) => Array.isArray(k) && k[0] === 'polling')]);
  };

  const empty = visible.length === 0 && !(folderRow && showsReceiving);

  return (
    <div className="cf-ad-stack">
      <div className="cf-ad-toolbar">
        <div className="cf-segment" role="group" aria-label="Connection groups">
          {VIEWS.map((v) => (
            <button key={v.id} type="button" aria-pressed={view === v.id} onClick={() => setView(v.id)}>
              {v.label} <span>{count(v.id)}</span>
            </button>
          ))}
        </div>
        <span className="cf-ad-spacer" />
        <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" onClick={() => void refresh()}>Refresh</button>
        <button type="button" className="cf-btn" data-size="sm" data-variant="solid" onClick={() => setDraft({ ...baseDraft(), purpose: purposeOf(view) })}>Add a connection</button>
      </div>

      <section className="cf-ad-card" aria-label={viewCfg.title}>
        <header className="cf-ad-card-head"><div><div className="cf-ad-title"><h2>{viewCfg.title}</h2><HelpTip topic={VIEW_HELP[view]} /></div><p>{viewCfg.note}</p></div></header>
        {view === 'DOCUMENT_STORE_DELIVERY' && mainNow.data?.kind && <div className="cf-ad-card-body"><p className="cf-ad-hint" role="status">{mainDestinationNow(mainNow.data.kind)}</p></div>}
        {empty ? (
          <div className="cf-ad-card-body"><p className="cf-ad-hint">{viewCfg.empty}</p></div>
        ) : (
          <ul className="cf-ad-conns">
            {visible.map((c) => (
              <Connection key={c.connectionId} c={c} showGroup={view === 'ALL'} folder={c.connectionId === folderOn ? folder : undefined}
                onChanged={refresh} onEdit={() => setDraft(toDraft(c))} onToggle={() => setToggling(c)} onRetire={() => setRetiring(c)} />
            ))}
            {folderRow && showsReceiving && folder && <FolderRow folder={folder} onChanged={refresh} />}
          </ul>
        )}
        {view === 'DERIVED_DOCUMENT_DELIVERY' && <BarcodeExtras failed={failed} onChanged={refresh} />}
      </section>

      {view === 'ALL' && (
        <section className="cf-ad-card" aria-label="Sending by barcode: rules">
          <header className="cf-ad-card-head"><div><h2>Sending by barcode: rules</h2><p>Which pages go where.</p></div></header>
          <BarcodeExtras failed={failed} onChanged={refresh} />
        </section>
      )}

      <ConnectionEditor draft={draft} onChange={setDraft} onClose={() => setDraft(null)}
        original={draft?.connectionId ? conns.data.find((c) => c.connectionId === draft.connectionId) : undefined}
        onSaved={async (saved) => { if (view !== 'ALL') setView(saved.purpose); await refresh(); }} />

      <ToggleConfirm conn={toggling} onClose={() => setToggling(null)} onDone={refresh} />
      <RetireConfirm conn={retiring} onClose={() => setRetiring(null)} onDone={refresh} />
    </div>
  );
}

/** U026: the "?" note for each view's card (helpTexts.ts). */
const VIEW_HELP: Record<View, HelpKey> = { INGESTION_SOURCE: 'receiving', DOCUMENT_STORE_DELIVERY: 'sendingToDocumentStore', DERIVED_DOCUMENT_DELIVERY: 'sendingByBarcode', ALL: 'allConnections' };

/* ---------- One connection ---------- */

function StatusText({ s }: { s: StatusLine }) {
  return (
    <div className="cf-ad-conn-status">
      <span data-tone={s.tone}>{s.word}</span>{s.rest.map((r) => <span key={r}> · <LvText>{r}</LvText></span>)}
    </div>
  );
}

function Connection({ c, showGroup, folder, onChanged, onEdit, onToggle, onRetire }: {
  c: IntegrationConnection; showGroup: boolean; folder?: WatchedFolderAdminStatus; onChanged: () => Promise<unknown>; onEdit: () => void; onToggle: () => void; onRetire: () => void;
}) {
  const toast = useToast();
  const [busy, setBusy] = useState<null | 'collect' | 'check'>(null);
  const polls = isPolling(c);
  const pollStatus = useSWR<PollingConnectionStatus | null>(polls ? ['polling', c.connectionId] : null,
    () => apiClient.getPollingConnectionStatus(c.connectionId).catch(() => null), { revalidateOnFocus: false });
  // Task 0274: a folder connection with its own folder is this entity's own watched folder.
  const own = c.providerType === 'WATCHED_FOLDER' && !!c.fileShareRoot;
  const ownStatus = useSWR<EntityWatchedFolderStatus[] | null>(own ? 'entity-watched-folders' : null,
    () => apiClient.listEntityWatchedFolders().catch(() => null), { revalidateOnFocus: false });
  const mine = ownStatus.data?.find((s) => s.connectionId === c.connectionId);
  const now = Date.now();
  const status = folder && c.enabled ? watchedFolderStatus(folder, now) : own && mine ? entityFolderStatus(mine, now) : connectionStatus(c, now);
  const address = c.endpoint || c.fileShareRoot || (folder ? folder.rootPath : null);

  async function collect() {
    setBusy('collect');
    try {
      const r = await apiClient.runPollingNow(c.connectionId);
      const n = r.packagesDiscovered;
      toast(r.status === 'SUCCESS' || r.status === 'PARTIAL' ? `${c.name}: ${n} case${n === 1 ? '' : 's'} found.` : `${c.name}: collecting didn't work (${failureReason(r.failureCategory, r.lvCode)}). See its status line.`, r.status === 'SUCCESS' ? undefined : 'danger');
      await onChanged();
    } catch (e) {
      toast(errorMessage(e, `${c.name} couldn't be collected from.`), 'danger');
    } finally {
      setBusy(null);
    }
  }

  async function check() {
    setBusy('check');
    try {
      const r = own ? await apiClient.scanEntityWatchedFolder(c.connectionId) : await apiClient.scanPlatformWatchedFolder();
      const result = folderCheckResult(r);
      toast(result.text, result.tone);
      await Promise.all([onChanged(), own ? ownStatus.mutate() : Promise.resolve()]);
    } catch (e) {
      toast(errorMessage(e, "The folder couldn't be checked."), 'danger');
    } finally {
      setBusy(null);
    }
  }

  return (
    <li className="cf-ad-conn cf-ad-conn-top">
      <span className="cf-ad-health" data-h={status.tone === 'off' ? 'off' : status.tone} aria-hidden="true" />
      <div className="cf-ad-conn-main">
        <div className="cf-ad-conn-name">
          {c.name}
          <span className="cf-ad-tag">{connectionTag(c)}</span>
          {showGroup && <span className="cf-ad-tag">{VIEWS.find((v) => v.id === c.purpose)?.label}</span>}
        </div>
        <StatusText s={status} />
        {address && <div className="cf-ad-conn-endpoint cf-mono">{address}</div>}
        {(folder || own) && <FolderSensitivity connectionId={own ? c.connectionId : undefined} />}
        {own && <TriggerFileSettings connectionId={c.connectionId} />}
        {folder ? <><SourcePriority source="folder:installed" /><SourceBulk source="folder:installed" name={c.name} /><SourceIntake source="folder:installed" name={c.name} /></>
          : c.purpose === 'INGESTION_SOURCE' && <><SourcePriority source={c.connectionId} /><SourceBulk source={c.connectionId} name={c.name} /><SourceIntake source={c.connectionId} name={c.name} />{polls && <WorkLists connectionId={c.connectionId} name={c.name} />}</>}
        <details className="cf-disclosure">
          <summary>Technical details</summary>
          <dl className="cf-ad-facts cf-ad-facts-compact">
            <div><dt>Provider</dt><dd>{c.providerType} · {c.direction}</dd></div>
            <div><dt>Sign-in</dt><dd>{authName(c.authenticationType)}{c.clientCertificateAlso && ' and a client certificate'}{c.authenticationType !== 'NONE' && c.authenticationType !== 'MTLS' && (c.secretConfigured ? ' · key stored' : ' · no key stored')}</dd></div>
            {c.purpose === 'DOCUMENT_STORE_DELIVERY' && c.providerType === 'HTTP_API' && <div><dt>Profile</dt><dd>{c.destination ? `${c.destination.profileName ?? c.destination.profileFile} ${c.destination.profileVersion ?? ''}` : 'Not chosen: nothing is sent'}</dd></div>}
            {c.clientPrincipal && <div><dt>Signs in as</dt><dd className="cf-mono">{c.clientPrincipal}</dd></div>}
            <div><dt>Settings</dt><dd>{advancedSummary(c)}</dd></div>
            {polls && <div><dt>Next collection</dt><dd>{pollStatus.data?.nextScheduledAt ? when(pollStatus.data.nextScheduledAt) : 'not scheduled'}</dd></div>}
            <div><dt>Health</dt><dd>{c.healthStatus}</dd></div>
            {c.lastFailureCategory && <div><dt>Last failure</dt><dd>{c.lastFailureCategory} · {when(c.lastFailureAt)}</dd></div>}
            {folder && <div><dt>Last check</dt><dd>{folder.lastScanOutcome}{folder.coordinationEnabled ? ' · several servers' : ''}</dd></div>}
            <div><dt>Configuration</dt><dd>v{c.configurationVersion}</dd></div>
            <div><dt>Connection ID</dt><dd className="cf-mono">{c.connectionId}</dd></div>
          </dl>
        </details>
        {presentsClientCertificate(c) && <ClientCertificatesPanel connectionId={c.connectionId} name={c.name} />}
        {receivesFromSenders(c) && <SenderCertificatesPanel connectionId={c.connectionId} name={c.name} />}
      </div>
      <div className="cf-ad-conn-actions">
        {polls && <button type="button" className="cf-btn" data-size="sm" disabled={!c.enabled || !!busy} onClick={() => void collect()}>{busy === 'collect' && <Spinner label="Collecting" />}Collect now</button>}
        {(folder || own) && <button type="button" className="cf-btn" data-size="sm" disabled={(folder ? !folder.enabled : !c.enabled || !mine?.perEntitySwitchOn || !!mine?.refusal) || !!busy} onClick={() => void check()}>{busy === 'check' && <Spinner label="Checking" />}Check now</button>}
        {/* R27-C2: a retired main destination is never switched on or changed again. */}
        {!c.retiredAt && <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={!!busy} onClick={onToggle}>{c.enabled ? 'Switch off' : 'Switch on'}</button>}
        {mayRetire(c) && <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" onClick={onRetire}>Stop using</button>}
        {!c.retiredAt && <button type="button" className="cf-btn" data-size="sm" onClick={onEdit}>Edit</button>}
      </div>
    </li>
  );
}

/**
 * Task 0021: the level every file picked up from the watched folder gets (Tenant IT; default Standard). A default:
 * a later trigger-file mapping may give a drop its own level. Files already picked up keep theirs.
 */
function FolderSensitivity({ connectionId }: { connectionId?: string } = {}) {
  const toast = useToast();
  // Task 0274: an entity's own folder has its own level; without an id, the installed folder's.
  const settings = useSWR<WatchedFolderSettings>(connectionId ? ['watched-folder-settings', connectionId] : 'watched-folder-settings',
    () => (connectionId ? apiClient.getEntityWatchedFolderSettings(connectionId) : apiClient.getWatchedFolderSettings()), { revalidateOnFocus: false });
  const [draft, setDraft] = useState<SensitivityLevelCode | null>(null);
  const [saving, setSaving] = useState(false);
  if (!settings.data) return null;
  // Task 0023 A4: no setting saved, or a level this screen does not know, shows Standard.
  const saved = sensitivityChoice(settings.data.sensitivityLevel);
  const value = draft ?? saved;
  async function save() {
    if (draft === null || draft === saved) return;
    setSaving(true);
    try {
      await settings.mutate(await (connectionId ? apiClient.updateEntityWatchedFolderSettings(connectionId, draft) : apiClient.updateWatchedFolderSettings(draft)), { revalidate: false });
      setDraft(null);
      toast(`Files from this folder will be ${sensitivityName(draft)}.`);
    } catch (e) {
      toast(errorMessage(e, "The folder's sensitivity couldn't be saved."), 'danger');
    } finally {
      setSaving(false);
    }
  }
  return (
    <div data-testid="folder-sensitivity">
      <SelectField<SensitivityLevelCode>
        label={SENSITIVITY_FIELD.folderLabel}
        value={value}
        options={SENSITIVITY_LEVELS.map((l) => [l, SENSITIVITY_NAMES[l]] as [SensitivityLevelCode, string])}
        onChange={(v) => setDraft(v)}
        hint={SENSITIVITY_FIELD.folderHint}
        disabled={saving}
      />
      {draft !== null && draft !== saved && (
        <button type="button" className="cf-btn" data-size="sm" data-variant="primary" disabled={saving} onClick={() => void save()}>
          {saving && <Spinner label="Saving" />}Save
        </button>
      )}
    </div>
  );
}

/** Task 0073: the priority of a source's cases when it sends none. */
function SourcePriority({ source }: { source: string }) {
  const toast = useToast();
  const { data, mutate } = useSWR('source-priorities', () => apiClient.getSourcePriorities(), { revalidateOnFocus: false });
  const [saving, setSaving] = useState(false);
  if (!data) return null;
  async function save(next: PriorityCode) {
    if (saving) return;
    setSaving(true);
    try {
      await mutate(await apiClient.changeSourcePriority(source, next), { revalidate: false });
      toast(`Cases from this source will be ${PRIORITY_NAMES[next]}.`);
    } catch (e) {
      toast(errorMessage(e, "The source's priority couldn't be saved."), 'danger');
    } finally {
      setSaving(false);
    }
  }
  return (
    <div data-testid="source-priority">
      <SelectField<PriorityCode>
        label={PRIORITY_FIELD.sourceLabel}
        value={priorityChoice(data.sources?.[source])}
        options={PRIORITIES.map((p) => [p, PRIORITY_NAMES[p]] as [PriorityCode, string])}
        onChange={(v) => void save(v)}
        hint={PRIORITY_FIELD.sourceHint}
      />
    </div>
  );
}

/**
 * Task 0307 (R12): Live (default) or Migration. A migration source's cases go to the document store as usual but are
 * never sent by barcode under a Live-only rule. Admin only (this page); every change is audited.
 */
function SourceIntake({ source, name }: { source: string; name: string }) {
  const toast = useToast();
  const { data, mutate } = useSWR<SourceIntakeType[]>('intake-types', () => apiClient.listIntakeTypes(), { revalidateOnFocus: false });
  const [saving, setSaving] = useState(false);
  if (!data) return null;
  async function save(next: IntakeType) {
    if (saving) return;
    setSaving(true);
    try {
      const saved = await apiClient.setIntakeType(source, next);
      await mutate((data ?? []).map((t) => (t.sourceKey === saved.sourceKey ? saved : t)), { revalidate: false });
      toast(next === 'MIGRATION' ? `New cases from ${name} are migration cases.` : `New cases from ${name} are live cases.`);
    } catch (e) {
      toast(errorMessage(e, "The source's type couldn't be saved."), 'danger');
    } finally {
      setSaving(false);
    }
  }
  return (
    <div data-testid="source-intake-type">
      <SelectField<IntakeType> label={INTAKE_TYPE_FIELD.label} value={intakeTypeOf(data, source)} options={INTAKE_TYPES}
        disabled={saving} onChange={(v) => void save(v)} hint={INTAKE_TYPE_FIELD.hint} />
    </div>
  );
}

/** The installed watched folder when no single connection stands for it. It is set when LexaVault is installed, so it has no Edit. */
function FolderRow({ folder, onChanged }: { folder: WatchedFolderAdminStatus; onChanged: () => Promise<unknown> }) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const status = watchedFolderStatus(folder, Date.now());
  async function check() {
    setBusy(true);
    try {
      const r = await apiClient.scanPlatformWatchedFolder();
      const result = folderCheckResult(r);
      toast(result.text, result.tone);
      await onChanged();
    } catch (e) {
      toast(errorMessage(e, "The folder couldn't be checked."), 'danger');
    } finally {
      setBusy(false);
    }
  }
  return (
    <li className="cf-ad-conn cf-ad-conn-top">
      <span className="cf-ad-health" data-h={status.tone} aria-hidden="true" />
      <div className="cf-ad-conn-main">
        <div className="cf-ad-conn-name">Watched folder<span className="cf-ad-tag">Folder</span></div>
        <StatusText s={status} />
        <div className="cf-ad-conn-endpoint cf-mono">{folder.rootPath}</div>
        <FolderSensitivity />
        <SourcePriority source="folder:installed" />
        <SourceBulk source="folder:installed" name="the watched folder" />
        <SourceIntake source="folder:installed" name="the watched folder" />
        <details className="cf-disclosure">
          <summary>Technical details</summary>
          <dl className="cf-ad-facts cf-ad-facts-compact">
            <div><dt>Set by</dt><dd>LexaVault's installation settings</dd></div>
            <div><dt>Checked automatically</dt><dd>{folder.schedulingEnabled ? `every ${Math.round(folder.scanIntervalMs / 1000)} s` : 'no'}</dd></div>
            <div><dt>Ready file</dt><dd className="cf-mono">{folder.triggerFileName}</dd></div>
            <div><dt>Last check</dt><dd>{folder.lastScanOutcome}{folder.lastScanAt ? ` · ${when(folder.lastScanAt)}` : ''}</dd></div>
            <div><dt>Servers</dt><dd>{folder.coordinationEnabled ? 'several, coordinated' : 'one'}</dd></div>
          </dl>
        </details>
      </div>
      <div className="cf-ad-conn-actions cf-ad-conn-actions-note">
        <button type="button" className="cf-btn" data-size="sm" disabled={!folder.enabled || busy} onClick={() => void check()}>{busy && <Spinner label="Checking" />}Check now</button>
        {/* U019: the backend has no edit or switch-off for the installed folder (scan only), so say why they're missing. */}
        <span className="cf-ad-conn-note">Set up by the install configuration</span>
      </div>
    </li>
  );
}

/* ---------- Switch on / off ---------- */

function ToggleConfirm({ conn, onClose, onDone }: { conn: IntegrationConnection | null; onClose: () => void; onDone: () => Promise<unknown> }) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastId, setLastId] = useState<string | undefined>();
  if (conn?.connectionId !== lastId) { setLastId(conn?.connectionId); setError(null); }
  const off = !!conn?.enabled;

  async function confirm() {
    if (!conn) return;
    setBusy(true);
    setError(null);
    try {
      await apiClient.setIntegrationConnectionEnabled(conn.connectionId, !conn.enabled);
      await onDone();
      toast(`${conn.name} switched ${conn.enabled ? 'off' : 'on'}.`);
      onClose();
    } catch (e) {
      setError(errorMessage(e, `${conn.name} couldn't be switched ${conn.enabled ? 'off' : 'on'}.`));
    } finally {
      setBusy(false);
    }
  }

  const consequence = !conn ? null : off
    ? conn.purpose === 'INGESTION_SOURCE'
      ? 'It stops receiving or collecting new documents. Cases already received are not affected.'
      : conn.purpose === 'DOCUMENT_STORE_DELIVERY'
        ? 'Delivered cases wait for IT until it is switched on again. They are never sent anywhere else, not even to the install\'s export folder.'
        : 'Rules that send pages here stop sending until it is switched on again.'
    : 'It starts again with its saved settings.';

  return (
    <ConfirmDialog open={!!conn} title={off ? `Switch off ${conn?.name ?? ''}?` : `Switch on ${conn?.name ?? ''}?`} danger={off}
      confirmLabel={off ? 'Switch off' : 'Switch on'} busy={busy} error={error}
      facts={conn ? [['Connection', conn.name], ['What it does', connectionTag(conn)]] : []}
      consequence={consequence} onConfirm={confirm} onCancel={onClose} />
  );
}

/**
 * R27-C2 (design chat 18 Dec 08:45): IT stops using a switched-off main destination for good, with a reason. It stays
 * in the list, marked Retired; the entity then uses the install's export folder, or a new main destination.
 */
function RetireConfirm({ conn, onClose, onDone }: { conn: IntegrationConnection | null; onClose: () => void; onDone: () => Promise<unknown> }) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reason, setReason] = useState('');
  const [lastId, setLastId] = useState<string | undefined>();
  if (conn?.connectionId !== lastId) { setLastId(conn?.connectionId); setError(null); setReason(''); }

  async function confirm() {
    if (!conn) return;
    setBusy(true);
    setError(null);
    try {
      await apiClient.retireIntegrationConnection(conn.connectionId, reason.trim());
      await onDone();
      toast(`${conn.name} is no longer used.`);
      onClose();
    } catch (e) {
      setError(errorMessage(e, `${conn.name} couldn't be retired.`));
    } finally {
      setBusy(false);
    }
  }

  return (
    <ConfirmDialog open={!!conn} title={`Stop using ${conn?.name ?? ''} for good?`} danger confirmLabel="Stop using for good"
      busy={busy} error={error} confirmDisabled={!reason.trim()}
      facts={conn ? [['Connection', conn.name], ['What it does', connectionTag(conn)]] : []}
      consequence={<>
        <p>{RETIRE_CONSEQUENCE}</p>
        <TextField label="Why it is no longer used" required value={reason} maxLength={500} onChange={setReason} hint="Kept in the audit record." />
      </>}
      acknowledge="I understand it can never be switched on again." onConfirm={confirm} onCancel={onClose} />
  );
}

/* ---------- Sending by barcode: rules and files that couldn't be sent ---------- */

function BarcodeExtras({ failed, onChanged }: { failed: DerivedDelivery[]; onChanged: () => Promise<unknown> }) {
  return (
    <>
      <RoutingRules />
      {failed.length > 0 && <FailedFiles items={failed} onChanged={onChanged} />}
    </>
  );
}

function FailedFiles({ items, onChanged }: { items: DerivedDelivery[]; onChanged: () => Promise<unknown> }) {
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);
  async function retry(d: DerivedDelivery) {
    setBusy(d.derivedDeliveryId);
    try {
      await apiClient.retryDerivedDelivery(d.derivedDeliveryId);
      toast('Sent again.');
      await onChanged();
    } catch (e) {
      toast(errorMessage(e, "It couldn't be sent again."), 'danger');
    } finally {
      setBusy(null);
    }
  }
  // Task 0310 (R14): a routed document that may have arrived is never sent again; IT checks and closes it.
  async function reconcile(d: DerivedDelivery, how: 'DESTINATION_HAS_IT' | 'SENT_BY_HAND') {
    setBusy(d.derivedDeliveryId);
    try {
      await apiClient.reconcileDerivedDelivery(d.derivedDeliveryId, how);
      toast('Closed. Nothing is sent again.');
      await onChanged();
    } catch (e) {
      toast(errorMessage(e, "It couldn't be closed."), 'danger');
    } finally {
      setBusy(null);
    }
  }
  return (
    <div className="cf-ad-block" role="region" aria-label="Files that couldn't be sent">
      <h3 className="cf-ad-block-title"><span className="cf-ad-health" data-h="warn" aria-hidden="true" />{attentionTitle(items.length)}</h3>
      <ul className="cf-ad-conns">
        {items.map((d) => (
          <li key={d.derivedDeliveryId} className="cf-ad-conn cf-ad-conn-top">
            <div className="cf-ad-conn-main">
              <div className="cf-ad-conn-status"><LvText>{attentionLine(d)}</LvText></div>
              <details className="cf-disclosure">
                <summary>Technical details</summary>
                <dl className="cf-ad-facts cf-ad-facts-compact">
                  <div><dt>Package</dt><dd className="cf-mono">{d.packageId}</dd></div>
                  <div><dt>Status</dt><dd>{d.status}</dd></div>
                  {d.failureCategory && <div><dt>Reason code</dt><dd>{d.failureCategory}</dd></div>}
                  {/* Task 0023 B4: the document id, never the file name. */}
                  {d.sourceDocumentId && <div><dt>Document</dt><dd className="cf-mono">{d.sourceDocumentId}</dd></div>}
                  {d.sourceDerivedDocumentId && <div><dt>Routed document id</dt><dd className="cf-mono">{d.sourceDerivedDocumentId}</dd></div>}
                  <div><dt>Delivery run</dt><dd>{d.exportCycle}</dd></div>
                </dl>
              </details>
            </div>
            {d.markerType && d.status === 'UNCONFIRMED' && (
              <div className="cf-ad-conn-actions" role="group" aria-label="Maybe received: check the destination, then close it">
                <button type="button" className="cf-btn" data-size="sm" disabled={!!busy} onClick={() => void reconcile(d, 'DESTINATION_HAS_IT')}>{busy === d.derivedDeliveryId && <Spinner label="Closing" />}The destination has it</button>
                <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={!!busy} onClick={() => void reconcile(d, 'SENT_BY_HAND')}>Sent by hand</button>
              </div>
            )}
            {d.markerType && d.status !== 'UNCONFIRMED' && (
              <div className="cf-ad-conn-actions">
                <button type="button" className="cf-btn" data-size="sm" disabled={!!busy} onClick={() => void retry(d)}>{busy === d.derivedDeliveryId && <Spinner label="Retrying" />}Retry</button>
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}

/* ---------- The connection editor: what, details, test and save ---------- */

type Step = 1 | 2 | 3;
type TestResult = { tone: 'ok' | 'danger'; text: string };

/** The fields a test of the saved connection depends on, to tell whether the draft still matches what was saved. */
const sameAsSaved = (d: Draft, c: IntegrationConnection | undefined) =>
  !!c && JSON.stringify({ ...toPayload(d), enabled: undefined, description: undefined }) === JSON.stringify({ ...toPayload(toDraft(c)), enabled: undefined, description: undefined });

function ConnectionEditor({ draft, original, onChange, onClose, onSaved }: {
  draft: Draft | null; original?: IntegrationConnection;
  onChange: (d: Draft) => void; onClose: () => void; onSaved: (saved: IntegrationConnection) => Promise<void>;
}) {
  const toast = useToast();
  const [saving, setSaving] = useState(false);
  const [testing, setTesting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [tested, setTested] = useState<TestResult | null>(null);
  const [openKey, setOpenKey] = useState<string | null>(null);
  const [step, setStep] = useState<Step>(1);
  const key = draft ? draft.connectionId ?? 'new' : null;
  if (key !== openKey) { setOpenKey(key); setError(null); setTested(null); setStep(draft?.connectionId ? 2 : 1); }

  const profiles = useSWR<DestinationProfile[]>(draft?.purpose === 'DOCUMENT_STORE_DELIVERY' && draft.providerType === 'HTTP_API' ? 'destination-profiles' : null, () => apiClient.listDestinationProfiles(), { revalidateOnFocus: false });
  if (!draft) return <Sheet open={false} title="" onClose={onClose}>{null}</Sheet>;
  const d = draft;
  const editing = !!d.connectionId;
  const receive = d.purpose === 'INGESTION_SOURCE';
  const method = methodOf(d);
  const profile = profiles.data?.find((p) => p.file === d.destination?.profileFile && !p.problems.length);
  const set = <K extends keyof Draft>(k: K, v: Draft[K]) => { setTested(null); onChange({ ...d, [k]: v }); };
  const nameMissing = !d.name.trim();
  const outbound = d.direction === 'OUTBOUND';
  const hasAddress = method === 'POLL' || method === 'DOCUMENT_STORE' || method === 'BARCODE_WEB';
  const kind = testKind(d);
  const unchanged = editing && sameAsSaved(d, original);

  async function save() {
    if (nameMissing) { setStep(2); setError('Give the connection a name.'); return; }
    const checks = routedWeb(d) && d.checks ? checksPayload(d.checks) : null;
    if (checks && 'problem' in checks) { setStep(2); setError(checks.problem); return; }
    setSaving(true);
    setError(null);
    try {
      const body = toPayload(d, profile);
      const saved = d.connectionId ? await apiClient.updateIntegrationConnection(d.connectionId, body) : await apiClient.createIntegrationConnection(body);
      toast(`${saved.name} saved.`);
      onClose();
      await onSaved(saved);
    } catch (e) {
      setError(errorMessage(e, "The connection couldn't be saved."));
    } finally {
      setSaving(false);
    }
  }

  async function test() {
    if (!kind) return;
    setTesting(true);
    setTested(null);
    try {
      if (d.connectionId && unchanged) {
        // The saved settings: the existing test, which also updates the connection's status.
        const r = kind === 'document-store' ? await apiClient.testDocumentStoreConnection(d.connectionId)
          : kind === 'derived' ? await apiClient.testDerivedConnection(d.connectionId)
            : await apiClient.testPollingConnection(d.connectionId);
        setTested(r.healthStatus === 'HEALTHY'
          ? { tone: 'ok', text: 'The connection works.' }
          : { tone: 'danger', text: "The connection didn't work. Check the address and sign-in, then test again." });
      } else {
        // New or changed settings: tested before saving. Nothing is saved and the status doesn't change.
        const r = await apiClient.testDraftConnection(toPayload(d, profile), d.connectionId ?? undefined);
        setTested(draftTestResult(r));
      }
    } catch (e) {
      setTested({ tone: 'danger', text: errorMessage(e, "The connection didn't work. Check the address and sign-in, then test again.") });
    } finally {
      setTesting(false);
    }
  }

  const methodLabel = [...RECEIVE_METHODS, ...SEND_METHODS].find(([m]) => m === method)?.[1] ?? '';
  const where = receive ? 'Receiving documents' : 'Sending documents';
  const description = `Step ${step} of 3 · ${step === 1 ? 'What should it do?' : `${where} · ${methodLabel}`}`;

  const testNote = !kind
    ? receive ? 'Nothing to test here: the documents are sent to LexaVault, and they show up on Cases when they arrive.' : null
    : !unchanged ? "The test uses the settings above. Nothing is saved until you choose Save, and you can save without testing." : null;

  return (
    <Sheet open wide title={editing ? `Edit ${original?.name ?? 'connection'}` : 'Add a connection'} description={description}
      onClose={() => { if (!saving) onClose(); }}
      footer={<>
        {step > (editing ? 2 : 1) && <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" disabled={saving} onClick={() => setStep((step - 1) as Step)}>Back</button>}
        <span className="cf-ad-spacer" />
        <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" disabled={saving} onClick={onClose}>Cancel</button>
        {step < 3 && <button type="button" className="cf-btn" data-variant="solid" data-size="sm" disabled={step === 2 && nameMissing}
          onClick={() => { setError(null); setStep((step + 1) as Step); }}>{step === 1 ? 'Next' : 'Next: test and save'}</button>}
        {step === 3 && <>
          {kind && <button type="button" className="cf-btn" data-size="sm" disabled={saving || testing} onClick={() => void test()}>{testing && <Spinner label="Testing" />}Test connection</button>}
          <button type="button" className="cf-btn" data-variant="solid" data-size="sm" disabled={saving || nameMissing} onClick={() => void save()}>{saving && <Spinner label="Saving" />}Save</button>
        </>}
      </>}
    >
      <div className="cf-ad-form">
        {step === 1 && (
          <fieldset className="cf-ad-fieldset">
            <legend>What should this connection do?</legend>
            <div className="cf-ad-radios" data-layout="row">
              {([
                ['receive', 'Receive documents', 'A system sends them, LexaVault collects them, or a folder or scanner supplies them.'],
                ['send', 'Send documents', 'To the main destination (a document store or a folder), or pages by barcode to another place.'],
              ] as const).map(([v, label, hint]) => (
                <label key={v} className="cf-ad-radio">
                  <input type="radio" name="cf-int-direction" checked={(v === 'receive') === receive}
                    onChange={() => onChange(applyMethod(d, v === 'receive' ? 'PUSH' : 'DOCUMENT_STORE'))} />
                  <span><strong>{label}</strong><span className="cf-ad-hint">{hint}</span></span>
                </label>
              ))}
            </div>
          </fieldset>
        )}

        {step === 2 && <>
          <fieldset className="cf-ad-fieldset">
            <legend>Basics</legend>
            <div className="cf-ad-grid">
              <div className="cf-ad-span"><TextField label="Name" required value={d.name} invalid={nameMissing} onChange={(v) => set('name', v)} hint={nameMissing ? 'Required.' : 'Shown in this list and in the audit trail.'} /></div>
              <div className="cf-ad-span"><SelectField<Method> label={receive ? 'How documents arrive' : 'Where documents go'} value={method}
                options={receive ? RECEIVE_METHODS : SEND_METHODS} onChange={(m) => { setTested(null); onChange(applyMethod(d, m)); }} /></div>
            </div>
          </fieldset>

          {method === 'FOLDER' && (
            <fieldset className="cf-ad-fieldset">
              <legend>Folder</legend>
              <div className="cf-ad-grid">
                <div className="cf-ad-span"><TextField label="This entity's own folder" mono value={d.fileShareRoot || ''} placeholder="\\server\share\entity" onChange={(v) => set('fileShareRoot', v)}
                  hint="Files dropped here become this entity's cases. It must be inside a folder set up for entities when LexaVault was installed. Leave empty to use the folder set at installation." /></div>
              </div>
            </fieldset>
          )}

          {method !== 'FOLDER' && (
            <fieldset className="cf-ad-fieldset">
              <legend>Where and how to connect</legend>
              <div className="cf-ad-grid">
                {hasAddress && (
                  <div className="cf-ad-span"><TextField label="Address" required mono value={d.endpoint || ''} placeholder="https://…" onChange={(v) => set('endpoint', v)}
                    hint={method === 'POLL' ? 'The web address LexaVault collects documents from.' : 'The web address LexaVault sends to.'} /></div>
                )}
                {hasAddress && (
                  <div className="cf-ad-span"><TextField label="Internal hosts allowed" mono value={d.allowedHostsText || ''} placeholder="archive.corp.local" onChange={(v) => set('allowedHostsText', v)}
                    hint="Only for a system inside your network. Its host name (not an address), if the address above is internal. Plain http only if you write it as http://host name. Leave empty for a service on the internet, which must use https." /></div>
                )}
                {method === 'MAIN_FOLDER' && (
                  <div className="cf-ad-span"><TextField label="This entity's folder" required mono value={d.fileShareRoot || ''} placeholder="\\server\share\entity" onChange={(v) => set('fileShareRoot', v)}
                    hint="The full redacted case is written here, one folder per case. The folder must already exist, and LexaVault needs permission to write to it. It may not be inside, or hold, any other folder LexaVault uses." /></div>
                )}
                {method === 'BARCODE_SHARE' && (
                  <div className="cf-ad-span"><TextField label="Folder on the file share" required mono value={d.fileShareRoot || ''} placeholder="\\server\share\folder" onChange={(v) => set('fileShareRoot', v)}
                    hint="Files are written here. LexaVault needs permission to write to it." /></div>
                )}
                {(method === 'PUSH' || method === 'SCANNER') && (
                  <div className="cf-ad-span"><TextField label="Account it signs in with" mono value={d.clientPrincipal || ''} onChange={(v) => set('clientPrincipal', v)}
                    hint="The sign-in name the sending system uses (its OIDC subject or user name). Only this account can send documents here." /></div>
                )}
                {method !== 'BARCODE_SHARE' && method !== 'MAIN_FOLDER' && (
                  <SelectField label={outbound ? 'How LexaVault proves who it is' : 'How the system proves who it is'} value={d.authenticationType}
                    options={method === 'DOCUMENT_STORE' ? AUTH_NAMES.filter(([a]) => a === d.authenticationType || signInsOf(profile).includes(a)) : AUTH_NAMES}
                    onChange={(v) => set('authenticationType', v)} hint="The sign-in method the other side expects." />
                )}
                {mayAlsoPresent(d) && (
                  <Toggle label="Also present a client certificate" checked={Boolean(d.clientCertificateAlso)} onChange={(v) => set('clientCertificateAlso', v)}
                    hint="For a system that asks for a certificate besides the sign-in above. Add the certificate after saving, under Client certificates." />
                )}
                {outbound && hasAddress && d.authenticationType === 'MTLS' && (
                  <p className="cf-ad-hint cf-ad-span">Add the certificate after saving, under Client certificates on this connection. LexaVault shows its subject, fingerprint and dates, never the key.</p>
                )}
                {d.authenticationType !== 'NONE' && !(outbound && hasAddress && d.authenticationType === 'MTLS') && (
                  <TextField label="Where the key is stored" type="password" value={d.secretReference || ''}
                    placeholder={d.secretConfigured ? 'A key is stored. Leave empty to keep it.' : 'env:LEXAVAULT_SECRET_…'}
                    onChange={(v) => set('secretReference', v)} hint="A reference to your secrets store. The key itself is never shown." />
                )}
                {method === 'DOCUMENT_STORE' && d.destination && (
                  <DestinationFields value={d.destination} auth={d.authenticationType} profiles={profiles.data ?? []} unavailable={!!profiles.error}
                    onChange={(v) => set('destination', v)} />
                )}
                {method === 'POLL' && d.authenticationType === 'OAUTH2_CLIENT_CREDENTIALS' && d.destination && (
                  <SourceTokenFields value={d.destination} onChange={(v) => set('destination', v)} />
                )}
                {method === 'POLL' && <>
                  <SelectField label="Collect" value={d.pollingScheduleType || 'INTERVAL'} options={[['INTERVAL', 'Every few minutes or hours'], ['DAILY', 'Once a day']]}
                    onChange={(v) => set('pollingScheduleType', v)} />
                  {d.pollingScheduleType !== 'DAILY' ? (
                    <DurationField label="Collect every" value={d.pollingIntervalMinutes || 60} units={MINUTE_UNITS.slice(0, 2)} min={5} max={1440}
                      onChange={(v) => set('pollingIntervalMinutes', v)} hint="From 5 minutes up to 24 hours." />
                  ) : <>
                    <TextField label="At" required type="time" value={d.pollingLocalTime || '01:00'} onChange={(v) => set('pollingLocalTime', v)} />
                    <TextField label="Time zone" required mono value={d.pollingTimeZone || ''} placeholder="America/New_York" onChange={(v) => set('pollingTimeZone', v)} hint="As a region and city, for example America/New_York." />
                  </>}
                </>}
              </div>
            </fieldset>
          )}
          {method === 'BARCODE_WEB' && d.checks && (() => {
            const c = d.checks;
            const setC = (patch: Partial<ChecksDraft>) => set('checks', { ...c, ...patch });
            return (
              <fieldset className="cf-ad-fieldset" data-testid="routed-checks">
                <legend>Never sent twice</legend>
                <p className="cf-ad-hint">If LexaVault sends a document and gets no clear answer, it may have arrived. It is never sent again without asking. Without a check here, IT closes it by hand.</p>
                <div className="cf-ad-grid">
                  <div className="cf-ad-span"><Toggle label="Ask before sending each document" checked={c.expectContinue} onChange={(v) => setC({ expectContinue: v })}
                    hint="The destination can say no before the document is sent (Expect: 100-continue). Only if the destination supports it." /></div>
                  <SelectField label="Check with" value={c.presenceMethod} options={[['GET', 'GET'], ['HEAD', 'HEAD']]} onChange={(v) => setC({ presenceMethod: v as ChecksDraft['presenceMethod'] })} />
                  <div className="cf-ad-span"><TextField label="Where to ask whether a document arrived (optional)" mono value={c.presencePath} placeholder={`/documents/${PRESENCE_ID}`}
                    onChange={(v) => setC({ presencePath: v })} hint={`Added to the address above. ${PRESENCE_ID} is replaced by the document's id. Leave empty for no check.`} /></div>
                  {c.presencePath.trim() && <>
                    <TextField label='Answers that mean "it is there"' mono value={c.presentText} onChange={(v) => setC({ presentText: v })} hint="For example 200." />
                    <TextField label='Answers that mean "it is not there"' mono value={c.absentText} onChange={(v) => setC({ absentText: v })} hint="For example 404. Then it is sent again. Any other answer: IT checks by hand." />
                  </>}
                </div>
              </fieldset>
            );
          })()}
          {method === 'FOLDER' && <p className="cf-ad-hint">The folder itself is set when LexaVault is installed. Its path and status are on the Receiving list.</p>}

          <details className="cf-disclosure">
            <summary>Advanced (usually leave as is)</summary>
            <p className="cf-ad-hint">{advancedSummary(d)}</p>
            <div className="cf-ad-grid">
              <NumberField label="Wait for an answer" suffix="seconds" min={1} max={600} value={d.timeoutSeconds ?? 60} onChange={(v) => set('timeoutSeconds', v)} />
              <NumberField label="Try again up to" suffix="times" min={0} max={10} value={d.retryMaxAttempts ?? 2} onChange={(v) => set('retryMaxAttempts', v)} />
              {receive && <>
                <NumberField label="Finish incomplete cases within" suffix="hours" min={1} max={168} value={d.incompleteWindowHours ?? 24} onChange={(v) => set('incompleteWindowHours', v)}
                  hint="A case still missing documents after this is refused." />
                <NumberField label="Files per case, at most" min={1} max={SOURCE_MAX_FILES} value={method === 'SCANNER' ? 1 : (d.maxDocumentsPerIntake ?? SOURCE_MAX_FILES)} onChange={(v) => { if (method !== 'SCANNER') set('maxDocumentsPerIntake', v); }}
                  hint={method === 'SCANNER' ? 'A scanner sends one PDF per case.' : SOURCE_FILES_HINT} />
                <NumberField label="File size, at most" suffix="MB" min={1} max={2048} value={Math.round((d.maxPdfSizeBytes ?? DEFAULT_MAX_PDF_SIZE_BYTES) / MB)} onChange={(v) => set('maxPdfSizeBytes', v * MB)} />
                <NumberField label="Pages per file, at most" min={1} max={SOURCE_MAX_PAGES} value={d.maxPdfPages ?? SOURCE_MAX_PAGES} onChange={(v) => set('maxPdfPages', v)}
                  hint={SOURCE_PAGES_HINT} />
              </>}
              {method === 'POLL' && <NumberField label="Cases per collection, at most" min={1} max={1000} value={d.pollingBatchLimit || 100} onChange={(v) => set('pollingBatchLimit', v)} />}
              {method !== 'SCANNER' && <SelectField label="Confirmation" value={d.acknowledgementMode} options={ACK_NAMES} onChange={(v) => set('acknowledgementMode', v)}
                hint="How LexaVault knows a hand-over worked." />}
            </div>
          </details>

          <div className="cf-field">
            <label htmlFor="cf-int-desc"><span>Description</span><span className="cf-field-opt">Optional</span></label>
            <textarea id="cf-int-desc" rows={2} value={d.description || ''} onChange={(e) => set('description', e.target.value)} />
          </div>
          {!editing && <Toggle label="Switch on when saved" checked={Boolean(d.enabled)} onChange={(v) => set('enabled', v)} />}
        </>}

        {step === 3 && <>
          <dl className="cf-ad-facts" aria-label="What will be saved">
            <div><dt>Name</dt><dd>{d.name}</dd></div>
            <div><dt>{receive ? 'How documents arrive' : 'Where documents go'}</dt><dd>{methodLabel}</dd></div>
            {(d.endpoint || d.fileShareRoot) && <div className="cf-ad-span"><dt>{method === 'BARCODE_SHARE' || method === 'MAIN_FOLDER' ? 'Folder' : 'Address'}</dt><dd className="cf-mono cf-ad-address">{slashParts((hasAddress ? d.endpoint : d.fileShareRoot) ?? '').map((part, i) => <span key={i}>{part}<wbr /></span>)}</dd></div>}
            {method !== 'BARCODE_SHARE' && method !== 'MAIN_FOLDER' && method !== 'FOLDER' && <div><dt>Sign-in</dt><dd>{authName(d.authenticationType)}{mayAlsoPresent(d) && d.clientCertificateAlso && ' and a client certificate'}</dd></div>}
            {method === 'DOCUMENT_STORE' && <div><dt>Profile</dt><dd>{profile ? `${profile.name} ${profile.version}` : d.destination?.profileFile || 'Not chosen: nothing is sent'}</dd></div>}
            <div><dt>Advanced</dt><dd>{advancedSummary(d)}</dd></div>
            {!editing && <div><dt>When saved</dt><dd>{d.enabled ? 'Switched on' : 'Switched off'}</dd></div>}
          </dl>
          {testNote && <p className="cf-ad-hint">{testNote}</p>}
          {kind && <p className="cf-ad-hint">A test never sends a customer document.</p>}
          {tested && <Notice tone={tested.tone === 'ok' ? 'neutral' : 'danger'}>{tested.text}</Notice>}
        </>}
        {error && <Notice tone="danger">{error}</Notice>}
      </div>
    </Sheet>
  );
}

