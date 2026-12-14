import { useRef, useState } from 'react';
import useSWR from 'swr';
import { apiClient } from '../../api/client';
import type { SenderCertificate, SenderCertificates } from '../../types';
import { errorMessage } from '../data';
import { Notice, Spinner } from '../atoms';
import { useToast } from '../toast';
import { ConfirmDialog, TextField, Toggle, when } from './shared';
import { LvText } from '../help/LvCodeLink';
import { changeWord, defaultSwitchAt, fingerprint, fromLocalInput, pastedCertificateProblem, toLocalInput, validity } from './clientCertificateRules';

/**
 * Task 0309b part 2: the sender certificates a receiving connection (push API or scanner) accepts. IT pastes or chooses
 * the sender's public certificate; LexaVault keeps only its fingerprint and dates. With "Require the sender's
 * certificate" on, a sender also needs one of these besides its token. A renewed certificate waits as "next" until IT
 * switches to it, now or at a set time (by default when it becomes valid), so the sender can renew with no gap.
 */
export default function SenderCertificatesPanel({ connectionId, name }: { connectionId: string; name: string }) {
  const [open, setOpen] = useState(false);
  return (
    <details className="cf-disclosure" onToggle={(e) => setOpen((e.target as HTMLDetailsElement).open)}>
      <summary>Sender certificates</summary>
      {open && <Certificates connectionId={connectionId} name={name} />}
    </details>
  );
}

type Busy = null | 'add' | 'switch' | 'schedule' | 'discard' | 'require';

function slots(list: SenderCertificate[]) {
  return { current: list.find((c) => c.state === 'CURRENT'), next: list.find((c) => c.state === 'NEXT') };
}

