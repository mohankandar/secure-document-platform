import { useId, useRef, useState } from 'react';
import useSWR from 'swr';
import { apiClient } from '../../api/client';
import type {
  MappableField, TriggerDiscovery, TriggerFileFormat, TriggerMapping, TriggerMappingTestResult, TriggerReadinessMode, TriggerRows,
} from '../../types';
import { errorMessage } from '../data';
import { Notice, Spinner } from '../atoms';
import { useToast } from '../toast';
import { OptionalInt, SelectField, TextField, when } from './shared';
import {
  DEFAULT_LAYOUT, DEFAULT_READINESS, DELIMITERS, FORMATS, FORMAT_HINTS, READINESS, READINESS_HINTS, ROWS, applyDiscovery,
  changed, discoveryLine, fieldOptions, fileListOptions, fileNameOptions, formatWords, hasEntries, markerWarning, parseWords, readsPaths,
  readsRows, dropNames, testLines, toBase64, toSend, versionLine,
} from './triggerMappingRules';

/** The largest example or Test file sent (the server's own limit, 1 MiB). */
const MAX_FILE = 1024 * 1024;

/**
 * Task 0293: how this entity watched folder finds and reads its trigger file (IT Administrator). Every save is a new
 * version; Go back makes a new version equal to an earlier one. Test reads a sample and stores nothing.
 *
 * Task 0304: "Start from an example" reads the sender's own file (nothing stored) and lists its fields, so the admin
 * picks them instead of typing paths; the typed paths stay under "Advanced". Every format, its layout, and when a drop
 * is ready (a marker, a lock, a settle time).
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
  const [dropText, setDropText] = useState('');
  const [result, setResult] = useState<TriggerMappingTestResult | null>(null);
  const [busy, setBusy] = useState<null | 'save' | 'test' | 'discover' | number>(null);
  const [discovery, setDiscovery] = useState<TriggerDiscovery | null>(null);
  const [testFile, setTestFile] = useState<{ name: string; base64: string } | null>(null);
  const exampleInput = useRef<HTMLInputElement>(null);
  const testInput = useRef<HTMLInputElement>(null);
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

  /** A chosen file's bytes as base64, or null (too large: said, never sent). */
  async function readFile(file: File | undefined): Promise<string | null> {
    if (!file) return null;
    if (file.size > MAX_FILE) {
      toast('That file is over the 1 MiB limit for a trigger file.', 'danger');
      return null;
    }
    return toBase64(new Uint8Array(await file.arrayBuffer()));
  }

  async function startFromExample(file: File | undefined) {
    const base64 = await readFile(file);
    if (!base64) return;
    setBusy('discover');
    try {
      const found = await apiClient.discoverTriggerMapping(connectionId, base64);
      setDiscovery(found);
      setDraft(applyDiscovery(current, found, fields.data ?? [], file?.name));
      setPriorityText(null); setLevelText(null); setResult(null);
      toast(discoveryLine(found));
    } catch (e) {
      toast(errorMessage(e, "The example couldn't be read."), 'danger');
    } finally {
      setBusy(null);
      if (exampleInput.current) exampleInput.current.value = '';
    }
  }

  async function test() {
    setBusy('test');
    try {
      setResult(await apiClient.testTriggerMapping(connectionId, toSend(current), testFile ?? sample, dropNames(dropText)));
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
  // Pickers when an example of this format was read this time; typed paths otherwise (and under Advanced).
  const picking = discovery !== null && discovery.format === current.format && paths;
  const pick = (label: string, value: string | null | undefined, options: [string, string][], onChange: (v: string) => void, hint?: string) => {
    const v = value ?? '';
    const all: [string, string][] = v && !options.some(([o]) => o === v) ? [...options, [v, `Typed: ${v}`]] : options;
    return <SelectField<string> label={label} value={v} options={all} disabled={disabled} hint={hint} onChange={onChange} />;
  };
  const single = picking ? fieldOptions(discovery, false) : [];
  const layout = { ...DEFAULT_LAYOUT, ...(current.layout ?? {}) };
  const readiness = { ...DEFAULT_READINESS, ...(current.readiness ?? {}) };
  const setLayout = (patch: Partial<typeof layout>) => set({ layout: { ...layout, ...patch } });
  const setReadiness = (patch: Partial<typeof readiness>) => set({ readiness: { ...readiness, ...patch } });

  const typedPaths = (suffix: string) => (
    <>
      <fieldset className="cf-ad-fieldset">
        <legend>Case fields</legend>
        {(fields.data ?? []).length === 0 && <p className="cf-ad-hint">This entity has no case fields yet.</p>}
        {(fields.data ?? []).map((f) => (
          <TextField key={f.key} label={`${f.label}${suffix}`} mono value={current.fields[f.key] ?? ''} maxLength={500} disabled={disabled}
            hint={f.sensitive ? 'Sensitive: a Test shows only whether it was found.' : undefined}
            onChange={(v) => set({ fields: { ...current.fields, [f.key]: v } })} />
        ))}
      </fieldset>
      <fieldset className="cf-ad-fieldset">
        <legend>Files</legend>
        {path(`List of files${suffix}`, 'filesPath', readsRows(current.format)
          ? 'The column with the file name. Empty: every PDF in the drop. When set, a PDF the list does not name refuses the drop.'
          : 'Empty: every PDF in the drop. When set, a PDF the list does not name refuses the drop.')}
        {hasEntries(current.format) && path(`File name, in each entry${suffix}`, 'fileNamePath', 'Empty: the entry itself is the name.')}
        {current.format !== 'KEY_VALUE' && path(`Sender's document id, in each entry${suffix}`, 'documentIdPath')}
        {current.format !== 'KEY_VALUE' && path(`Replaces, in each entry${suffix}`, 'replacesPath')}
      </fieldset>
      <fieldset className="cf-ad-fieldset">
        <legend>Priority, level and entity check</legend>
        {path(`Priority${suffix}`, 'priorityPath', 'Not found: the folder’s default priority.')}
        {path(`Level${suffix}`, 'levelPath', 'Not found: the folder’s level.')}
        {path(`Value to check${suffix}`, 'entityCheckPath', 'A file whose value differs is refused (LV-INT-039), never sent elsewhere.')}
      </fieldset>
    </>
  );

  return (
    <details className="cf-disclosure" data-testid="trigger-file-settings">
      <summary>Trigger file{saved.data.version ? ` · version ${saved.data.version}` : ' · as installed'}</summary>
      <div className="cf-ad-trigger">
        <div className="cf-ad-inline-actions">
          <input ref={exampleInput} type="file" hidden aria-label="Example trigger file" data-testid="trigger-example-input"
            onChange={(e) => void startFromExample(e.target.files?.[0])} />
          <button type="button" className="cf-btn" data-size="sm" disabled={disabled} onClick={() => exampleInput.current?.click()}>
            {busy === 'discover' && <Spinner label="Reading" />}Start from an example
          </button>
          <span className="cf-ad-hint">Choose one of the sender's own trigger files. It is read once and not kept; you then pick its fields.</span>
        </div>
        {discovery && <div data-testid="trigger-discovery"><Notice>{discoveryLine(discovery)}</Notice></div>}
        <SelectField<TriggerFileFormat> label="Format" value={current.format} options={FORMATS} disabled={disabled}
          hint={FORMAT_HINTS[current.format]} onChange={(format) => set({ format })} />
        {markerWarning(current.format, fields.data ?? []) && (
          <div data-testid="trigger-marker-warning"><Notice tone="danger">{markerWarning(current.format, fields.data ?? [])}</Notice></div>
        )}
        <TextField label="File name or pattern" required mono value={current.pattern} maxLength={120} disabled={disabled}
          hint="For example manifest.json, *.xml, *.csv or *.lck. Exactly one file in a drop may match; it is put in the folder last."
          onChange={(pattern) => set({ pattern })} />
        {(readsRows(current.format) || current.format === 'KEY_VALUE') && (
          <fieldset className="cf-ad-fieldset">
            <legend>Layout</legend>
            {current.format === 'DELIMITED' && (
              <SelectField<string> label="Delimiter" value={layout.delimiter ?? ','} disabled={disabled}
                options={DELIMITERS.some(([d]) => d === layout.delimiter) ? DELIMITERS : [...DELIMITERS, [layout.delimiter ?? ',', `Other: ${layout.delimiter}`]]}
                onChange={(delimiter) => setLayout({ delimiter })} />
            )}
            {readsRows(current.format) && (
              <>
                <label className="cf-ad-ack"><input type="checkbox" checked={!!layout.header} disabled={disabled}
                  onChange={(e) => setLayout({ header: e.target.checked })} /> The first {current.format === 'FIXED_WIDTH' ? 'line' : 'row'} holds the column names</label>
                <SelectField<TriggerRows> label="Rows" value={layout.rows ?? 'PER_DOCUMENT'} options={ROWS} disabled={disabled}
                  hint="One row per document: a file whose rows disagree on a case field is refused (LV-INT-031)."
                  onChange={(rows) => setLayout({ rows })} />
              </>
            )}
            {(current.format === 'KEY_VALUE' || layout.rows === 'ONE_ROW') && (
              <TextField label="Separator in a list of files" mono value={layout.listSeparator ?? ';'} maxLength={3} disabled={disabled}
                hint="For example a.pdf;b.pdf." onChange={(listSeparator) => setLayout({ listSeparator })} />
            )}
          </fieldset>
        )}
        {picking && (
          <>
            <fieldset className="cf-ad-fieldset" data-testid="trigger-pickers">
              <legend>Case fields, from the example</legend>
              {(fields.data ?? []).length === 0 && <p className="cf-ad-hint">This entity has no case fields yet.</p>}
              {(fields.data ?? []).map((f) => (
                <div key={f.key}>{pick(f.label, current.fields[f.key], fieldOptions(discovery, f.sensitive),
                  (v) => set({ fields: { ...current.fields, [f.key]: v } }),
                  f.sensitive ? 'Sensitive: only the shape of a value is shown, and a Test shows only whether it was found.' : undefined)}</div>
              ))}
            </fieldset>
            <fieldset className="cf-ad-fieldset">
              <legend>Files, from the example</legend>
              {pick('List of files', current.filesPath, fileListOptions(discovery), (filesPath) => set({ filesPath, fileNamePath: null }),
                'When set, a PDF the list does not name refuses the drop.')}
              {hasEntries(current.format) && current.filesPath
                && pick('File name, in each entry', current.fileNamePath, fileNameOptions(discovery, current.filesPath), (fileNamePath) => set({ fileNamePath }))}
            </fieldset>
            <fieldset className="cf-ad-fieldset">
              <legend>Priority, level and entity check, from the example</legend>
              {pick('Priority', current.priorityPath, single, (priorityPath) => set({ priorityPath }), 'Not found: the folder’s default priority.')}
              {pick('Level', current.levelPath, single, (levelPath) => set({ levelPath }), 'Not found: the folder’s level.')}
              {pick('Value to check', current.entityCheckPath, single, (entityCheckPath) => set({ entityCheckPath }),
                'A file whose value differs is refused (LV-INT-039), never sent elsewhere.')}
            </fieldset>
          </>
        )}
        {paths && (
          <>
            {picking
              ? <details className="cf-disclosure"><summary>Advanced: typed paths</summary>{typedPaths(' (typed path)')}</details>
              : typedPaths('')}
            {!picking && (
              <p className="cf-ad-hint">Start from an example to pick these from the sender's file instead of typing them.</p>
            )}
            <fieldset className="cf-ad-fieldset">
              <legend>Words and the value to check</legend>
              <WordsField label="Priority words" value={priorityText ?? formatWords(d.priorityWords)} disabled={disabled}
                hint="One per line, for example RUSH = URGENT. Ours: URGENT, NORMAL, LOW." onChange={(t) => { setPriorityText(t); setResult(null); }} />
              <WordsField label="Level words" value={levelText ?? formatWords(d.levelWords)} disabled={disabled}
                hint="One per line, for example Restricted = CONFIDENTIAL. Ours: STANDARD, CONFIDENTIAL, HIGHLY_CONFIDENTIAL." onChange={(t) => { setLevelText(t); setResult(null); }} />
              <TextField label="Must equal" value={current.entityCheckValue ?? ''} maxLength={500} disabled={disabled}
                hint="The value the entity check must find." onChange={(entityCheckValue) => set({ entityCheckValue })} />
            </fieldset>
          </>
        )}
        <fieldset className="cf-ad-fieldset" data-testid="trigger-readiness">
          <legend>When a drop is ready</legend>
          <SelectField<TriggerReadinessMode> label="Take the drop" value={readiness.mode} options={READINESS} disabled={disabled}
            hint={READINESS_HINTS[readiness.mode]} onChange={(mode) => setReadiness({ mode })} />
          {readiness.mode !== 'TRIGGER' && (
            <TextField label={readiness.mode === 'LOCK_WHILE_WRITING' ? 'Lock file name or pattern' : 'Completion marker name or pattern'} required mono
              value={readiness.pattern ?? ''} maxLength={120} disabled={disabled}
              hint="Any extension, for example *.done, *.ok, ready.txt or *.lck. Never *.pdf." onChange={(pattern) => setReadiness({ pattern })} />
          )}
          <OptionalInt label="Settle time (seconds)" value={readiness.settleSeconds || null} min={10} max={3600} disabled={disabled}
            hint={readiness.mode === 'LOCK_WHILE_WRITING' ? 'Needed with a lock: 60 by default, 10 to 3600.'
              : 'Optional: wait until nothing in the drop has changed for this long (10 to 3600).'}
            onChange={(v) => setReadiness({ settleSeconds: v ?? 0 })} />
        </fieldset>
        <div className="cf-ad-inline-actions">
          <button type="button" className="cf-btn" data-size="sm" data-variant="primary" disabled={disabled || !dirty} onClick={() => void save()}>
            {busy === 'save' && <Spinner label="Saving" />}Save as a new version
          </button>
          {dirty && <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={disabled}
            onClick={() => { setDraft(null); setPriorityText(null); setLevelText(null); setResult(null); setDiscovery(null); }}>Undo changes</button>}
        </div>
        {current.format !== 'LEXAVAULT_JSON' && (
          <div className="cf-ad-trigger-test">
            <WordsField label="Sample trigger file" value={sample} disabled={disabled || testFile !== null} rows={6}
              hint="Paste a sample, or test with a file. It is read with the settings above; nothing is saved and no case is made."
              onChange={(t) => { setSample(t); setResult(null); }} />
            <WordsField label="Names in a drop (optional)" value={dropText} disabled={disabled} rows={3}
              hint="One per line, for example a.pdf, batch.xml, batch.xml.done. Test then says whether such a drop would be taken now or would wait."
              onChange={(t) => { setDropText(t); setResult(null); }} />
            <div className="cf-ad-inline-actions">
              <input ref={testInput} type="file" hidden aria-label="Test file" data-testid="trigger-test-input"
                onChange={(e) => { const file = e.target.files?.[0]; void readFile(file).then((b64) => { setTestFile(b64 && file ? { name: file.name, base64: b64 } : null); setResult(null); }); }} />
              <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={disabled} onClick={() => testInput.current?.click()}>
                Test with a file
              </button>
              {testFile && (
                <>
                  <span className="cf-ad-hint" data-testid="trigger-test-file">{testFile.name}</span>
                  <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={disabled}
                    onClick={() => { setTestFile(null); setResult(null); if (testInput.current) testInput.current.value = ''; }}>Use the pasted sample</button>
                </>
              )}
              <button type="button" className="cf-btn" data-size="sm" disabled={disabled} onClick={() => void test()}>
                {busy === 'test' && <Spinner label="Testing" />}Test
              </button>
            </div>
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
