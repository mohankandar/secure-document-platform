import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Maximize2, Minimize2, Minus, Plus } from 'lucide-react';
import { PREVIEW_PIXELS_PER_CSS_PIXEL, anchorScroll, doubleClickZoom, fitWidth, nextZoom } from './reviewRules';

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

/** Task 0258 (U5): Expand widens the viewer (the left list folds away; the right panel stays). Esc returns. */
export function ExpandButton({ expanded, onExpand }: { expanded: boolean; onExpand: (expanded: boolean) => void }) {
  return (
    <button type="button" className="cf-btn" data-variant="ghost" data-size="sm" aria-pressed={expanded}
      title={expanded ? 'Back to the list (Esc)' : 'Widen the page'} onClick={() => onExpand(!expanded)}>
      {expanded ? <Minimize2 size={14} aria-hidden="true" /> : <Maximize2 size={14} aria-hidden="true" />} Expand
    </button>
  );
}

/**
 * What a drag on the page does (task 0258, owner's test 17:51, V1). 'draw': the findings page; the crosshair always, a
 * drag draws at any zoom, and the page pans only with Space held. 'pan': the field check page; the hand cursor, a drag
 * pans, nothing is ever drawn.
 */
export type ViewerMode = 'draw' | 'pan';

/** V1: Space pans only when it is not typing or pressing a control (a focused button keeps its Space). */
function spaceIsFree(target: EventTarget | null): boolean {
  const el = target as HTMLElement | null;
  return !el || !el.closest || !el.closest('button, a, input, textarea, select, [contenteditable="true"], [role="checkbox"]');
}

/**
 * Task 0258 (U5, V1): the page viewer's behaviour on both Review pages.
 * - The page opens centred on its focus (the finding, or the field's value) and follows it when the zoom changes.
 * - Panning ('draw' mode: with Space held over the page; 'pan' mode: any drag) moves the page; the scrollbars stay. A drag
 *   that starts on a box's handle or a value to open is left to the page (resizing, moving, opening).
 * - The wheel scrolls; Shift+wheel scrolls sideways; Ctrl+wheel zooms around the cursor.
 * - A double-click zooms on that point; another returns to Fit.
 */
