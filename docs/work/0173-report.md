# Report 0173: the R key on "Page to check" after ticking the box

Date: 2026-12-02
Branch: `fix/0173-r-key-after-tick`, from `origin/next` `4619107e`.
Outcome: **DONE on its own branch, pushed. Not merged into `next`: waits for "ROUND 7 DONE"** (round 8, §5 step 8).

## Plan check (QUEUE-C 16:40)
As written. `studio/Review.tsx:197-213` dropped every key while focus was in `TYPING_OR_DIALOG` (`studio/shortcuts.ts:9`, which starts with `input`). Ticking "I have reviewed this page" (`Review.tsx:398`, inside `.cf-decision`, the key zone) leaves focus on the box, so R did nothing. Two choices, both stated before coding:
- **Checkbox only, not radio.** Review has no radio input. On a radio button the arrow keys change the choice, and Review's handler would take over ArrowUp/Down to move the queue.
- **Cases unchanged.** Desk shares `TYPING_OR_DIALOG`, so its case-row checkboxes still ignore J, K and "/". This is outside the task.

## Change
- `studio/shortcuts.ts`: new `REVIEW_TYPING_OR_DIALOG`, the same list with `input:not([type="checkbox"])`. `TYPING_OR_DIALOG` is unchanged.
- `studio/Review.tsx`: the key handler uses it (import and one line). Nothing else changed.
- R calls the same `decide('redact')` as the button, so it runs the same checks (the tick is needed) and the same `POST /review-items/{id}/page-checked` with its audit.
- Maps: `13a-frontend-cases.md` (Review keys, Cases keys, line count) and `13b-frontend-admin.md` (shortcut zones, line count).

Frozen area (`src/studio`): the change is owner-approved (backlog, 1 Dec) and limited to the shortcut check and its tests.

## Tests
New in `e2e-oidc/review.spec.ts`, beside task 0074's page-check test (3 tests):
- **"task 0173: R after ticking the box with the mouse or with Space…":** tick with the mouse and press R, and p1 is sent `{reviewed:true, boxes:[]}`. On the next page, tick with Space and press R, and p2 is sent. No confirm or dismiss call is made.
- **"…after ticking, V, Shift R, J and K do what they do from the queue":**
  - Shift R opens no dialog (a page check has no "Redact all like this").
  - V sends nothing.
  - J and K move through the queue.
- **"…R in a text field in the decision panel still types "r"":** a text field placed in the decision panel takes "rvjkR". Nothing is sent and no dialog opens.

Checked against the old behaviour: with the selector set back to `TYPING_OR_DIALOG`, the first two fail (R and J dropped after ticking) and the third passes. With the fix, all 3 pass.

## Proof
`cd frontend/securedoc-ui`, with `LV_E2E_PORT_BASE=15375`:
- `npm run build`: built, no type errors.
- `npm run test:standalone`: **0 failed.**
  - auth 10, vocabulary 294, ui-framework 8.
  - oidc-signin **240** (237 + 3 new).
  - tablet 110, a11y 456.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- No backend change, no database and no AI server used (B's 7c benchmark).

## Noticed, not changed
- **V on a ticked page check:** it shows "Tick “I have reviewed this page” first." because `decide('keep')` answers every page-check V with that message. It did the same from the queue before this task. This is a candidate for the round-8 Review redesign.
- **Cases screen:** the case-row checkbox still ignores J, K and "/" (see the plan check).

No other product's name or behaviour in code.

## Merge (3 Dec, after ROUND 7 DONE)
- Design chat 18:47: leaving radio buttons out is right; no change.
- Under the slot (MERGE-SLOT 07:24): origin/next `3ca36487` merged into the branch (`10dc87c1`, no conflict).
- Pre-merge test on that tree, all 0 failed:
  - `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0173m-pg`, removed): **BUILD SUCCESS**. Domain 176, application 609, scan bridge 149, infrastructure 337 (2 skipped), API 1208 (8 skipped).
  - `cd frontend/securedoc-ui; npm run build; npm run test:standalone` with `LV_E2E_PORT_BASE=15375`: built. Auth 10, vocabulary 294, ui-framework 8, oidc-signin 240, tablet 110, a11y 456.
  - `check-refs`: 0 broken.
