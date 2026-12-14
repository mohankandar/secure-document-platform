/**
 * Task 0272 (design chat 2026-12-07 01:03): which entity local test mode sends. Pure, so it is tested without the app;
 * `api/config.ts` keeps the picked id for the browser tab and sends it as X-Tenant-Id in LOCAL mode only.
 */

const UUID_SHAPE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function isEntityId(value: string | null | undefined): value is string {
  return typeof value === 'string' && UUID_SHAPE.test(value);
}

/** The entity sent: a stored, well-formed id, else the demo entity. */
export function localEntityOf(stored: string | null, demo: string): string {
  return isEntityId(stored) ? stored : demo;
}

/** The picked entity is no longer one to pick (removed, suspended, or no list here): back to the demo entity. */
export function localEntityGone(picked: string, demo: string, choices: { id: string }[]): boolean {
  return picked !== demo && !choices.some((c) => c.id === picked);
}
