# Report 0246: a placeholder on its own cover is that covered value (P2)

Date: 2026-12-06
Branch: `feature/0246-placeholder-own-cover`, on `feature/0241-mrz-month-words` `e6fbab43` (0242 + 0241 + 0243) with C's `feature/0244-labels-after` `bb046530` merged in (the content of B's next tip). Not merged (overnight mandate: nothing into `next` tonight).
Asked by: A's proposal P2 (QUEUE-A 02:41 and 03:24); **approved by the design chat 6 Dec 03:38** with guard 5 run on the covered finding's own value.

## What changed
- **Cause**, from B's round on `d262a151` and A's live replays (03:20-03:24):
  - v6-16 and v6d-19 were still held with 0242 in.
  - On these runs the final check's model gave **no characters**, or "XXXX-XX-XX", for the date of birth it saw covered. On the run behind 0242 it had re-read the real date, which it rarely does.
  - 0242's guard 4 (the model's characters are the covered value) refused the placeholder.
  - v6-23's "redacted" (A 02:41) is the same pattern.
- **Fix**, `SecondCheck.onItsOwnCover`: characters without a digit ("XXXX-XX-XX", "redacted", "█", none) are a placeholder, no value. Guard 4 passes for them, and guard 5 is run with the covered finding's own value: it stands nowhere readable on the finished page (`coveredValueNowhere`).
- **Unchanged:** guards 1-3 still decide:
  1. a cover of the same kind, a quarter of its area inside the box or half its height in the box's row band;
  2. the model's label is the kind's own label;
  3. the box's page words hold no digit except ID-card field codes.
- A value with a digit still needs guards 4 and 5, as in 0242.
- **It holds less**: it counts only after B's full round (v6d + v6 + v6e python, 0 leaks, 14 of 14 traps).

## Tests (both ways)
`Task0246PlaceholderOwnCoverTest` (6, application):
- **Red on the old code, green now:**
  - v6-16's placement with "XXXX-XX-XX", nothing, "redacted" or "█";
  - v6d-19's two-row box over the field code "1" with nothing.
- **Green both ways:**
  - a date, or a 4-digit number, readable in the box: held;
  - another kind's cover, another label, no label, a box barely touching the cover, no cover under the box: held;
  - the covered date readable elsewhere on the page, with a placeholder or nothing: held; a cover without its value: held (design chat 03:38);
  - a different date with a digit: held; the covered date: taken, as in 0242.

**Changed on purpose:** two cases of `Task0242OwnCoverTest` ("REDACTED" and no characters: were held, now taken). The test notes why.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- New code, `MODS=securedoc-application TESTS=Task0246*,Task0242*,Task0197*,Task0205*,Task0212*`: 46 run, 0 failed.
- Old `SecondCheck.java` (from `e6fbab43`), `TESTS=Task0246*`: 6 run, 2 failed (the two red cases); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*` (before guard 5 on the covered value): domain 176, application 989, infrastructure 392 (109 DB skipped), API 1266 (171 DB skipped), 0 failed. Rerun on the stacked tip (with C's 0244 merged, and 0247):
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*` on the stacked tip (0246 + 0247 with C's 0244): domain 176, application 1020, infrastructure 392 (109 DB skipped), API 1266 (171 DB skipped) with **1 failure**: `SearchableRedactedPagesTest.theTextLayerHoldsTheOtherWordsButNoRedactedValue` ("raw PDF bytes holds part of a redacted value"). Alone it passed 3 of 3, and the whole API module again: 1266 run, 0 failed, BUILD SUCCESS. Likely cause, not shown: its raw-bytes check also reads the output's random document `/ID` (two 32-character hex strings), which can hold one of the values' last four digits by chance (about 3 in 1,000 runs); the test's own `withoutDocumentId` is not used there. Reported in QUEUE-A, test not changed.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0246`: 7048 references, 0 broken.

**Maps:** `01-detection/05-redaction.md` (the final check's own-cover step); REGISTER **LV-305**.

No other product's name or behaviour in code.
