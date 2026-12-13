# 0346: database health review (read-only)

Task from the design chat (12 Dec 18:45, owner 18:42): "unused columns, unused tables, proper relations, indexes,
speed of operations". This is a read-only review. There is no schema change in this branch; each proposed fix
needs the owner's word and its own changelog. It feeds the cleanup round (week 3).

**State:** done; the fixes wait for the owner's word.
- Part 1 (static inventory from the code and the dictionary) is done.
- Part 2 is done (13 Dec, on a 200,000-case throwaway database): section "Part 2 results". Two checks need the
  owner's database and are written as read-only query files for the owner: orphans (`test-tools/db-health/orphans.sql`)
  and real index use.

The ranked list is at the end ("Ranked list").

## How part 1 was made

Base: `next` `83e33d78`. Scripts are in `test-tools/db-health/`, and each reads `docs/data/DATA-DICTIONARY.md` (135
tables, 1,304 columns):
- `inventory.py`: each LexaVault table and column against the main code. It searches java, sql, xml, yml and
  properties under `backend/*/src/main`, but not the changelogs or the comments file, so a column named only in
  its migration counts as unused.
- `readwrite.py`: each used column, by the SQL context of each mention. It is read if any mention is in a select
  list, where, order, join, `rs.get*` or a JPA entity; otherwise it is written only.
- `keys.py`: `*_id` columns with no foreign key; foreign keys that no index leads with their columns; plain
  indexes that are a prefix of another index.

These are heuristics: every hit below was, or will be, checked by hand before it goes into the ranked list.

## Part 1 findings

### A. Tables no code uses (6), all already marked retired in the dictionary

| Table | Dictionary says | Proposed |
|---|---|---|
| `document_intelligence_bundles` | retired by 0117, "dropped later" | drop (one changelog with the next three; the foreign keys between them go with them) |
| `package_processing_intelligence_snapshots` | retired by 0117, nothing writes it | drop |
| `tenant_document_intelligence_policies` | retired by 0117 | drop |
| `tenant_license_assignments` | retired, LexaVault's former licensing | drop |
| `tenant_license_records` | retired, LexaVault's former licensing | drop |
| `enterprise_identity_connection_history` | "the only history of who changed" the old sign-in connections | **owner's choice:** keep as a record, or export it to the audit trail and then drop it |

### B. Columns no code names (8)

To check by hand in part 2: the reporting columns are written by database triggers (changelog 025), not by the code.

| Column | Seen so far |
|---|---|
| `branding_configurations.accent_color` | not named by any main code |
| `reporting_package_facts.reprocess_count`, `last_reprocessed_at`, `package_purged_at`, `source_deleted_at`, `last_delivered_at` | written by the 025 triggers on audit rows; no code reads them. `JdbcDailyReport` reads `select f.*` but none of these names. |
| `reporting_package_dimensions.captured_at` | written by its trigger |
| `reporting_package_events.event_id` | not named |

### C. Columns written but never read (heuristic: 34)

The first count, 59, missed reads written with a table prefix such as `d.possible_version_of`. With that fixed it is
34. 19 of them are records of who changed what and when (`updated_at`, `updated_by`, `changed_at`, `changed_by`,
`decided_at`, `decided_by`, `learned_at`, `counted_at`, `chosen_at`, `created_at`), kept on purpose and not proposed
for removal. The other 15:

| Column | First look |
|---|---|
| the 5 `reporting_package_facts` columns, `reporting_package_dimensions.captured_at`, `reporting_package_events.event_id` | in B above: trigger-written, read by nothing |
| `branding_configurations.accent_color` | named by nothing: drop candidate |
| `before_review_page_readings.read_at` | written by 0316; a record of when the page was read; keep or drop is the owner's choice |
| `integration_sender_certificates.added_by`, `retired_at` | 0309b's record of who added a certificate and when it was retired, as platform-core's credential model keeps them: keep |
| `label_spelling_documents.document_id` | part of the "each document counts once" key: used by the insert's conflict rule, keep |
| `licence_metered_documents.package_id`, `slot_id` | the metering record per document: to check with the licence design whether a report should read them |
| `package_rejections.rejected_by` | who rejected a case: a record, keep |

