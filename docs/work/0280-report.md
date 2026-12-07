# Report 0280: the owner's test of next 930977ea (D1-D3) and the Review flow

Date: 2026-12-07
Branch: `feature/0280-owner-test-defects`, from `next` `930977ea`. Not merged (the owner merges).
Asked by: the design chat 7 Dec 12:58 (defects D1-D3 from the owner's test 12:40-12:43), 13:13 (the owner's Review flow
decisions, 12:55-13:11) and 13:25 (the owner's back link, 13:19). Task number 0280 taken by queue C.

## What changed
1. **The entry point decides the list** (owner 13:13, 1). Opened from a case (the case panel's link, `/review?case=`),
   Review lists only that case and its header counts only it. From the Review tab it lists every waiting case.
2. **Saved at once** (2, 6). The case field check no longer waits 10 s with Undo before it is sent: Use printed value
   and Keep case value are sent when pressed. That wait was the delay the owner saw after Keep case value (6).
   `UNDO_SECONDS` is removed. There is no Undo (owner 7 Dec 15:01, task 0281 cancelled): the Undo words and
   `changedToLine` are removed, and the note under the button says "Saved when pressed." (was "Undo after saving.").
3. **Done card** (4). After the last decision of a case opened from that case, the page area becomes its Done card:
   "Case <contract>: decision saved.", a status line that follows the case live (Moving on → Redacting → Waiting for
   approval / Exporting when it goes there → Exported ✓; a stopped case shows its status), Follow this case (the case on
   Cases) and Back to Cases. No jump to another case. A case opened from its link with nothing waiting says so.
4. **From the Review tab** (5, D1). After a case's last decision its Done card shows 2 s, then the next waiting case
   opens. The decided case stays open until then even when the server's list has already dropped it. With none left:
   "All clear: nothing waiting for you" and Back to Cases; it never shows while other cases wait (D1's cause: the
   linked case was followed after it had nothing left).
5. **The way back** (owner 13:19). Opened from a case, "← Cases › <contract>" stands above the title (Cases = the Cases
   page; the contract = Cases with that case's panel). The browser's Back and Esc (when nothing else is open) take the
   same step. Back on Cases, the page is as it was left: filter, search, opened groups, scroll (`casesView.ts`,
   sessionStorage, used only on the way back from Review). Not shown from the Review tab.
6. **D2: the field check's page off the value after the Reason list.** Nothing in the code scrolls it; the likely cause
   is a wheel over the open list (a native popup) scrolling the page behind it, which the test browser cannot reproduce.
   Each Reason pick now brings the page back to the value (`recentre`); keys on the list never move the page.
7. **D3: Cases, In progress opened with no rows and a black pill.** The 52 cases had started after Cases was opened, so
   task 0108 kept them all behind the "N new cases · Show" pill. Opening a group now shows all its cases; an open group
   still keeps newcomers behind the pill.

No switch: these are the owner's decisions on how the screens behave, not a new technique.

## Tests
- New `e2e-a11y/screens0280.spec.ts` (11, light and dark):
  - (1, 4, D1) from a case: only that case; after the save the Done card stays, its status line moves to Redacting and
    then Exported ✓, Follow this case and Back to Cases, no other case opened, never "All clear";
  - (5, D1) from the Review tab: Done card, then the next case on its first finding; header and list agree;
  - (5) last case: Done card, then "All clear: nothing waiting for you", "The queue is clear.", Back to Cases;
  - (1) a linked case with nothing waiting says so and shows no other case;
  - D2: keys on the Reason list leave the page; after the page is moved away, each pick brings the value back;
  - D3: cases started after Cases opened show when In progress is opened, no pill, still there after fold and open;
    an open group still keeps a newcomer behind the pill;
  - back link: both links and their targets, the contract back to the case with the filter kept; "← Cases" back with the
    filter kept; the browser's Back and Esc; no back link from the Review tab.
- On the code before the fix, the first version of these tests (before the 13:13 flow) failed for D1, D2 and D3
  (3 failed) and passed for the two unchanged behaviours. The flow tests were written for the new behaviour.
- **Tests changed** (the owner's decisions replace what they checked):
  - `screens0258.spec.ts`: "Keep case value waits out the Undo time" → "Keep case value is saved at once"; the three F-b
    tests (Undo line for 10 s, Undo sends nothing, leaving sends it) → one "sent at once"; the V6 tests, 0269's Enter
    test and the 0268 tests now expect the decision sent at once instead of after the Undo line.
  - `e2e-oidc/review.spec.ts` "finishing a page with a page check…": ends on the Done card, then "All clear: nothing
    waiting for you" (was "Nothing left to decide").
  - `fieldCheckRules.test.ts`: the `UNDO_SECONDS` assertion removed with the constant.
  - `e2e-oidc/review.spec.ts` mock: now answers `GET /case-field-checks/held` with an empty list (it answered `{}`).
    Review shows a case's Done card only once it knows the case's field check is not held (fail closed), so the
    test above never reached the Done card with the old mock.
  - `screens0148.spec.ts` D17: opened from a case, the header reads "4 findings need a decision" (was "4 findings · 1
    field check", which counted the other case's check; owner 13:13, 1) and no other case is listed.

## Commands run
- `npm ci` (lock file; no dependency added).
- `node node_modules/typescript/lib/tsc.js --noEmit`: 0 errors.
- `node --experimental-strip-types --test src/studio/fieldCheckRules.test.ts`: 28 passed.
- `npx playwright test --config playwright.a11y.config.ts e2e-a11y/screens0280.spec.ts`: 22 passed.
- `… e2e-a11y/screens0280.spec.ts e2e-a11y/screens0258.spec.ts --project=light`: see "Proof".
- All frontend suites with `LV_E2E_PORT_BASE=15375`, below-normal priority: see "Proof".
- `bash scripts/ci/check-product-names.sh`: clean. `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Proof
All suites, `LV_E2E_PORT_BASE=15375`, below-normal priority:
- `test:auth` 19 passed; `test:vocabulary` 317 passed; `test:ui-framework` 8 passed; `test:tablet` 110 passed.
- `test:oidc-signin` 262 passed, **1 failed**: `review.spec.ts:278` (the Done card never showed: the test's mock gave
  no answer for the held field checks; fixed in the mock, see "Tests changed"). Rerun `review.spec.ts`: 37 passed.
- `test:a11y` 526 passed, **2 failed**: `screens0148.spec.ts:17` light and dark (the header expectation the owner's
  entry-point decision replaces; see "Tests changed"). Rerun `screens0148.spec.ts`: 6 passed.
- Only those two test files changed after the full run. Typecheck after them: 0 errors.
- After the Undo was cancelled (second commit): the words and helper removed. Typecheck 0 errors;
  `fieldCheckRules.test.ts` 28 passed; `test:vocabulary` 317 passed; `screens0258` + `screens0280` 72 passed.
  Test changed: `fieldCheckRules.test.ts` F-b now checks there is no Undo word and the note names no Undo.

## Not done
- **Undo** (owner 13:13, 3): dropped. It needed a schema change (the old field value is not kept anywhere); the owner
  cancelled it (15:01, task 0281 cancelled): decisions save at once and stand; the Done card has no Undo.
- **The 'NOT FOR PRODUCTION' mark in the field-check viewer**: left as it is (owner 15:01; test licences only).

## Maps
- `13a-frontend-cases.md`: Review's entry point, Done card, way back and `casesView.ts`; the field check saved at once;
  the new-case pill (D3); the zoom row's `recentre` (D2).

No other product's name or behaviour in code.
