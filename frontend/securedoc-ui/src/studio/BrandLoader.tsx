import { useEffect, useState } from 'react';
import './brandLoader.css';
// At app start the studio has not loaded yet: the theme module sets light or dark before the loader is drawn.
import './theme';

/** Task 0262 (U9, owner 2026-12-06): a wait shorter than this shows no loader at all (no flash on fast loads). */
export const LOADER_DELAY_MS = 300;

/**
 * Task 0262 (U9): the LexaVault mark (black, yellow, black bars; the logo of the top bar) as the loader for app start,
 * page loads (Cases, Review, Reports, Admin, the case panel) and pages loading in the viewer. Waits inside buttons
 * keep the small Spinner. Nothing is drawn until the wait passes LOADER_DELAY_MS. The motion is CSS only
 * (brandLoader.css): the bars draw in from the left, one after the other; with reduced motion the mark stays still
 * and only pulses gently.
 */
export function BrandLoader({ label, delayMs = LOADER_DELAY_MS }: { label: string; delayMs?: number }) {
  const [shown, setShown] = useState(delayMs <= 0);
  useEffect(() => {
    if (delayMs <= 0) return undefined;
    const timer = window.setTimeout(() => setShown(true), delayMs);
    return () => window.clearTimeout(timer);
  }, [delayMs]);
  if (!shown) return null;
  return (
    <span className="cf-loader" role="status" aria-label={label}>
      <span className="cf-loader-mark" aria-hidden="true"><span /><span /><span /></span>
    </span>
  );
}

/** A page or panel wait: the loader centred in the space the content will take. */
export function PageLoader({ label }: { label: string }) {
  return <div className="cf-center"><BrandLoader label={label} /></div>;
}
