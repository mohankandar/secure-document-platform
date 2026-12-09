# 0294 design: the redaction record per document (R7)

Requirement: **R7, proof per document: a redaction record an auditor can read** (`Path-Review-and-January-Plan.md`).
Asked by: the design chat, 8 Dec 21:10 (C's order after 0293 and 0292: "short design first"). Status: **approved as task 0294**
(design chat 8 Dec 22:12; answers at the end). Code after 0293 and 0292.

## The question an auditor asks

For one delivered document: *what was hidden, where, why, who or what decided it, and what proves the delivered file
has nothing left?* Today the answers exist, but scattered, and some only by inference.

## What LexaVault already has (read 8 Dec, maps 05, 06, 07, 11, 01-detection/05)

| Need | Today | Gap |
|---|---|---|
| What and where | `findings`: kind, page, box, detector, how found (`found_by`, `reader`, `method`), style (e.g. keep last four), status | none (values are never kept: right) |
| Why a person was asked | `person_reason` on the finding; the held reason is worked out when read, against today's policy | the reason at the time is not stored |
| Who decided, when | audit `FINDING_CONFIRMED/DISMISSED/BOUNDING_BOX_UPDATED` (reviewer, time) | an **automatic** decision has no row; "auto" is only the absence of one |
| Checks on the output | audit `DOCUMENT_REDACTION_VERIFIED` (pages, boxes expected and covered, text mode, values checked), `DOCUMENT_FINAL_CHECK`, `DOCUMENT_SECOND_CHECK` | free-text audit details; final and second check details are not on the appendix allow list |
| The delivered file | artifact checksum, `document_export_records` (size, checksum, where) | not tied to the checks in one place |
| A screen or file for an auditor | compliance report (entity and period; appendix = every audit row) | **nothing per document**; no auditor role |
| Kept how long | `findings` survive the purge; audit rows forever | fine |

## Proposal

**One record per delivered document version, written once when the document is delivered, never changed.**
It joins what is already there; it adds two facts that are missing today (the decision of each item and the held
reason at the time).

### Contents (no value, no file name, no person's name from the document)

1. **Header:** case number (LexaVault's), document id and version, page count, redaction policy version in force,
   processing time, the delivered file's SHA-256 and size, destination (connection name), delivered at.
2. **Items, one line each:** page, kind (plain name), how shown (blacked out / last four kept), how found (pattern
   with its check, e.g. "SSN shape", "passport zone check digits"; AI text; AI vision; a person drew it), **decided by**
   (automatic, with the rule or check; or the reviewer's name, with the time), and for a held item **why it was held**
   (low confidence, place uncertain, policy says review) as it was then. Dismissed items are listed too ("not
   hidden: a person said it is not an SSN", with who and when), so the record shows what was looked at and left.
3. **Pages a person finished**, with who and when (from `REVIEW_PAGE_CHECKED`).
4. **Checks on the delivered file, each with its result:** page count matches; every box covered (pixel check); no
   covered value in the text layer or elsewhere in the file; hidden content removed (metadata, scripts, attachments,
   layers, forms); final pattern check over every page (and which pages were read by picture); second check if on.
   A failed check never produces a record: the document did not go out.
5. **Learned decisions** (later, January plan point 5): "decided by learning from Review on <date> by <name>".

### Where it is kept and how it is read

- **Stored:** a new table `document_redaction_records` (one row per document version delivered: header columns and the
  items and checks as JSON text, plus the record's own SHA-256), insert only like `audit_records`. Kept as long as
  audit rows. **Schema change: needs the owner's OK.**
- **Missing facts captured going forward:** each finding gets `decided_by` (`AUTO:<rule>` or the reviewer id),
  `decided_at` and `held_reason` at the time of the decision (three columns on `findings`, expand only). Documents
  delivered before this change get a record that says "decided by: not recorded (before <date>)" rather than a guess.
- **Read by:** a new capability `REDACTION_RECORD_VIEW` (given to IT admin and Business Admin; an auditor login can
  later get only this one). In the case: "Redaction record" per document (a page, and **PDF download**). In Admin: find
  by case number or document id. Every view and download is audited (`REDACTION_RECORD_VIEWED`).
- **Sent with the document (optional, off by default):** the destination profile may carry the record's SHA-256 or
  the record PDF as a second file, as profile data (never code per destination).

### Old scans and bulk (owner 21:21)

- The record is written in the same step as delivery, from rows already there: no extra page reading, so overnight
  bulk volume costs one insert per document.
- For picture pages the record says which pages were read by picture and by which reader, so an auditor sees that a
  1970s scan was read, not skipped.

## Tests (planned)

- A record holds no value: every made-up value of the test sets is absent from the record and its PDF.
- Automatic vs person: a held-and-confirmed item names the reviewer; a pattern-proven item names the check.
- Insert only: an update or delete is refused by the database (as `audit_records`).
- A failed verification writes no record; a redelivered version gets its own record.
- Another entity's record is not found; the view is audited.
- Bulk: a 1,000-document night writes 1,000 records without slowing the night (timed in a proof run).

## Questions for the owner / design chat

1. Schema: new table `document_redaction_records` and three columns on `findings` (expand only): OK?
2. Who may read it: IT admin and Business Admin now, and an auditor-only login later: right?
3. Dismissed items in the record ("looked at, not hidden, by whom"): yes, or hidden items only?
4. Send the record's fingerprint or PDF with the document to the destination (per profile, off by default), or keep
   it in LexaVault only?
5. Records for documents delivered before this change: "not recorded" for who decided (proposed), or none at all?

No other product's name or behaviour in code (design only).

## Code notes (read 8 Dec 22:15, no code yet)

- Every decision already builds an evidence entry in memory (`Finding.confirm/dismiss/markRedacted`, actor, time,
  reason), but it is never stored (`JpaFindingRepositoryAdapter.java:197`, "evidence history not persisted"). So
  `decided_by` and `decided_at` come from the last decision entry when a finding is saved; no new decision path.
- Automatic decisions: `SensitiveDataDetectionService.java:826-827` (tenant confidence policy, system actor) is
  recorded as `AUTO:CONFIDENCE_POLICY`; the final check's finds, the manual-fallback and "covered by finishing the
  page" (`FocusedReviewService.java:343`, `:424`) each get their own `decided_by` form, so the record says which.
- The record is written where a document's delivery is recorded (`PackageDocumentExportService.java:211`,
  `DocumentExportService.java:98`), from the rows already there.

## Answers (design chat 8 Dec 22:12)

1. Schema: new table `document_redaction_records` and `decided_by`, `decided_at`, `held_reason` on `findings`, expand
   only: **OK**.
2. Readers now: IT Admin and Business Admin, with a **PDF export** of a document's record to hand to an auditor; an
   auditor-only login later.
3. **Dismissed items are listed too**: what was considered and why it was not covered is part of the proof.
4. Sending the record with the document: per delivery profile, **off by default**.
5. Documents delivered before: **"not recorded"**, said plainly, never made up.
