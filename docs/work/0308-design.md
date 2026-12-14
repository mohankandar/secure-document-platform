# 0308 design: migration by pulling a work list (R11)

Short design, for the design chat and the owner before building. Plan checked against map 02-intake (Flow F polling, Flow C the shared machine-intake core), 0304 (formats set up from an example) and 0307 (Live / Migration).

## What it does

An entity's IT Administrator uploads a **work list**: one row per contract (contract number and entity ID), in any format 0304 reads (CSV, JSON, XML, fixed width and the rest), set up from their own example. LexaVault then fetches each contract's documents from the customer's system, makes each a **Migration** case (0307, so live-only split rules never route it), and queues it for processing like any polled case. It runs slowly enough that the customer's production system never notices. It survives any stop, never fetches a contract twice or skips one, and ends with a reconciliation: every row in the list is fetched, not found, skipped or failed, each with a reason.

## How it works

1. **The source.** A receiving connection of the existing HTTP polling kind, marked Migration (0307). It uses the same address rule, no redirects and the same secret names as polling. The customer's system answers one new call under the same `/lexavault/v1` contract as polling (`docs/api/POLLING_INGESTION_V1.md`):
   - `GET /lexavault/v1/contracts/{contractNumber}/documents` returns one package in the same shape as a pickup (identity, revision, business identifiers, document manifest), or 404 for "no such contract".
   - Documents are fetched with the existing `GET …/pickups/{package}/revisions/{rev}/documents/{doc}`.
   - This is our own contract, like polling, not code for one customer. A customer with another API shape would need a profile (see Q2).
2. **Upload.** Admin › Integrations › the migration source › "Work lists" › Upload. The admin maps two fields (contract number, entity ID) from an example, with 0304's set-up-from-example and test.
   - A row whose entity ID is not this entity is refused, with the reason (see Q3).
   - A duplicate contract number in the list is kept once and counted as a duplicate.
   - The upload is audited `MIGRATION_LIST_UPLOADED` with counts only.
3. **Throttle** (settings per list, with defaults; see Q4):
   - **at a time:** at most N contracts in flight;
   - **when:** only inside a night window in the entity's time zone;
   - **back off:** 429 or 503 (honouring Retry-After), or an answer slower than the limit, halves N down to 1, and it grows back by one after 20 quick answers;
   - it also stops when LexaVault's own queue is long (the existing safety stop and pacing, `IntakeSpaceGate`).
4. **Resume.** Each row is a database row with its state. Workers claim rows with `FOR UPDATE SKIP LOCKED` and a lease. A row left FETCHING after a stop goes back to waiting when its lease runs out.
   - "Nothing fetched twice" holds because the shared intake core already recognises the same source package and revision (Flow C step 3) and joins or refuses it as today. A fetch is never acknowledged twice.
   - "Nothing skipped" holds because the list is done only when every row has a final state.
5. **Skip already migrated.** A contract that already has a Migration case (any state but rejected or cancelled) is SKIPPED, with the reason "already migrated", unless the admin ticks "Fetch again even if migrated" on upload (audited).
6. **Reconcile.** List in = fetched + not found + skipped + refused + failed. Each row keeps its reason (an LV code), and a failed row is retried on the schedule (5 m, 15 m, 1 h, then final).
   - The list's page shows a progress bar and the counts, and has Pause, Resume and Cancel (each audited).
   - "Download the reconciliation" gives a CSV of contract number, state, reason and case number (formula-safe, IT only).
7. **Morning report.** The daily report adds "Migration lists: N fetched · N not found · N skipped · N failed · N left" for the period. The night kit reads the same counts.
8. **Mock source** for tests and the night kit: `test-tools/intake-paths/intake-paths.mjs` already serves the polling contract (`/lexavault/v1/pickups`); it gains the contracts call (made-up PDFs, with switches for 404, 429, slow and cut answers).

## Schema (needs a yes)

Two new tables, expand only, each with column remarks and in the dictionary:
- `migration_lists`: id, tenant_id, connection_id, name, state (RUNNING, PAUSED, CANCELLED, DONE), settings (at a time, window, slow limit), force_refetch, counts, created_by, created_at, updated_at.
- `migration_list_items`: id, list_id, tenant_id, row_number, contract_number, state (WAITING, FETCHING, FETCHED, NOT_FOUND, SKIPPED, REFUSED, FAILED), lv_code, package_id, attempts, next_attempt_at, lease_until, updated_at. The pair (list_id, contract_number) is unique.

Contract numbers are business identifiers the admin uploaded. They are stored as given and shown to IT only, never in logs (logs carry the row id).

## Questions

- **Q1 schema:** the two tables above? Recommended: yes.
- **Q2 the customer's API:** our own `/lexavault/v1/contracts/{n}/documents`, like polling (the customer builds it), or a destination-style profile that maps their own API? Recommended: our own contract now; a profile later, if a customer can't add the call.
- **Q3 entity ID:** the entity's IT uploads its own list, and rows for another entity are refused and counted? Or does one platform admin upload one list for every entity? Recommended: the entity's IT.
- **Q4 defaults:** 2 at a time, window 20:00-06:00 entity time, "slow" = an answer over 10 s. Recommended as written.
- **Q5 "already migrated":** any Migration case for that contract number that is not rejected or cancelled? Recommended: yes.
- **Q6 sign-in:** polling's None, Basic, API key and JWT now; OAuth2 client credentials as the document store has it (small, same library); mTLS with 0309. Recommended: yes.

No other product's name or behaviour in code: the contract and the mock are LexaVault's own.
