# Report 0214: why "no value is kept" failed in the full run

Date: 2026-12-04
Branch: `feature/0214-no-value-kept-trace`, from `next` `42e29a5d`. Built and tested in worktree `lv-c-base`.
Outcome: **done. Test isolation only; no product path stores the value.** Test helper fixed (named below).

## Plan check
QUEUE-C 4 Dec 16:41 (design chat 16:30). No schema change, no dependency change, no frozen area, no product code.

## What happened
- The check (`AiPagesForAPersonDetectionTest:185`, and the same check in `NoRedactedValueSavedTest`, `LabelFreeDetectionHardSetTest`, `OptInPatternKindsDetectionTest`) writes every saved finding out with a reflective `dump` (`NoRedactedValueSavedTest.dump`) and fails if the text holds the test's SSN or its last four, "7531".
- The dump wrote every field, including the finding's random ids (`UUID`) and time stamps (`Instant`, to the micro- or nanosecond).
- **Which finding held the value, and what wrote it:** no field held it. I printed the three saved findings of `noAiSetUpWithNamesOnSendsEveryTextPageToAPerson` in two runs (a temporary print, not committed) and compared them with ids and times replaced. They are **identical**: the SSN finding (`own-label-rule`, offsets and box only) and two page checks (`ai-page-check`, `AI_NOT_CONFIGURED`). Neither the SSN nor "7531" appears in any field. Only 10 ids and 7 time stamps differ between runs.
- So the failing run's "7531" was inside an id or a time stamp. The failing document's findings were saved at 15:38:12.537–.539: a time stamp such as `…12.537531…Z` matches. Odds: about 29 places × 16⁻⁴ per id and about 9 places × 10⁻⁴ per time stamp; with 10 ids and 7 time stamps, about 1 in 100 per test. With five tests on this check in the module, an occasional failure is expected. It passed alone and in B's full run for the same reason.
- **What state the earlier test left:** none. The finding's fields don't depend on test order; the product has no shared state holding page text (`SecondCheck`, detection and the AI connector checked for static fields: only fixed tables, the AI request limit and request timing).

## Change (test only)
`NoRedactedValueSavedTest.dump` writes a `UUID` as `<id>` and an `Instant` as `<time>`. Both are typed fields that cannot carry a document's text. Strings, numbers and dates (`LocalDate`, so a date of birth) are still written. New test `NoRedactedValueSavedTest.task0214TheDumpLeavesOutIdsAndTimesButKeepsEveryValue`: an id ending in 7531 and a time `…12.537531Z` are no value; the text "Borrower SSN: …7531" and a date are still found. It fails without the change (`expected: <false> but was: <true>`).

## Proof
**Tests:** `cd backend; mvn -o -q -B -Pdev-build test -pl securedoc-api -am -Dtest='NoRedactedValueSavedTest,AiPagesForAPersonDetectionTest,LabelFreeDetectionHardSetTest,OptInPatternKindsDetectionTest' -Dsurefire.failIfNoSpecifiedTests=false`: 5, 5, 6, 14, 0 failed. No test removed; no assertion weakened (the same SSN and last four are searched in the same text; only ids and times are left out).
**Maps:** `01-detection/03-orchestration.md` (the `NoRedactedValueSavedTest` line). `python docs/architecture/maps/check-refs.py .`: 0 broken.
**Pre-merge:** origin/next `1b78b42d` (had not moved), with 0214 and 0212 merged on it (`210623d9`, one tested tree for both). `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0212m-pg`, removed): BUILD SUCCESS, domain 176, application 862, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed (`AiPagesForAPersonDetectionTest` included). No frontend or schema change.

No other product's name or behaviour in code.
