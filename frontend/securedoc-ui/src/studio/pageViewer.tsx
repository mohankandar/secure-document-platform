import { Minus, Plus } from 'lucide-react';
import { nextZoom } from './reviewRules';

/**
 * Task 0156 (D20): the Review screen's page-viewer parts, shared with the case-field check (the owner: "use the Review
 * screen's page viewer: zoom −/+, Fit, and the found value highlighted on the page"). Moved out of Review.tsx
 * unchanged, so both screens look and work the same.
 */

/** "Fit" fills the viewer's width (up to 150%); a number is a zoom in per cent. */
export type Zoom = 'fit' | number;

/** A mark on the page, as fractions of it. */
export interface PageBox { left: number; top: number; width: number; height: number }

export function boxStyle(box: PageBox): React.CSSProperties {
  return { left: `${box.left * 100}%`, top: `${box.top * 100}%`, width: `${box.width * 100}%`, height: `${box.height * 100}%` };
}

/** Zoom out, the zoom in per cent, zoom in, Fit. */
export function ZoomControls({ percent, zoom, onZoom }: { percent: number | null; zoom: Zoom; onZoom: (zoom: Zoom) => void }) {
  const step = (direction: 1 | -1) => { if (percent !== null) onZoom(nextZoom(percent, direction)); };
  return (
    <div className="cf-zoom" role="group" aria-label="Zoom">
      <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => step(-1)} disabled={percent === null} aria-label="Zoom out"><Minus size={14} aria-hidden="true" /></button>
      <span className="cf-zoom-value cf-mono" aria-live="polite">{percent === null ? '—' : `${percent}%`}</span>
      <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => step(1)} disabled={percent === null} aria-label="Zoom in"><Plus size={14} aria-hidden="true" /></button>
      <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" onClick={() => onZoom('fit')} aria-pressed={zoom === 'fit'}>Fit</button>
    </div>
  );
}
