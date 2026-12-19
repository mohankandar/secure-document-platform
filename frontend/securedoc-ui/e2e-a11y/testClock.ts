/**
 * The browser tests' "now", shared by the fixtures and the page's clock.
 *
 * The screens count a case as "today" by the browser's calendar day, and the fixtures give times relative to now (a case
 * exported 30 minutes ago, another 9 hours ago). Run in the first hours after midnight, those times fell on the day
 * before and the "today" counts dropped. So: in the day, NOW is the real time when the tests start; from midnight to
 * 10:00 it is 23:00 of the day before, so every "earlier today" time up to 9 hours back is still on the browser's day.
 * `mockApi` sets the page's clock to it (the clock then runs on from there); fixture times count from it.
 */
const SAFE_FROM_HOUR = 10;

function testNow(real: number): number {
  const at = new Date(real);
  if (at.getHours() >= SAFE_FROM_HOUR) return real;
  at.setHours(-1, 0, 0, 0); // 23:00 of the day before
  return at.getTime();
}

export const NOW = testNow(Date.now());

/** `m` minutes before the tests' now, as the API sends it. */
export const minsAgo = (m: number) => new Date(NOW - m * 60_000).toISOString();

/** `m` minutes after the tests' now. */
export const minsAhead = (m: number) => new Date(NOW + m * 60_000).toISOString();
