# 0361 (backlog C2, leak playbook GAP 1a/1b): Platform Operations hold deliveries (report, part 1: the rule)

Asked by the design chat (BACKLOG C2; NOW.md task 4 design, `queue/docs/leak-playbook-tech.md`). Branch `feature/0361-delivery-hold`, from `feature/0357-hold-stops-queued-exports` `e35e2a53` (it needs 0357).

## Status

**Part 1 (this commit): the rule and its tests, behind a port.** Part 2 waits for the owner's word on a schema change (QUEUE-C, 13 Dec): the store (`delivery_holds` table, recommended) and the Platform Operations API. Until then no store is wired: no hold is in force and none can be set (`DeliveryHoldStore.NONE`), so this commit changes nothing in a running install.

## What changed

1. **`app/lifecycle/hold`** (new):
   - `DeliveryHold` (record): scope ALL, ENTITY (one entity) or ENGINE (one engine key and value, codes only). Exactly one scope; an engine key or value that is not a plain code is refused.
   - `DeliveryHoldStore` (port): holds in force, add, lift. A lifted hold stays, with its time; nothing is deleted. `NONE` holds nothing and refuses to add.
   - `DeliveryHoldService`:
     - `covers(entity, case)`.
     - `set` and `lift`, audited `DELIVERY_HOLD_SET` and `DELIVERY_HOLD_LIFTED` (who, the scope, the investigation id).
     - Fail closed: holds that can't be read hold every case. An ENGINE hold covers a case whose start value can't be told; with no case profiles (0351 not yet in `next`) it covers every case.
   - `HeldCaseRelease`: after a lift, every case at Pending final approval that no longer needs approval goes back to processing and is triggered, so its held export job (0357) is released and goes out once. Cases whose entity asks for approval stay for their approver. A keyset walk (`PackageRepository.findByStatusAfter`, new; JPA `findByStatusAndIdGreaterThanOrderByIdAsc`), so no cap hides a case. One case that fails stays held; the others go on.
2. **`PackageLifecycleService`**: `heldByOperations`. `requiresFinalApproval` is true while a hold covers the case, whatever its entity's policy or approval says. So both places that ask (a finishing case, and the export job just before sending, 0357) hold it.
3. **`FinalDeliveryApprovalService`**: approval is refused (LV-REV-002, "Delivery is held by LexaVault Operations") while a hold covers the case. Bulk approval uses the same service.
4. **Split exports** (`ExportJobService.exportSplit`, `exportSplitsToStore`) ask the hold only, not the case's approval (cleared when the case went out, 0357):
   - Held: the job goes to IT with **LV-DLV-018 "Held: deliveries on hold"** (detail `HELD_BY_OPERATIONS`). IT's retry sends it once no hold covers the case.
   - Sent as the hold came on: marked `SENT_DURING_HOLD`.
   - A hold that can't be read holds.
5. **LV-DLV-018**: code, guide and what-to-do text, `docs/api/error-codes.md`, `docs/work/lv-error-codes.md`, the generated frontend list, and the counts (backend 180, DLV 18, frontend 180).
6. Bean `ApplicationServiceConfig.deliveryHoldService` (store from an `ObjectProvider`, `NONE` without one).
7. Audit sentences for the two actions. Maps 06 and 04.

## Bar (QUEUE-C 13 Dec) and where each point stands

1. Hold all: 0 exports leave, main or split, queued, retrying or reaching its send. **Done:** `DeliveryHoldExportTest`, plus 0357's `FinalApprovalHoldTest`.
2. Entities or engine value: only matching cases held. **Done:** `DeliveryHoldServiceTest`.
3. The approver can't release a covered case. **Done:** `DeliveryHoldExportTest.theApproverCanNotReleaseACaseTheHoldCovers`.
4. Lifting sends each case once; approval entities stay; splits at IT go on IT's retry. **Done** in unit tests (`HeldCaseReleaseTest`, 407 cases over 3 pages), plus the keyset walk on PostgreSQL (`CapsHideWorkPostgresTest`). The end-to-end PostgreSQL test with the store comes in part 2.
5. Off: export tests unchanged. Every change audited. **Done.**

