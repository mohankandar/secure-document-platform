# 0310: split routing never delivers twice (R14)

Branch `feature/0310-no-double-delivery` (from `next` `5839f3bf`). Design: `docs/work/0310-design.md` (commit `6b0e0828`). Design approved (design chat 11:45): Q1 yes, Reconciled only closes the item and LexaVault never resends; Q2 yes, split jobs already in "Waiting for you" move to IT; Q3 yes, Expect: 100-continue as a setting, off by default; Q4 yes, a 5xx after the body counts as maybe. LV-DLV-017 and "Reconciled" as proposed; no schema change.

No other product's name or behaviour in code. The presence check and Expect: 100-continue are destination data per connection; code says "destination" throughout.

## What changed

1. **No person sends a routed document.** The person-facing send endpoint (`POST …/derived-deliveries/{id}/send`) and the case panel's "Send now" / "Send again" are gone. The case panel's Deliveries list is read-only and shows each state in words. Routed documents have no download or export. "Send again" and "Resend all" for export jobs skip SPLIT_EXPORT, and a refused split goes to IT instead of "Waiting for you".
2. **Three answers.** Every delivery attempt ends as one of these:
   - **Received:** a 2xx with a receipt, or the file wholly at its place on the share. A file-share move that fails after the file landed whole also counts as received.
   - **Definitely not received:** retried on the schedule as before. This covers no connection, a refusal before or after the body (4xx), 429, and with Expect: 100-continue a refusal before the body.
   - **Maybe received:** the body went out, then a timeout, a cut connection, a 5xx (Q4), or a 2xx without a readable receipt. This is the new code **LV-DLV-017** "Maybe received: check by hand", never retryable. An attempt found still DELIVERING after a restart, or an unexpected failure, is also a maybe (fail closed).
3. **Presence check (optional, per routed web destination).** After a maybe, LexaVault asks the destination once, with its own check, for example `GET /documents/{sourceDerivedDocumentId}` under the connection's address, with the same address rule and sign-in.
   - Present: DELIVERED, with the receipt `found-on-check`.
   - A clear no: RETRY_PENDING, and the document is sent again with the same `Idempotency-Key`.
   - Anything else, or no check set up: **UNCONFIRMED**.
   - Each check is audited `DERIVED_DOCUMENT_PRESENCE_CHECKED` (present, absent or unclear).
4. **UNCONFIRMED goes to IT.** It is audited `DERIVED_DOCUMENT_UNCONFIRMED` and logged `DERIVED_DELIVERY_UNCONFIRMED` (code and attempt only). The split job moves to the IT queue (incident and notice as `toItQueue` does). Nothing sends it again: the job, IT's technical retry (refused, LV-DLV-014) and a person all leave it alone.
5. **Reconciled (Q1).** Admin › Integrations › Sending by barcode lists maybe-received documents with the failed files, without Retry. IT picks "The destination has it" or "Sent by hand" (`POST /derived-deliveries/{id}/reconcile`, TECHNICAL_RETRY). The delivery becomes RECONCILED and the job DONE. LexaVault never resends it. This is audited `DERIVED_DOCUMENT_RECONCILED`.
6. **IT's technical Retry** is IT only, and only for definitely not received (PENDING, RETRY_PENDING or ATTENTION_REQUIRED).
7. **Q2.** SPLIT_EXPORT jobs left in "Waiting for you" move to IT at each maintenance run, audited `SPLIT_TO_IT`.
8. **Q3.** "Ask before sending each document" (Expect: 100-continue) is off by default, on the routed web destination's form under "Never sent twice", next to the optional presence check. The screen refuses an invalid check with the reason, and the server checks it again: the path starts with `/`, has no `..` or `//`, and names `{sourceDerivedDocumentId}` once. The method is GET or HEAD. Statuses are 200-499, and none may mean both present and absent.
9. **Report.** The daily report shows "Routed documents: N delivered · N retrying · N maybe received (IT checks the destination) · N could not be sent (with IT) · N closed by IT" for the routed documents made in the period, and the CSV has the same rows. The audit and the compliance appendix carry the three new actions.

## Limits and notes (please confirm or object)

