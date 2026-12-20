# P1-B: enterprise sweep of audit and records (read-only)

Phase 1, session B, from the design chat on 20 Dec at 02:31, after the install sweep. This is a read-only sweep: nothing
was changed, built or run. Base: next `f36583b3`. C gives the second look. Fixes come in rounds, and only after the
design chat says yes.

**Checklist** (BUILD-PLAN "Enterprise sweep"): crash, retry, timeout, full disk, wrong setting, malicious input, two at
once, expired credential; fails closed; IT can see why.

**Method.** Two reviewers read the code side by side: one the audit trail (what is written, how, and how it is
protected), the other the records (the redaction record, exports, the compliance report, SIEM, retention, erase and
restore). B checked every "must" against the code at the lines named below. A **must** blocks a first customer or loses
evidence; a **should** is a gap to close in Phase 1; a **note** is a fact that needs no action yet.

This report changes no code, so there is no other product's name or behaviour in code.

## Summary

| Area | State | Musts |
|---|---|---|
| What is audited | partly (about 184 actions; sign-in success, case view and licence install are missing) | 0 |
| Audit written with the action (same transaction) | partly | 2 |
| Audit write failure fails closed and is visible | partly | 1 |
| Append-only in the database | built | 0 |
| Tamper evidence (hash chain, signed digest) | missing (0311 not merged) | 1 |
| No customer values in rows | partly | 0 |
| Time, actor, correlation id | built, with caveats | 0 |
| Redaction record per document | partly (stored, value-free; not sent with the file, not signed) | 0 |
| Audit export, compliance report | built (silent 5,000-row cap) | 1 |
| SIEM export | missing | 1 |
| Retention and erase of files | built | 0 |
| Retention of records, legal hold | missing | 0 |
| Backup and restore of records | built for erasures | 0 |
| Time zones in records | partly | 0 |

## Musts

1. **A review decision can be saved with no audit row.** The review screen's confirm and dismiss
   (`POST /review-items/{id}/confirm|dismiss`) go to `FocusedReviewController`, which has no `@Transactional`. The
   service is a plain `final` class built in `ApplicationServiceConfig.java:857-870` with no transaction around it.
   `saveDecision` commits first, then `FINDING_CONFIRMED` / `FINDING_DISMISSED` is written on its own
   (`backend/securedoc-application/.../review/service/FocusedReviewService.java:267-285`). A crash, a full disk or a
   failed insert between the two leaves a redaction decision with no record of who made it. The comment at :267
   (task 0023) chose this order so that a refused decision leaves no audit row; this order then loses the audit for a
   decision that was accepted. *Crash, full disk; does not fail closed.*
2. **A retention purge whose audit write fails is recorded as a failed purge.** Scheduled jobs open no transaction
   (map 16:105). The purge erases the files and saves the purged state, then writes `ORIGINAL_ARTIFACT_PURGED` and
   `PACKAGE_PURGED`. If either audit write throws, the catch writes `PACKAGE_PURGED` FAILURE for a purge that did happen,
   and returns false (`.../lifecycle/service/PackageLifecycleService.java:435-446`). The trail then says the opposite of
   the truth. *Crash, full disk; IT is misled.*
3. **An audit failure is swallowed without a log line.** The processing-failure path wraps
   `recordFailure(DOCUMENT_PROCESSING_FAILED)` in `catch (Exception ignored) { // best effort }`
   (`.../detection/service/SensitiveDataDetectionService.java:2881-2889`). When it fails, no row and no log line remain.
   *IT can see why: no.*
4. **No tamper evidence on the audit trail.** `audit_records` has no hash, sequence or signature column
   (`docs/data/DATA-DICTIONARY.md:234-252`), and no changelog adds one. Database grants are the only protection.
   Task 0311 (the chain and the signed daily digest) is designed on `feature/0311-case-footprint`, which is not merged.
   It chains only `case_footprint_events`, not `audit_records`, and it has no digest yet. BUILD-PLAN lists this for
   "before the first customer goes live".
