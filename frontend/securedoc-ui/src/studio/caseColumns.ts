/**
 * Task 0132 (D6): the Cases list's columns. Each column ticked in View > Columns is its own column (Member Number,
 * Service Entity, Received, Uploaded, Source), and the contract number (the main ID) is never cut: its column is as wide
 * as the longest main ID on the list. The other columns give way first, down to a small minimum, and show "…" with the
 * full value on hover. Every row of the list uses the same template, so the columns line up. Pure functions, so they
 * are tested without the app.
 */

/** Columns with a slot of their own in every row (the Source slot stays even when unticked, as before). */
export const FIXED_SLOT_COLUMNS = ['source'] as const;
export const TIME_COLUMNS = ['received', 'uploaded'] as const;

/** The columns that get a cell of their own after the main ID, in the order View > Columns offers them. */
export function extraColumnKeys(chosen: readonly string[], offered: readonly string[] | undefined): string[] {
  const order = [...(offered ?? []), ...chosen.filter((c) => !(offered ?? []).includes(c))];
  return order.filter((c) => chosen.includes(c) && !(FIXED_SLOT_COLUMNS as readonly string[]).includes(c));
}

/** IBM Plex Mono at 15 px: every character is 0.6 em wide. */
const MONO_CHAR_PX = 9;
/** The list's 13 px sans text: a generous width per character, so a value of that length fits. */
const TEXT_CHAR_PX = 7.6;
/** The padding every cell has on its right. */
const CELL_PAD_PX = 12;
const MIN_EXTRA_PX = 56;
const MAX_EXTRA_PX = 240;

export interface ColumnWidths {
  /** The longest main ID on the list, in characters. */
  idChars: number;
  /** Per extra column (extraColumnKeys order): its key and its longest value, in characters. */
  extras: { key: string; chars: number }[];
}

/** One track: the ID never shrinks; an extra column wants its longest value and gives way down to a minimum. */
export function idTrack(idChars: number): string {
  return `${Math.ceil(Math.max(idChars, 6) * MONO_CHAR_PX) + CELL_PAD_PX + 2}px`;
}
export function extraTrack(key: string, chars: number): string {
  const time = (TIME_COLUMNS as readonly string[]).includes(key);
  const ideal = time ? 92 : Math.min(MAX_EXTRA_PX, Math.ceil(Math.max(chars, 3) * TEXT_CHAR_PX) + CELL_PAD_PX);
  return `minmax(${Math.min(MIN_EXTRA_PX, ideal)}px, ${ideal}px)`;
}

/**
 * The row's grid template at each width, in the order of the row's cells: ID, the extra columns, source, docs, next
 * step, stage, time. Wide (over 1200 px) has every column; mid (up to 1200 px) drops docs; narrow (up to 900 px) drops
 * source too, as before. Below 768 px the row has its own two-column layout and the extras go back under the ID.
 */
export function caseGridTemplates(widths: ColumnWidths): { wide: string; mid: string; narrow: string } {
  const head = [idTrack(widths.idChars), ...widths.extras.map((e) => extraTrack(e.key, e.chars))].join(' ');
  return {
    wide: `${head} 90px 80px minmax(0, 1fr) var(--cf-stage-col, 236px) 80px`,
    mid: `${head} 80px minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`,
    narrow: `${head} minmax(0, 1fr) var(--cf-stage-col, 236px) 76px`,
  };
}

/** The longest value of each column over the rows shown, from the values each row shows. */
export function measureColumns(rows: { id: string; values: Record<string, string> }[], extras: readonly string[]): ColumnWidths {
  const longest = (list: string[]) => list.reduce((n, v) => Math.max(n, [...v].length), 0);
  return {
    idChars: longest(rows.map((r) => r.id)),
    extras: extras.map((key) => ({ key, chars: longest(rows.map((r) => r.values[key] ?? '')) })),
  };
}
