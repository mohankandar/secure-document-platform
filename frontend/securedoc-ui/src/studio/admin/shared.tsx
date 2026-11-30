import { useEffect, useId, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import useSWR from 'swr';
import { apiClient } from '../../api/client';
import type { BusinessAdminConfiguration } from '../../types';
import { errorMessage } from '../data';
import { Notice, Spinner } from '../atoms';
import { LoadErrorCard, checked, isRecord } from '../failure';
import { useToast } from '../toast';
import { useUnsavedWork } from '../unsavedWork';
import { durationText, pickUnit, toBase, type Unit } from './adminRules';
import { HelpTip } from './HelpTip';
import type { HelpKey } from './helpTexts';

export function useBusinessAdmin() {
  return useSWR<BusinessAdminConfiguration>('business-admin', () => checked('GET /business-admin/configuration', apiClient.getBusinessAdminConfiguration(), isBusinessAdminConfiguration), { revalidateOnFocus: false });
}

/** The parts of the configuration every admin card reads; anything else is an answer the screen does not understand. */
function isBusinessAdminConfiguration(v: unknown): boolean {
  if (!isRecord(v)) return false;
  const policy = v.sensitiveDataPolicy;
  return Array.isArray(v.identifiers) && Array.isArray(v.dashboardColumns)
    && isRecord(policy) && Array.isArray(policy.enabledEntityTypes)
    && isRecord(v.lifecyclePolicy)
    && isRecord(v.reportingConfiguration) && Array.isArray(v.reportingConfiguration.dimensions);
}

export function Loading({ error, retry, label, request }: { error?: unknown; retry: () => void; label: string; request?: string }) {
  if (error) return <LoadErrorCard title={`${label} couldn't be loaded`} error={error} request={request} onRetry={retry} />;
  return <div className="cf-center"><Spinner label={`Loading ${label.toLowerCase()}`} /></div>;
}

/**
 * A form card with explicit dirty state. Save is only enabled when the draft differs
 * from what the server returned; Reset discards local edits.
 */
/** What a card's own footer gets (U023): the draft, whether it changed, and the card's save and reset. */
export interface SettingsCardFooter<T> { draft: T; dirty: boolean; saving: boolean; save: () => Promise<void>; reset: () => void }

export function SettingsCard<T>({ title, help, description, value, children, onSave, savedMessage, footer, invalid }: {
  title: string;
  /** U026: the "?" note next to the title (helpTexts.ts). */
  help?: HelpKey;
  description?: string;
  value: T;
  children: (draft: T, set: (next: T) => void) => ReactNode;
  onSave: (draft: T) => Promise<unknown>;
  savedMessage: string;
  /** Replaces the standard Reset / Save changes buttons. */
  footer?: (card: SettingsCardFooter<T>) => ReactNode;
  /** U024: true while the draft holds a value the card marks as wrong; Save stays disabled until it is fixed. */
  invalid?: (draft: T) => boolean;
}) {
  const toast = useToast();
  const [draft, setDraft] = useState<T>(value);
  // Task 0132 (D4): the draft follows the saved value only when its content changes. A new object with the same content
  // (another card saved, or a card that builds its value on every render) no longer throws away unsaved changes.
  const [baseline, setBaseline] = useState(() => JSON.stringify(value));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const saved = JSON.stringify(value);
  if (saved !== baseline) {
    setBaseline(saved);
    setDraft(value);
  }
  const dirty = JSON.stringify(draft) !== saved;
  const blocked = invalid?.(draft) ?? false;
  // Task 0132 (D4): leaving the screen with unsaved changes asks first, and can save them with this card's own save.
  useUnsavedWork(dirty || saving, dirty && !blocked ? save : undefined);

  function reset() { setDraft(value); setError(null); }

  async function save(): Promise<boolean> {
    setSaving(true);
    setError(null);
    try {
      await onSave(draft);
      toast(savedMessage);
      return true;
    } catch (e) {
      setError(errorMessage(e, 'The change could not be saved.'));
      return false;
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="cf-ad-card" aria-label={title}>
      <header className="cf-ad-card-head">
        <div>
          <div className="cf-ad-title"><h2>{title}</h2>{help && <HelpTip topic={help} />}</div>
          {description && <p>{description}</p>}
        </div>
        {dirty && <span className="cf-ad-dirty">Unsaved</span>}
      </header>
      <div className="cf-ad-card-body">{children(draft, setDraft)}</div>
      {error && <Notice tone="danger">{error}</Notice>}
      <footer className="cf-ad-card-foot" data-dirty={dirty || undefined}>
        {/* Task 0132 (D4): said next to Save changes, not only as the tag at the top. */}
        {dirty && <p className="cf-ad-unsaved">Unsaved changes: nothing is saved until you choose Save changes.</p>}
        {footer ? footer({ draft, dirty, saving, save: async () => { await save(); }, reset }) : (
          <>
            <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" disabled={!dirty || saving} onClick={reset}>Reset</button>
            <button type="button" className="cf-btn" data-variant="solid" data-size="sm" disabled={!dirty || saving || blocked} onClick={save}>
              {saving && <Spinner label="Saving" />}Save changes
            </button>
          </>
        )}
      </footer>
    </section>
  );
}

export function Toggle({ label, checked, onChange, hint, disabled, help }: { label: string; checked: boolean; onChange: (v: boolean) => void; hint?: string; disabled?: boolean; help?: HelpKey }) {
  const toggle = (
    <label className="cf-ad-toggle">
      <input type="checkbox" role="switch" checked={checked} disabled={disabled} onChange={(e) => onChange(e.target.checked)} />
      <span className="cf-ad-toggle-track" aria-hidden="true" />
      <span className="cf-ad-toggle-text">
        <span>{label}</span>
        {hint && <span className="cf-ad-hint">{hint}</span>}
      </span>
    </label>
  );
  // The "?" sits beside the switch, outside its label, so it does not toggle it.
  return help ? <div className="cf-ad-toggle-help">{toggle}<HelpTip topic={help} /></div> : toggle;
}

export function NumberField({ label, value, onChange, min, max, step = 1, suffix, hint }: {
  label: string; value: number; onChange: (v: number) => void; min?: number; max?: number; step?: number; suffix?: string; hint?: string;
}) {
  const id = useId();
  const invalid = Number.isNaN(value) || (min !== undefined && value < min) || (max !== undefined && value > max);
  return (
    <div className="cf-field cf-ad-number" data-invalid={invalid || undefined}>
      <label htmlFor={id}>
        <span>{label}</span>
        {suffix && <span className="cf-field-opt">{suffix}</span>}
      </label>
      <input id={id} type="number" inputMode="decimal" value={Number.isNaN(value) ? '' : value} min={min} max={max} step={step} onChange={(e) => onChange(e.target.valueAsNumber)} aria-invalid={invalid || undefined} aria-describedby={`${id}-hint`} />
      <span id={`${id}-hint`} className="cf-field-hint">{invalid ? `Enter a value${min !== undefined ? ` from ${min}` : ''}${max !== undefined ? ` to ${max}` : ''}.` : hint}</span>
    </div>
  );
}

/**
 * A duration stored in one unit (hours or minutes) and typed in a unit people use (UI task U007): it opens in the
 * largest unit the stored value is a whole number of, and the person can change the unit. What is typed must be a
 * whole number of the stored unit; anything else is marked, never rounded.
 */
export function DurationField({ label, value, onChange, units, min, max, hint, fixedUnit, inline, help }: {
  label: string; value: number; onChange: (base: number) => void; units: readonly Unit[];
  min?: number; max?: number; hint?: string; fixedUnit?: string; inline?: boolean; help?: HelpKey;
}) {
  const id = useId();
  const [unit, setUnit] = useState<Unit>(() => units.find((u) => u.name === fixedUnit) ?? pickUnit(value, units));
  const [typed, setTyped] = useState<number>(() => value / unit.factor);
  // Follow the stored value when it changes from outside (Reset, a save), keeping the unit the person chose.
  const [seen, setSeen] = useState(value);
  if (value !== seen && !(Number.isNaN(value) && Number.isNaN(seen))) {
    setSeen(value);
    if (!Number.isNaN(value)) setTyped(value / unit.factor);
  }
  const invalid = Number.isNaN(value) || (min !== undefined && value < min) || (max !== undefined && value > max);
  const change = (v: number, u: Unit) => { setTyped(v); const base = toBase(v, u); setSeen(base); onChange(base); };
  const unitName = (u: Unit) => (typed === 1 ? u.one : u.name);
  const control = (
    <span className="cf-ad-duration">
      <input id={id} type="number" inputMode="decimal" min={0} step="any" value={Number.isNaN(typed) ? '' : typed}
        aria-label={inline ? label : undefined} aria-invalid={invalid || undefined} aria-describedby={!inline || invalid ? `${id}-hint` : undefined}
        onChange={(e) => change(e.target.valueAsNumber, unit)} />
      {fixedUnit || units.length === 1
        ? <span className="cf-ad-duration-unit">{unitName(unit)}</span>
        : (
          <select aria-label={`${label}: unit`} value={unit.name}
            onChange={(e) => { const u = units.find((x) => x.name === e.target.value) ?? units[0]; setUnit(u); change(typed, u); }}>
            {units.map((u) => <option key={u.name} value={u.name}>{unitName(u)}</option>)}
          </select>
        )}
    </span>
  );
  const message = invalid
    ? `Enter a whole number of ${units[0].name}${min !== undefined ? ` from ${durationText(min, units)}` : ''}${max !== undefined ? ` up to ${durationText(max, units)}` : ''}.`
    : hint;
  if (inline) return <>{control}{invalid && <span id={`${id}-hint`} className="cf-ad-sentence-error">{label}: {message}</span>}</>;
  return (
    <div className="cf-field cf-ad-number" data-invalid={invalid || undefined}>
      <div className="cf-ad-title"><label htmlFor={id}><span>{label}</span></label>{help && <HelpTip topic={help} />}</div>
      {control}
      <span id={`${id}-hint`} className="cf-field-hint">{message}</span>
    </div>
  );
}

/** Side sheet built on the native modal <dialog>, so focus trapping and Escape come from the platform. */
export function Sheet({ open, title, description, onClose, children, footer, wide }: {
  open: boolean; title: string; description?: string; onClose: () => void; children: ReactNode; footer?: ReactNode; wide?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);
  // Task 0089: a sheet taken off the screen while open is closed first, so the browser gives focus back to the button that opened it.
  useLayoutEffect(() => {
    const d = ref.current;
    return () => { if (d?.open) d.close(); };
  }, []);
  return (
    <dialog ref={ref} className="cf-ad-sheet" data-wide={wide || undefined} aria-labelledby={titleId} onCancel={(e) => { e.preventDefault(); onClose(); }}>
      {open && (
        <div className="cf-ad-sheet-inner">
          <header className="cf-ad-sheet-head">
            <div>
              <h2 id={titleId}>{title}</h2>
              {description && <p>{description}</p>}
            </div>
            <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={onClose} aria-label="Close">Close</button>
          </header>
          <div className="cf-ad-sheet-body">{children}</div>
          {footer && <footer className="cf-ad-sheet-foot">{footer}</footer>}
        </div>
      )}
    </dialog>
  );
}

/**
 * Deliberate confirmation for high-impact operations. Shows the exact target facts and the
 * consequence; when `acknowledge` is set the confirm button stays disabled until it is ticked.
 */
export function ConfirmDialog({ open, title, facts, consequence, confirmLabel, confirmDisabled, danger, acknowledge, busy, error, onConfirm, onCancel }: {
  open: boolean; title: string; facts: [string, ReactNode][]; consequence: ReactNode; confirmLabel: string; confirmDisabled?: boolean; danger?: boolean;
  acknowledge?: string; busy?: boolean; error?: string | null; onConfirm: () => void; onCancel: () => void;
}) {
  const [ack, setAck] = useState(false);
  const [wasOpen, setWasOpen] = useState(open);
  if (open !== wasOpen) { setWasOpen(open); if (open) setAck(false); }
  return (
    <Sheet open={open} title={title} onClose={onCancel}
      footer={<>
        <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={onCancel} disabled={busy}>Cancel</button>
        <button type="button" className="cf-btn" data-variant={danger ? 'danger' : 'solid'} data-size="sm" disabled={busy || confirmDisabled || (!!acknowledge && !ack)} onClick={onConfirm}>
          {busy && <Spinner label="Working" />}{confirmLabel}
        </button>
      </>}
    >
      <dl className="cf-ad-facts">
        {facts.map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}
      </dl>
      <div className="cf-ad-consequence">{consequence}</div>
      {acknowledge && (
        <label className="cf-ad-ack"><input type="checkbox" checked={ack} onChange={(e) => setAck(e.target.checked)} /> {acknowledge}</label>
      )}
      {error && <Notice tone="danger">{error}</Notice>}
    </Sheet>
  );
}

export function TextField({ label, value, onChange, hint, placeholder, required, maxLength, type = 'text', disabled, invalid, mono }: {
  label: string; value: string; onChange: (v: string) => void; hint?: ReactNode; placeholder?: string; required?: boolean;
  maxLength?: number; type?: string; disabled?: boolean; invalid?: boolean; mono?: boolean;
}) {
  const id = useId();
  return (
    <div className="cf-field" data-invalid={invalid || undefined}>
      <label htmlFor={id}><span>{label}</span>{!required && <span className="cf-field-opt">Optional</span>}</label>
      <input id={id} type={type} value={value} placeholder={placeholder} maxLength={maxLength} disabled={disabled} aria-invalid={invalid || undefined}
        aria-required={required || undefined} aria-describedby={hint ? `${id}-hint` : undefined}
        className={mono ? 'cf-ad-mono' : undefined} onChange={(e) => onChange(e.target.value)} />
      {hint && <span id={`${id}-hint`} className="cf-field-hint">{hint}</span>}
    </div>
  );
}

export function SelectField<T extends string>({ label, value, options, onChange, hint, disabled }: {
  label: string; value: T; options: readonly (T | [T, string])[]; onChange: (v: T) => void; hint?: ReactNode; disabled?: boolean;
}) {
  const id = useId();
  return (
    <div className="cf-field">
      <label htmlFor={id}><span>{label}</span></label>
      <select id={id} value={value} disabled={disabled} aria-describedby={hint ? `${id}-hint` : undefined} onChange={(e) => onChange(e.target.value as T)}>
        {options.map((o) => { const [v, l] = Array.isArray(o) ? o : [o, humanize(o)]; return <option key={v} value={v}>{l}</option>; })}
      </select>
      {hint && <span id={`${id}-hint`} className="cf-field-hint">{hint}</span>}
    </div>
  );
}

/** Optional integer input: empty string means "not set" (null), matching the production request models. */
export function OptionalInt({ label, value, onChange, min, max, disabled, hint }: {
  label: string; value: number | null | undefined; onChange: (v: number | null) => void; min?: number; max?: number; disabled?: boolean; hint?: ReactNode;
}) {
  const id = useId();
  return (
    <div className="cf-field">
      <label htmlFor={id}><span>{label}</span><span className="cf-field-opt">Optional</span></label>
      <input id={id} type="number" inputMode="numeric" min={min} max={max} disabled={disabled} value={value ?? ''} aria-describedby={hint ? `${id}-hint` : undefined}
        onChange={(e) => onChange(e.target.value === '' ? null : Number(e.target.value))} />
      {hint && <span id={`${id}-hint`} className="cf-field-hint">{hint}</span>}
    </div>
  );
}

const ACRONYMS = new Set(['SSN', 'API', 'SFTP', 'OIDC', 'SAML', 'URL', 'ID', 'S3', 'SSO', 'HTTP', 'HTTPS']);
export const humanize = (s: string) =>
  s.split('_').map((w, i) => (ACRONYMS.has(w) ? w : i === 0 ? w.charAt(0) + w.slice(1).toLowerCase() : w.toLowerCase())).join(' ');

export function when(iso?: string | null) {
  if (!iso) return '—';
  return new Date(iso).toLocaleString([], { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' });
}