export function usePageViewer({ zoom, onZoom, focus, naturalWidth, url, mode = 'draw', recentre = 0 }: {
  zoom: Zoom; onZoom: (zoom: Zoom) => void; focus: PageBox | null; naturalWidth: number; url: string | null; mode?: ViewerMode;
  /** Owner's test 7 Dec 12:40 (D2): a new number brings the focus back into view (e.g. after a pick beside the page). */
  recentre?: number;
}) {
  const canvasRef = useRef<HTMLDivElement>(null);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const [shownWidth, setShownWidth] = useState(0);
  const [spaceHeld, setSpaceHeld] = useState(false);
  const [panning, setPanning] = useState(false);
  const hovering = useRef(false);
  const pannable = mode === 'pan' || spaceHeld;
  const anchor = useRef<{ fx: number; fy: number; cx: number; cy: number } | null>(null);
  const pan = useRef<{ x: number; y: number; left: number; top: number; id: number } | null>(null);

  const actualWidth = naturalWidth / PREVIEW_PIXELS_PER_CSS_PIXEL;
  const percent = zoom === 'fit'
    ? (actualWidth > 0 && shownWidth > 0 ? Math.round((shownWidth / actualWidth) * 100) : null)
    : zoom;
  const fit = zoom === 'fit' ? fitWidth(actualWidth) : null;
  const pageStyle: React.CSSProperties | undefined = zoom !== 'fit' && actualWidth > 0
    ? { width: `${Math.round((actualWidth * zoom) / 100)}px`, maxWidth: 'none' }
    : fit ? { width: fit } : undefined;

  const live = useRef({ percent, zoom, onZoom });
  live.current = { percent, zoom, onZoom };
  useEffect(() => {
    const surface = surfaceRef.current;
    if (!surface) return undefined;
    const observer = new ResizeObserver(() => setShownWidth(surface.clientWidth));
    observer.observe(surface);
    return () => observer.disconnect();
  }, [url]);

  // V1 ('draw' mode): Space held while the pointer is over the page (or the viewer has focus) pans instead of drawing.
  useEffect(() => {
    if (mode !== 'draw') return undefined;
    const ours = (e: KeyboardEvent) => {
      const canvas = canvasRef.current;
      if (!canvas || e.key !== ' ' || e.ctrlKey || e.metaKey || e.altKey || !spaceIsFree(e.target)) return false;
      return hovering.current || canvas.contains(document.activeElement);
    };
    const down = (e: KeyboardEvent) => { if (ours(e)) { e.preventDefault(); setSpaceHeld(true); } };
    const up = (e: KeyboardEvent) => { if (e.key === ' ') { if (ours(e)) e.preventDefault(); setSpaceHeld(false); } };
    const reset = () => setSpaceHeld(false);
    window.addEventListener('keydown', down);
    window.addEventListener('keyup', up);
    window.addEventListener('blur', reset);
    return () => { window.removeEventListener('keydown', down); window.removeEventListener('keyup', up); window.removeEventListener('blur', reset); };
  }, [mode]);

  /** Remembers the page point under the cursor, so the next size change keeps it there. */
  const anchorAt = useCallback((clientX: number, clientY: number) => {
    const canvas = canvasRef.current;
    const surface = surfaceRef.current;
    if (!canvas || !surface) return;
    const page = surface.getBoundingClientRect();
    const view = canvas.getBoundingClientRect();
    const clamp = (n: number) => Math.min(Math.max(n, 0), 1);
    anchor.current = { fx: clamp((clientX - page.left) / page.width), fy: clamp((clientY - page.top) / page.height), cx: clientX - view.left, cy: clientY - view.top };
  }, []);

  // Keep the anchored point (Ctrl+wheel, double-click) or the focus in view whenever the page size changes. Depends on
  // the numbers, not the object, so the queue's 5-second refresh does not pull the page back while the person scrolls.
  const fx = focus ? focus.left + focus.width / 2 : null;
  const fy = focus ? focus.top + focus.height / 2 : null;
  // Runs when the focus, the zoom or the page itself changes; not on every size report, so a later report never undoes
  // a pan or a zoom around the cursor.
  useLayoutEffect(() => {
    const canvas = canvasRef.current;
    const surface = surfaceRef.current;
    if (!canvas || !surface || surface.clientWidth === 0 || surface.clientHeight === 0) return;
    // The page's place inside the scrolling viewer (offsetTop would count from the document, not the viewer; U021).
    const page = surface.getBoundingClientRect();
    const view = canvas.getBoundingClientRect();
    const pageX = page.left - view.left + canvas.scrollLeft;
    const pageY = page.top - view.top + canvas.scrollTop;
    const a = anchor.current;
    if (a) {
      anchor.current = null;
      canvas.scrollTo(anchorScroll({ pageX, pageY, width: surface.clientWidth, height: surface.clientHeight, ...a }));
      return;
    }
    if (fx === null || fy === null) return;
    canvas.scrollTo(anchorScroll({ pageX, pageY, width: surface.clientWidth, height: surface.clientHeight, fx, fy, cx: canvas.clientWidth / 2, cy: canvas.clientHeight / 2 }));
  }, [fx, fy, zoom, naturalWidth, url, recentre]);

  // The wheel: Ctrl (or ⌘) zooms around the cursor; Shift scrolls sideways. Needs a listener that may prevent the default.
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return undefined;
    const onWheel = (e: WheelEvent) => {
      if (e.ctrlKey || e.metaKey) {
        e.preventDefault();
        const { percent: now, onZoom: zoomTo } = live.current;
        if (now === null || e.deltaY === 0) return;
        const next = nextZoom(now, e.deltaY < 0 ? 1 : -1);
        if (next === now) return;
        anchorAt(e.clientX, e.clientY);
        zoomTo(next);
      } else if (e.shiftKey && e.deltaX === 0 && e.deltaY !== 0) {
        e.preventDefault();
        canvas.scrollLeft += e.deltaY;
      }
    };
    canvas.addEventListener('wheel', onWheel, { passive: false });
    return () => canvas.removeEventListener('wheel', onWheel);
  }, [anchorAt, url]);

  /** True when a press here pans rather than draws (V1: Space held, or the field check page), and it is not on a tool. */
  const pans = useCallback((e: React.PointerEvent) => {
    if (!pannable || e.button !== 0) return false;
    const target = e.target as HTMLElement;
    return !target.closest('[data-handle], .cf-box-hit, button, a, input');
  }, [pannable]);

  const canvasProps = {
    ref: canvasRef,
    'data-pan': pannable || undefined,
    'data-panning': panning || undefined,
    'data-mode': mode,
    onPointerEnter: () => { hovering.current = true; },
    onPointerLeave: () => { hovering.current = false; },
    onPointerDown: (e: React.PointerEvent<HTMLDivElement>) => {
      const canvas = canvasRef.current;
      if (!canvas || !pans(e)) return;
      // No preventDefault: the browser's click and double-click must still follow (the page cannot be selected anyway).
      canvas.setPointerCapture(e.pointerId);
      pan.current = { x: e.clientX, y: e.clientY, left: canvas.scrollLeft, top: canvas.scrollTop, id: e.pointerId };
      setPanning(true);
    },
    onPointerMove: (e: React.PointerEvent<HTMLDivElement>) => {
      const p = pan.current;
      const canvas = canvasRef.current;
      if (!p || !canvas || p.id !== e.pointerId) return;
      canvas.scrollTo({ left: p.left - (e.clientX - p.x), top: p.top - (e.clientY - p.y) });
    },
    onPointerUp: () => { pan.current = null; setPanning(false); },
    onPointerCancel: () => { pan.current = null; setPanning(false); },
    onDoubleClick: (e: React.MouseEvent<HTMLDivElement>) => {
      // While panning the pointer is captured by the viewer itself, so a double-click there counts as on the page too.
      if ((e.target as HTMLElement).closest('[data-handle], .cf-box-hit, button')) return;
      const { zoom: z, percent: now, onZoom: zoomTo } = live.current;
      const next = doubleClickZoom(z, now);
      anchorAt(e.clientX, e.clientY);
      zoomTo(next);
    },
  };

  return { surfaceRef, canvasProps, percent, pageStyle, pans };
}