- **Storage (no schema change):** a routed web destination's checks are kept in the existing `integration_connections.destination_settings` text column as `{"derivedChecks": …}`. Only the document store used that column before. The new statuses UNCONFIRMED and RECONCILED fit the existing `derived_deliveries.status` column (no CHECK constraint).
- **Two column comments updated** by the comment-only changelog `112-routed-delivery-comments.xml` (design chat 12:32: yes), included after 090, whose comments it replaces, so a new database ends with them too; its rollback restores the old text (`RoutedDeliveryCommentsPostgresTest`). Data dictionary regenerated (2 lines).
- **The night kit's morning report does not count the new states yet.** The kit is on `feature/0299-night-kit` `a6590399`, which is shipped for tonight's booked mig1 run. I will add the counts after the night, with the 0299 report.
- A file-share destination has no presence check. It needs none: LexaVault itself checks whether the file is wholly at its place.

## Disclosed test changes

- `DerivedDeliverySensitivityTest` uses `autoSend` (the person `send` is removed).
- `DerivedDestinationDeliveryAdapterTest.httpDeliveryRequiresDurableReceipt` now expects LV-DLV-017, not retryable (a 2xx without a receipt is a maybe).
- `ExportDestinationCodeTest`: a refused split now goes to NEEDS_IT, not WAITING_FOR_YOU.
- `IntegrationAuthorizationContractTest`: checks that `send` is gone and that `reconcile` needs TECHNICAL_RETRY, instead of checking `send`'s capability.
- `lvCodes.test.ts`: the code count is 170 (+ LV-DLV-017).
- `AppendixDetailAllowListTest`: the reviewed set is 101 (+ the three new routed-document actions).
- `RollingSchemaPostgresTest` (order-4 test, 'a pending app changeset without a label refuses expand-only'): it set the master's last row aside and expected it to be unlabelled; 112 is the last row now and is labelled expand, so the test sets aside the last **unlabelled** row instead (`withLastRowAside(table, order, which, check)`; the old form is unchanged). The assertion is the same.
- Eight roll-back counts in migration tests (DocumentStoreNames ×2, JdbcClaimLockAndQueueOrder, StageJobs, SearchableRedactedPagesSetting ×2, TenantRedactionKinds, Vision) are one higher: they count change sets back from the end of the master, and 112 now ends it (as 091 and 096 did).

Not 0310's: `NotificationsAppPostgresTest.approvingThroughTheLinkIsTheNormalApprovalOnceAndOnlyForThatPerson` failed once in a full verify (line 338 changes a token's last two characters to `AA` and expects it refused; a token that already ends in `AA` stays valid, about 1 run in 4,000) and passed in two reruns. Left as it is; noted for its owner.
- `sensitivity.spec.ts`: the 0117 send test is replaced by a 0310 read-only test.

## Files

- Domain: `LvErrorCode` (DLV_017), `DerivedDeliveryStatus`, `DerivedDelivery`, `AuditAction`, new `DerivedDeliveryChecks`, `IntegrationConnection` (`derivedChecks`).
- Application: `DerivedDeliveryService` (`afterMaybe`, `reconcile`, `technicalRetry`), `ExportJobService` (`reconcileSplit`, `moveWaitingSplitsToIt`), `PipelineJobRepository`, `DerivedDestinationDeliveryPort.checkPresence`, `IntegrationConnectionService` (`derivedChecked`), `DailyReport.Routed`, `DailyReportPort.routed`, `AuditSentences`, `AppendixDetailAllowList`.
- Infrastructure: `DerivedDestinationDeliveryAdapter`, `JdbcPipelineJobRepository`, `JpaDerivedDeliveryRepositoryAdapter`, `JpaIntegrationConnectionRepositoryAdapter`, `JdbcDailyReport`.
- API: `DerivedDeliveryController`, `IntegrationConnectionRequest/Response/Controller`, `ExportJobWorkers`, `AuditController`, `ReportCsv`.
- Frontend: `CaseDrawer.tsx`, `caseRules.ts`, `IntegrationsArea.tsx`, `integrationRules.ts`, `auditRules.ts`, `DailyTab.tsx`, `dailyRules.ts`, `client.ts`, `types/index.ts`, `lvErrorCodes.generated.ts`.
- Docs: `docs/api/error-codes.md`, `docs/work/lv-error-codes.md`, the error guide properties, maps 06, 11, 13a and 13b.
- New tests: `DerivedDeliveryReceivedOrNotTest` (12, a real HTTP client against a local server or a raw socket), `DerivedDeliveryNeverTwiceTest` (12), `SplitNeverTwiceJobTest` (6), `DerivedDeliveryChecksTest` (2), `DerivedChecksStoredTest` (1), `JdbcDailyReportPostgresTest.task0310RoutedDocumentsOfThePeriodByWhereTheyStand`, and the frontend tests in `caseRules`, `integrationRules`, `dailyRules` and `adminIntegrations.spec.ts` (2).

