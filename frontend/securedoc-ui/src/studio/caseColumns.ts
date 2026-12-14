/**
 * Task 0132 (D6): the Cases list's columns. Each column ticked in View > Columns is its own column (Member Number,
 * Service Entity, Received, Uploaded, Source), and the contract number (the main ID) is never cut: its column is as wide
 * as the longest main ID on the list. The other columns want their longest value and give way first, down to a small
 * minimum, and show "…" with the full value on hover. Every row of the list uses the same template, so the columns line
 * up. Pure functions, so they are tested without the app; the screen passes a measure that uses the real font.
 */

/** Columns with a slot of their own in every row (the Source slot stays even when unticked, as before). */
export const FIXED_SLOT_COLUMNS = ['source'] as const;

/** The columns that get a cell of their own after the main ID, in the order View > Columns offers them. */
export function extraColumnKeys(chosen: readonly string[], offered: readonly string[] | undefined): string[] {
  const order = [...(offered ?? []), ...chosen.filter((c) => !(offered ?? []).includes(c))];
  return order.filter((c) => chosen.includes(c) && !(FIXED_SLOT_COLUMNS as readonly string[]).includes(c));
}

/** IBM Plex Mono at 15 px: every character is 0.6 em wide. */
const MONO_CHAR_PX = 9;
/** Without a real measure: a generous width per character of the list's 13-14 px text, so a value of that length fits. */
const TEXT_CHAR_PX = 8.4;
/** The padding every cell has on its right, plus a pixel for rounding. */
const CELL_PAD_PX = 14;
const MIN_EXTRA_PX = 56;
const MAX_EXTRA_PX = 240;
/** The Source slot as it was before 0132: also its width when Source is not ticked, so the columns stay in line. */
export const SOURCE_SLOT_PX = 90;

/** How wide a text is, in px, in the font of the given cell. */
export type Measure = (text: string, cell: 'col' | 'source') => number;
export const estimate: Measure = (text) => [...text].length * TEXT_CHAR_PX;

export interface ColumnWidths {
  /** The longest main ID on the list, in characters. */
  idChars: number;
  /** Per extra column (extraColumnKeys order): its key and its widest value, in px. */
  extras: { key: string; px: number }[];
  /** The widest Source value, in px (0 when Source is not ticked). */
  sourcePx: number;
}

/** One track: the ID never shrinks. */
export function idTrack(idChars: number): string {
  return `${Math.ceil(Math.max(idChars, 6) * MONO_CHAR_PX) + CELL_PAD_PX}px`;
}
/** An extra column wants its widest value and gives way down to a minimum. */
export function extraTrack(px: number): string {
  const ideal = Math.min(MAX_EXTRA_PX, Math.ceil(Math.max(px, 24)) + CELL_PAD_PX);
  return `minmax(${Math.min(MIN_EXTRA_PX, ideal)}px, ${ideal}px)`;
}
/** The Source slot: as before, or wider when a ticked Source value needs it (and then it may give way too). */
export function sourceTrack(px: number): string {
  const ideal = Math.min(MAX_EXTRA_PX, Math.ceil(px) + CELL_PAD_PX);
  return ideal <= SOURCE_SLOT_PX ? `${SOURCE_SLOT_PX}px` : `minmax(${SOURCE_SLOT_PX}px, ${ideal}px)`;
}

/**
 * The row's grid template at each width, in the order of the row's cells: ID, the extra columns, source, docs, next
 * step, stage, time. Wide (over 1200 px) has every column; mid (up to 1200 px) drops docs; narrow (up to 900 px) drops
 * source too, as before. Below 768 px the row has its own two-column layout and the extras go back under the ID.
 */
export function caseGridTemplates(widths: ColumnWidths): { wide: string; mid: string; narrow: string } {
  const head = [idTrack(widths.idChars), ...widths.extras.map((e) => extraTrack(e.px))].join(' ');
  const source = sourceTrack(widths.sourcePx);
  return {
    wide: `${head} ${source} 80px minmax(0, 1fr) var(--cf-stage-col, 236px) 80px`,
    mid: `${head} ${source} minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`,
    narrow: `${head} minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`,
  };
}

/** The widest value of each column over the rows shown, from the values each row shows. */
export function measureColumns(rows: { id: string; values: Record<string, string>; source?: string }[], extras: readonly string[],
  measure: Measure = estimate): ColumnWidths {
  const widest = (list: string[], cell: 'col' | 'source') => list.reduce((n, v) => Math.max(n, v ? measure(v, cell) : 0), 0);
  return {
    idChars: rows.reduce((n, r) => Math.max(n, [...r.id].length), 0),
    extras: extras.map((key) => ({ key, px: widest(rows.map((r) => r.values[key] ?? ''), 'col') })),
    sourcePx: widest(rows.map((r) => r.source ?? ''), 'source'),
  };
}

/**
 * A measure in the list's real fonts (canvas text metrics), read from the page's styles; the estimate where the page
 * cannot measure (no canvas).
 */
export function fontMeasure(doc: Document | undefined): Measure {
  const ctx = doc?.createElement('canvas').getContext?.('2d');
  if (!ctx || !doc) return estimate;
  // The Case File's own font is set on `.cf` (studio.css), not on the body.
  const family = getComputedStyle(doc.querySelector('.cf') ?? doc.body).fontFamily || 'sans-serif';
  const cache = new Map<string, number>();
  return (text, cell) => {
    const key = cell + '\u0000' + text;
    let px = cache.get(key);
    if (px === undefined) {
      ctx.font = `${cell === 'source' ? 14 : 13}px ${family}`;
      px = ctx.measureText(text).width;
      cache.set(key, px);
    }
    return px;
  };
}
