/**
 * Task 0280 (owner 7 Dec 13:19): coming back from Review to Cases (the back link, the browser's Back, or Esc) finds the
 * Cases page as it was left: its filter, its search, its opened groups and where it was scrolled. Kept for this browser
 * tab only (sessionStorage), and used only on the way back from Review.
 */
export const CASES_VIEW_KEY = 'lv.cases.view';
/** Set by Review opened from a case: the next return to Cases is "back". */
export const CASES_BACK_KEY = 'lv.cases.back';

export interface CasesView { filter: string; query: string; opened: Record<string, boolean>; scrollY: number }

type Store = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

/** The saved view, or null when there is none or it cannot be read (then the page opens as usual). */
export function readCasesView(store: Store): CasesView | null {
  try {
    const raw = store.getItem(CASES_VIEW_KEY);
    if (!raw) return null;
    const v = JSON.parse(raw) as Partial<CasesView>;
    if (typeof v.filter !== 'string' || typeof v.query !== 'string' || typeof v.scrollY !== 'number' || !v.opened || typeof v.opened !== 'object') return null;
    const opened: Record<string, boolean> = {};
    for (const [k, b] of Object.entries(v.opened)) if (typeof b === 'boolean') opened[k] = b;
    return { filter: v.filter, query: v.query, opened, scrollY: Math.max(0, v.scrollY) };
  } catch {
    return null;
  }
}

export function saveCasesView(store: Store, view: CasesView): void {
  try { store.setItem(CASES_VIEW_KEY, JSON.stringify(view)); } catch { /* storage full or blocked: the page simply opens as usual */ }
}

/** True when this return to Cases comes back from Review (the mark is cleared by {@link clearBackMark} once shown). */
export function isBackFromReview(store: Store, askedInState: boolean): boolean {
  let marked = false;
  try { marked = store.getItem(CASES_BACK_KEY) === '1'; } catch { /* none */ }
  return askedInState || marked;
}

export function clearBackMark(store: Store): void {
  try { store.removeItem(CASES_BACK_KEY); } catch { /* none */ }
}

export function markBackToCases(store: Store): void {
  try { store.setItem(CASES_BACK_KEY, '1'); } catch { /* none */ }
}
