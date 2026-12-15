# ID page wording in Review: report

Order: design chat, 15 Dec 2026 08:03 (owner's yes 08:01: the one-line ID-page wording in Review; frozen screens: this change only). Branch `fix/id-page-review-wording`, from `next` 96ef003d.

## What changed

- C's finding: an ID page held for a person (`IdPages.REASON`, `ID_PAGE_TO_PERSON`) had no words of its own, so Review said "The photo reading could not read this page." It also headed the page "Unreadable: check by hand".
- `frontend/securedoc-ui/src/studio/words.ts`:
  - `PAGE_CHECK_REASONS`: `ID_PAGE_TO_PERSON: 'This page looks like an ID card. Please check it.'` (the design chat's sentence).
  - `PAGE_CHECK_WORDS`: the same code gets its heading label, "ID page: check by hand", and its why, "This page looks like an ID card. Please check it: look over the whole page and mark anything sensitive." The heading and the reason come from the same code in the same file, and task 0131 gives every page-check reason its own label and sentence. Without this entry the heading would still have said "Unreadable".
  - These are words only. No screen layout, component or style changed.
- `frontend/securedoc-ui/src/studio/words.test.ts`: a new test, "ID page wording". It reads the page-check codes the backend sends (the keys of `ReviewReasonWords.PAGE_CHECK`, plus `IdPages.REASON`) from the Java sources. Each code must have its own reason sentence, why and label. UNREAD, PAGE_CHECK and the four AI_* codes are listed by name to keep the general "could not read" words.
- Maps: `13a-frontend-cases.md` has a new "ID page wording" entry. The `reviewReason` line in `13a-frontend-cases.md` and `05-review.md` now points to 456; it said 433 and was already out of date.

## Proof

All commands ran from `frontend/securedoc-ui` in the worktree, with node_modules linked from the main checkout and the same package-lock.

| Command | Result |
|---|---|
| `npm run test:vocabulary` | 369 pass, 0 fail |
| the new test against the old `words.ts` (`git show HEAD:…/words.ts`) | fails: "ID_PAGE_TO_PERSON has its own sentence" |
| `npm run test:auth` | 19 pass |
| `npm run test:ui-framework` | 8 pass |
| `npm run test:tablet` | 110 passed (10.2 min) |
| `npm run test:oidc-signin` | 279 passed (7.1 min) |
| `npm run test:a11y` | 532 passed (21.8 min) |
| `npx tsc -b --noEmit` | exit 0 |
| `python docs/architecture/maps/check-refs.py .` | 0 broken |

## Open question for the owner

- The four AI_* page checks (AI_ANSWER_NOT_USABLE, AI_NOT_CONFIGURED, AI_EMPTY_ON_LONG_PAGE, AI_EMPTY_WITH_INSTRUCTIONS) still show "The photo reading could not read this page." That is not quite true for "no AI was set up" or "the AI found nothing on a long page". The test lists them by name so the gap is visible. Their own sentences are a separate small change, if wanted.
- The backend trial-report words (`ReviewReasonWords.PAGE_CHECK`) also lack `ID_PAGE_TO_PERSON`; the trial report says "the page needs a person's look (code ID_PAGE_TO_PERSON)". Not changed here (this order covers Review's wording only).

No other product's name or behaviour in code.