function Certificates({ connectionId, name }: { connectionId: string; name: string }) {
  const toast = useToast();
  const data = useSWR<SenderCertificates>(['sender-certificates', connectionId], () => apiClient.listSenderCertificates(connectionId), { revalidateOnFocus: false });
  const [busy, setBusy] = useState<Busy>(null);
  const [error, setError] = useState<string | null>(null);
  const [confirm, setConfirm] = useState<null | 'switch' | 'discard' | 'off'>(null);
  const [at, setAt] = useState('');
  const [pem, setPem] = useState('');
  const [switchAt, setSwitchAt] = useState('');
  const file = useRef<HTMLInputElement>(null);

  if (data.error) return <Notice tone="danger"><LvText>{errorMessage(data.error, "The sender certificates couldn't be read.")}</LvText></Notice>;
  if (!data.data) return <p className="cf-ad-hint"><Spinner label="Loading" /> Loading the sender certificates…</p>;
  const { current, next } = slots(data.data.certificates);
  const now = Date.now();
  const offered = next ? next.switchAt ?? defaultSwitchAt(next.validFrom, now) : null;
  const switchField = at || (offered ? toLocalInput(offered) : '');
  const problem = pastedCertificateProblem(pem);

  async function run(kind: Busy, work: () => Promise<unknown>, done: string) {
    setBusy(kind);
    setError(null);
    try {
      await work();
      toast(done);
      setConfirm(null);
      await data.mutate();
    } catch (e) {
      setError(errorMessage(e, "That didn't work."));
    } finally {
      setBusy(null);
    }
  }

  async function choose(f: File | undefined) {
    if (!f) return;
    if (f.size > 20000) { setError('That file is too large to be one certificate.'); return; }
    setPem(await f.text());
    if (file.current) file.current.value = '';
  }

  const add = () => run('add', async () => {
    await apiClient.addSenderCertificate(connectionId, pem.trim(), current ? fromLocalInput(switchAt) ?? undefined : undefined);
    setPem('');
    setSwitchAt('');
  }, current ? `${name}: next sender certificate added.` : `${name}: sender certificate added.`);

  const require = (on: boolean) => run('require', () => apiClient.setSenderCertificateRequired(connectionId, on),
    on ? `${name}: senders now need their certificate.` : `${name}: the sender's certificate is no longer required.`);

  return (
    <div className="cf-ad-stack" data-testid="sender-certificates">
      <Toggle label="Require the sender's certificate" checked={data.data.required} disabled={!!busy || (!data.data.required && !current && !next)}
        hint={current || next ? 'A sender then needs one of the certificates below as well as its token. Your proxy must pass it on (see the install guide).' : 'Add the sender\'s certificate first.'}
        onChange={(on) => (on ? void require(true) : setConfirm('off'))} />
      <Slot label="Accepted" cert={current} now={now} empty="None yet." />
      <Slot label="Next" cert={next} now={now} empty="None. Add the sender's renewed certificate here before the accepted one ends." />

      {next && (
        <div className="cf-ad-stack">
          <div className="cf-ad-toolbar">
            <button type="button" className="cf-btn" data-size="sm" disabled={!!busy} onClick={() => setConfirm('switch')}>Switch now</button>
            <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={!!busy} onClick={() => setConfirm('discard')}>Discard next</button>
          </div>
          <div className="cf-ad-grid">
            <TextField label="Switch at" type="datetime-local" value={switchField} onChange={setAt}
              hint="From this time the next certificate is accepted instead. Offered: when it becomes valid. Agree it with the sender. Your browser's time zone." />
            <div className="cf-ad-toolbar">
              <button type="button" className="cf-btn" data-size="sm" disabled={!!busy || !fromLocalInput(switchField)}
                onClick={() => void run('schedule', () => apiClient.scheduleSenderCertificate(connectionId, fromLocalInput(switchField)!), `${name}: switch time set.`).then(() => setAt(''))}>
                {busy === 'schedule' && <Spinner label="Saving" />}Set switch time
              </button>
            </div>
          </div>
        </div>
      )}

      {!next && (
        <fieldset className="cf-ad-fieldset">
          <legend>{current ? 'Add the sender\'s next certificate' : 'Add the sender\'s certificate'}</legend>
          <div className="cf-field">
            <label htmlFor={`cf-sender-pem-${connectionId}`}><span>Sender's certificate (PEM)</span></label>
            <textarea id={`cf-sender-pem-${connectionId}`} className="cf-mono" rows={5} value={pem} onChange={(e) => setPem(e.target.value)}
              placeholder="-----BEGIN CERTIFICATE-----" />
            <span className="cf-ad-hint">The sender's public certificate only. LexaVault keeps its fingerprint and dates, never the certificate.</span>
          </div>
          <input ref={file} type="file" hidden accept=".pem,.crt,.cer" aria-label="Sender certificate file" data-testid="sender-certificate-file"
            onChange={(e) => void choose(e.target.files?.[0])} />
          {problem && <Notice tone="danger">{problem}</Notice>}
          {current && <TextField label="Switch at" type="datetime-local" value={switchAt} onChange={setSwitchAt}
            hint="Leave empty to choose after adding: LexaVault then offers the time it becomes valid." />}
          <div className="cf-ad-toolbar">
            <button type="button" className="cf-btn" data-size="sm" disabled={!!busy} onClick={() => file.current?.click()}>Choose a file</button>
            <button type="button" className="cf-btn" data-size="sm" data-variant="solid" disabled={!!busy || !pem.trim() || !!problem} onClick={() => void add()}>
              {busy === 'add' && <Spinner label="Adding" />}{current ? 'Add as next' : 'Add'}
            </button>
          </div>
        </fieldset>
      )}

      {error && <Notice tone="danger">{error}</Notice>}

      {data.data.history.length > 0 && (
        <details className="cf-disclosure">
          <summary>History</summary>
          <ul className="cf-ad-list">
            {[...data.data.history].reverse().slice(0, 20).map((h) => (
              <li key={h.version}>{changeWord(h.kind)}{h.sha256 && <> · <span className="cf-mono">{fingerprint(h.sha256).slice(0, 23)}…</span></>} · {h.by} · {when(h.at)}</li>
            ))}
          </ul>
        </details>
      )}

      <ConfirmDialog open={confirm === 'switch'} title="Accept the next certificate now?" busy={busy === 'switch'} error={confirm === 'switch' ? error : null}
        facts={next ? [['Connection', name], ['Fingerprint', <span key="f" className="cf-mono">{fingerprint(next.sha256)}</span>]] : []}
        consequence="From now on the sender must present the next certificate. The accepted one is retired. To go back, add it again as the next one and switch."
        confirmLabel="Switch now" onCancel={() => setConfirm(null)}
        onConfirm={() => void run('switch', () => apiClient.switchSenderCertificate(connectionId), `${name}: switched to the next sender certificate.`)} />
      <ConfirmDialog open={confirm === 'discard'} title="Discard the next certificate?" busy={busy === 'discard'} error={confirm === 'discard' ? error : null} danger
        facts={next ? [['Connection', name], ['Fingerprint', <span key="f" className="cf-mono">{fingerprint(next.sha256)}</span>]] : []}
        consequence="The accepted certificate stays."
        confirmLabel="Discard" onCancel={() => setConfirm(null)}
        onConfirm={() => void run('discard', () => apiClient.discardNextSenderCertificate(connectionId), `${name}: next sender certificate discarded.`)} />
      <ConfirmDialog open={confirm === 'off'} title="Stop requiring the sender's certificate?" busy={busy === 'require'} error={confirm === 'off' ? error : null} danger
        facts={[['Connection', name]]}
        consequence="Senders then sign in with their token alone, as before. The accepted certificates are kept."
        confirmLabel="Stop requiring" onCancel={() => setConfirm(null)}
        onConfirm={() => void require(false)} />
    </div>
  );
}

function Slot({ label, cert, now, empty }: { label: string; cert?: SenderCertificate; now: number; empty: string }) {
  if (!cert) return <div><strong>{label}</strong><p className="cf-ad-hint">{empty}</p></div>;
  const v = validity(cert, now);
  const offered = cert.state === 'NEXT' && !cert.switchAt ? defaultSwitchAt(cert.validFrom, now) : null;
  return (
    <div>
      <strong>{label}</strong>
      <dl className="cf-ad-facts cf-ad-facts-compact">
        <div className="cf-ad-span"><dt>Fingerprint (SHA-256)</dt><dd className="cf-mono cf-ad-address">{fingerprint(cert.sha256)}</dd></div>
        <div><dt>Valid from</dt><dd>{when(cert.validFrom)}</dd></div>
        <div><dt>Valid until</dt><dd>{when(cert.validTo)} · <span data-tone={v.tone}>{v.text.replace('LexaVault can no longer use it', 'senders can no longer use it')}</span></dd></div>
        {cert.state === 'NEXT' && <div><dt>Switch</dt><dd>{cert.switchAt ? `At ${when(cert.switchAt)}` : offered ? `By hand (it becomes valid ${when(offered)})` : 'By hand'}</dd></div>}
      </dl>
    </div>
  );
}
