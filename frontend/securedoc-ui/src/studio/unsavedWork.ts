import { useEffect, useRef } from 'react';
import { registerUnsavedWork } from '../api/pendingWork';

/**
 * Registers unsaved or in-progress work on screen while `active` is true, so an organization switch, a role switch or
 * leaving the screen asks for confirmation first (task 0132, D4). `save` (optional) is the screen's own save, offered
 * as "Save" in that question; it resolves true when saved. The registration is removed when `active` becomes false or
 * the screen unmounts.
 */
export function useUnsavedWork(active: boolean, save?: () => Promise<boolean>): void {
  const latest = useRef(save);
  latest.current = save;
  const canSave = save !== undefined;
  useEffect(
    () => (active ? registerUnsavedWork(canSave ? () => latest.current?.() ?? Promise.resolve(false) : undefined) : undefined),
    [active, canSave],
  );
}