5. **The audit export silently stops at 5,000 rows.** `EXPORT_MAX_LIMIT = 5000`
   (`backend/securedoc-api/.../controller/AuditController.java:38`, used at :143), newest first, with no paging. The CSV
   or JSON carries no "truncated" mark; the screen says only "up to 5,000"; the audit row records only the count. An
   auditor can receive part of a period without knowing it. *Large export; does not fail closed.*
6. **No SIEM export of any kind.** There is no syslog, Splunk, Elastic or webhook sender for audit rows. The JSON log
   encoder (`logback-json.xml`) carries log lines, not audit rows. The BUILD-PLAN Phase 1 row "Audit out: export to SIEM"
   is unbuilt.

## Shoulds

**What is audited**
- A successful sign-in is not in `audit_records`; only refusals and `ENTITY_SWITCHED` are
  (`OidcTenantDiscoveryController.java:85-110`). Platform-core may log sign-ins, but nothing in this repo does.
- Role and grant changes live in platform-core's `idn_grant_history`, outside LexaVault's trail. LexaVault shows them
  read-only (`GrantHistoryController.java`).
- Opening or viewing a case is not audited: there is no CASE_VIEWED. The redacted page image and the case-field reads
  in `CaseFieldCheckController.java:168-183` are not audited either. Only the review page preview, downloads and the
  redaction record view are.
- `LICENSE_INSTALLED` and `LICENSE_VALIDATION_FAILED` exist but are never written; map 11:296 lists 25 such actions.

**Write paths**
- `AuditService` caps only `detail` (2,000 characters). `resource_id` is varchar(255) and is not cut, so an over-long id
  makes the insert fail. Inside a transaction that fails closed; outside one, the action stays done
  (`AuditService.java:172-183`). *Malicious input.*
- The erase audit insert selects its tenant (`select … from tenants t where t.id = ?`). If the tenant is missing it
  inserts nothing and raises no error (`.../erasure/CaseFieldErasure.java:96-106`).
- `occurred_at` comes from each server's own clock (`AuditRecord.java:60`), with no database time and no sequence.
  The order of rows under concurrency, or across servers whose clocks differ, is undefined. *Two at once.*
- Any UUID the client sends in `X-Correlation-Id` is kept (`RequestCorrelationFilter.java:30-49`). *Malicious input.*
- The redaction record's failure is only logged (`REDACTION_RECORD_NOT_WRITTEN`) and the delivery stands, with no audit
  row, alert or backfill (`RedactionRecordService.java:212-241`). *Crash; IT can see why.*

**Values in rows**
- Free-text reviewer reasons reach the `CASE_FIELD_CHECK_DECIDED` detail with only pattern masking. Names, addresses
  and dates pass through (`ReviewTextSanitizer.java:19-36`, `CaseFieldCheckDecisions.java:117,163-168`). Inferred: a
  reason holding ` corrected=X` could fake a key=value pair in a detail that reports parse.
- CSV neutralising misses a cell that starts with a tab or a carriage return (`.../csv/CsvCells.java:16-25`; map 11,
  gap 8). *Malicious input.*

**Records**
- The redaction record is not sent with the file (only kept inside the app; map 06) and is not signed (it carries only
  its own SHA-256).
- There is no auditor role. Audit and the full compliance report go to IT Admin and Platform Ops
  (`ProductAuthorizationPolicy.java:61-68`).
- Audit rows, redaction records, case rows and export records are kept forever, with no retention-in-years setting.
  They go only when the installation is removed (OFFBOARDING step 8).
- There is no working legal hold. `legalHold` exists only in the unused legacy vault, and the hold actions were removed
  in task 0141. Files are purged after at most 7 days with no way to keep them.
- The compliance report's appendix (up to 366 days of audit rows) is built in memory in one request
  (`ComplianceReportService.java:336-345`; map 11, gap 13). *Timeout, full disk.*
- When the purge is switched off or the work gate stays closed, nothing is deleted and nothing warns that deletions are
  overdue (`RetentionPurgeScheduler.java:25`; map 07, gap 3). *Wrong setting; IT can see why.*
- Inferred: a restore loses the redaction records and the non-erasure audit rows written after the backup, while the
  destination still holds those files. Only `FILES_ERASED` rows come back through the erase-log replay.

## Notes

