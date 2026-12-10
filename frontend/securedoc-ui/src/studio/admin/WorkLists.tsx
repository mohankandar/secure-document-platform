import { useRef, useState } from 'react';
import useSWR from 'swr';
import { apiClient } from '../../api/client';
import type { SourceIntakeType, TriggerDiscovery, TriggerFileFormat, WorkList, WorkListCheck } from '../../types';
import { errorMessage } from '../data';
import { Notice, Spinner } from '../atoms';
import { useToast } from '../toast';
import { ConfirmDialog, NumberField, SelectField, Sheet, TextField, Toggle, when } from './shared';
import { intakeTypeOf } from './integrationRules';
import { toBase64 } from './triggerMappingRules';
import {
  MAX_LIST_BYTES, WORK_LIST_FORMATS, actionsOf, applyDiscovery, checkLine, countsLine, emptyDraft, fieldChoices, paceLine,
  pickField, progress, readsItems, stateWord, toUpload, uploadProblems, type WorkListDraft,
} from './workListRules';

const ACTION_WORDS = { pause: 'Pause', resume: 'Resume', cancel: 'Cancel' } as const;

/**
 * Task 0308 (R11): a migration source's work lists. Shown only on a polling source marked Migration (0307). The entity's
 * IT uploads a list of contracts; LexaVault fetches each one slowly, inside the night window, and every row ends
 * fetched, not found, skipped, refused or failed, each with its reason (the reconciliation).
 */
