import { useState } from 'react';
import useSWR from 'swr';
import { apiClient } from '../../api/client';
import type { ClientCertificate, ClientCertificates } from '../../types';
import { errorMessage } from '../data';
import { Notice, Spinner } from '../atoms';
import { useToast } from '../toast';
import { ConfirmDialog, TextField, when } from './shared';
import { LvText } from '../help/LvCodeLink';
import { changeWord, defaultSwitchAt, fingerprint, fromLocalInput, slots, testNextText, toLocalInput, validity } from './clientCertificateRules';

/**
 * Task 0309: the client certificates LexaVault presents on one connection. IT places the keystore in the secret folder
 * and names it here with the secret holding its password; the screen shows public values only. A new certificate
 * waits as "next" until IT switches to it, now or at a set time (by default when it becomes valid).
 */
export default function ClientCertificatesPanel({ connectionId, name }: { connectionId: string; name: string }) {
  const [open, setOpen] = useState(false);
  return (
    <details className="cf-disclosure" onToggle={(e) => setOpen((e.target as HTMLDetailsElement).open)}>
      <summary>Client certificates</summary>
      {open && <Certificates connectionId={connectionId} name={name} />}
    </details>
  );
}

type Busy = null | 'add' | 'switch' | 'schedule' | 'discard' | 'test';

