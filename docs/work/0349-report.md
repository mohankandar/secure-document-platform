# 0349 report: the reports' "finished by hand" index

Branch `feature/0349-audit-manual-fallback-index`, from `next` `831e6c64`.

## Why

Task 0346 (database health) found that the reports' "finished by hand" check reads every audit row on each call:

- `ReportingCaseRules.FINISHED_BY_HAND` looks for a case's successful manual fallback in `audit_records` by `resource_id`.
- The daily report's HANDLED count and `JpaComplianceReportReadAdapter.FINISHED_BY_HAND_SQL` use the check.
- No index starts with `resource_id`, so the whole table is read: 888 ms a call at 5 million audit rows, measured on 0346's throwaway database.

The owner said yes to 0346's recommendation (a) on 13 Dec at 10:20, through the design chat at 10:22. The recommendation was a partial index in a new changelog, tested on the throwaway database, for round 18.

## Change

- **New changelog `125-audit-manual-fallback-index.xml`** (expand only). It creates `idx_audit_records_manual_fallback_case` on `audit_records (tenant_id, resource_id) WHERE action = 'BUSINESS_MANUAL_FALLBACK_SUBMITTED' AND outcome = 'SUCCESS' AND resource_type = 'DocumentPackage'`.
  - The WHERE is the check's own conditions, as written.
  - The index holds one row per case finished by hand, so it stays small.
  - Rollback: `DROP INDEX IF EXISTS`.
  - There is no new table or column, and no row changes.
- **Where it is included:** right after 007, the other `audit_records` index (`db.changelog-master.xml:16`), not at the end. The roll-back tests count change sets from the end, so their counts do not change.
- **No code change.** The check already filters on these exact conditions.
- **Changelog number:** 124 is taken by A's 0336 (the CLERK stage, not yet in `next`), so this is 125.

## Proof

**New test `AuditManualFallbackIndexPostgresTest` (2 tests), on its own throwaway database:**
- The plan of the check (`SELECT count(*) FROM reporting_package_facts f WHERE … AND ReportingCaseRules.FINISHED_BY_HAND`, with sequential scans off) uses the index.
- The index's definition is partial on the three conditions.

**Red, then green:**
- Without 125 in the master list: 1 failure and 1 error (the plan does not use the index; the index does not exist).
- With 125: green.

**Targeted run:** `mvn -o -B -Pdev-build test -pl securedoc-infrastructure -am -Dtest=AuditManualFallbackIndexPostgresTest,JdbcDailyReportPostgresTest,StageJobsMigrationPostgresTest,VisionMigrationPostgresTest,AuditRecordsAppendOnlyPostgresTest,ReportingCaseRulesTest` gave BUILD SUCCESS, 19 tests, 0 failures:

| Test class | Tests |
|---|---|
| AuditManualFallbackIndexPostgresTest | 2 |
| JdbcDailyReportPostgresTest | 5 |
| StageJobsMigrationPostgresTest (roll-back counts) | 6 |
| VisionMigrationPostgresTest (roll-back counts) | 2 |
| AuditRecordsAppendOnlyPostgresTest | 1 |
| ReportingCaseRulesTest | 3 |

**On 0346's throwaway database** (`lv-0346-pg`, 200,000 cases, 5 million audit rows, schema at 123), with the install's own schema step from this branch's jar (`SchemaStep apply`):
- Only change set 125-01 ran. It took 718 ms (the whole step 7.8 s), and the index is 8 kB.
- The check for one entity over 30 days (40,000 cases), JIT off:

| | Plan | Time |
|---|---|---|
| Before | parallel sequential scan of `audit_records`, about 125,000 buffers | 266 ms |
| After | index-only scan of the new index | 0.23 to 0.28 ms (3 runs) |

**Note for an upgrade:** a plain `CREATE INDEX` holds writes to `audit_records` while it builds: 0.7 s at 5 million rows. The schema step runs before the app starts, so nothing is waiting on it.

**Data dictionary:** `scripts/Update-LexaVault-DataDictionary.sh` added the index line. Every table and column has a comment.

**Full verify** (`mvn -o -B -fae -T2 -Pdev-build verify` in `backend`, own throwaway database): BUILD SUCCESS, 0 failures; domain 238, application 1,344, scan bridge 149, infrastructure 568 (6 skipped), API 1,659 (11 skipped).

## Maps

- `11-operations.md`: the rule's line names the index, and says that a change to the rule's conditions is a change to the index's.
- `12-database.md`: the `audit_records` row lists its indexes, and there is a new entry for 125.
- `15-leftovers.md`: a new row for 125.
- `check-refs`: 0 broken.

## Rules

- Schema change approved by the owner, 13 Dec 10:20.
- No other product's name or behaviour in code.
