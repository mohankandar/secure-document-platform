# P1-B audit fixes: musts 1, 2, 3 and 5

Design chat 20 Dec 07:31: "P1-B fixes: yes, own branches from next, tests first, C looks." This branch is
`p1/B-audit-written-with-action`, from next `f36583b3`. The sweep report is `docs/work/P1-B-audit.md`
(branch `p1/B-audit-sweep`).

## What changed

1. **The decision and its audit are one transaction.** `FocusedReviewController.resolve` runs the confirm or
   dismiss in a `TransactionTemplate`. A failed audit insert rolls the decision back. An optimistic-lock clash at
   commit becomes REVIEW_ALREADY_DECIDED, as the page check does. The case's dispatch already waits for the commit,
   and the label-spelling count keeps its own transaction.
2. **A purge that happened is never recorded as failed.** In `PackageLifecycleService`, the erase and the save are
   the only steps whose failure gives a FAILURE row. After them, a success row that cannot be written is logged as
   `AUDIT_NOT_WRITTEN ... purge=DONE`, and a failed follow-up is logged as `RETENTION_FOLLOW_UP_FAILED`. The case
   counts as purged.
3. **No silent audit failure on the detection-failure path.** `SensitiveDataDetectionService.handleFailure` runs its
   three best-effort steps through `bestEffort`, which logs `DETECTION_FAILURE_STEP_FAILED step=... type=` (the class
   only, never the message).
5. **The audit export is never cut silently.** One row past the 5,000 cap is read. A selection over the cap is
   refused (CFG_001, "choose a shorter period ... export it in parts"), and nothing is exported or audited as
   exported. `AuditRecordFilter`'s cap is now 5001.

Not in this branch: must 4 (tamper chain over `audit_records`, a schema change) and must 6 (SIEM export). Both are
asked of the design chat (QUEUE-B, 07:54).

## Proof

All runs are `cd backend; mvn -B -Pdev-build -pl securedoc-api -am test ...` (CPU slot booked).

- **New tests against the old code** (the fixed files swapped for their old versions):
  `-Dtest=ReviewDecisionAuditInOneTransactionTest,PackageLifecycleDashboardRetentionTest,DetectionFailureStepsAreNeverSilentTest,AuditExportNeverCutSilentlyTest`.
  9 failed:
  - review: 4 of 4, because the decision is kept with no audit row and the commit clash goes unseen;
  - purge: 2, because the case counts as not purged and a FAILURE row is written;
  - detection: 1, because no log line is written;
  - export: 2, because only 5,000 rows are read and nothing is refused.
  The 10 tests that were already in `PackageLifecycleDashboardRetentionTest` passed.
- **Same tests with the fix:** 14 application tests and 6 api tests ran; 0 failed.
- **Two decisions at once, on PostgreSQL (C's look, 09:41; C withdrew the must at 09:50 and asked to keep the test as a guard).**
  The test is `ReviewRaceAuditPostgresTest`. It runs in the running app, on a throwaway PostgreSQL 16 of my own that was removed afterwards.
  - Another session decides the finding first and holds its row lock.
  - The app's decision then runs, and its update waits on that lock.
  - The other session commits, and the test counts the audit rows.
  Results:
  - With `JpaAuditPortAdapter.record()` made REQUIRES_NEW (C's case): the refused reviewer has 1 decision row, and the test fails.
  - As the code is: 0 rows, the first decision stands, and the refused reviewer gets REVIEW_ALREADY_DECIDED. 2 of 2 passed.
  My first run of it set an invalid document status, so both runs failed in setup. I fixed the test and ran it again.
  The suites run with the test in (it is skipped without a database): api 1832, 239 skipped, 0 failed.
- **Suites:**
  | Module | Tests | Failed | Skipped |
  |---|---|---|---|
  | domain | 257 | 0 | 0 |
  | application | 1767 | 0 | 0 |
  | infrastructure | 744 | 0 | 134 |
  | api | 1830 | 0 | 237 |

  The build succeeded.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

The first try did not compile, and two errors of mine were fixed before this proof:
- a variable was declared inside the split `try`;
- the test imported `Confidence` from the wrong package.

Maps: 05-review (Flow C step 4, issue 6 marked fixed), 07-retention (purge audit), 01-detection/03-orchestration
(detection-failure steps), 11-operations (export). Their refs were shifted once from HEAD.

No other product's name or behaviour in code.
