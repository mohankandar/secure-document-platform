import { useEffect, useId, useRef, useState, type FormEvent, type KeyboardEvent as ReactKeyboardEvent } from 'react';
import { createPortal } from 'react-dom';
import { apiClient } from '../../api/client';
import { Notice } from '../atoms';
import { useToast } from '../toast';
import { fileNameFromDisposition } from './complianceRules';
import {
  counts, decidedLine, factsLine, foundByLine, idOrNull, itemTitle, settingsLine, words,
  type RedactionRecordOfCase, type RedactionRecordView,
} from './redactionRecordRules';
import './compliance.css';

/**
 * Task 0294 (R7): the "Redaction record" button and its dialog, beside the Compliance report button (Admin › Audit
 * trail and Reports). Shown to a person with REDACTION_RECORD_VIEW (IT Administrator, Business Administrator); the
 * server checks every request and records every view and download. Find a record by document ID or case ID.
 */
export function RedactionRecordButton() {
  const [open, setOpen] = useState(false);
  const button = useRef<HTMLButtonElement>(null);
  const host = open ? (button.current?.closest('.cf') as HTMLElement | null) ?? document.body : null;
  const close = () => {
    setOpen(false);
    requestAnimationFrame(() => button.current?.focus());
  };
  return (
    <>
      <button ref={button} type="button" className="cf-btn" aria-haspopup="dialog" onClick={() => setOpen(true)}>
        Redaction record
      </button>
      {open && host && createPortal(<RedactionRecordDialog onClose={close} />, host)}
    </>
  );
}

const FOCUSABLE = 'button:not([disabled]), input:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])';

type Found =
  | { kind: 'record'; documentId: string; record: RedactionRecordView }
  | { kind: 'notRecorded'; documentId: string }
  | { kind: 'case'; caseId: string; rows: RedactionRecordOfCase[] };

