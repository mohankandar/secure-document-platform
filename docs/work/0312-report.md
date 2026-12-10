# 0312: split documents also to the document store

Requirement R13 (owner 9 Dec 2026). Design `docs/work/0312-design.md`, approved by the design chat 9 Dec 16:05 (separate job after routing, allow-listed attributes only, the keep clock waits, changelog 118 expand only). Q5 and Q6 were answered 10 Dec 01:05: both (a). Branch `feature/0312-splits-to-store`, from 0310.

No other product's name or behaviour in code: "the document store", "the destination" and "the profile" throughout.

## What changed

- **The rule switch.** A routing rule has "Also send to the document store", off by default and off for every existing rule.
  - It is in the domain (`RoutingRule.alsoToDocumentStore`) and the API (`alsoToDocumentStore`; leaving it out of an edit keeps the stored value).
  - The rule's audit text says whether it is on.
  - The routing rules screen has a Toggle for it, and the rule's sentence then ends ", and to the document store".
- **The job.** After a cycle's routing, if a rule with the switch on cut splits in that cycle, one SPLIT_STORE_EXPORT job is queued for the case and cycle, to the case's main destination.
  - Audit `SPLIT_STORE_EXPORT_QUEUED` gives counts only.
  - The main export is done before routing starts and never waits for this job.
  - A job is queued at most once per case, cycle and destination.
- **The run** (`SplitStoreExportService`, Q5 a and Q6 a):
  - **Its own submission.** One delivery submission per case and cycle with part SPLITS, beside the case's own. Its rows name `derived_delivery_id`, because a split is not a `documents` row.
  - **Which splits.** The cycle's splits of rules with the switch on that have a stored copy, fixed when the part is first made.
  - **How they are sent.** Through the same `deliverBatch` as the case: progress, receipts, "already received", retries, pause and IT queue all work as for the main export.
  - **Ids and levels.** Each split is sent under its own fixed id (`{doc.sourceDocumentId}`), at the sensitivity level of the document it came from.
  - **Retries.** A retry keeps the part and its ids, and sends only what the store has not confirmed.
  - **Audit.** `SPLIT_STORE_EXPORTED`, on success or failure, with counts, destination type and codes only.
  - **The case's own export.** Its lookup now reads only the case's own submission, never the SPLITS part.
- **Attributes (Q6 a).** A profile that lists `documentKind` with the values MAIN and SPLIT gets it on every document. A profile without it gets the split as one more document of the case.
- **Keeping files.** While the SPLITS job is open, the case's files and every split copy are kept: the keep clock waits for the SPLITS part.
- **Report and case panel.**
  - The daily report's routed section adds "Also sent to the document store: N in the store · N on their way · N not sent (with IT)", only when there were some. The CSV has the same three rows.
  - The case panel's Deliveries list adds "also in the document store (receipt)" or "on its way to the document store" to each such split.
- **Changelog 118** (expand only), included right after 080:
  - `routing_rules.also_to_document_store` (default false);
  - `delivery_submissions.part` (null or SPLITS), with a unique index on (tenant, case, cycle, coalesce(part, '')). It replaces the old unique key; a plain key would let two null parts through;
  - SPLIT_STORE_EXPORT added to the stage check;
  - `delivery_submission_documents.document_id` nullable, plus `derived_delivery_id` (foreign key to `derived_deliveries`, unique per submission), with a check that exactly one of the two is set.

  Every new column has a remark; 090's comments on the stage, `delivery_submissions` and `document_id` are updated.

## Limits and notes (please confirm or object)

- **Which splits are sent is decided when the part is first made,** from the rules as they are then. A rule switched on or off after that does not change a part already made.
- **The store must accept a second submission for the same case and cycle** (another submission id, the same `sourceRevision`). That is the profile's own behaviour. A store that refuses it shows the profile's refusal code, and the job goes to IT.
- **The source link, route label and page numbers are not sent yet.** A profile attribute in platform-core 1.3.0 takes only listed values (see the spec below).
- **CPU:** the store job runs on the export workers, as one more export.

## platform-core change (spec, for the owner's word: a release and a version bump in LexaVault)

A document attribute that may carry free text:

- A profile may declare a document attribute as text, for example `{"name": "sourceDocumentId", "text": true, "maxLength": 120}`. Such an attribute has no `values` list.
- `ProfileValidator` accepts any value of at most `maxLength` characters for it, and refuses longer values or control characters (code INT_VALUE_NOT_ALLOWED, as today).
- The engine puts it where the profile names it: `{doc.attr.<name>}` in a header, a query or a JSON body, escaped as other values are.
- Nothing else changes. Listed attributes work as today, and a product sends only the attributes it allows. LexaVault keeps an allow-list: `sourceDocumentId` (the case document a split came from), `routeLabel` and `pages` (for example "3-5"). Never page text or a field value.

Then LexaVault sends those three where a profile lists them. That is a small change in `ProfileDestinationDeliveryAdapter.document`.

## Disclosed test changes

