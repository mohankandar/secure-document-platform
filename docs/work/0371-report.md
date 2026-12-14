# 0371 report: an unreadable page is never accepted unchanged (backlog C11)

Design: `queue/docs/c10-unreadable-page-accept.md`. Owner's yes for the frozen Review screen: 18:46 (via the design chat). Branch `feature/0371-unread-page-statement`, from `merge/round18` `b56bd7e7`.

## Problem

A page held as unreadable (a page check, `UNREAD_PAGE`) could be closed with one key, without a confirmation:
- the screen's "Nothing readable" (R) sent `page-checked {reviewed: true, boxes: []}`;
- the server dismissed the page, so any value on it was delivered.

The as-proposed pass did exactly this and delivered a card number. The other two paths already asked for the statement:
- deciding the item alone is refused;
- "Finish this page" needs the "nothing else is readable" tick.

## What changed

- **Server:** `FocusedReviewService.checkPage` with no box now needs `nothingElseReadable: true`. Without it the server answers REV_004 "Confirm that nothing on the page is readable"; the page stays open and nothing is audited. With the statement, the audit detail ends `boxes=0, nothingReadable=stated`. With one or more boxes, nothing changes.
- **API:** `PageCheckRequest` gains `nothingElseReadable`. A client that sends only `reviewed: true` with no box is refused, which is fail closed.
- **Screen** (`Review.tsx`):
  - "Nothing readable" (R) with no mark opens the confirmation finish-page already uses (`ConfirmDialog`), with the same tick `NOTHING_ELSE_READABLE`.
  - The flag is sent only once the tick is ticked and "Nothing readable" is pressed. Cancel sends nothing.
  - While the confirmation is open, the review keys are off.
  - No new component and no new wording for the tick.
- **Map 05** (review), page-check flow, item 3.

**Why general:** this is one rule for every unreadable page, whatever held it, and it is the same statement finish-page asks for.

**What it doesn't do:** it can't stop a person who ticks without looking. The statement is theirs, kept in the audit with their name.

No schema change, no new LV code, no new dependency. No other product's name or behaviour in code.

## Tests

- New: `ReviewPageCheckTest.task0371WithNoBoxThePageClosesOnlyWithTheStatementThatNothingIsReadable` (fails without the fix: the old code closes the page).
- **Changed tests, said plainly** (they asserted the old one-key close, which is the behaviour this task removes):
  - `ReviewPageCheckTest`: the two no-box calls now make the statement, and the audit line expects `nothingReadable=stated`.
  - `e2e-oidc/review.spec.ts`: the page-check test (Cancel sends nothing; the tick is needed; then it is sent with the flag) and the two task 0173 tests (R asks first).
  - `e2e-a11y/keyboard0089.spec.ts`: the 0074 keyboard walk ticks the statement with Space and confirms with Enter.
  - `e2e-a11y/states0089.ts`: the state "Page to check: refused" confirms first; there is a new state for the confirmation.

## Commands and results

- `mvn -o -B -q -T1 -Pdev-build -pl securedoc-api -am test -Dtest='ReviewPageCheckTest,FocusedReview*,*ReviewPageCheck*,*FinishPage*,*Review*Controller*'`: **green**.

  | Test class | Tests |
  |---|---|
  | ReviewPageCheckTest | 6 |
  | Task0186FinishPageTest | 8 |
  | FocusedReviewControllerSerializationTest | 4 |

  - The first run had 2 red tests, both from my own first version:
    - (1) the new check ran before the item and case checks, so a wrong item got REV_004 instead of REV_006. **Fixed in the code:** the check now runs after them.
    - (2) I had also added `nothingReadable=stated` to finish-page's audit line, which is outside this task. **Reverted.**
  - No test was changed to pass.
- **Fails without the fix:** with the check disabled, `task0371…` fails ("Expected ValidationException ... but nothing was thrown"). The code was restored after.
- Frontend:
  - `tsc --noEmit`: clean.
  - `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`):

    | Suite | Result |
    |---|---|
    | auth | 19 |
    | vocabulary | 368 |
    | ui-framework | 8 |
    | oidc-signin | 279 (includes the changed `review.spec.ts`) |
    | tablet | 110 |
    | a11y | 530 passed, **2 failed** |

  - The 2 failures were the same accessibility state, "0074 Page to check: refused", in light and dark. Its steps clicked "Nothing readable" and expected the server's error at once, but the confirmation now comes first. **Changed state, said plainly:** it now ticks the statement and confirms (`e2e-a11y/states0089.ts`). A new state, "0371 Page to check: nothing readable asked", scans the confirmation itself.
  - Rerun of the page-check accessibility tests (`states0089.spec.ts` and `keyboard0089.spec.ts`, `-g "0074|0371"`): **14 passed**. The other 530 accessibility tests passed in the full run; this change touched only that state file.


## For B

The as-proposed pass (`owner-run.mjs:1336`) sends `{reviewed: true, boxes: []}`, which the server now refuses. Please count those pages as **held, not accepted unchanged**, rather than sending the statement: the pass cannot make it.
