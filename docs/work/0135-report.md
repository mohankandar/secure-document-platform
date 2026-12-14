# Report 0135: the Review queue lists every case waiting in Review (REGISTER LV-001, critical)

Date: 2026-11-29
Branch: `feature/0135-review-queue-all-cases`, from `next` at `b921255` (round 5, after 0134 and 0136)
Outcome: **DONE** for items 1-4; **item 5 (LV-025) not done**, proposed as its own task (below).

## Plan check (also in QUEUE.md)
The code was as the task describes. `FocusedReviewService` read `findByTenantId(tenant, 0, 250)`: cases of every status, a `PageRequest` with no sort. It kept the review ones in memory and then read each case's documents a second time. The top-bar Review count is `totalItems` from the same `GET /review-items` (`CaseFileApp.tsx:78`), so the backend fix also fixes the count. One difference from the task: priority lives in its own table, and the queue already sorts the items in memory by priority, then by case creation time. Since every case in Review is now loaded, SQL orders by creation time and id, and the order on screen stays the same.

## What changed
1. **New query:** `SpringDataDocumentPackageRepository.findByTenantIdAndStatusInOrderByCreatedAtAscIdAsc`. It returns the entity's cases at PENDING_REVIEW or IN_REVIEW, oldest first, with no cut-off. Port `PackageRepository.findInReview(tenant)`: the JPA adapter overrides it with that query. The default, for in-memory test copies, reads every case once, filters and sorts.
2. **`FocusedReviewService`:** the entity-wide queue uses `findInReview`. The single-case path (`packageId` given) is unchanged.
3. **One document read per case:** the queue takes the documents from the loaded case (both paths load them) instead of reading them again.
4. The 100-item cap and `totalItems` (the count of all waiting items) are unchanged.
5. No schema change. The query uses `idx_document_packages_tenant_id`. A `(tenant_id, status)` index would help an entity with very many cases, but it is a schema change (owner's call).

## Item 5 (LV-025): not in this task
The backend already returns `totalItems` for every waiting item, and the top bar shows it. What is left is on the screen: `/review?case=` filters the 100 returned items in the browser, the Cases list's "No open findings" is built from those items, and "Redact all N like this" counts only loaded items. Fixing that means using the existing `packageId` scope and showing "more waiting" on three Case File screens (`Review.tsx`, `Desk.tsx`, `data.ts`). That area's look is frozen, and the change needs its browser tests. It is not small, so I propose it as its own task.

## Proof
Throwaway PostgreSQL `lv-0135-pg` (postgres:16-alpine, port 55435; removed afterwards). `mvn -Pdev-build -o`, local repository `~/.m2`.
- **New `ReviewQueueAllCasesPostgresTest` (securedoc-api): 5/5.** It covers:
  - 300 finished cases plus 1 in Review created last: the queue lists it, and `totalItems` = 2 (its 2 items);
  - both review statuses are listed, and PROCESSING, PENDING_FINAL_APPROVAL, COMPLETED, REJECTED and FAILED are not;
  - order: Urgent, then Normal oldest first, then Low (and SQL returns oldest first);
  - another entity's case in Review is not listed;
  - 3 cases with 40 items each: 100 items returned, `totalItems` = 120.
- **The test fails on the old code:** with `findByTenantId(tenant, 0, 250)` put back temporarily, `aCaseInReviewAfter300FinishedCasesIsListedAndCounted` failed with "expected: <2> but was: <0>". The fix was then restored, and the run below was a `clean` build.
- `mvn -Pdev-build -o clean install -pl securedoc-domain,securedoc-application,securedoc-infrastructure`: domain 139, application 460, infrastructure 245 (2 skipped), 0 failed.
- securedoc-api, the review and pipeline set (`*Review*Test`, `FocusedReview*`, `StagedPipelinePostgresTest`, `ReviewedPageStaysTest`, `UnplacedFindingHoldsTheCaseTest`, the new class): 52/52.
- securedoc-api, full module: started after the runs above and still running when this was committed (targeted tests per rule 9 are the proof). Its result is recorded under Session notes in QUEUE.md.
- Map references (Node port of `check-refs.py`; Python is not installed here): 6415 references, 0 broken.

## Maps
Map 05 has Flow A steps 4 and 5, the features, the tests, suspects 1 and 3 and the file sizes updated. Map 12 has the new query. REGISTER LV-001 is **FIXED (0135)**; the counts are now critical OPEN 0 and FIXED 2. Every map reference to the four changed files was moved to its new line (88 lines in 9 maps; one bare reference in map 16 that pointed at another file was kept as it was, now with its file name).

No other product's name or behaviour in code.
