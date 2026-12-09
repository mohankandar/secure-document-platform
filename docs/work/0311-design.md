# 0311 design: case footprint kept for years, tamper evidence, routing report (R15)

Date: 2026-12-09. **Design only, no code.**
Asked by: the design chat, 11:20 (owner 11:08-11:14), with the owner's 11:17 addition (the promise: "nobody can edit the history without it being detected").
Branch: `feature/0311-case-footprint`, from `next` `5839f3bf`.

It needs schema changes (section 8, all expand-only), which the owner must approve before any code.

## 1. What it is for
A customer's staff type a contract number and see everything LexaVault ever did for it, years later, after every file is gone:
- each intake: date, source, Live or Migration;
- processing;
- each Review: when, who, true or system review;
- each delivery to the document store: when, documents, pages, receipt;
- each split: destination, when, pages, receipt, UNCONFIRMED;
- when the files were deleted, and why.

Metadata only: no document, no page image, no sensitive value.

The owner's promise rides on it: **nobody can change this history without it showing**, not even a database administrator.

## 2. What is there today (read on `5839f3bf`)

| Need | Today |
|---|---|
| Audit trail | `audit_records`: append-only by grants only (changeset 088 revokes UPDATE, DELETE and TRUNCATE). No hash, no signature, no index on `case_id`. Most rows come from `AuditService`, but `CaseFieldErasure` and `StoredFileErasure` insert with plain SQL. |
| The contract number | A case field (`fld_value`, platform-core). The primary field is marked by `fld_field_definition.primary_flag`. **It is erased with the files**: `CaseFieldErasure` removes the record and its values once every case of it is purged. `case_contract_keys` keeps a keyed fingerprint, but it goes with the case. |
| What outlives a purge | Cases, documents, lifecycles, export and delivery rows, the audit trail, `reporting_package_facts`, and 0294's `document_redaction_records` (no foreign keys). Cases are hidden, not deleted. |
| Deliveries | Main destination: `delivery_submissions` and `delivery_submission_documents` (receipt per document, no page count). Splits: `derived_deliveries` (destination label, pages, status, receipt). **No UNCONFIRMED status yet**: C's 0310 (R14) handles a 2xx without a receipt. |
| Review | `findings.decided_by` and `decided_at` (0294), and audit actions REVIEW_APPROVED, FINDING_CONFIRMED and the like. True vs system review (`reviewKind`) is in A's 0295, not on `next` yet. |
| Live or Migration | Not on `next` yet: C's 0307 (R12) adds it per intake source. |
| Reports | `/reports` (Overview, Daily, Operations tabs), viewed with REPORT_EXECUTIVE_VIEW and exported with REPORT_EXPORT. |
| Daily message | Only IT's "stuck cases" summary (`StoredNotices.stuck()`), sent by platform-core's notifications to e-mail, Teams or Slack. |
| Partitioning | None. Summary tables kept by triggers exist (`reporting_package_facts`). |
| Signing | Licence signatures are verify-only (public keys in the jars). No signing key in LexaVault; plain SHA-256 and keyed fingerprints only. |

## 3. The footprint

### 3.1 One table of events, insert-only
`case_footprint_events`, one row per event. The events, and where each is written (in the same transaction as the change it records):