### D. Relations: `*_id` uuid columns with no foreign key (59)

Many have no foreign key on purpose:
- `tenant_id` where the entity lives in platform-core's tables;
- `correlation_id` and `actor_id`;
- `audit_records` and `document_redaction_records`, which outlive the case.

To check one by one; candidates where a case's own rows point at it with no foreign key:
- `documents.batch_id` → `case_batches`;
- `documents.replaces_document_id` and `lineage_id`;
- `case_batch_files.package_id`, `batch_id` and `document_id`;
- `case_batches.package_id`;
- `processing_incidents.package_id` and `document_id`;
- `pipeline_jobs.document_id` and `destination_id`;
- `delivery_submission_documents.package_id`;
- `document_export_records.package_id`;
- `licence_metered_documents.package_id`;
- `migration_list_items.package_id`;
- `intake_observations.package_id`;
- `reporting_package_events.package_id`.

Part 2 checks for orphans on a filled database. The question for each is whether a missing foreign key let rows
outlive their parent.

### E. Foreign keys with no index led by their columns (34)

A delete of the parent row, or a join from it, then scans the child. The ones on case tables that matter for
speed:
- `delivery_submissions.package_id`
- `derived_deliveries.package_id` and `source_document_id`
- `document_export_records.document_id`
- `delivery_submission_documents.document_id`
- `package_export_records.package_id`
- `processing_incident_events.incident_id`
- `processing_storage_cycle_pins.package_id`
- `case_batch_holds.target_package_id`
- `external_intake_documents.received_document_id`

The `tenant_id` foreign keys without an index matter little (few entities, never deleted).

### F. Plain indexes made redundant by a longer one (4 confirmed; partial indexes excluded)

| Table | Index | Covered by |
|---|---|---|
| `audit_records` | `idx_audit_records_tenant_id (tenant_id)` | `idx_audit_records_tenant_occurred (tenant_id, occurred_at)` |
| `document_packages` | `idx_document_packages_tenant_id (tenant_id)` | `idx_document_packages_tenant_created (tenant_id, created_at)` and 3 others |
| `documents` | `idx_documents_package_id (package_id)` | `idx_documents_lineage (package_id, lineage_id, version_number)` |
| `reporting_package_dimensions` | `idx_reporting_package_dimension_package (tenant_id, package_id)` | its primary key `(tenant_id, package_id, dimension_key)` |

Each costs a write on every insert, and `audit_records` is the busiest table. Proposed: drop them, after part 2
confirms the planner never prefers them.

### G. Seen on the way

The partial index `idx_pipeline_jobs_stage_package` (changelog 080) names the stages TEXT, FIND, VISION and REDACT,
so 0336's CLERK jobs are not in it. A was told (QUEUE-C 18:47).

## Part 2 plan

1. Build a throwaway database from `next`'s migrations, in a new throwaway container `lv-0346-pg` (Postgres 16 started
   with `shared_preload_libraries=pg_stat_statements`, removed at the end; never the owner's containers). The 0311 5-million-case database no longer exists. Its tool,
   `test-tools/footprint-load/run.sh` on B's `feature/0311-case-footprint`, fills only the case footprint, so the
   core tables need their own filler: entities, cases, documents, jobs, findings and audit rows at a realistic ratio.