- **Roll-back counts:** the six roll-back tests that pass 080 roll back **4 more** change sets, 118's four (`DocumentStoreNamesMigrationPostgresTest` twice, `JdbcClaimLockAndQueueOrderPostgresTest`, `SearchableRedactedPagesSettingPostgresTest` twice, `StageJobsMigrationPostgresTest`, `TenantRedactionKindsMigrationPostgresTest`, `VisionMigrationPostgresTest`). The first full run missed `SearchableRedactedPagesSettingPostgresTest` (2 failures); it was fixed the same way. 118 has to come after 080, because 080 drops and rebuilds the stage check with a fixed list. A later changelog placed after 080 has to do the same.
- **ExportRetentionTest helper:** its `openJob` gives a SPLIT_STORE_EXPORT job no document and its own destination, as a real one has.

## Files

- Domain: `RoutingRule`, `PipelineStage` (SPLIT_STORE_EXPORT), `DeliverySubmission` (`part`, `createSplits`, `NewSplit`), `AuditAction` (2).
- Application:
  - `SplitStoreExportService` (new);
  - `DerivedRoutingService.queueStorePart`, `SplitExportScheduler` / `ExportJobQueue.queueSplitStoreExport`;
  - `ExportJobService` (`withSplitStoreExport`, `exportSplitsToStore`, `EXPORT_STAGES`);
  - `ExportRetentionService`, `RoutingRuleService`, `RoutingRuleInput`;
  - `DeliveryPort.DeliveryItem.split`, `DeliverySubmissionRepository.findSplitsPart`, `DailyReport.Routed` (3 counts), `AuditSentences`.
- Infrastructure:
  - changelog 118 (new), master, 090;
  - routing rule and submission entities, adapters and repository;
  - `DestinationProfiles` (`documentKind`), `ProfileDestinationDeliveryAdapter`;
  - stage lists in `JdbcPipelineJobRepository`, `JdbcQueueWork`, `JdbcDailyReport` (and its ROUTED counts), `JpaOperationsReadAdapter`, `DeliveryLeftoverAdapter`, `StoredNotices`.
- API: `RoutingRuleController`, `DerivedDeliveryController` (`documentStore`, `documentStoreReceipt`), `AuditController`, `ReportCsv`, `ProcessingCapacity`, `ApplicationServiceConfig`.
- Frontend: `RoutingRules.tsx`, `integrationRules.ts`, `CaseDrawer.tsx` (one more part of the existing line), `caseRules.ts`, `dailyRules.ts`, `types/index.ts`.
- Tests (new):
  - `DerivedRoutingStorePartTest` (5), `RoutingRuleStoreSwitchTest` (4), `SplitStoreExportServiceTest` (4), `SplitsToDocumentStorePostgresTest` (4);
  - `ProfileDestinationDeliveryTest` +2, `ExportRetentionTest` +1, `JdbcDailyReportPostgresTest` +1;
  - frontend: `integrationRules.test.ts`, `caseRules.test.ts`, `dailyRules.test.ts`.
- Maps: 03, 06, 07, 11, 12, 13a, 13b.

## Proof

Run on 10 Dec 2026, on this branch.

| Check | Command | Result |
|---|---|---|
| Backend, full | `cd backend; mvn -o -B -fae -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api` (Postgres tests on a throwaway PostgreSQL 16, `lexavault-0307-pg`) | domain 217, application 1191, scan bridge 149, infrastructure 498 (3 skipped), API 1500 (10 skipped): 1 failed, see below |
| The one failure | `AiPinStartCheckTest.theKeyIsSentWhenSet`, then re-run alone (`-Dtest=AiPinStartCheckTest`) | timed out at 10 s against its local stand-in server (NOT_REACHABLE) while the browser suites loaded the machine; alone 8 of 8 passed. Not touched by 0312 |
| Earlier runs | the same command | run 1: 3 failures, all in tests and all fixed: `SearchableRedactedPagesSettingPostgresTest` twice (the roll-back count, above) and `JdbcDailyReportPostgresTest`, whose two splits came from one document under one rule, which the schema rightly refuses (one document each now). Run 2: spoilt by C's own package run in the same build folder (73 API-module failures starting the minute it began); not counted |
| `SplitsToDocumentStorePostgresTest` | (in the full run) | its count is per cycle now; the other test in the class adds a cycle 9 submission for the same case, so the count depended on test order |
| Data dictionary | `bash scripts/Update-LexaVault-DataDictionary.sh` (own throwaway PostgreSQL 16, removed) | 128 tables; every table and column has a comment; `docs/data` committed |
| Frontend | `cd frontend/securedoc-ui; LV_E2E_PORT_BASE=15375 npm run test:standalone` | auth 19, vocabulary 344, ui-framework 8, oidc-signin 272, tablet 110, a11y 532: 0 failed |
| Maps | `git add -N .; python docs/architecture/maps/check-refs.py .` | 7,387 references, 0 broken |
| Product names | `bash scripts/ci/check-product-names.sh` | clean (2,467 files) |


## Next

C goes on to 0309b's proxy and kit part (Q1, the schema, is with the owner at 7:30), then the 0299 migration report.
