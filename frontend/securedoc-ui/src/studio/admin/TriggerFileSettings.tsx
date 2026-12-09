import { useId, useState } from 'react';
import useSWR from 'swr';
import { apiClient } from '../../api/client';
import type { MappableField, TriggerFileFormat, TriggerMapping, TriggerMappingTestResult } from '../../types';
import { errorMessage } from '../data';
import { Notice, Spinner } from '../atoms';
import { useToast } from '../toast';
import { SelectField, TextField, when } from './shared';
import { FORMATS, FORMAT_HINTS, changed, formatWords, markerWarning, parseWords, readsPaths, testLines, toSend, versionLine } from './triggerMappingRules';

/**
 * Task 0293: how this entity watched folder finds and reads its trigger file (IT Administrator). Every save is a new
 * version; Go back makes a new version equal to an earlier one. Test reads a sample and stores nothing.
 */
export default function TriggerFileSettings({ connectionId }: { connectionId: string }) {
  const toast = useToast();
  const saved = useSWR<TriggerMapping>(['trigger-mapping', connectionId], () => apiClient.getTriggerMapping(connectionId), { revalidateOnFocus: false });
  const fields = useSWR<MappableField[]>(['trigger-mapping-fields', connectionId], () => apiClient.getTriggerMappingFields(connectionId).catch(() => []), { revalidateOnFocus: false });
  const versions = useSWR<TriggerMapping[]>(['trigger-mapping-versions', connectionId], () => apiClient.getTriggerMappingVersions(connectionId).catch(() => []), { revalidateOnFocus: false });
  const [draft, setDraft] = useState<TriggerMapping | null>(null);
  const [priorityText, setPriorityText] = useState<string | null>(null);
  const [levelText, setLevelText] = useState<string | null>(null);
  const [sample, setSample] = useState('');
  const [result, setResult] = useState<TriggerMappingTestResult | null>(null);
  const [busy, setBusy] = useState<null | 'save' | 'test' | number>(null);
  if (!saved.data) return null;

  const d: TriggerMapping = draft ?? saved.data;
  const current: TriggerMapping = {
    ...d,
    priorityWords: priorityText === null ? d.priorityWords : parseWords(priorityText),
    levelWords: levelText === null ? d.levelWords : parseWords(levelText),
  };
  const set = (patch: Partial<TriggerMapping>) => { setDraft({ ...d, ...patch }); setResult(null); };
  const paths = readsPaths(current.format);
  const dirty = changed(saved.data, current);

  async function refresh(next: TriggerMapping) {
    await saved.mutate(next, { revalidate: false });
    await versions.mutate();
    setDraft(null); setPriorityText(null); setLevelText(null);
  }

  async function save() {
    setBusy('save');
    try {
      const next = await apiClient.saveTriggerMapping(connectionId, toSend(current));
      await refresh(next);
      toast(`Trigger file settings saved as version ${next.version}. The next check of the folder uses them.`);
    } catch (e) {
      toast(errorMessage(e, "The trigger file settings couldn't be saved."), 'danger');
    } finally {
      setBusy(null);
    }
  }

  async function goBack(version: number) {
    setBusy(version);
    try {
      const next = await apiClient.restoreTriggerMapping(connectionId, version);
      await refresh(next);
      toast(`Back to version ${version}, saved as version ${next.version}.`);
    } catch (e) {
      toast(errorMessage(e, "That version couldn't be restored."), 'danger');
    } finally {
      setBusy(null);
    }
  }

  async function test() {
    setBusy('test');
    try {
      setResult(await apiClient.testTriggerMapping(connectionId, toSend(current), sample));
    } catch (e) {
      setResult(null);
      toast(errorMessage(e, "The sample couldn't be tested."), 'danger');
    } finally {
      setBusy(null);
    }
  }

  const disabled = busy !== null;
  const path = (label: string, key: keyof TriggerMapping, hint?: string) => (
    <TextField label={label} mono value={(current[key] as string | null | undefined) ?? ''} maxLength={500} hint={hint} disabled={disabled}
      onChange={(v) => set({ [key]: v } as Partial<TriggerMapping>)} />
  );

  return (
    <details className="cf-disclosure" data-testid="trigger-file-settings">
      <summary>Trigger file{saved.data.version ? ` · version ${saved.data.version}` : ' · as installed'}</summary>
      <div className="cf-ad-trigger">
        <SelectField<TriggerFileFormat> label="Format" value={current.format} options={FORMATS} disabled={disabled}
          hint={FORMAT_HINTS[current.format]} onChange={(format) => set({ format })} />
        {markerWarning(current.format, fields.data ?? []) && (
          <div data-testid="trigger-marker-warning"><Notice tone="danger">{markerWarning(current.format, fields.data ?? [])}</Notice></div>
        )}
        <TextField label="File name or pattern" required mono value={current.pattern} maxLength={120} disabled={disabled}
          hint="For example manifest.json, *.xml or *.lck. Exactly one file in a drop may match; it is put in the folder last."
          onChange={(pattern) => set({ pattern })} />
        {paths && (
          <>
            <fieldset className="cf-ad-fieldset">
              <legend>Case fields</legend>
              {(fields.data ?? []).length === 0 && <p className="cf-ad-hint">This entity has no case fields yet.</p>}
              {(fields.data ?? []).map((f) => (
                <TextField key={f.key} label={f.label} mono value={current.fields[f.key] ?? ''} maxLength={500} disabled={disabled}
                  hint={f.sensitive ? 'Sensitive: a Test shows only whether it was found.' : undefined}
                  onChange={(v) => set({ fields: { ...current.fields, [f.key]: v } })} />
              ))}
            </fieldset>
            <fieldset className="cf-ad-fieldset">
              <legend>Files</legend>
              {path('List of files', 'filesPath', 'Empty: every PDF in the drop. When set, a PDF the list does not name refuses the drop.')}
              {path('File name, in each entry', 'fileNamePath', 'Empty: the entry itself is the name.')}
              {path("Sender's document id, in each entry", 'documentIdPath')}
              {path('Replaces, in each entry', 'replacesPath')}
            </fieldset>
            <fieldset className="cf-ad-fieldset">
              <legend>Priority and level</legend>
              {path('Priority', 'priorityPath', 'Not found: the folder’s default priority.')}
              <WordsField label="Priority words" value={priorityText ?? formatWords(d.priorityWords)} disabled={disabled}
                hint="One per line, for example RUSH = URGENT. Ours: URGENT, NORMAL, LOW." onChange={(t) => { setPriorityText(t); setResult(null); }} />
              {path('Level', 'levelPath', 'Not found: the folder’s level.')}
              <WordsField label="Level words" value={levelText ?? formatWords(d.levelWords)} disabled={disabled}
                hint="One per line, for example Restricted = CONFIDENTIAL. Ours: STANDARD, CONFIDENTIAL, HIGHLY_CONFIDENTIAL." onChange={(t) => { setLevelText(t); setResult(null); }} />
            </fieldset>
            <fieldset className="cf-ad-fieldset">
              <legend>Entity check</legend>
              {path('Value to check', 'entityCheckPath', 'A file whose value differs is refused (LV-INT-039), never sent elsewhere.')}
              <TextField label="Must equal" value={current.entityCheckValue ?? ''} maxLength={500} disabled={disabled}
                onChange={(entityCheckValue) => set({ entityCheckValue })} />
            </fieldset>
          </>
        )}
        <div className="cf-ad-inline-actions">
          <button type="button" className="cf-btn" data-size="sm" data-variant="primary" disabled={disabled || !dirty} onClick={() => void save()}>
            {busy === 'save' && <Spinner label="Saving" />}Save as a new version
          </button>
          {dirty && <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={disabled}
            onClick={() => { setDraft(null); setPriorityText(null); setLevelText(null); setResult(null); }}>Undo changes</button>}
        </div>
        {current.format !== 'LEXAVAULT_JSON' && (
          <div className="cf-ad-trigger-test">
            <WordsField label="Sample trigger file" value={sample} disabled={disabled} rows={6}
              hint="Paste a sample. It is read with the settings above; nothing is saved and no case is made." onChange={(t) => { setSample(t); setResult(null); }} />
            <button type="button" className="cf-btn" data-size="sm" disabled={disabled} onClick={() => void test()}>
              {busy === 'test' && <Spinner label="Testing" />}Test
            </button>
            {result && (
              <ul className="cf-ad-trigger-result" aria-label="Test result" data-testid="trigger-test-result">
                {testLines(result, fields.data ?? []).map((line) => <li key={line}>{line}</li>)}
              </ul>
            )}
          </div>
        )}
        {(versions.data ?? []).length > 0 && (
          <details className="cf-disclosure">
            <summary>Versions</summary>
            <ul className="cf-ad-trigger-versions">
              {(versions.data ?? []).map((v) => (
                <li key={v.version ?? 0}>
                  <span>{versionLine(v)} · {when(v.createdAt ?? null)}</span>
                  {v.version !== saved.data?.version && v.version != null && (
                    <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={disabled}
                      onClick={() => void goBack(v.version as number)}>{busy === v.version && <Spinner label="Restoring" />}Go back to this</button>
                  )}
                </li>
              ))}
            </ul>
          </details>
        )}
      </div>
    </details>
  );
}

function WordsField({ label, value, onChange, hint, disabled, rows = 3 }: {
  label: string; value: string; onChange: (v: string) => void; hint?: string; disabled?: boolean; rows?: number;
}) {
  const id = useId();
  return (
    <div className="cf-field">
      <label htmlFor={id}><span>{label}</span><span className="cf-field-opt">Optional</span></label>
      <textarea id={id} className="cf-ad-mono" rows={rows} value={value} disabled={disabled} aria-describedby={hint ? `${id}-hint` : undefined}
        onChange={(e) => onChange(e.target.value)} />
      {hint && <span id={`${id}-hint`} className="cf-field-hint">{hint}</span>}
    </div>
  );
}
