# Report 0137: fixed caps that hide work (REGISTER LV-003, LV-023, LV-024)

Date: 2026-11-30
Branch: `feature/0137-caps-hide-work`, from `next` at `3c4530f2` (round 6; `next` = integration head after PR #74)
Outcome: **DONE.**

## Plan check (also in QUEUE-B.md)
The code was as the task describes, at the lines it names. The open-export check reads `pipeline_jobs` (JDBC, no JPA entity), so it stays in memory; the purge now pages past it instead of stopping at it. The case-status check went into the SQL.

## What changed
**1. Retention purge (LV-003, high).**
- New queries `findDueRedactedAfter` / `findDueFinalAfter` (`SpringDataPackageLifecycleRepository`): the case status (`PURGE_STATUSES`: COMPLETED, FAILED, REJECTED, CANCELLED, VAULTED, APPROVED) is chosen in SQL by a join on `document_packages`, with keyset paging (`(redacted_delete_at, package_id)` and `(updated_at, package_id)`). Port `PackageLifecycleRepository.findDue…PurgeAfter`; its default pages over the old methods for the in-memory test stores.
- `PackageLifecycleService.sweep`: each step (redacted copies, final purge) reads page after page until 100 are purged or no due rows are left, so rows skipped for an open export job no longer stay in front. At most 20 pages a sweep (logged `RETENTION_PURGE_PAGES_REACHED` when reached). One log line per step counts what was skipped (`RETENTION_PURGE_SKIPPED step= purged= notFinished= exportOpen= backingOff= failed=`).
- A row that fails backs off: 15 minutes, doubling, at most 24 hours (X-15: no failure audit row every 15 minutes for ever). The back-off is kept **in memory on each server**: no schema change (a stored next-try time would need a column; I'd ask the owner first). After a restart each failing row is tried once more.
- The two loop bodies moved unchanged into `purgeRedactedCopies` and `purgeCaseFiles`. `stopUndeliveredAtKeepLimit` is untouched (LV-013).

**2. Empty-case expiry (LV-023).**
- New query `findEmptyCasesAfter` (`SpringDataDocumentPackageRepository`): CREATED, not hidden, opened before the cut-off, **no document and not API_SUBMISSION in SQL**, keyset `(created_at, id)`. Port `PackageRepository.findEmptyCasesCreatedBeforeAfter` (default pages over the old method).
- `EmptyCaseExpiryService.expireDue` reads the next page past cases skipped because their entity's time is later (at most 20 pages a run, logged). Each candidate is still checked again before it is closed.
- Not in this task: an abandoned case **with** files still never gets a delete time (07 #1, LV-023 note).

**3. Export lists (LV-024).**
- New `PipelineJobRepository.countByStatusGrouped` (one SQL count per destination and code, with the earliest first failure, oldest creation and earliest change) and `findByStatusAndDestination` (one destination, optionally one code, oldest first, with a limit).
- "Waiting for you": the total and the counts per code come from the SQL count; each destination lists at most 500 of its own jobs.
- IT queue: each group's count and first failed at come from SQL; each group lists at most 500 of its jobs (and their cases).
- Retry group reads **every** NEEDS_IT job of the destination and code (no cap), in the same chunks of 100 as before.
- Screens: when a group lists fewer jobs than its total, one line under it says "Showing 500 of N, oldest first" (`listedOfTotal`, Waiting for you and Support › Export). Nothing else on the Case File screens changes; the task asks for this line.

## Tests changed (said so here, as the rules ask)
`PackageLifecycleDashboardRetentionTest`: two tests retried a failed purge 0 or 1 second later. With the back-off that retry now happens after `FIRST_BACK_OFF` (15 min). One of them also checks that a retry inside the back-off is not tried (`visibility.attempts` stays 1). What they prove (the row stays retryable and is purged on the retry) is unchanged.

`ExportRetentionTest` (securedoc-api): its Mockito mock of `PackageLifecycleRepository` returned empty lists for the two new paged methods (a mock does not run interface defaults), so 7 of its 8 tests failed in the first full run. The fixture now lets those two methods call their real defaults (`thenCallRealMethod`), which page over the lists it already stubs. The tests themselves are unchanged.

## Proof
Throwaway PostgreSQL `lv-b-0137-pg` (postgres:16-alpine, 127.0.0.1:15532; removed afterwards), each test class in its own `lv_t_*` database. Maven with `-Dmaven.repo.local=C:\dev\lexavault\m2-queue-B` (rule 11), `-o -Pdev-build`.
- **New `CapsHideWorkPostgresTest` (securedoc-api): 6/6.** 150 skipped-but-due cases ahead of a purgeable one (final purge: 100 not finished + 50 with an export open; redacted purge: 150 with the master export open + 10 not finished); 150 old CREATED cases with files (and one empty API submission) ahead of an empty case; 150 empty cases not yet due for their entity ahead of another entity's due case; 600 NEEDS_IT jobs (count 600, list 500, Retry group 600, another code untouched); 600 WAITING_FOR_YOU jobs (total and counts per code 600, list 500).
- **The tests fail on the old code:** with the main code of this task taken out for one run (and the one assertion that calls a new method removed), all 6 failed at the stall: purge counts 0, the empty cases stayed CREATED, the counts were 500. Then restored.
- Backend, whole build with the PostgreSQL tests on: `mvn -o -Pdev-build verify`: domain 139, application 481, scan bridge 144, infrastructure 261 (2 skipped), API 1078 (8 skipped); 0 failed, BUILD SUCCESS. (The first full run had 7 `ExportRetentionTest` failures, from its mock fixture; see "Tests changed".)
- After merging `next` (`26bf202b`, with A's 0138) into the branch: the same full backend verify: domain 139, application 483, scan bridge 144, infrastructure 267 (2 skipped), API 1079 (8 skipped); 0 failed. (`next` brought no frontend change.)
- Frontend (`LV_E2E_PORT_BASE=15275`), `npm run test:standalone`: auth 10, vocabulary 279 (with the new `listedOfTotal` test), ui-framework 8, oidc-signin 237, tablet 110, a11y 450; 0 failed.

## Maps
Map 07 (purge flow, back-off, tests), 04 (empty-case expiry flow), 06 (Waiting for you and IT queue flows), 03 (S1, S3, S4, S10, grouped IT queue), 16 (X-4, X-5, X-6 FIXED; X-9, X-15 references), 13a and 13b (the new line, file sizes), CLEANUP (one reference). REGISTER LV-003, LV-023 and LV-024 are **FIXED (0137)**. Every map reference to a changed file was moved to its new line (three passes: `File:N`, `Class.method :N` and `File:N, M` forms; the lines whose code was rewritten were edited by hand). `python docs/architecture/maps/check-refs.py .`: 0 broken.

The REGISTER count table was stale before this task (for example, it showed 58 medium OPEN; the rows have 48). It is now counted from the rows, with PARTLY FIXED counted as OPEN: OPEN 168, TO BUILD 15, UNVERIFIED 10, RELEASE GATE 3, IDEA 1, MOOT 15, FIXED 20; 232 in all (after merging `next`, with A's LV-232).

No other product's name or behaviour in code.