## Proof

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api` (on `next` `5839f3bf` merged in; `LEXAVAULT_TEST_PG_URL` set to a throwaway PostgreSQL 16 container) | domain 214, application 1,173, scan bridge 149, infrastructure 442 (3 skipped) passed; API 1,454 (10 skipped) with 1 failure: `RollingSchemaPostgresTest` order 4 (see Disclosed test changes) |
| The same test classes after the fix: `RollingSchemaPostgresTest`, `SchemaStepPostgresTest` | 6/6 and 9/9 passed |
| `cd frontend/securedoc-ui; LV_E2E_PORT_BASE=15375 npm run test:standalone` | exit 0: auth 19, vocabulary 334, ui-framework 8, OIDC sign-in e2e 270, tablet (WebKit, iPad) 110, keyboard and screens 532 passed; 0 failed |
| `bash scripts/Update-LexaVault-DataDictionary.sh` | every table and column has a comment; two column comments changed (changelog 112) |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7,370 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

## Reproof after round 12 (9 Dec)

`next` `e44dea55` merged in (`20970df5`). Conflicts were settled by keeping both sides: `AuditController` (the actions of both), map 06 (5a kept, next's step 6), `adminBusiness`-area spec and `integrationRules.test.ts` (both tests kept), `docs/data` (next's, then regenerated: 128 tables).

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api,securedoc-scan-bridge` (throwaway PostgreSQL 16 for the Postgres tests) | domain 217, application 1,191, scan bridge 149, infrastructure 495 (3 skipped), API 1,482 (10 skipped); 0 failed |
| `cd frontend/securedoc-ui; LV_E2E_PORT_BASE=15375 npm run test:standalone` | exit 0: auth 19, vocabulary 343, ui-framework 8, OIDC sign-in e2e 272, tablet 110, keyboard and screens 532; 0 failed |
| `bash scripts/Update-LexaVault-DataDictionary.sh` | regenerated after the merge; every table and column has a comment |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7,387 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean (2,461 files) |

## Next

Merge note: changelog 112 is the last in the master (after 096); the roll-back counts are one higher (disclosed). Then 0308, 0309 and 0312. After the night: the 0299 report and this kit change.

## Follow-up 2026-12-10: the Postgres test's guard (A's heads-up, round 14)

`RoutedDeliveryCommentsPostgresTest` had no `@EnabledIfEnvironmentVariable(LEXAVAULT_TEST_PG_URL)` guard, unlike its
sibling Postgres tests, so a verify without a test database failed there ("The url cannot be null"). Branch
`fix/0310-postgres-guard` (from `next` `89987d03`) adds the guard; test code only, no product change, no map change.

| Command (in `backend`) | Result |
|---|---|
| `mvn -o -B -Pdev-build test -pl securedoc-domain,securedoc-application,securedoc-infrastructure -Dtest=RoutedDeliveryCommentsPostgresTest -Dsurefire.failIfNoSpecifiedTests=false` (no test database) | 1 run, 1 skipped, BUILD SUCCESS |
| the same with `LEXAVAULT_TEST_PG_*` set to the throwaway `lexavault-0307-pg` | 1 run, 0 failures, BUILD SUCCESS |

Every other test class that opens a `PostgresTestDatabase` already has the guard (checked with grep). No other
product's name or behaviour in code.
