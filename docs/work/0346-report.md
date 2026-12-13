# 0346: database health review (read-only), DRAFT

Task from the design chat (12 Dec 18:45, owner 18:42): "unused columns, unused tables, proper relations, indexes,
speed of operations". This is a read-only review. There is no schema change in this branch; each proposed fix
needs the owner's word and its own changelog. It feeds the cleanup round (week 3).

**State:** draft.
- Part 1 (static inventory from the code and the dictionary) is done.
- Part 2 has not been run yet: a throwaway database with volume, EXPLAIN on the hot paths, index use and trigger
  cost. It needs a quiet machine.

The ranked list comes when part 2 is done.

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

## Part 2 (to run)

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
