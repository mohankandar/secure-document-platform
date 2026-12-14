# Report 0286: field check when the printed value belongs to another open case

Date: 2026-12-08
Branch: `feature/0286-field-check-other-case`, from `next` `c0aab292`. Not merged (no merge into `next`).
Asked by: the design chat, 8 Dec 08:57 (owner's test 08:35); the badge part 09:34 (owner 09:32); the Review end 09:50 (owner 09:41).

## The defect
When the Primary field's printed value belongs to another open case:
1. the warning showed twice (the grey line and, after pressing the button, the red refusal with the same words);
2. the screen contradicted itself: "Case was entered with a typo" pre-picked and the button **Use printed value**,
   which saving refuses (documents never move from Review).

## What changed
### The Review tab badge (owner 09:32)
The tab showed 15 (9 findings + 6 field checks) while the Review tile and Needs you showed 13 cases.
- `reviewRules.ts`: `reviewBadgeCount` (the server's `totalCases`; 0 when not loaded or not a whole count) and
  `reviewBadgeLabel` ('13 cases waiting in Review').
- `CaseFileApp.tsx`: the Review badge uses them. The Review page header keeps the breakdown
  ('9 findings · 6 field checks need a decision').

### After a case's last decision (owner 09:41)
- (a) From the Review tab: no Done card and no page change (owner 09:44 confirms the words). One toast at the bottom, about 4 s (`toast.tsx`, unchanged), '<contract> saved · back in processing' and the next waiting case
  opens at once (`Review.tsx`, the effect after the open case empties; `REVIEW_DONE_WORDS.movedOn`). The Done card
  (Follow this case / Back to Cases) shows only when Review was opened from one case. `DONE_CARD_MS` is gone.
- (b) One message only: the yellow 'is fully reviewed and back in processing' toast is gone (`afterDecision`), and the
  field check panel's 'Saved. The case moves on to its next step.' is gone (`FieldCheck.tsx`; the word
  `decidedGoesOn` removed). The panel still says 'Saved. The case goes on once its findings are decided.' when the case
  does not move on (no Done card or toast then).
- (c) 'Use printed value' offered on another open case: that is the first item below; the owner's run was on `c0aab292`,
  which does not have 0286.
- Left as it is: finishing the case's last page from the Review tab shows 'Page N finished: …' and the case toast, two
  different facts.

### Another open case
- `fieldCheckRules.ts`: `usePrintedBlocked` (the check names `otherCase`), `reasonGroups` (the "Use the printed value"
  group greyed, its label ending "(belongs to another case)"); `suggestedReason` pre-picks "Document shows an older or
  related value" with the hint "Suggested: the printed value belongs to another open case." before anything else.
- `FieldCheck.tsx`: the dropdown uses `reasonGroups` (the group and its options disabled); the button therefore reads
  **Keep case value**; the red box is not shown when it says the same as the grey line; the Use key and `send('SAVE')`
  do nothing in this state (the grey line already says why). Reject case stays as it is.
- Map `13a-frontend-cases.md` (top-bar counts, item 8; the header line; the field check).

## Tests
- **Tests changed (task 0286, owner 09:41):** `screens0280.spec.ts` '0280 (5) the Done card for a moment' is replaced by
  '0286 … one toast and the next waiting case at once'; '0280 (5) after the last waiting case' now expects the toast and
  no Done card; the from-a-case test also expects no toast with the Done card; `saveTheCheck` no longer waits for
  'Saved.'. `screens0258.spec.ts` 'the saved answer said' now answers `resumed: false` and expects the waits-for-findings
  words. `e2e-oidc/review.spec.ts` 'finishing a page with a page check' expects the toast and no Done card.
- `reviewRules.test.ts` "0286": 13 cases with 9 findings and 6 field checks show 13; the label; the header keeps the
  breakdown; no badge when not loaded, 0, negative, fractional, text or NaN.
- `e2e-a11y/screens0148.spec.ts` "0286": two cases (4 findings, 2 field checks) show 2 (was 6), the spoken label, and
  the header '4 findings · 2 field checks need a decision'.
- `fieldCheckRules.test.ts` "0286": blocked or not (also no `otherCase` from an older server); the groups, labels and
  that the reasons are the same; the pre-pick is Keep and its button choice KEEP; without another case the typo
  pre-pick is as before.
- `e2e-a11y/screens0258.spec.ts` "0286": the line once, the pre-pick and its hint, the Use group and its three
  options disabled, Page was misread enabled, the button Keep case value and no Use printed value, an axe scan,
  nothing sent.

## Commands run
Run after 'owner done' (design chat 09:48), all at below-normal priority, from `frontend/securedoc-ui`, with
`LV_E2E_PORT_BASE=15375`:
- `npm ci --prefer-offline` (the lockfile as it is; no dependency added or changed).
- `npm run build` (tsc and vite): passed.
- `npm run test:auth`: 19 passed, 0 failed.
- `npm run test:vocabulary`: 319 passed, 0 failed (includes `reviewRules.test.ts` and `fieldCheckRules.test.ts` "0286").
- `npm run test:ui-framework`: 8 passed, 0 failed.
- `npm run test:oidc-signin`: 263 passed (includes `review.spec.ts`).
- `npm run test:tablet`: 110 passed.
- `npm run test:a11y`: 532 passed (includes `screens0148`, `screens0258` and `screens0280` "0286").
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Open
- With a Missing field as well, Keep is refused (nothing to keep for a missing field) and Use is now not offered, so only
  Reject case is left in that state. The design chat's fix says so; named here in case the owner wants otherwise.

No other product's name or behaviour in code.
