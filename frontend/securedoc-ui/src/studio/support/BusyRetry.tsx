import { useState } from 'react';
import { apiClient } from '../../api/client';
import { Notice } from '../atoms';
import { TextField } from '../admin/shared';
import { busyRetryCountSentence, busyRetryDefaultSince, busyRetryResultSentence, busyRetrySinceInstant } from './supportRules';

/**
 * Task 0297 (4) (design chat 9 Dec 02:30): after a night's batch, IT retries every case that stopped because the text
 * reader was too busy (LV-PRC-012) since a time. The count comes first; Retry takes exactly the cases counted (the server
 * refuses if the number changed); each goes through the usual per-case retry. Shown to TECHNICAL_RETRY only.
 */
export default function BusyRetry() {
  const [since, setSince] = useState(() => busyRetryDefaultSince(new Date()));
  const [counted, setCounted] = useState<{ since: string; count: number; more: boolean } | null>(null);
  const [message, setMessage] = useState<{ tone: 'neutral' | 'danger'; text: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const instant = busyRetrySinceInstant(since);

  async function count() {
    if (!instant) return;
    setBusy(true); setMessage(null); setCounted(null);
    try {
      const r = await apiClient.readingBusyCount(instant);
      setCounted({ since: instant, count: r.count, more: r.more });
    } catch (e) {
      setMessage({ tone: 'danger', text: e instanceof Error ? e.message : 'The count could not be read.' });
    } finally {
      setBusy(false);
    }
  }

  async function retry() {
    if (!counted || counted.more || counted.count === 0) return;
    setBusy(true); setMessage(null);
    try {
      const r = await apiClient.readingBusyRetry(counted.since, counted.count);
      setMessage({ tone: 'neutral', text: busyRetryResultSentence(r.retried, r.notRetried) });
      setCounted(null);
    } catch (e) {
      setMessage({ tone: 'danger', text: e instanceof Error ? e.message : 'The cases could not be retried.' });
      setCounted(null);
    } finally {
      setBusy(false);
    }
  }

  return (
    <details className="cf-disclosure cf-sp-busy" data-testid="busy-retry">
      <summary>Retry cases stopped because the text reader was too busy</summary>
      <div className="cf-sp-busy-body">
        <p className="cf-muted">After a large batch, cases that stopped with LV-PRC-012 can be processed again in one step. Nothing was skipped in them.</p>
        <div className="cf-sp-busy-row">
          <TextField label="Stopped since" type="datetime-local" value={since} required
            onChange={(v) => { setSince(v); setCounted(null); setMessage(null); }}
            invalid={!instant} hint={!instant ? 'Choose a date and time.' : undefined} />
          <button type="button" className="cf-btn" onClick={count} disabled={busy || !instant}>Count</button>
        </div>
        {counted && (
          <div className="cf-sp-busy-row" role="status">
            <span data-testid="busy-retry-count">{busyRetryCountSentence(counted.count, counted.more)}</span>
            {!counted.more && counted.count > 0 && (
              <button type="button" className="cf-btn" data-variant="primary" onClick={retry} disabled={busy}>
                Retry {counted.count} {counted.count === 1 ? 'case' : 'cases'}
              </button>
            )}
          </div>
        )}
        {message && <div data-testid="busy-retry-message"><Notice tone={message.tone}>{message.text}</Notice></div>}
      </div>
    </details>
  );
}