## Checks run

- `mvn -o -B -q -T2 -Pdev-build -pl securedoc-api -am test -Dtest=LvErrorCodeFrontendFileTest,LvErrorCodeRegistryTest,LvErrorCodeGuideTest,DeliveryHoldServiceTest,HeldCaseReleaseTest,DeliveryHoldExportTest,FinalApprovalHoldTest,ExportJobServiceTest,RejectCaseServiceTest,CapsHideWorkPostgresTest,ComplianceReportServiceTest,PolicyHistoryTest` (PostgreSQL: C's throwaway `lexavault-0307-pg`). All green:

  | Test | Count |
  |---|---|
  | DeliveryHoldService | 9 |
  | HeldCaseRelease | 2 |
  | DeliveryHoldExport | 6 |
  | FinalApprovalHold | 6 |
  | ExportJobService | 24 |
  | RejectCaseService | 7 |
  | CapsHideWorkPostgres | 7 |
  | ComplianceReportService | 24 |
  | PolicyHistory | 7 |
  | LvErrorCodeFrontendFile | 1 |
  | LvErrorCodeGuide | 10 |
  | LvErrorCodeRegistry | 7 |

  The first run wrote the frontend list (`-Dlv.codes.write=true`); it failed on a test of mine (a case with no document can't be submitted), fixed in the test.
- Frontend: `npm run test:vocabulary` 368/368, `tsc --noEmit` clean. The full `test:standalone` and the backend full verify run when the GPU is free (CPU rule).

## Not yet

- The store and the Platform Operations API: waits for the owner's word on the schema.
- ENGINE holds read the case's start profile once 0351 is in `next` (until then they cover every case, fail closed).
- The notice to each affected entity's Business Admin: with part 2.

No other product's name or behaviour in code.

## Full verify on round 18 (13 Dec, design chat 18:10)

- `merge/round18` `73dfb763` merged in. The LV code counts were resolved to **182**: round 18 adds LV-RED-006 and LV-SYS-018, and this task adds LV-DLV-018. The counts are in `LvErrorCodeRegistryTest`, `lvCodes.test.ts` and `docs/work/lv-error-codes.md`.
- `mvn -o -B -fae -T1 -Pdev-build verify` (throwaway PostgreSQL): **BUILD SUCCESS**.

  | Module | Tests |
  |---|---|
  | Domain | 238 |
  | Application | 1356 |
  | Scan bridge | 149 |
  | Infrastructure | 574 (6 skipped) |
  | API | 1710 (11 skipped) |

- Frontend: `test:vocabulary` 368/368; `tsc --noEmit` clean. The code list is the only frontend change.

## Part 2: the store and the Platform Operations API (13 Dec, design chat TONIGHT LIST item 4)

The schema change was approved by the design chat (C2 part 2). Changelog 128 was agreed with queue B. Branch `feature/0361b-delivery-holds-store`, from `feature/0361-delivery-hold` `c67c3027`.

1. **Table `delivery_holds`** (`128-delivery-holds.xml`, remarks on the table and every column):
   - A lifted hold keeps its row with `lifted_at` and `lifted_by`; nothing is deleted.
   - Check constraints tie each scope to its columns, the same rule as `DeliveryHold`: ALL has no entity and no engine; ENTITY has an entity; ENGINE has a key and a value.
   - Holds in force use a partial index.
   - The rollback drops the table.
2. **`JdbcDeliveryHoldStore`** (`inf/persistence/adapter`): `active`, `add`, and `lift` (lifts only a hold in force; false otherwise). The bean's `ObjectProvider` picks it up. Without it, `DeliveryHoldStore.NONE` still holds nothing.
3. **`DeliveryHoldController`**, `/api/v1/platform/delivery-holds`:
   - GET lists the holds in force.
   - POST sets a hold (scope, entity, engine key and value, investigation id).
   - POST `/{holdId}/lift` lifts one.
   - Every endpoint needs `PLATFORM_OPERATIONS`.
   - An unclear request (no scope, an unknown scope, a value that is not an id, fields that don't fit the scope) is refused with CFG_001 and sets nothing.
   - `set_by` and `lifted_by` hold the person's user name. Audit records stay as in part 1.

### Proof so far (single classes; no full Maven on the laptop before about 02:30)

- `mvn -o -B -q -T1 -Pdev-build -pl securedoc-api -am test -Dtest='DeliveryHoldServiceTest,DeliveryHoldsPostgresTest'` on a throwaway PostgreSQL: **9 + 2 passed**.
- `-Dtest=DeliveryHoldControllerTest`: **4 passed** (set, list and lift once with audits; ALL; six unclear requests refused, nothing stored; capability on each endpoint).
- `-Dtest=DeliveryHoldLiftPostgresTest` (throwaway PostgreSQL): **1 passed**. Holds are set, then a restart (a new store and service on the same database) still finds them. Lifting entity A's hold sends A's two waiting cases once each and leaves entity B's case held. Lifting B's hold then sends only B's case. Both lifted rows keep `lifted_at` and `lifted_by`.
- `check-refs.py`: 0 broken. Product-name guard: clean.

### Still to do

- The data dictionary (`scripts/Update-LexaVault-DataDictionary.sh`; it needs the API jar, so after about 02:30).
- The full verify, then READY FOR LOOK.
- The Business Admin notice: scope question to the design chat.

No other product's name or behaviour in code.

**Part 2, data dictionary (14 Dec 05:35):** `scripts/Update-LexaVault-DataDictionary.sh`, run against a throwaway PostgreSQL 16 container that it then removed, on the API jar built from this branch. It added `delivery_holds` (136 tables, 1314 columns), and every table and column has a comment. That clears CI's only red test on run 49235851230 (DataDictionaryPostgresTest; 1716 of 1717 passed).

## Part 2, the design chat's look (15 Dec 13:05)

- **Must, review-ready comments (STANDING-RULES §4a):** the code comments, the test comments and the schema remarks of every delivery-hold file now say what and why only. No task numbers, dates or process notes. The schema remarks reach the customer's database, where a DBA or an auditor reads them. `DATA-DICTIONARY.md` is edited to match: the generator needs a full build, which isn't run beside a GPU run. CI's dictionary check confirms it.
- **Should 1, a remark that wasn't true:** `set_by` and `lifted_by` store the name shown to people (the username), not the actor id. The remarks now say so. The stable key is already kept: each set and lift is audited with the actor id (`DELIVERY_HOLD_SET` and `DELIVERY_HOLD_LIFTED`). Storing the actor id in the row instead, and showing the name from it, is a possible later change. It needs no schema change, because the column holds text either way.
- **Should 2, an unknown entity:** an ENTITY hold on an id no entity has is refused ("No entity has this id, so a hold on it would hold nothing"). Nothing is stored or audited. `DeliveryHoldService.entityCheck`, wired to the tenant repository. Tests: `DeliveryHoldServiceTest.anEntityHoldOnAnIdNoEntityHasIsRefusedAndNotAudited`, and one more refused request in `DeliveryHoldControllerTest`.
- **Should 3, the change set's place: kept, with the reason.** 128 stands right after 122, as 108, 111, 117 and 122 already do. The roll-back tests in `PostgresTestDatabase` count change sets back from the end, so a new change set at the end shifts the counts of up to 16 roll-back calls in 10 test files.
  - Moving only 128 would make it the one exception to a rule the master changelog follows five times.
  - The real fix is for the roll-back tests to roll back **to a named change set** (Liquibase's rollback to a tag or change set id) instead of counting. After that, every new change set can go at the end, in order.
  - Proposed as its own small task; not done here.
- **Open choice for the owner (later, not now):** may the person who set a hold also lift it, or does a lift need a second Platform Operations person? Today one Platform Operations person may do both, and both are audited.
