# Report 0128: the cases-at-volume sort test no longer depends on timing

Date: 2026-11-29
Branch: `feature/0128-sort-test-timing`, from `next` at `2d665d1` (= integration head after ROUND 3 DONE). Round 4.
Outcome: **DONE** (test-only; no product code changed).

## Cause
`e2e-a11y/cases0108.spec.ts:48` (C saw it fail once in 0124's `test:standalone`: "the last saved view was the one before").
The View menu saves through SWR with optimistic data (`useCaseView` in `src/studio/caseView.ts`): the rows re-order **at
once**, and the PUT to `/me/case-view` follows. The test read the stand-in server's last PUT (`puts.at(-1)`) as soon as
the rows were in the new order, then reloaded the page. On a busy machine the PUT can still be on its way, so the test
read the previous save (or none), and a reload at that point gets the previous view from the stand-in server.
The density-and-columns test in the same file had the same pattern (`puts.at(-1)` right after the row changed).

The product is right: it shows the choice at once and saves it; nothing sorts wrongly.

## Change
`frontend/securedoc-ui/e2e-a11y/cases0108.spec.ts` only: both reads of the last save become
`await expect.poll(() => puts.at(-1)).toMatchObject(...)`, so the test waits until the server has the last choice
before it checks it or reloads. No fixed waits added; nothing else changed.

## Proof
`LV_E2E_PORT_BASE=15275`, `npx playwright test --config playwright.a11y.config.ts ...`

| Run | Result |
|---|---|
| Cause shown: temporary copies of the old and the fixed spec with the stand-in server's PUT held for 1.5 s (light; copies deleted afterwards) | old: **2 failed** at the two lines changed (line 63 sort, line 91 density: "Received has value: undefined", no save had arrived yet); fixed: **2 passed** |
| Old spec, sort test, `--repeat-each=15`, every core busy (a CPU burner on all 32 cores) | 29 of 30 passed; the 1 failure was the very first run, stuck at sign-in ("Loading workspace…") while the Vite dev server compiled cold under full load: shared harness start-up, not this test (see Notes) |
| **Fixed spec, whole file (3 tests), light and dark, `--repeat-each=10`: 20 spec runs in a row**; CPU burner on all 32 cores from 60 s in to the end, other sessions' suites running too | **60 of 60 passed** (3.8 min). CPU (sampled every 25 s): 83, 22, 23 %, then 98-100 % from 06:33:48 to the end, so about the last 12 spec runs (38 tests) ran on a fully busy machine |

## Notes
- A cold Vite dev server under full CPU load can take longer than sign-in waits in the shared a11y harness
  (`harness.ts` `signInAs`). Not changed here: it is shared by every a11y spec, and in a suite run this spec is never
  the first. If it shows up in CI, it is a harness task of its own.
- No TO-TEST entry (no product change).

No other product's name or behaviour in code.
