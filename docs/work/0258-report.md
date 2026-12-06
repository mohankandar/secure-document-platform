# Report 0258: round 10 Review UI (U1–U8) and the Review safety rule

Date: 2026-12-06
Task: design chat 11:37 (QUEUE-C), frozen `studio` area approved for exactly U1–U8 and the safety rule. Plan posted 11:39, approved 11:53 (help lines left out; tests named; "Redact the remaining N" with no confirmation).
Designs: canvas `2cc7c6ea` artboards `ReviewR10Findings`, `ReviewR10FieldCheck`; canvas `0ac6c1d0` artboard `Main` (owner 11:24: build the field check as drawn).
Three parts, one PR each. Branch `feature/0258-review-r10` from `next` `7d788ffa`.

## Part 1: lists and words (U1, U3, U4, U8)

**U1, Needs you** (`Desk.tsx`, `words.ts`): open by default; folds from its heading line and keeps its count; empty, one line "Needs you: 0, all clear" (no empty card). In progress and Exported today start folded, as before.

**U3, Review list** (`Review.tsx`, `reviewRules.ts`): the open case's own row is the header (number in bold, Urgent, counts), with no grey line repeating its fields; page rows indented, named without the case number ("04-card-auth.pdf · page 1", the count at the row's end, the full name on hover) (`shortFileName`). The member number and the other case fields now head the page view (`CaseHeader`). The finding rows under each page stay until part 2 (U2 moves them to the right panel).

**U4, field check, as drawn on `0ac6c1d0` Main** (`FieldCheck.tsx`, `fieldCheckRules.ts`, `Review.tsx`, `RejectCase.tsx`, `studio.css`):
- 1: list row is the case header, one row "Contract number doesn't match"; no grey repeat, no "Case field check / before export" card.
- 2: the same words everywhere: "1 finding", "1 field check", "11 findings · 7 field checks need a decision" (`caseCounts`, `reviewHeadline`).
- 3, 13: no table and no repeated explanation; the place is said once.
- 4, 8: actions only in the right panel: field cards, Reason, then Use printed number (R) / Keep case number (V), locked until a reason is typed. "Use this value" is gone.
- 5: one line per place, "note.pdf · page 1 · typed", normal colour (`foundWhere`).
- 6: "Entered by the user"; each label beside its value.
- 7, 9: every value boxed alike, wide enough for its whole length; a note on its own line.
- 11: page title "01-note.pdf · page 1 of 1", full name on hover (`pageCaption`).
- 12: the Reject row above the columns is gone, so list, page and panel start level (checked in the browser test).
- 14: titles in sentence case ("Contract number doesn't match").
- 15: "Reject case…" is a small red link at the panel's foot with its confirmation, on both Review pages.
- 10 (opens zoomed to the value) is part 3 (U5), with the rest of the viewer.

**U8** (`printedBlockedByScan`): when Use printed number is off because the only printed value was read from a scan, the button carries one line under it and the same hover tip: "Read from a scan, so it can't replace the case number. Check the page, or keep the case number." The rule is unchanged: a scan-read value is never offered (`offeredValues`).

**Changed on purpose:**
- Typing a different value into a case field from Review is gone (as drawn: no inputs). Use printed number takes the offered printed values and asks first, as before.
- The reason is no longer filled in for the person: both buttons stay locked until they type one.
- Removed as unused: `resultLabel`, `agreementLine`, `notOfferedWhy`, `correctedReason`, `keptReason`, `fieldHint`, `nextStepLine`, `fieldCheckItem`, `pageCount` and their tests.
- Hardening: a marks answer that is not a list draws nothing (it crashed the page before); a review item with no file name no longer crashes the list (found by `caseRows.spec.ts` during this task); the Reject link has a 44 px tap area.

**Tests changed (named):**
- `reviewRules.test.ts`: header and count words; `pageCount` lines removed.
- `fieldCheckRules.test.ts`: tests of the removed functions removed; the caption no longer says "Redacted copy".
- `e2e-oidc/review.spec.ts` (0186 list test): the case header replaces the grey title line; the count stands at the row's end, on the same line (it was on its own line); "2 findings" for "2 items".
- `e2e-a11y/screens0148.spec.ts`: "4 findings · 1 field check need a decision".
- `e2e-a11y/screens0132.spec.ts`: the panel heading "Loan number doesn't match".

**Tests added:**
- `reviewRules.test.ts`: the same words everywhere; short file names, including no file name.
- `fieldCheckRules.test.ts`: the panel title, the one-line place, U8's rule and words.
- `e2e-a11y/screens0258.spec.ts` (light and dark):
  - Needs you folds and keeps its count, and its empty line;
  - the field check as drawn, with an axe scan;
  - the columns start level;
  - U8 on the button.

## Proof (part 1)
All commands run from `frontend/securedoc-ui`. Worktree `lv-c-base`, after `npm ci` (lock file unchanged).
- `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`):
  - test:auth 10 pass, test:ui-framework 8 pass;
  - test:oidc-signin: 241 passed, 1 failed (`caseRows.spec.ts` "Review has Reject case": the crash on an item without a file name). Fixed, then `caseRows.spec.ts` + `review.spec.ts`: 34 passed.
- `npm run test:tablet`: 105 passed, 5 failed: the new Reject link was under the 44 px tap size (`smallControls`). Given a 44 px tap area, then 110 passed.
- `npm run test:a11y`: 464 passed, 2 failed: keyboard0089 "Reject from Review" (the Tab helper reads the text, and the link's "…" made it "Reject case…"). The dots are now drawn in CSS and never read out. Then `keyboard0089`, `screens0258`, `states0089`: 200 passed.
- Reruns after the last change: tablet "Review": 15 passed; `caseRows.spec.ts` + `review.spec.ts`: 34 passed; test:auth 10, test:vocabulary 290, test:ui-framework 8 (with `tsc --noEmit`): 0 failed.

**Map:** `13a-frontend-cases.md` (F2 groups, F6 1–4 and 8, F6b, Features, Tests). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No schema change, no migration, no dependency. No other product's name or behaviour in code.