- Time zones are mixed:
  - The audit export prints UTC instants.
  - The redaction record PDF prints a UTC time with no zone label (`PdfBoxRedactionRecordAdapter.java:124`).
  - The compliance report uses the entity's zone, else UTC.
  - The daily report falls back to the server's zone, and the overview trend to the database session's zone (map 11,
    gap 5).
  - The report CSVs state their zone.
- System jobs use the nil UUID as their actor. Machine clients carry their own id and a "Scanner: name" display name.
- An expired bearer token is logged but not audited (inferred). Sign-in refusals are audited only when the entity and
  the person are trusted (`SecurityContextRefusalRecorder.java:38-69`).
- The compliance report's "Report exports" row counts only CSV audit exports, not JSON (map 11, gap 17).
- The erase-log backup-retention range check (30-90 days) belongs to platform-core (inferred). LexaVault passes the
  default of 35.

## Built and proven (kept as is)

- **Append-only.** Changelog 088 revokes UPDATE, DELETE and TRUNCATE on `audit_records`. `SchemaStep` gives the runtime
  user only select and insert, and refuses when the app connects as the schema owner. Tests:
  `AuditRecordsAppendOnlyPostgresTest` and
  `SchemaStepPostgresTest.theRuntimeUserWorksOnLexaVaultsTablesAndNeverChangesTheAuditTrail`.
- **Retention never touches the trail.** No code deletes from `audit_records`, and audit cannot be switched off.
- **Inside `@Transactional` controllers the audit joins the transaction.** Refusals use REQUIRES_NEW, so they survive a
  rollback. Tests: `RefusalAuditTransactionTest`, `EntitySlotsPostgresTest.aChangeThatFailsLaterChangesNothing`.
- **A refusal that cannot be recorded logs `AUTHORIZATION_FAILED_NOT_RECORDED`.** Test: `AccessDeniedAuditRecorderTest`.
- **The diagnostic bundle is audited before its bytes are returned.**
- **Erasing files is safe to interrupt and repeat.** The erase log is written first, so a failed log erases nothing
  (LV-SYS-014). A replay after a restore erases again, can run twice, and refuses changes until it is done (LV-SYS-013).
  Erase audit rows use fixed ids. Tests: `EraseReplayDrillPostgresTest.theDrill`, `DeliveryLeftoverDrillPostgresTest`.
- **Retention runs one sweep at a time and refuses bad settings.** The sweep takes a PostgreSQL lock, skips cases with
  an open export, and refuses keep times outside 1-168 hours. Tests: `RunOnceTest`, `RunOncePostgresTest`,
  `KeepAtMostSevenDaysTest`, `CapsHideWorkPostgresTest`.
- **The redaction record holds no values.** It is insert-only and audited when opened. Tests:
  `RedactionRecordServiceTest`, `RedactionRecordPostgresTest`.
- **The compliance report:**
  - has a fingerprint, with its SHA-256 in a response header and in the audit row;
  - prints its appendix through an allow-list.

  Tests: `ComplianceReportApiTest`, `AppendixDetailAllowListTest`, `CompliancePeriodTest`.
- **Download file names are fixed names or ids, and control characters are stripped from display names.**

## Proposed fix order (for the design chat's yes)

1. Musts 1-3, as one round:
   - put the focused review's decision and its audit in one transaction, keeping 0023's rule that a refused decision
     leaves no row;
   - write the purge's audit in the same unit as its state change, so it never records "FAILURE" for a purge that
     happened;
   - log every audit write that fails;
   - add a test for an audit failure on each path that has no transaction.
2. Must 5: page the audit export, or refuse a period over the cap with a clear message, and mark a cut file in the file
   itself.
3. Must 4: the audit chain and the signed daily digest (0311, extended to `audit_records`).
4. Must 6: SIEM export (syslog first, then webhook), with a "test connection" and an alert on an expired credential.
5. Shoulds in Phase 1:
   - audit sign-in success, case view and licence install;
   - cut `resource_id` to its column's length;
   - add tab and carriage return to the CSV guard;
   - write an audit row when the redaction record fails;
   - the auditor role, legal hold and retention years for records, as owner decisions.