function RedactionRecordDialog({ onClose }: { onClose: () => void }) {
  const toast = useToast();
  const id = useId();
  const titleId = `${id}-title`;
  const dialog = useRef<HTMLElement>(null);
  const input = useRef<HTMLInputElement>(null);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [found, setFound] = useState<Found | null>(null);

  useEffect(() => { input.current?.focus(); }, []);

  // Wherever focus is while the dialog is open (after a download it may be on the page), Esc and Tab belong to it.
  const busyRef = useRef(busy);
  busyRef.current = busy;
  useEffect(() => {
    const onDocumentKey = (e: KeyboardEvent) => {
      if (!dialog.current || dialog.current.contains(document.activeElement)) return;
      if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); if (!busyRef.current) onClose(); }
      else if (e.key === 'Tab') { e.preventDefault(); (input.current ?? dialog.current).focus(); }
    };
    document.addEventListener('keydown', onDocumentKey, true);
    return () => document.removeEventListener('keydown', onDocumentKey, true);
  }, [onClose]);

  function onKeyDown(e: ReactKeyboardEvent<HTMLElement>) {
    if (e.key === 'Escape') {
      e.stopPropagation();
      e.preventDefault();
      if (!busy) onClose();
      return;
    }
    if (e.key !== 'Tab' || !dialog.current) return;
    const items = [...dialog.current.querySelectorAll<HTMLElement>(FOCUSABLE)];
    if (!items.length) { e.preventDefault(); return; }
    const first = items[0];
    const last = items[items.length - 1];
    if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  }

  async function openDocument(documentId: string) {
    const r = await apiClient.redactionRecordOfDocument(documentId);
    setFound(r.recorded && r.records.length
      ? { kind: 'record', documentId, record: r.records[0] }
      : { kind: 'notRecorded', documentId });
  }

  async function find(e?: FormEvent) {
    e?.preventDefault();
    const value = idOrNull(text);
    if (!value) { setError('Enter a document ID or a case ID.'); return; }
    setBusy(true);
    setError('');
    setFound(null);
    try {
      try {
        await openDocument(value);
      } catch (first) {
        if ((first as { httpStatus?: number } | null)?.httpStatus !== 404) throw first;
        // Not one of this entity's documents: perhaps a case ID.
        const rows = await apiClient.redactionRecordsOfCase(value);
        if (!rows.length) setError('No document or case with redaction records was found for this ID in this entity.');
        else setFound({ kind: 'case', caseId: value, rows });
      }
    } catch (failure) {
      const status = (failure as { httpStatus?: number } | null)?.httpStatus;
      setError(status === 403 ? 'You do not have permission to read redaction records.'
        : 'The redaction record could not be loaded. Try again.');
    } finally {
      setBusy(false);
    }
  }

  async function download(documentId: string, cycle: number) {
    setBusy(true);
    try {
      const { pdf, disposition } = await apiClient.redactionRecordPdf(documentId, cycle);
      const url = URL.createObjectURL(pdf);
      const a = document.createElement('a');
      a.href = url;
      a.download = fileNameFromDisposition(disposition);
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
      toast('Redaction record downloaded.');
    } catch {
      setError('The PDF could not be created. Try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="cf-cr-scrim" onMouseDown={(e) => { if (e.target === e.currentTarget) e.preventDefault(); }}>
      <section ref={dialog} className="cf-cr cf-rr" role="dialog" aria-modal="true" aria-labelledby={titleId}
        aria-busy={busy || undefined} tabIndex={-1} onKeyDown={onKeyDown}>
        <div>
          <h2 id={titleId} className="cf-cr-title">Redaction record</h2>
          <div className="cf-cr-sub">What was hidden in a delivered document, who or what decided it, and the checks on the file</div>
        </div>

        <form className="cf-rr-find" onSubmit={(e) => void find(e)}>
          <label>
            <span>Document ID or case ID</span>
            <input ref={input} value={text} disabled={busy} className="cf-mono" spellCheck={false}
              onChange={(e) => { setText(e.target.value); setError(''); }} />
          </label>
          <button type="submit" className="cf-btn" data-variant="solid" disabled={busy || !text.trim()}>Find</button>
        </form>

        {error && <Notice tone="danger">{error}</Notice>}

        {found?.kind === 'notRecorded' && (
          <Notice tone="mark">
            Not recorded. This document has no redaction record: it was delivered before records were kept, or it has
            not been delivered yet.
          </Notice>
        )}

        {found?.kind === 'case' && (
          <div className="cf-rr-case" data-testid="rr-case">
            <div className="cf-cr-label">Documents of this case with a record</div>
            <ul className="cf-rr-list">
              {found.rows.map((r) => (
                <li key={`${r.documentId}-${r.exportCycle}`}>
                  <button type="button" className="cf-btn" disabled={busy}
                    onClick={() => { setBusy(true); void openDocument(r.documentId).catch(() => setError('The redaction record could not be loaded. Try again.')).finally(() => setBusy(false)); }}>
                    <span className="cf-mono">{r.documentId}</span> · delivery {r.exportCycle} · {r.deliveredAt}
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}

        {found?.kind === 'record' && <RecordView record={found.record} busy={busy}
          onDownload={() => void download(found.documentId, found.record.exportCycle)} />}

        <Notice tone="mark">Contains no values, file names or names read from the document.</Notice>

        <div className="cf-cr-foot">
          <span className="cf-cr-note">Opening a record and downloading it are recorded in the audit trail.</span>
          <button type="button" className="cf-btn cf-cr-action" onClick={onClose} disabled={busy}>Close</button>
        </div>
      </section>
    </div>
  );
}

function RecordView({ record, busy, onDownload }: { record: RedactionRecordView; busy: boolean; onDownload: () => void }) {
  const c = counts(record.body);
  return (
    <div className="cf-rr-record" data-testid="rr-record">
      <dl className="cf-rr-head">
        <dt>Document</dt><dd className="cf-mono">{record.documentId}</dd>
        <dt>Case</dt><dd className="cf-mono">{record.packageId}</dd>
        <dt>Delivered</dt><dd>{record.deliveredAt} · delivery {record.exportCycle} · {record.destination}</dd>
        <dt>Pages</dt><dd>{record.pageCount ?? 'not recorded'}</dd>
        <dt>Settings</dt><dd data-testid="rr-settings">{settingsLine(record.body) ?? 'not recorded'}</dd>
        <dt>File {record.fileChecksumAlgorithm}</dt><dd className="cf-mono cf-rr-hash">{record.fileChecksum}</dd>
        <dt>Record SHA-256</dt><dd className="cf-mono cf-rr-hash">{record.recordSha256}</dd>
      </dl>
      <p className="cf-rr-summary" data-testid="rr-summary">
        {c.hidden} hidden · {c.notHidden} looked at and not hidden · {c.automatic} decided automatically · {c.byPerson} by a
        person{c.notRecorded ? ` · ${c.notRecorded} not recorded` : ''}
      </p>
      <div className="cf-cr-label">Items</div>
      {record.body.items.length === 0 ? <p className="cf-cr-muted">Nothing was found to hide.</p> : (
        <ul className="cf-rr-list">
          {record.body.items.map((item, n) => (
            <li key={n}>
              <b>{itemTitle(item)}</b>
              <div className="cf-cr-muted">{foundByLine(item)}</div>
              <div className="cf-cr-muted">{decidedLine(item)}</div>
            </li>
          ))}
        </ul>
      )}
      <div className="cf-cr-label">Pages a person finished</div>
      {record.body.pagesFinished.length === 0 ? <p className="cf-cr-muted">None.</p> : (
        <ul className="cf-rr-list">
          {record.body.pagesFinished.map((p, n) => (
            <li key={n}>Page {p.page ?? '?'} · {p.person || (p.personId ? `a person (id ${p.personId})` : 'a person')} · {p.at}</li>
          ))}
        </ul>
      )}
      <div className="cf-cr-label">Checks on the delivered file</div>
      {record.body.checks.length === 0 ? <p className="cf-cr-muted">Not recorded.</p> : (
        <ul className="cf-rr-list">
          {record.body.checks.map((check, n) => (
            <li key={n}>
              <b>{words(check.check)}: {words(check.result)}</b>
              {factsLine(check) && <div className="cf-mono cf-cr-muted">{factsLine(check)}</div>}
            </li>
          ))}
        </ul>
      )}
      <div className="cf-rr-actions">
        <button type="button" className="cf-btn" data-variant="solid" disabled={busy} onClick={onDownload}>Download PDF</button>
      </div>
    </div>
  );
}