function Certificates({ connectionId, name }: { connectionId: string; name: string }) {
  const toast = useToast();
  const data = useSWR<ClientCertificates>(['client-certificates', connectionId], () => apiClient.listClientCertificates(connectionId), { revalidateOnFocus: false });
  const [busy, setBusy] = useState<Busy>(null);
  const [error, setError] = useState<string | null>(null);
  const [tested, setTested] = useState<{ tone: 'ok' | 'danger'; text: string } | null>(null);
  const [confirm, setConfirm] = useState<null | 'switch' | 'discard'>(null);
  const [at, setAt] = useState('');
  const [form, setForm] = useState({ keystore: '', password: '', alias: '', switchAt: '' });

  if (data.error) return <Notice tone="danger"><LvText>{errorMessage(data.error, "The certificates couldn't be read.")}</LvText></Notice>;
  if (!data.data) return <p className="cf-ad-hint"><Spinner label="Loading" /> Loading the certificates…</p>;
  const { current, next } = slots(data.data.certificates);
  const now = Date.now();
  // R1: the time offered is when the next certificate becomes valid; IT sets it, changes it or switches by hand.
  const offered = next ? next.switchAt ?? defaultSwitchAt(next.validFrom, now) : null;
  const switchField = at || (offered ? toLocalInput(offered) : '');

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

  async function test() {
    setBusy('test');
    setTested(null);
    try {
      setTested(testNextText(await apiClient.testNextClientCertificate(connectionId)));
    } catch (e) {
      setTested({ tone: 'danger', text: errorMessage(e, "The next certificate couldn't be tested.") });
    } finally {
      setBusy(null);
    }
  }

  const add = () => run('add', async () => {
    await apiClient.addClientCertificate(connectionId, {
      keystoreReference: form.keystore.trim(), passwordReference: form.password.trim(), alias: form.alias.trim() || undefined,
      switchAt: current ? fromLocalInput(form.switchAt) ?? undefined : undefined,
    });
    setForm({ keystore: '', password: '', alias: '', switchAt: '' });
  }, current ? `${name}: next certificate added.` : `${name}: certificate added.`);

  return (
    <div className="cf-ad-stack">
      {!data.data.presents && <Notice tone="mark">This connection doesn't present a client certificate yet. Choose the client certificate sign-in, or switch on "Also present a client certificate" in its settings.</Notice>}
      <Slot label="In use" cert={current} now={now} empty="None yet. LexaVault can't connect until one is added." />
      <Slot label="Next" cert={next} now={now} empty="None. Add the renewed certificate here before the one in use ends." />

      {next && (
        <div className="cf-ad-stack">
          <div className="cf-ad-toolbar">
            <button type="button" className="cf-btn" data-size="sm" disabled={!!busy} onClick={() => void test()}>{busy === 'test' && <Spinner label="Testing" />}Test next</button>
            <button type="button" className="cf-btn" data-size="sm" disabled={!!busy} onClick={() => setConfirm('switch')}>Switch now</button>
            <button type="button" className="cf-btn" data-size="sm" data-variant="ghost" disabled={!!busy} onClick={() => setConfirm('discard')}>Discard next</button>
          </div>
          <div className="cf-ad-grid">
            <TextField label="Switch at" type="datetime-local" value={switchField} onChange={setAt}
              hint="LexaVault switches by itself at this time. Offered: when it becomes valid. Agree it with the other side. Your browser's time zone." />
            <div className="cf-ad-toolbar">
              <button type="button" className="cf-btn" data-size="sm" disabled={!!busy || !fromLocalInput(switchField)}
                onClick={() => void run('schedule', () => apiClient.scheduleClientCertificate(connectionId, fromLocalInput(switchField)!), `${name}: switch time set.`).then(() => setAt(''))}>
                {busy === 'schedule' && <Spinner label="Saving" />}Set switch time
              </button>
            </div>
          </div>
          {tested && <Notice tone={tested.tone === 'ok' ? 'neutral' : 'danger'}>{tested.text}</Notice>}
        </div>
      )}

      {!next && (
        <fieldset className="cf-ad-fieldset">
          <legend>{current ? 'Add the next certificate' : 'Add a certificate'}</legend>
          <div className="cf-ad-grid">
            <div className="cf-ad-span"><TextField label="Keystore" required mono value={form.keystore} placeholder="file:LEXAVAULT_SECRET_…" onChange={(v) => setForm({ ...form, keystore: v })}
              hint="The PKCS#12 file you placed in the secret folder, as file:NAME. LexaVault reads it; it never stores or shows the key." /></div>
            <div className="cf-ad-span"><TextField label="Where its password is stored" required mono type="password" value={form.password} placeholder="env:LEXAVAULT_SECRET_…" onChange={(v) => setForm({ ...form, password: v })}
              hint="A reference to your secrets store. The password itself is never shown." /></div>
            <TextField label="Alias" mono value={form.alias} placeholder="1" onChange={(v) => setForm({ ...form, alias: v })} hint="The key's name inside the keystore. Leave empty for the first one." />
            {current && <TextField label="Switch at" type="datetime-local" value={form.switchAt} onChange={(v) => setForm({ ...form, switchAt: v })}
              hint="Leave empty to choose after adding: LexaVault then offers the time it becomes valid." />}
          </div>
          <div className="cf-ad-toolbar">
            <button type="button" className="cf-btn" data-size="sm" data-variant="solid" disabled={!!busy || !form.keystore.trim() || !form.password.trim()} onClick={() => void add()}>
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

      <ConfirmDialog open={confirm === 'switch'} title="Switch to the next certificate now?" busy={busy === 'switch'} error={confirm === 'switch' ? error : null}
        facts={next ? [['Connection', name], ['Next', next.subject], ['Fingerprint', <span key="f" className="cf-mono">{fingerprint(next.sha256)}</span>]] : []}
        consequence="LexaVault presents the next certificate from the next call on. The one in use is retired. To go back, add it again as the next one and switch."
        confirmLabel="Switch now" onCancel={() => setConfirm(null)}
        onConfirm={() => void run('switch', () => apiClient.switchClientCertificate(connectionId), `${name}: switched to the next certificate.`)} />
      <ConfirmDialog open={confirm === 'discard'} title="Discard the next certificate?" busy={busy === 'discard'} error={confirm === 'discard' ? error : null} danger
        facts={next ? [['Connection', name], ['Next', next.subject]] : []}
        consequence="The certificate in use stays. The keystore file stays in the secret folder; remove it there if it is no longer needed."
        confirmLabel="Discard" onCancel={() => setConfirm(null)}
        onConfirm={() => void run('discard', () => apiClient.discardNextClientCertificate(connectionId), `${name}: next certificate discarded.`)} />
    </div>
  );
}

function Slot({ label, cert, now, empty }: { label: string; cert?: ClientCertificate; now: number; empty: string }) {
  if (!cert) return <div><strong>{label}</strong><p className="cf-ad-hint">{empty}</p></div>;
  const v = validity(cert, now);
  const offered = cert.state === 'NEXT' && !cert.switchAt ? defaultSwitchAt(cert.validFrom, now) : null;
  return (
    <div>
      <strong>{label}</strong>
      <dl className="cf-ad-facts cf-ad-facts-compact">
        <div><dt>Subject</dt><dd className="cf-mono">{cert.subject}</dd></div>
        <div><dt>Issuer</dt><dd className="cf-mono">{cert.issuer}</dd></div>
        <div className="cf-ad-span"><dt>Fingerprint (SHA-256)</dt><dd className="cf-mono cf-ad-address">{fingerprint(cert.sha256)}</dd></div>
        <div><dt>Valid from</dt><dd>{when(cert.validFrom)}</dd></div>
        <div><dt>Valid until</dt><dd>{when(cert.validTo)} · <span data-tone={v.tone}>{v.text}</span></dd></div>
        <div><dt>Keystore</dt><dd className="cf-mono">{cert.keystoreReference}{cert.keystoreAlias ? ` · ${cert.keystoreAlias}` : ''}</dd></div>
        {cert.state === 'NEXT' && <div><dt>Switch</dt><dd>{cert.switchAt ? `At ${when(cert.switchAt)}` : offered ? `By hand (it becomes valid ${when(offered)})` : 'By hand'}</dd></div>}
      </dl>
    </div>
  );
}