| Event | Written by | Holds |
|---|---|---|
| INTAKE | intake (watched folder, polling, push API, scanner, upload) | source kind, source name, Live or Migration (0307), documents, pages |
| PROCESSED | the pipeline's end for a case | documents, pages, findings covered (count), time taken |
| REVIEW_DECIDED | Review (case approved or rejected) | who, true or system review counts (0295), items decided |
| DELIVERED | main destination, on its receipt | documents, pages, receipt (submission and per document), cycle |
| SPLIT_DELIVERED | split routing, on its receipt | destination label, pages, receipt |
| DELIVERY_UNCONFIRMED | a delivery or split with no receipt (0310's state) | destination, pages, what was sent |
| DELIVERY_FAILED | a delivery that stops for good | destination, LV code |
| FILES_ERASED | the retention purge | which files (originals, redacted copies), the rule (hours kept), on time or held |
| CASE_FIELDS_ERASED | `CaseFieldErasure` | which fields (names, not values) |

Columns: entity, event id, occurred at, case id, event kind, **identifier key** and **identifier shown** (3.2), an `about` JSON of counts, codes, names and receipt numbers only (an allow-list per event kind, checked by a test like 0294's), and the chain columns (section 4).

Never in it: a document, a page, a sensitive value, a free-text comment.

### 3.2 Keeping the contract number for the footprint only
Today the number goes with the files. The footprint keeps **only the primary identifier(s)** (`primary_flag` fields), at intake time, in the event row:
- **Identifier key**: the keyed fingerprint (platform-core's `Fingerprinter`, the same one `case_contract_keys` uses) of the normalised value. Lookup fingerprints what the person types and finds the rows, so lookup works even when the value itself is not kept.
- **Identifier shown**: the value itself, **only when the field is not marked sensitive** (a contract number usually is not). A sensitive primary field keeps the key only; the screen then shows the number as typed by the person searching.

So erasing the case fields with the files stays as it is: the footprint keeps one identifier per case, and nothing else.

### 3.3 Kept for years, never by the file rule
- The file rule (24 h - 7 d) never touches the footprint.
- New per-entity setting **"Keep the case history"**: **for life** (default, hosted) or a number of years (e.g. 7). Admin only, audited.
- Rows past their keep time go **a whole month at a time** (section 5.1): a dropped month leaves one FOOTPRINT_MONTH_REMOVED row in the chain (month, rows, the month's last hash), so the chain still verifies and the removal itself is on record.

### 3.4 The screen
**Cases › History** (a search box): type a contract number and get one timeline per case, newest first, with every event and its receipts. Permission: a new capability `CASE_HISTORY_VIEW` (admins and auditors by default). Each lookup is itself audited (who looked up which identifier key; never the typed value). Export of one contract's history as PDF (PDFBox, as 0294's record) and CSV, with the chain proof on its last line (section 4.3).

## 4. Tamper evidence (the owner's promise)

### 4.1 Hash-chained rows
Both `case_footprint_events` and `audit_records` get three columns: `chain_seq` (1, 2, 3 … per entity), `prev_hash` and `row_hash`:

```
row_hash = SHA-256( prev_hash || entity || chain_seq || occurred_at || kind || the row's other columns, in a fixed order )
```

**Written by the database, not by code.** A BEFORE INSERT trigger takes the entity's chain head row (`*_chain_heads`, one row per entity, locked with `SELECT … FOR UPDATE`), fills `chain_seq`, `prev_hash` and `row_hash`, and moves the head. So:
- every writer is covered, including today's plain-SQL inserts (`CaseFieldErasure`, `StoredFileErasure`);
- PostgreSQL 16's built-in `sha256()` is used, so no extension and no new dependency;
- inserts per entity are put in one line by the head lock. At our rates (tens of events a second at the busiest) that costs well under a millisecond each; measured in section 6.

Existing audit rows: the chain starts at the first row written after the change, with a CHAIN_STARTED row that holds the count and the hash of all older rows taken in order (so older rows are covered from that day on too).

### 4.1a Insert only for the application, the owner account kept apart (owner 11:17)
**Correction (B, 2026-12-09 17:20, after the part-1 read of the install paths): the two roles already exist on every customer install path.** The 11:19 text above said the app connects as the table owner. That was wrong for customer installs. Since task 0114 (`3eef1bd9`):
- **The administrator makes two logins.** `lexavault_owner` owns the tables and runs the schema step. `lexavault_app` is the everyday account (`docs/install/INSTALL.md:20-32`).
- **The schema step sets the app account's rights.** `apply --runtime-user` gives it its exact rights on every apply:
  - `audit_records` and `document_redaction_records` (0294) are already **SELECT and INSERT only** (`SchemaStep.APP_NARROWER_RIGHTS`).
  - The step refuses an app account that owns any table (`RUNTIME_USER_OWNS_TABLES`).
- **Every install path already follows it:**
  - The one-machine kit (0285) uses owner and app users.
  - The rolling patch (0284) passes `--runtime-user`.
  - The install proof creates both roles and checks the rights.
- **Where one account is still used:** only local development (`securedoc`, a superuser from the compose file) and the test tools (owner-run, night kit, intake-paths and others). Those prove nothing about grants.

So part 1 shrinks to:
1. The new footprint tables join `APP_NARROWER_RIGHTS` (SELECT and INSERT only). The chain heads are changed only through the `SECURITY DEFINER` trigger, which runs as the owner, and the app gets no UPDATE on them.
2. Two Postgres tests connect as a non-owner app role, made by `--runtime-user` as on an install. Each tries UPDATE, DELETE and TRUNCATE on every footprint table and expects 42501. The install proof's existing rights check (`install-proof.mjs`, `has_table_privilege`) gains the new tables.
3. No install-kit or upgrade-step change. Existing installs get the narrower rights on their next schema-step apply.
4. The stale comment in changeset 088 ("the app's own database user") is not edited, because the changeset is already applied. This section and map 09 say it instead.

Local development and test tools moving to two roles would be a separate, optional task. It is not needed for the promise.

### 4.2 A daily signed digest the customer keeps
Once a day, per entity: the day's last `chain_seq` and `row_hash` for both chains, and the row counts, **signed** (Ed25519, built into Java 21: no new dependency).
- The **signing key is not in the database**: it is made at install, kept where the installation keeps its other secrets, and its public half is shown in Admin › Audit and printed on every digest. A database administrator cannot sign.
- The digest is **delivered outside LexaVault** every day, to where the customer chooses in Admin › Audit (owner 11:17): an **e-mail to the customer's security contact**, and/or a **file written to a folder they control** (a share LexaVault can write to but the customer's own people keep). It is also downloadable (Admin › Audit › Digests). A day whose digest could not be delivered is an IT notice and is sent again the next day with the new one.
- `daily_chain_digests` keeps a copy (entity, day, last seq and hash per chain, counts, signature, key id).

### 4.3 Verify
**LexaVault verifies the chain by itself every day** (a job after the digest, on one server at a time), and **Admin › Audit › Verify** runs the same on demand. Both recompute the chains from the first row, compare every `row_hash`, and compare each day's end with its signed digest.
- **An edit** (any column of any row): that row's hash no longer matches. Shown: entity, chain, the first broken sequence number, the day.
- **A deleted row**: a gap in `chain_seq`.
- **A rewritten chain** (someone recomputes every hash after an edit): the day ends no longer match the signed digests, **and** they no longer match the digests the customer holds. A customer can also verify offline: a small verify command takes their kept digests and an export of the chain.
- A failed verify raises an **alert** (an IT notice with its LV code, and the security contact's e-mail) that **names the records and the time of the break**: entity, chain, the first broken sequence number, that row's kind and time, and the day whose digest no longer matches. It is also a red line on the Admin screen and an audit row, and is never fixed silently. The alert repeats every day until IT marks it investigated (audited).

Honest limit, written on the screen: someone holding both the database and the signing key could rewrite the chain and re-sign; the digests the customer already holds still expose it. That is why the customer keeps them outside.

## 5. Performance

### 5.1 How it is stored
- `case_footprint_events` is **partitioned by month** on `occurred_at` (PostgreSQL declarative partitioning; partitions made ahead by the app each month).
- Index on every partition: `(tenant_id, identifier_key, occurred_at)`.
- A small unpartitioned **lookup table** `case_footprint_identifiers` (entity, identifier key, identifier shown, first month, last month, cases): one row per contract. A lookup reads it first and then only the partitions between its first and last month, instead of every month of every year.
- Removing a month past its keep time is `DROP` of one partition (instant), with the chain row of 3.3.

### 5.2 Target and how it is measured
**Target: one contract's history in under 300 ms at the 95th percentile**, with 5 million cases over 8 years (about 60 million events, 96 partitions), on the one-machine install's database size.

Measured by a test tool (`test-tools/footprint-load/`, made-up rows only) in a **throwaway PostgreSQL container**:
1. Load 5 million made-up cases with 8 to 20 events each over 96 months.
2. Look up 10,000 random contracts (and 1,000 that do not exist) and report p50, p95 and p99, with `EXPLAIN (ANALYZE, BUFFERS)` of the slowest.
3. Measure the insert cost of the chain trigger: 1 million inserts, one entity, then 10 entities at once; report the time per insert.
4. Run verify over the whole chain and report its time (the nightly job's budget is 1 hour).

The numbers go in the task report; the owner sees them before the screen is built on them.

## 6. Reports read summaries, never the event table
`routing_daily_totals`: entity, day, destination (main or a split's label), Live or Migration, and counts: contracts, documents, pages, delivered, pending, failed, UNCONFIRMED. Kept by the same writes as the events (one upsert per delivery state change). Reports over any period read these rows (hundreds a year per destination), so they stay fast whatever the event count.

## 7. Routing report (Reports › Routing)
A new tab on the existing Reports screen.

1. **Per destination and period** (yesterday, 7 days, 30 days, custom): contracts, documents, pages, delivered, pending, failed, UNCONFIRMED. Migration shown apart (R12), never added into the live numbers.
2. **Drill-down** to the contracts behind a number, with their receipt numbers (from the footprint, so it still works after the files and cases are gone).
3. **PDF statement per destination** for a period (PDFBox, as 0294's record): the totals, then one line per contract with pages and receipts. **CSV** of the same. Metadata only. The statement carries the period's chain proof (last seq and hash) so it can be checked against the digests.
4. **"Routing yesterday"** in the once-a-day message: one line per destination (delivered, pending, failed, UNCONFIRMED, pages), migration apart. Today's only daily message is IT's stuck-cases summary, for IT; this is a **new daily event** for report recipients, set up like the existing one in the notification catalogue, with the daily digest (4.2) attached.

Permissions: viewing with REPORT_EXECUTIVE_VIEW as the other tabs; PDF and CSV with REPORT_EXPORT; every statement made is audited.

## 8. Database changes (expand-only; need the owner's yes)
Each with comments in its changelog (task 0118), then the data dictionary regenerated.

| Change | What |
|---|---|
| New `case_footprint_events` (partitioned by month) | section 3.1, with the chain columns |
| New `case_footprint_identifiers` | the lookup table (5.1) |
| New `case_footprint_chain_heads`, `audit_chain_heads` | one row per entity: last seq and hash |
| New `daily_chain_digests` | 4.2 |
| New `routing_daily_totals` | section 6 |
| `audit_records` + `chain_seq`, `prev_hash`, `row_hash` (nullable for the old rows) and an index on `case_id` | 4.1 |
| Insert triggers on `case_footprint_events` and `audit_records` | 4.1 |
| The application role: INSERT and SELECT only on the new tables, `audit_records` and `document_redaction_records`; the triggers `SECURITY DEFINER` | 4.1a |
| `tenant_lifecycle_policies` + `history_keep_months` (empty = for life) | 3.3 |

No column is dropped or renamed; nothing is backfilled except the CHAIN_STARTED row.

## 9. Depends on, and order of work
Depends on: C's 0307 (Live or Migration per source), C's 0310 (the UNCONFIRMED state), A's 0295 (true vs system review). The footprint records "unknown" for a field whose source is not merged yet, so 0311 does not wait for them.

1. The load test of 5.2 on the proposed tables and triggers alone, in a throwaway container. Go or no-go on the numbers.
2. The owner's yes on section 8. Then the tables, triggers and chain heads, the events written at their places, and verify.
3. The signing key, the daily digest and the offline verify command.
4. Cases › History.
5. Reports › Routing, the statements, and the daily "Routing yesterday".
6. Proof: one ts1w round and a mig1 slice; every case's footprint complete (each event kind where it should be); verify passes. Then the **tamper test** (owner 11:17), in a throwaway database: as the **database owner** (the role that can), edit one footprint row and one audit row: the next verify must name both rows and their times, and raise the alert; delete one row: the gap shows; rewrite the whole chain after an edit: the signed-digest check shows it. As the **application role**, UPDATE, DELETE and TRUNCATE must all be refused.

**Open for the design chat:**
- The keep-time choice: "for life" or years only, or also months (a customer with a 2-year rule)?
- Who may see Cases › History by default: admins and auditors, or also Review supervisors?
- Where the signing key lives on a customer's own install (hosted is ours): the installation's secrets file, or a key the customer's IT supplies?
- The two database roles change the install kits (0284, 0285): in 0311, or as its own small install task first?

No other product's name or behaviour in this design: the document store and the split destinations are destinations, named by their settings.

## Answers (design chat, 2026-12-09 12:32): design approved
1. **Keep time:** for life (default) or a number of years, 1 to 99. No months.
2. **Cases › History:** anyone with case view permission for that entity (metadata only, no values), reviewers included; other entities never. So no new `CASE_HISTORY_VIEW` capability: the case view permission decides.
3. **Signing key on a customer's own install:** made at install, kept as a file outside the database beside the licence and secrets folder, owner-only file rights, never in a backup of the database. Its public key is shown in Admin and sent with the first digest. Hosted: per entity in our secret store. **Rotation:** a new key signs from the next day; the old public key stays listed.
4. **Two database roles:** inside 0311, as its **first part** (install kit change and an upgrade step for existing installs); C reviews that part, as it touches 0284 and 0285.

Build after B's Lambda duties; schema expand only, as listed in section 8.
