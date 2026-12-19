# C: the browser tests' "today" at any hour

Work not from a task file: A's pointer of 15 Dec 20:37, picked up 18 Dec. Test code only; no product code.

## The problem

Several mocked browser tests failed in every CI run started between 00:00 UTC and early morning UTC (19:00 ET onward):
`e2e-a11y/cases0111.spec.ts` (true counts per group; row opens its panel), `e2e-oidc/exports.spec.ts` (the
"Exporting" status, 5 tests) and `e2e-oidc/reportTabs.spec.ts`. The Cases page counts "Exported today" by the
browser's calendar day (`Desk.tsx` `sameDay`), and the fixtures put those cases 30 minutes to 9 hours before the
real time; after midnight they fell on the day before. Seen on 18 Dec in CI 50416851486 (and A's two runs on 15 Dec).

## The change

- New `e2e-a11y/testClock.ts`: one `NOW` for the tests. In the day it is the real time at start; from local midnight
  to 10:00 it is 23:00 of the day before, so every "earlier today" fixture time (up to 9 hours back) is on the same
  day. `minsAgo` / `minsAhead` count from it.
- `harness.ts` `mockApi` sets the page's clock to `NOW` (`page.clock.setSystemTime`; the clock runs on from there).
  Every harness opener goes through `mockApi`.
- The harness, `e2e-oidc/exportFixtures.ts` and the a11y specs that had their own relative times
  (`cases0108`, `cases0108b`, `guides0095`, `proof0025`, `proof0026`, `screens0132`, `screens0280`) use it.
- `exports.spec.ts` "the case panel": its own fixed time is set after sign-in (sign-in now sets the clock).
- The mocked tokens' expiry stays real time + 1 hour, always after `NOW`.

## Proof

- `tsc --noEmit` over the changed files: no new error (one existing type error in `guides0095.spec.ts:72`, untouched).
- No local browser run: the CPU is booked. CI on this branch runs after 00:00 UTC, so it runs in the "night" mode
  this fixes (run id in the queue post).

## Map

`15-leftovers.md`: a line for `testClock.ts`; `exportFixtures.ts` line updated.

No other product's name or behaviour in code.
