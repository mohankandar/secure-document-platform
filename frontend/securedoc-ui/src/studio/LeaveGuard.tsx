import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { canSaveUnsavedWork, hasUnsavedWork, saveUnsavedWork } from '../api/pendingWork';
import { Spinner } from './atoms';

/**
 * Task 0132 (D4): leaving a screen with unsaved changes asks "Save / Discard / Stay" first. It covers every link inside
 * the app (sidebar, Cases, case panel, Admin areas), the test-role switch (through `useLeaveGuard`), and closing or
 * reloading the tab (the browser's own question). The entity switch keeps its own question (EntityMenu). "Save" is
 * offered only when every screen with unsaved work can save itself (the Admin settings cards); otherwise Discard / Stay.
 */
type Guard = (leave: () => void) => void;
const LeaveGuardContext = createContext<Guard>((leave) => leave());

/** Runs `leave` at once when nothing is unsaved; otherwise asks first. */
export function useLeaveGuard(): Guard {
  return useContext(LeaveGuardContext);
}

export const LEAVE_WORDS = {
  title: 'You have unsaved changes',
  body: 'Leaving this screen throws them away.',
  bodySave: 'Save them first, or leave without them.',
  save: 'Save and leave',
  discard: 'Discard changes',
  stay: 'Stay',
  saveFailed: 'The changes could not be saved. They are still on the screen.',
} as const;

/** An internal link a click would follow: same origin, plain left click, another screen (not only another query). */
export function internalTarget(event: MouseEvent, currentPath: string): string | null {
  if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return null;
  const link = (event.target as Element | null)?.closest?.('a[href]') as HTMLAnchorElement | null;
  if (!link || (link.target && link.target !== '_self') || link.hasAttribute('download')) return null;
  const url = new URL(link.href, window.location.href);
  if (url.origin !== window.location.origin || url.pathname === currentPath) return null;
  return url.pathname + url.search + url.hash;
}

export default function LeaveGuard({ children }: { children: ReactNode }) {
  const navigate = useNavigate();
  const location = useLocation();
  const [pending, setPending] = useState<(() => void) | null>(null);
  const [saving, setSaving] = useState(false);
  const [failed, setFailed] = useState(false);
  const dialog = useRef<HTMLDialogElement>(null);
  const path = useRef(location.pathname);
  path.current = location.pathname;

  const guard = useCallback<Guard>((leave) => {
    if (!hasUnsavedWork()) { leave(); return; }
    setFailed(false);
    setPending(() => leave);
  }, []);

  // Links: caught before React Router follows them.
  useEffect(() => {
    const onClick = (event: MouseEvent) => {
      if (!hasUnsavedWork()) return;
      const to = internalTarget(event, path.current);
      if (!to) return;
      event.preventDefault();
      event.stopPropagation();
      guard(() => navigate(to));
    };
    document.addEventListener('click', onClick, true);
    return () => document.removeEventListener('click', onClick, true);
  }, [guard, navigate]);

  // Closing or reloading the tab: the browser asks with its own words.
  useEffect(() => {
    const onUnload = (event: BeforeUnloadEvent) => {
      if (!hasUnsavedWork()) return;
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', onUnload);
    return () => window.removeEventListener('beforeunload', onUnload);
  }, []);

  useEffect(() => {
    const d = dialog.current;
    if (!d) return;
    if (pending && !d.open) d.showModal();
    if (!pending && d.open) d.close();
  }, [pending]);

  const stay = () => { if (!saving) setPending(null); };
  const discard = () => { const leave = pending; setPending(null); leave?.(); };
  const save = async () => {
    setSaving(true);
    setFailed(false);
    const saved = await saveUnsavedWork();
    setSaving(false);
    if (!saved) { setFailed(true); return; }
    const leave = pending;
    setPending(null);
    // The saved screens let go of their registration on the next render; leave after it.
    setTimeout(() => leave?.(), 0);
  };
  const offerSave = pending !== null && canSaveUnsavedWork();

  return (
    <LeaveGuardContext.Provider value={guard}>
      {children}
      <dialog ref={dialog} className="cf-leave" role="alertdialog" aria-labelledby="cf-leave-title" aria-describedby="cf-leave-body"
        onCancel={(e) => { e.preventDefault(); stay(); }}>
        {pending && (
          <div className="cf-leave-inner">
            <h2 id="cf-leave-title">{LEAVE_WORDS.title}</h2>
            <p id="cf-leave-body">{offerSave ? LEAVE_WORDS.bodySave : LEAVE_WORDS.body}</p>
            {failed && <p className="cf-leave-error" role="alert">{LEAVE_WORDS.saveFailed}</p>}
            <div className="cf-leave-actions">
              <button type="button" className="cf-btn" data-variant="ghost" onClick={stay} disabled={saving} autoFocus>{LEAVE_WORDS.stay}</button>
              <button type="button" className="cf-btn" data-variant={offerSave ? undefined : 'solid'} onClick={discard} disabled={saving}>{LEAVE_WORDS.discard}</button>
              {offerSave && (
                <button type="button" className="cf-btn" data-variant="solid" onClick={() => void save()} disabled={saving}>
                  {saving && <Spinner label="Saving" />}{LEAVE_WORDS.save}
                </button>
              )}
            </div>
          </div>
        )}
      </dialog>
    </LeaveGuardContext.Provider>
  );
}
