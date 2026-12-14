# 0294: the redaction record per delivered document (R7)

Date: 2026-12-08. Queue C. Requirement R7 (proof per document: a record an auditor can read). Design:
`0294-design.md`, approved by the design chat 22:12 (schema change OK, expand only; readers IT Admin and Business
Admin with a PDF export; dismissed items listed; sending with the document per profile, off by default; older
documents say "not recorded").

Outcome: **built on `feature/0294-redaction-record`**, not merged (owner's merge word 9 Dec 08:11, merged by B).

## What changed

- **Each decision on a finding is kept** (`findings.decided_by`, `decided_at`, `held_reason`):
  - automatic: `AUTO:CONFIDENCE_POLICY` (the detection step's confirmation by the entity's confidence rule; any other
    system decision is `AUTO:SYSTEM`, never a person);
  - a person: their actor id, the time, and **why it was held then** (`LOW_CONFIDENCE`, `LOCATION_UNCERTAIN`,
    `POLICY_REVIEW`, `PAGE_UNREADABLE`), noted by the same rule Review shows (`HeldReasons`, moved out of
    `FocusedReviewService` unchanged), on every person path (focused review, finish page, page check, the older
    finding route);
  - rows from before stay empty: the record says "not recorded".
- **One record per delivered document version, written once at delivery** (`RedactionRecordService.writeAtDelivery`,
  called by `PackageDocumentExportService` after `recordSuccessfulExport`), from rows already there (the document's
  findings and the case's audit rows): no page is read again, one insert per document for bulk nights.
  - Header: case id, document id, delivery cycle, pages, file SHA-256 and size, destination kind, delivered at.
  - Items: page, kind, box, outcome (hidden / not hidden / box removed by a person), how shown, how found, placement,
    decided by (automatic + rule, or person + name + time + held reason, or not recorded). **Dismissed items are
    listed.**
  - Pages a person finished (who, when). Checks on the file (`DOCUMENT_REDACTION_VERIFIED`, final check, second check)
    with their result and **allow-listed counts only** (pages, boxes expected and covered, text mode, values checked,
    pages a person checked before, pages to check, read again).
  - The record's own SHA-256. Never a value, a file name or a name read from the document.
  - A retry after the acknowledgement writes no second record; a redelivery (new cycle) gets its own. A failure to
    write is logged `REDACTION_RECORD_NOT_WRITTEN` and never undoes the delivery (the view then says "not recorded").
  - A failed check never produces a record (the document is not delivered).
- **Reading it:** capability `REDACTION_RECORD_VIEW` (IT Administrator, Business Administrator).
  `GET /api/v1/redaction-records/documents/{id}` (records, newest first, or `recorded: false` for the entity's document
  without one), `GET …/documents/{id}/pdf?cycle=` (PDF, file named by the document id), `GET …/cases/{id}` (which
  documents have one). Opening and downloading are audited `REDACTION_RECORD_VIEWED` (document, cycle, record
  SHA-256). Another entity's document is not found.
- **PDF:** US Letter, the compliance report's embedded fonts, the record SHA-256 and "contains no values, file names
  or names read from the document" on every page; built in memory, never stored.
- **Screen:** a "Redaction record" button beside "Compliance report" on Reports (Business Admin) and Admin › Audit
  trail (IT Admin): find by document ID or case ID (only an ID is ever sent), the record with plain words, Download
  PDF. The Case File screens are not touched (a link inside the case is a question below).

### Schema (migration 109, every change set labelled `expand`)

- `findings.decided_by`, `decided_at`, `held_reason`.
- New table `document_redaction_records` (one row per document and delivery cycle, unique; no foreign key, so it
  outlives the purge as audit rows do). Insert only: the migration revokes UPDATE, DELETE, TRUNCATE (as 088 for
  `audit_records`) and the schema step grants the app's account `select, insert` only (`SchemaStep.APP_NARROWER_RIGHTS`).
- Every column has remarks. Included right after 107, not at the end.

### Tests changed on purpose

- `AppendixDetailAllowListTest`: 95 → 96 (REDACTION_RECORD_VIEWED is allowed). With 0293 also adding one, the count is
  97 after both merge.
- `e2e-oidc/complianceReport.spec.ts`: the Reports action buttons now include "Redaction record".
- `e2e-oidc/policyCapabilities.ts`: REDACTION_RECORD_VIEW for Business Admin and IT Admin (the copy of the Java policy).
- One of my own new assertions was too broad ("value" matched the allowed key `valuesChecked`) and was narrowed.
- The browser test found a real defect in the new dialog (after a download Escape no longer closed it); fixed in the
  dialog, as the compliance dialog does.

## Proof

All at below-normal priority, offline (`mvn -o -B -Pdev-build`).

- **Backend, every module's tests** (`test`): domain 211, application 1135, infrastructure 420 (3 skipped), API 1375: **1 failed, expected**: `DataDictionaryPostgresTest` (the dictionary is not written again yet; see below). New: `FindingDecision0294Test` 7, `RedactionRecordServiceTest` 9, `PackageDocumentExportServiceTest` +2.
  - `AppendixDetailAllowListTest`: the expected count of audit actions with detail goes from 95 to 96 (`REDACTION_RECORD_VIEWED`, intended). With 0293 merged as well it becomes 97.
  - One assertion of mine was too broad at first (`"value"` matched the fact name `valuesChecked`); narrowed to the JSON keys. Reported, not hidden.
- **PostgreSQL 16 on a throwaway container** (`lv-t-0294-pg`, own port, random password never shown; removed afterwards): `RedactionRecordPostgresTest` 4 (insert only: UPDATE, DELETE and TRUNCATE refused to the app's role; one record per document and export cycle; read back by document and case), `SchemaStepPostgresTest` 9, `AppSchemaCheckPostgresTest` 5: 0 failed. Migration 109 is `expand` only.
- **Frontend** (`LV_E2E_PORT_BASE=15375`): `tsc --noEmit` clean; auth 19, vocabulary 324 (+5: `redactionRecordRules.test.ts`), ui-framework 8, oidc-signin 265 (+2: the record found by document and by case, PDF download, Esc closes after a download), tablet 110, a11y 532: 0 failed.
  - Found by the browser test and fixed: Esc did not close the dialog after the PDF download (focus had left the dialog). The dialog now handles Esc and Tab at the document level while open.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `scripts/ci/check-product-names.sh`: clean.

## Not done / questions

- **Data dictionary: done 9 Dec.** The owner ran `scripts/Update-LexaVault-DataDictionary.ps1` in this worktree (08:18): 127
  tables, 1,207 columns; the diff is only 0294's table (15 columns) and the three `findings` columns. Committed
  `7ee2817e`. `DataDictionaryPostgresTest` on a throwaway PostgreSQL (`lv-t-0294dd-pg`, removed): 3 run, 0 failed.
- **Sending the record with the document** (per destination profile, off by default): not built; it needs a profile
  setting and a second file per delivery. Proposed as a follow-up task.
- **A link inside the case** ("Redaction record" per document): the Case File screens are frozen; design chat to say.
- **Auditor-only login:** later, as agreed (the capability is ready for it).

No other product's name or behaviour in code.