2. Capture the real SQL. Several hot paths are JPA (the Cases list in `SpringDataDocumentPackageRepository`, review
   tasks, column settings), so their SQL is not in the code as text. The throwaway server starts with
   `pg_stat_statements`. The app (next's jar) runs against it, and its hot screens and calls are driven by API: the
   Cases list and its filters, the Review queue (`JdbcReviewCaseQueue`), the case search by loan number
   (`JdbcCasePrimaryIdentifierLookup`, `fld_value_search`), Support incidents (`JdbcSupportIncidentSearchRepository`),
   Reports (`JpaOperationsReadAdapter`, `JdbcDailyReport`) and one intake. The statements with the highest total and
   mean time are then EXPLAINed.
3. EXPLAIN (ANALYZE, BUFFERS) on the hot paths, using the code's own SQL as well:
   - intake (the fingerprint and duplicate checks);
   - the staged-job claim (`CANDIDATE_SQL`);
   - case lookup by case field;
   - the Cases and Review lists;
   - the audit and footprint queries;
   - the daily report.
4. Index use (`pg_stat_user_indexes`) after a run of those queries; the cost of the reporting triggers on an audit
   insert; orphans for every relation in D.
5. Constraints against the code's rules: status check lists against the enums; not-null against required fields.
6. Retention and partitions: what is deleted by age, and whether its index fits.

## Part 2 results (13 Dec, 200,000 cases)

**The database.** A throwaway container `lv-0346-pg` (Postgres 16 with `pg_stat_statements`), database `lv_0346_core`, with `next`'s schema applied by the install's own schema step (`com.securedoc.install.SchemaStep apply`, from the 0345 jar: same schema as `next`). Filled by `test-tools/db-health/fill-core.sql` with 200,000 cases in 5 entities: 800,000 documents, 2.6 million pipeline jobs (nearly all DONE), 9.6 million findings, 5 million audit rows, 6.6 GB, in 22 minutes. The reporting triggers stay on, so the reporting tables are filled by the real triggers.

**How it was measured.**
- `test-tools/db-health/DumpSql.java` reads the SQL constants of the job queue, the Review queue, the case lookup, the Support search and the reports from the app jar; `plans.py` runs `EXPLAIN (GENERIC_PLAN)` on each and lists sequential scans.
- `test-tools/db-health/Drive.java` calls the real read paths (the daily report, the Review queue, the Support search, the case-field lookup) five times each against the throwaway database; `pg_stat_statements` gives each statement's time and blocks.

**Found.**

| # | Where | Measured | Fix | Needs |
|---|---|---|---|---|
| 1 | 0345's stage-wait count (`STAGE_WAITS_SQL`), every minute on every server | parallel sequential scan of `pipeline_jobs`: 105 ms and about 400 MB read per run | `WHERE` written as the two partial indexes' own conditions: **4 ms**, same answer | **done** in 0345 before its merge (new tip, with a plan test) |
| 2 | The daily report's "finished by hand" count (`ReportingCaseRules.FINISHED_BY_HAND`, used by `JdbcDailyReport` HANDLED and `JpaComplianceReportReadAdapter`) | `exists` on `audit_records` by `resource_id`, which no index leads: every call reads all audit rows. **888 ms** a call as the Reports screen runs it (the whole `counts` call: about 1.4 s, the same for one day as for 30) | a partial index `audit_records (tenant_id, resource_id) WHERE action = 'BUSINESS_MANUAL_FALLBACK_SUBMITTED' AND outcome = 'SUCCESS' AND resource_type = 'DocumentPackage'`: tried in the throwaway database, **395 ms → 1.6 ms** for one day; it holds one row per manual fallback, so it stays tiny | **owner's word** (schema change, its own changelog) |
| 3 | The daily report's levels (LEVELS) | 30 ms for one day, 109 ms on average as driven: it joins every case and document of the entity before it filters | rewrite to filter the cases first | later; grows with the entity (about 25 times at 5 million cases) |
| 4 | The 30-day charts (`receivedIn`, `exportedIn`, `receipts`) | 340-460 ms for 30 days | none yet: one query per day | look at with the Reports work |
| 5 | Bulk inserts right after an install | the reporting triggers run per row and their plans are made while a table is empty, so one large `insert ... select` scans the growing table for each row (the first fill stopped making progress) | load in chunks with `ANALYZE` (as the filler now does) | only for a bulk import tool; the app's own intake writes one case at a time |

**Fine at this volume** (mean of 5 calls): the Review queue (page, totals, open findings) about 20 ms; the case-field lookup for 50 cases 17 ms; the Support search about 100 ms (two counts and a page, about 30-38 ms each); the job queue's claim, take, renew and finish statements use their indexes. The audit trigger costs about 7.5 µs per audit row (10,000 inserts: 264 ms with it, 189 ms without).

**Retention.** The age deletes on `delivery_approval_requests` (31 days), `notification_people` and `notification_published` (3 days) are on small tables: no index needed. The finished-job cleanup (`JdbcFinishedJobCleanupRepository.DELETE_FINISHED_JOBS_SQL`), with half the cases purged and hidden (in a transaction rolled back), takes **3.3 s and 8.5 million buffers for one batch of 500**: it builds every eligible job (258,206 here), runs both `NOT EXISTS` checks once per job (13 jobs per case, so 13 times per case), sorts them and only then takes 500. A backlog is about 500 such batches. Fix in code, no schema change: pick the cases first (purged, hidden, no open job, no stored copy), then delete their jobs.

**Constraints against the code.** 26 LexaVault value lists (check constraints). 20 equal their Java enum exactly. The other 6 are string sets the code uses as strings (view order and density, certificate state, destination state, alert state, refusal kind). `source_priorities` has no BULK on purpose: the API refuses BULK for a source before it reaches the table (`CasePriorityService.read`, LV-INT-015). **No mismatch.**

**Index use.** On this database the scan counts show only the filler and the driven reads, so an index with no scans here is not proof that it is unused. What size shows: `findings` carries four plain indexes, about 360 MB at 9.6 million findings: `idx_findings_tenant_document` (131 MB) beside `idx_findings_document_id` (113 MB), and `idx_findings_tenant_entity_type` (60 MB) beside `idx_findings_entity_type` (59 MB). Each pair is a candidate to drop one of, once the owner's database shows which is used:
`select relname, indexrelname, idx_scan, pg_size_pretty(pg_relation_size(indexrelid)) from pg_stat_user_indexes order by pg_relation_size(indexrelid) desc;` (read-only; it counts since the server's last statistics reset).

**Orphans.** The filled database has none by construction (all 15 checks give 0). `test-tools/db-health/orphans.sql` counts, read-only, the rows whose parent is gone for each candidate relation in D: for the owner's database.

## Ranked list

| Rank | Item | Why | Fix | Needs |
|---|---|---|---|---|
| 1 | 0345's stage-wait count read every finished job | every minute on every server; grows with history | done in 0345 (`13b835ef`) | nothing |
| 2 | The Reports screen's daily counts: "finished by hand" reads every audit row | about 1.4 s a call, the same for one day or 30; grows with the audit trail | partial index on `audit_records` (2 above): 395 ms → 1.6 ms | **owner's word** (schema) |
| 3 | The finished-job cleanup scans every eligible job for each batch of 500 | 3.3 s a batch at 258,000 eligible jobs; background only | rewrite in code, cases first | a task |
| 4 | `findings` has two pairs of overlapping indexes (about 360 MB at 9.6 million findings) | write cost and disk on the largest table | drop one of each pair | the owner's `pg_stat_user_indexes`, then **owner's word** (schema) |
| 5 | The report's levels count reads every case of the entity | 30-110 ms now; about 25 times at 5 million cases | filter cases first | a task, with the Reports work |
| 6 | The 30-day charts run one query per day | 340-460 ms for 30 days | one query grouped by day | a task, with the Reports work |
| 7 | Part 1: 6 retired tables, 1 unused column (`branding_configurations.accent_color`), 4 redundant indexes (F), the trigger-written reporting columns no code reads (B) | clutter; small cost | one cleanup changelog | **owner's word** (schema); `enterprise_identity_connection_history`: keep or export first |
| 8 | Part 1: missing foreign keys (D) | rows may outlive their case | add where `orphans.sql` shows none (or after cleaning them) | the owner's run of `orphans.sql`, then **owner's word** |
| 9 | Bulk inserts right after an install (triggers planned on an empty table) | only for a bulk import tool | load in chunks with `ANALYZE` | note for any import tool |

## Rules

No schema change in this branch: tools and this report only. No other product's name or behaviour in code.
