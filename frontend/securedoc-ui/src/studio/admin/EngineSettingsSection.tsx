import { useState, type FormEvent } from 'react';
import useSWR from 'swr';
import { apiClient } from '../../api/client';
import type { EngineSettings } from '../../types';
import { errorMessage } from '../data';
import { Notice, Spinner } from '../atoms';
import { useToast } from '../toast';
import { Loading, SelectField, when } from './shared';
import { REACHES, choiceName, choiceSentence, engineChanges, lastProvenText, orderedRows, savedByText, valueText } from './engineRules';

/**
 * Admin › Platform operations › Engine settings (task 0351). Platform Operations only. The swappable parts of the
 * engine, each with its value and default; a change writes new settings, which reach new cases only.
 */
export default function EngineSettingsSection() {
  const toast = useToast();
  const { data, error, mutate, isValidating } = useSWR<EngineSettings>('engine-settings', () => apiClient.getEngineSettings(), { revalidateOnFocus: false });
  const [edits, setEdits] = useState<Record<string, string> | null>(null);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  if (!data) return <Loading error={error} retry={() => mutate()} label="Engine settings" />;
  const rows = orderedRows(data.choices);
  const changeable = rows.filter((r) => r.changeable);

  function startEditing() {
    setFormError('');
    setEdits(Object.fromEntries(changeable.map((r) => [r.name, r.value])));
  }

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!edits || !data) return;
    const changes = engineChanges(rows, edits);
    if (Object.keys(changes).length === 0) { setEdits(null); return; }
    setSaving(true);
    try {
      await mutate(await apiClient.changeEngineSettings(data.profileId, changes), { revalidate: false });
      setEdits(null);
      toast('Engine settings saved. New cases use them; running cases finish as they started.');
    } catch (err) {
      setFormError(errorMessage(err, "The engine settings couldn't be saved. Nothing was changed."));
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="cf-ad-card" aria-labelledby="cf-en-head">
      <header className="cf-ad-card-head">
        <div>
          <h2 id="cf-en-head">Engine settings</h2>
          <p>{REACHES} Saved {when(data.savedAt)} by {savedByText(data.savedBy)}.</p>
        </div>
        <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" disabled={isValidating || saving} onClick={() => mutate()}>Refresh</button>
      </header>

      <div className="cf-ad-table-wrap">
        <table className="cf-ad-table cf-ad-table-left">
          <thead><tr><th scope="col">Part</th><th scope="col">What it does</th><th scope="col">Now</th><th scope="col">Default</th><th scope="col">Last proven</th></tr></thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.name}>
                <th scope="row">{choiceName(r.name)}</th>
                <td>{choiceSentence(r.name)}{!r.changeable && r.whyNot && <span className="cf-ad-hint"> {r.whyNot}</span>}</td>
                <td className="cf-ad-mono">{valueText(r.value)}</td>
                <td className="cf-ad-mono">{valueText(r.defaultValue)}</td>
                <td>{lastProvenText(r.lastProven)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {edits ? (
        <form className="cf-ad-form cf-ad-block" onSubmit={save} noValidate aria-labelledby="cf-en-edit">
          <h3 id="cf-en-edit" className="cf-ad-block-title">Change the engine settings</h3>
          <p className="cf-ad-hint">{REACHES}</p>
          <div className="cf-ad-grid">
            {changeable.map((r) => {
              const options = [...new Set([r.value, ...r.offered])].map((v) => [v, valueText(v)] as [string, string]);
              return (
                <SelectField key={r.name} label={choiceName(r.name)} value={edits[r.name] ?? r.value} options={options}
                  onChange={(v) => setEdits({ ...edits, [r.name]: v })} hint={`Default: ${valueText(r.defaultValue)}`} disabled={saving} />
              );
            })}
          </div>
          {formError && <Notice tone="danger">{formError}</Notice>}
          <div className="cf-ad-card-foot">
            <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" disabled={saving} onClick={() => setEdits(null)}>Cancel</button>
            <button type="submit" className="cf-btn" data-variant="solid" data-size="sm" disabled={saving}>{saving && <Spinner label="Saving" />}Save engine settings</button>
          </div>
        </form>
      ) : (
        <div className="cf-ad-card-foot cf-ad-foot-left">
          <button type="button" className="cf-btn" data-size="sm" onClick={startEditing} disabled={changeable.length === 0}>Change engine settings</button>
          <span className="cf-ad-hint">The safety checks (burn check, the manager's checklist, the ID code-line check) are always on.</span>
        </div>
      )}
    </section>
  );
}
