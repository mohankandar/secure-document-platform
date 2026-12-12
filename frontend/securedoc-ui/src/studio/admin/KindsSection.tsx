import { useState } from 'react';
import type { KindEntry, KindsList } from '../../types';
import { Notice } from '../atoms';
import { ConfirmDialog, SelectField, Toggle } from './shared';
import {
  KINDS_WORDS, atSuggestions, kindGroups, lastFourAllowed, needsResponsibility, presetRows, setKind, setLastFour, setPreset,
  toSuggestions, unknownKinds, whoseText, nameOf, type KindValues,
} from './kindsRules';

/**
 * Task 0322: "What is redacted", drawn from the kinds list (task 0317). Presets, then every kind in its group with its
 * switch, our suggestion and, where it applies, what stays visible. Nothing here names a kind: a kind added as data
 * appears with its switch.
 */
export default function KindsSection<T extends KindValues>({ list, values, set }: {
  list: KindsList;
  values: T;
  set: (v: T) => void;
}) {
  const [asking, setAsking] = useState<KindEntry | null>(null);
  const unknown = unknownKinds(list, values);
  const turn = (kind: KindEntry, on: boolean) => {
    if (needsResponsibility(kind, on)) setAsking(kind);
    else set(setKind(list, values, kind.key, on));
  };
  return (
    <>
      <fieldset className="cf-ad-fieldset" data-testid="kinds-presets">
        <legend>{KINDS_WORDS.presetsHeading}</legend>
        <div className="cf-ad-list">
          {presetRows(list, values).map((row) => row.kind === 'coming' ? (
            <div key={row.key} className="cf-ad-kind-coming" data-testid="preset-coming">
              <Toggle label={`${row.name} · ${KINDS_WORDS.coming}`} checked={false} disabled onChange={() => undefined} />
            </div>
          ) : (
            <div key={row.preset.key}>
              <Toggle label={row.reworked ? `${row.name} · ${KINDS_WORDS.reworked}` : row.name}
                hint={`${row.preset.covers} ${KINDS_WORDS.notCovered} ${row.preset.notCovered}`} checked={row.on}
                onChange={(v) => set(setPreset(values, row.preset, v))} />
              {row.turnedOff.length > 0 && <p className="cf-ad-hint cf-ad-pack-off">{KINDS_WORDS.turnedOffByYou} {row.turnedOff.join(', ')}</p>}
              {row.suggested.length > 0 && <p className="cf-ad-hint cf-ad-pack-off">{KINDS_WORDS.suggestedWith} {row.suggested.join(', ')}</p>}
            </div>
          ))}
        </div>
        <p className="cf-ad-hint">{KINDS_WORDS.presetsHint}</p>
      </fieldset>
      <fieldset className="cf-ad-fieldset" data-testid="kinds-list">
        <legend>{KINDS_WORDS.kindsHeading}</legend>
        <div className="cf-ad-kinds-actions">
          <button type="button" className="cf-btn" data-size="sm" disabled={atSuggestions(list, values)}
            onClick={() => set(toSuggestions(list, values))}>{KINDS_WORDS.useSuggestions}</button>
          <span className="cf-ad-hint">{KINDS_WORDS.useSuggestionsHint}</span>
        </div>
        {kindGroups(list, values).map((g) => (
          <div key={g.key} className="cf-ad-kind-group" role="group" aria-label={g.name}>
            <h4 className="cf-ad-kind-group-name">{g.name}</h4>
            {g.rows.map(({ kind, on, differs, keepLastFour }) => (
              <div key={kind.key} className="cf-ad-kind" data-testid="kind-row" data-kind={kind.key}>
                <Toggle label={kind.name} hint={[kind.finds, whoseText(kind.whose)].filter(Boolean).join(' · ')}
                  checked={on} disabled={kind.locked} onChange={(v) => turn(kind, v)} />
                <span className="cf-ad-kind-suggest" data-differs={differs || undefined}>
                  {kind.suggested ? KINDS_WORDS.suggestOn : KINDS_WORDS.suggestOff}{differs && ` · ${KINDS_WORDS.differs}`}
                </span>
                {on && lastFourAllowed(kind) && (
                  <SelectField label={`${kind.name}: what stays visible`} value={keepLastFour ? 'last-four' : 'remove'}
                    options={[['remove', KINDS_WORDS.styleRemove], ['last-four', KINDS_WORDS.styleLastFour]] as ['remove' | 'last-four', string][]}
                    onChange={(v) => set(setLastFour(values, kind.key, v === 'last-four'))} />
                )}
              </div>
            ))}
          </div>
        ))}
        {unknown.length > 0 && <p className="cf-ad-warn">{KINDS_WORDS.unknown(unknown.map((k) => nameOf(list, k)).join(', '))}</p>}
        <p className="cf-ad-hint" data-testid="kinds-list-version">{KINDS_WORDS.listVersion(list.listVersion)}</p>
      </fieldset>
      <ConfirmDialog open={!!asking} title={KINDS_WORDS.responsibilityTitle} danger
        facts={asking ? [['Kind', asking.name]] : []}
        consequence={asking ? <Notice tone="mark">{KINDS_WORDS.responsibility(asking.name)}</Notice> : null}
        confirmLabel={KINDS_WORDS.responsibilityConfirm}
        onConfirm={() => { if (asking) set(setKind(list, values, asking.key, false)); setAsking(null); }}
        onCancel={() => setAsking(null)} />
    </>
  );
}
