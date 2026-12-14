/**
 * Tracks work that would be lost or left half-done if the person switched organization or left the screen now:
 * - writes in flight: every non-GET request made through the API client (saves, uploads, submits, decisions);
 * - unsaved work: screens register while they hold an open editor or unsent input (see studio/unsavedWork.ts).
 * Used only to ask for confirmation before an organization switch, a role switch or leaving a screen (task 0132, D4).
 * It is never used for authorization.
 */
let writesInFlight = 0;
/** Each registration, with the screen's own save when it has one (a settings card's Save changes). */
const unsavedWork = new Map<symbol, (() => Promise<boolean>) | undefined>();

/** Marks one write as started; call the returned function exactly once when it settles. */
export function beginWrite(): () => void {
  writesInFlight += 1;
  let ended = false;
  return () => {
    if (ended) return;
    ended = true;
    writesInFlight -= 1;
  };
}

/**
 * Registers unsaved work on screen; call the returned function to remove the registration. `save` (optional) saves it
 * and resolves true when it was saved, false when it was not (the screen shows why).
 */
export function registerUnsavedWork(save?: () => Promise<boolean>): () => void {
  const token = Symbol('unsaved-work');
  unsavedWork.set(token, save);
  return () => { unsavedWork.delete(token); };
}

export function hasPendingWork(): boolean {
  return writesInFlight > 0 || unsavedWork.size > 0;
}

/** Task 0132 (D4): unsaved work on screen that leaving the screen would throw away (a write in flight goes on anyway). */
export function hasUnsavedWork(): boolean {
  return unsavedWork.size > 0;
}

/** True when every registration can save itself, so "Save" can be offered before leaving. */
export function canSaveUnsavedWork(): boolean {
  return unsavedWork.size > 0 && [...unsavedWork.values()].every((save) => save !== undefined);
}

/** Saves every registration; resolves true only when all of them were saved. */
export async function saveUnsavedWork(): Promise<boolean> {
  const saves = [...unsavedWork.values()];
  if (saves.length === 0 || saves.some((save) => save === undefined)) return false;
  const results = await Promise.all(saves.map((save) => save!()));
  return results.every(Boolean);
}