export default function WorkLists({ connectionId, name }: { connectionId: string; name: string }) {
  const toast = useToast();
  const types = useSWR<SourceIntakeType[]>('intake-types', () => apiClient.listIntakeTypes(), { revalidateOnFocus: false });
  const migration = types.data ? intakeTypeOf(types.data, connectionId) === 'MIGRATION' : false;
  const lists = useSWR<WorkList[]>(migration ? ['work-lists', connectionId] : null, () => apiClient.listWorkLists(connectionId),
    { revalidateOnFocus: false, refreshInterval: (data) => (data?.some((l) => l.state === 'RUNNING') ? 15000 : 0) });
  const [uploading, setUploading] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [cancelling, setCancelling] = useState<WorkList | null>(null);
  if (!migration) return null;

  async function change(list: WorkList, action: 'pause' | 'resume' | 'cancel') {
    setBusy(list.id);
    try {
      await apiClient.changeWorkList(connectionId, list.id, action);
      toast(`${list.name}: ${action === 'pause' ? 'paused' : action === 'resume' ? 'running again' : 'cancelled'}.`);
      await lists.mutate();
    } catch (e) {
      toast(errorMessage(e, `${list.name} couldn't be changed.`), 'danger');
    } finally {
      setBusy(null);
      setCancelling(null);
    }
  }

  async function download(list: WorkList) {
    setBusy(list.id);
    try {
      const blob = await apiClient.downloadWorkListReconciliation(connectionId, list.id);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `work-list-${list.id}-reconciliation.csv`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
    } catch (e) {
      toast(errorMessage(e, "The reconciliation couldn't be downloaded."), 'danger');
    } finally {
      setBusy(null);
    }
  }

  return (
    <details className="cf-disclosure" data-testid="work-lists">
      <summary>Work lists</summary>
      <p className="cf-ad-hint">Contracts to fetch from {name}, one list at a time per upload. Each becomes a migration case.</p>
      {!lists.data ? <Spinner label="Loading work lists" /> : lists.data.length === 0 ? <p className="cf-ad-hint">No work lists yet.</p> : (
        <ul className="cf-ad-list" data-testid="work-list-rows">
          {lists.data.map((l) => (
            <li key={l.id} className="cf-ad-conn" data-testid="work-list">
              <div className="cf-ad-conn-main">
                <div className="cf-ad-conn-name">{l.name}<span className="cf-ad-tag">{stateWord(l.state)}</span></div>
                <progress max={100} value={progress(l.counts)} aria-label={`${l.name}: ${progress(l.counts)}% done`} />
                <div className="cf-ad-hint" data-testid="work-list-counts">{l.counts.rows} rows: {countsLine(l.counts)}</div>
                <div className="cf-ad-hint">{paceLine(l)}{l.fetchAgainEvenIfMigrated ? ' · fetches again even if migrated' : ''} · uploaded {when(l.createdAt)}</div>
              </div>
              <div className="cf-ad-conn-actions">
                {actionsOf(l.state).map((a) => (
                  <button key={a} type="button" className="cf-btn" data-size="sm" data-variant={a === 'cancel' ? 'ghost' : undefined}
                    disabled={busy === l.id} onClick={() => (a === 'cancel' ? setCancelling(l) : void change(l, a))}>{ACTION_WORDS[a]}</button>
                ))}
                <button type="button" className="cf-btn" data-size="sm" disabled={busy === l.id} onClick={() => void download(l)}>
                  Download the reconciliation
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}
      <button type="button" className="cf-btn" data-size="sm" onClick={() => setUploading(true)}>Upload a work list</button>
      <UploadSheet open={uploading} connectionId={connectionId} onClose={() => setUploading(false)}
        onUploaded={async () => { setUploading(false); await lists.mutate(); }} />
      <ConfirmDialog open={cancelling !== null} title="Cancel this work list?" danger confirmLabel="Cancel the list"
        busy={busy !== null} facts={cancelling ? [['List', cancelling.name], ['Left', `${cancelling.counts.left} rows`]] : []}
        consequence="Rows not reached are never fetched. Rows being fetched now finish. This can't be undone; upload the rows again to fetch them."
        onConfirm={() => cancelling && void change(cancelling, 'cancel')} onCancel={() => setCancelling(null)} />
    </details>
  );
}

function UploadSheet({ open, connectionId, onClose, onUploaded }: {
  open: boolean; connectionId: string; onClose: () => void; onUploaded: () => Promise<void>;
}) {
  const toast = useToast();
  const input = useRef<HTMLInputElement>(null);
  const [draft, setDraft] = useState<WorkListDraft>(emptyDraft);
  const [found, setFound] = useState<TriggerDiscovery | null>(null);
  const [checked, setChecked] = useState<WorkListCheck | null>(null);
  const [busy, setBusy] = useState<null | 'read' | 'check' | 'upload'>(null);
  const set = (next: Partial<WorkListDraft>) => { setDraft((d) => ({ ...d, ...next })); setChecked(null); };
  const problems = uploadProblems(draft);
  const choices = fieldChoices(found, draft.format);

  function close() {
    setDraft(emptyDraft());
    setFound(null);
    setChecked(null);
    onClose();
  }

  async function choose(file: File | undefined) {
    if (!file) return;
    if (file.size > MAX_LIST_BYTES) {
      toast('That list is over the 1 MiB limit. Split it into smaller lists.', 'danger');
      return;
    }
    setBusy('read');
    try {
      const fileBase64 = toBase64(new Uint8Array(await file.arrayBuffer()));
      const discovery = await apiClient.discoverWorkList(connectionId, fileBase64);
      setFound(discovery);
      setDraft((d) => ({ ...applyDiscovery(d, discovery), name: file.name, fileBase64 }));
      setChecked(null);
    } catch (e) {
      toast(errorMessage(e, "The list couldn't be read."), 'danger');
    } finally {
      setBusy(null);
    }
  }

  async function send(save: boolean) {
    setBusy(save ? 'upload' : 'check');
    try {
      const r = save ? await apiClient.uploadWorkList(connectionId, toUpload(draft)) : await apiClient.checkWorkList(connectionId, toUpload(draft));
      if (save) {
        toast(`Work list uploaded: ${checkLine(r)}.`);
        close();
        await onUploaded();
      } else {
        setChecked(r);
      }
    } catch (e) {
      toast(errorMessage(e, save ? "The list couldn't be uploaded." : "The list couldn't be checked."), 'danger');
    } finally {
      setBusy(null);
    }
  }

  const fieldPick = (label: string, which: 'contractNumber' | 'entityId') => (choices.length > 0
    ? <SelectField<string> label={label} value={choices.find((c) => (c.rowsPath ? c.value === `${c.rowsPath} ${draft[which]}` : c.value === draft[which]))?.value ?? ''}
        options={[['', 'Choose…'], ...choices.map((c): [string, string] => [c.value, c.label])]}
        onChange={(v) => { const c = choices.find((x) => x.value === v); if (c) { setDraft((d) => pickField(d, which, c)); setChecked(null); } }} />
    : <TextField label={label} required mono value={draft[which]} onChange={(v) => set({ [which]: v } as Partial<WorkListDraft>)}
        hint={readsItems(draft.format) ? 'A path within one item.' : 'The column name, column N, or characters F-T.'} />);

  return (
    <Sheet open={open} title="Upload a work list" description="One row per contract: its contract number and its entity ID." onClose={close} wide
      footer={<>
        <button type="button" className="cf-btn" data-variant="ghost" onClick={close}>Close</button>
        <button type="button" className="cf-btn" disabled={problems.length > 0 || busy !== null} onClick={() => void send(false)}>
          {busy === 'check' && <Spinner label="Checking" />}Check
        </button>
        <button type="button" className="cf-btn" data-variant="primary" disabled={problems.length > 0 || busy !== null || checked === null}
          onClick={() => void send(true)}>{busy === 'upload' && <Spinner label="Uploading" />}Upload</button>
      </>}>
      <input ref={input} type="file" hidden aria-label="Work list file" data-testid="work-list-file" onChange={(e) => void choose(e.target.files?.[0])} />
      <button type="button" className="cf-btn" disabled={busy !== null} onClick={() => input.current?.click()}>
        {busy === 'read' && <Spinner label="Reading" />}{draft.fileBase64 ? `Chosen: ${draft.name}` : 'Choose the list file'}
      </button>
      <SelectField<TriggerFileFormat> label="Format" value={draft.format} options={WORK_LIST_FORMATS} onChange={(format) => set({ format })} />
      {draft.format === 'DELIMITED' && <TextField label="Delimiter" required mono maxLength={2} value={draft.delimiter} onChange={(delimiter) => set({ delimiter })} />}
      {(draft.format === 'DELIMITED' || draft.format === 'FIXED_WIDTH' || draft.format === 'XLSX')
        && <Toggle label="The first row holds the column names" checked={draft.header} onChange={(header) => set({ header })} />}
      {readsItems(draft.format) && choices.length === 0
        && <TextField label="One contract is" required mono value={draft.rowsPath} onChange={(rowsPath) => set({ rowsPath })} hint="The repeated item's path." />}
      {fieldPick('Contract number', 'contractNumber')}
      {fieldPick('Entity ID', 'entityId')}
      <NumberField label="At a time" value={draft.atATime} min={1} max={10} onChange={(atATime) => set({ atATime })}
        hint="Contracts fetched at once. Halved while the source is busy or slow." />
      <TextField label="Window starts" required mono maxLength={5} value={draft.windowStart} onChange={(windowStart) => set({ windowStart })} hint="HH:MM, entity time." />
      <TextField label="Window ends" required mono maxLength={5} value={draft.windowEnd} onChange={(windowEnd) => set({ windowEnd })} hint="The same as the start: all day." />
      <NumberField label="Slow answer" value={draft.slowSeconds} min={1} max={300} suffix="s" onChange={(slowSeconds) => set({ slowSeconds })} />
      <Toggle label="Fetch again even if migrated" checked={draft.fetchAgainEvenIfMigrated} onChange={(v) => set({ fetchAgainEvenIfMigrated: v })}
        hint="Off: a contract that already has a migration case is skipped. Recorded in the audit trail." />
      {problems.length > 0 && draft.fileBase64 && <Notice>{problems.join(' ')}</Notice>}
      {checked && (
        <div data-testid="work-list-check">
          <Notice>{checkLine(checked)}. Upload to start.</Notice>
          <table className="cf-table">
            <thead><tr><th>Row</th><th>Contract number</th><th>Entity ID</th></tr></thead>
            <tbody>{checked.preview.map((p) => <tr key={p.row}><td>{p.row}</td><td className="cf-mono">{p.contractNumber ?? '—'}</td><td className="cf-mono">{p.entityId ?? '—'}</td></tr>)}</tbody>
          </table>
        </div>
      )}
    </Sheet>
  );
}
