# Clean-up candidates (all areas)

**Marked only. Nothing is deleted without the owner's OK.**

Replaces DELETE-LIST.md. Every clean-up candidate from the area maps (01 detection, 02-15, 16 cross-cutting) and the reviews, deduplicated, with one global id. Code at commit `336cdc2`, read only. Bugs and risks are in REGISTER.md.

Labels (relabelled 2026-11-29 after two independent reviews found DEAD over-applied; each changed entry has a "Review 2026-11-29" line with the search run):
- **DEAD**: strictly: no caller in main code or tests, no framework registration or reflection, no stored value or database contract, and no outside contract (REST field, config key, script a person runs).
- **DOES_NOTHING**: called or written, but has no effect. Removing it is a code change, not a deletion.
- **STORED_VALUE**: an enum value, column, table, index or audit action that is stored or in a database constraint. Needs a migration (and a data check).
- **CONTRACT**: part of a REST request or response, a config key, or a manually run script.
- **TEST_ONLY**: used only by tests (or test fakes).
- **CONFIG_DEPENDENT**: reachable with a supported setting or profile.
- **SUPERSEDED**: no longer needed by an owner decision (named), e.g. the batch, holding-case and version code of tasks 0104/0124 (owner Q3 19:17), task 0115's 7-day deletion (owner Q2 19:18). "CHANGE, NOT DELETE" and "NOT DELETABLE" mark entries the owner keeps.
- **REMOVED**: the code is gone (task named); the entry stays as a record. Not counted as a candidate.
- **OUT_OF_DATE**: comment or document only.
- **UNKNOWN**: not enough evidence to remove: REST endpoints with no screen caller (an outside caller may exist), scripts a person may run by hand, duplicates still in use (merge first), unsure searches.

"Kind" is the map's label (NOT CALLED, DOES NOTHING, DUPLICATE, OUT OF DATE, or IN USE today for superseded code). Before removing anything: re-run the search, check framework registration and reflection, check outside contracts (API, settings, stored enum values), and get the owner's OK.

| label | count |
|---|---|
| DEAD | 28 |
| DOES_NOTHING | 15 |
| STORED_VALUE | 16 |
| CONTRACT | 9 |
| TEST_ONLY | 22 |
| CONFIG_DEPENDENT | 10 |
| SUPERSEDED | 21 |
| OUT_OF_DATE | 28 |
| UNKNOWN | 37 |
| **total** | **186** |
| REMOVED (record only) | 2 |

CL-123 removed (a code change under owner Q14, tracked as LV-206 in REGISTER.md).

## Summary

| id | label | kind | candidate | sources |
|---|---|---|---|---|
| [CL-001](#cl-001) | DEAD | NOT CALLED | Empty Maven modules `securedoc-agent`, `securedoc-redaction` (`RedactionModule`), `securedoc-test-support` **(removed in 0143)** | 03 #1, 14 #1, 01 redaction |
| [CL-002](#cl-002) | DEAD | NOT CALLED | `AiModule` marker class **(removed in 0143)** | 01 AI reader |
| [CL-003](#cl-003) | DEAD | NOT CALLED | `DOM/workflow`: `WorkflowStateMachine`, `WorkflowTimeline`, `TimelineEntry` **(removed in 0143)** | 03 #3, IR (checked) |
| [CL-004](#cl-004) | DEAD | NOT CALLED | `ProcessingPolicyDefaults` (unused copy of the 0.80 threshold) **(removed in 0143)** | 01 orchestration, 08 #2, IR (checked) |
| [CL-005](#cl-005) | DOES_NOTHING | NOT CALLED | `PackageVaultedEvent` (never created) | 03 #5, IR (checked) |
| [CL-006](#cl-006) | DOES_NOTHING | NOT CALLED | `FailDocumentProcessingUseCase` / `DocumentProcessingService.execute(FailDocumentProcessingCommand)` / `FailDocumentProcessingCommand` | 03 #6, IR (checked) |
| [CL-007](#cl-007) | TEST_ONLY | NOT CALLED | `ExportDestinationStateRepository.recordTransientFailure` / `resetFailures` and ADD_FAILURE_SQL / PAUSE_SQL | 03 #7, 06, IR (checked) |
| [CL-008](#cl-008) | TEST_ONLY | NOT CALLED | `PipelineJobRepository.countOpenByDestination` (replaced by `countOpenByDestinationAndStatus`) | 03 #8, IR (checked) |
| [CL-009](#cl-009) | DEAD | NOT CALLED | `ExportJobService.hasOpenJobs`, `StagedProcessingService.hasOpenJobs`, repo `hasOpenStageJobs` / `hasOpenExportJobs` (inline switch-back leftover) **(removed in 0143)** | 03 #9, 06 |
| [CL-010](#cl-010) | STORED_VALUE | DOES NOTHING | `PipelineJobStatus.PAUSED` (never set; still in OPEN_JOB and queue counts) | 03 #11 |
| [CL-011](#cl-011) | CONTRACT | DOES NOTHING | `ProcessingCapacity.staged` and `!staged` branches; `Queue.staged` / `Capacity.staged` response fields (always true since 0121) | 03 #12 |
| [CL-012](#cl-012) | DOES_NOTHING | DOES NOTHING | `StageJobWorkers.running/stopped`, `ExportJobWorkers.running/stopped` (written, never read) | 03 #13, 06 |
| [CL-013](#cl-013) | DOES_NOTHING | DOES NOTHING | `PackageFinalizationService.eventPublisher` (injected, never used) | 03 #14 |
| [CL-014](#cl-014) | OUT_OF_DATE | DOES NOTHING | `TriggerPackageProcessingCommand.recovery` beyond the lease budget; javadoc "authorizes cleanup/replay" out of date **(fixed in 0143)** | 03 #16 |
| [CL-015](#cl-015) | CONTRACT | DOES NOTHING | Settings `export-jobs.retry-delay-ms`, `pause-after-failures` and `ExportJobSettings.retryDelay/pauseAfterFailures` | 03 #10, 06, 09 |
| [CL-016](#cl-016) | CONTRACT | DOES NOTHING | `securedoc.processing.enabled` setting | 09 |
| [CL-017](#cl-017) | DEAD | NOT CALLED | `LocalWatchedFolderSourceAdapter.stringList` **(removed in 0143)** | 02 D1, IR (checked) |
| [CL-018](#cl-018) | TEST_ONLY | NOT CALLED | `ExternalIntake.create(...)` (tests only) | 02 D2 |
| [CL-019](#cl-019) | CONFIG_DEPENDENT | NOT CALLED | `DetectSensitiveDataResult.requiresRedaction` / `overallDecision` / `findingsByType` in the live flow; `PolicyDecision` computed but unused | 01 orchestration |
| [CL-020](#cl-020) | DEAD | NOT CALLED | `FindingReviewCommand` **(removed in 0143)** | 01 orchestration, 05 |
| [CL-021](#cl-021) | DEAD | NOT CALLED | `Finding.updateLocation`, `Finding.isActionable`, `EvidenceRecord.hasReason` **(removed in 0143)** | 01 orchestration |
| [CL-022](#cl-022) | STORED_VALUE | DOES NOTHING | `FindingPlacement.How.GENEROUS_COVER` (never produced) | 01 orchestration |
| [CL-023](#cl-023) | DEAD | NOT CALLED | `OllamaSensitiveContentAnalysisAdapter.formatRate` **(removed in 0143; 0139: its class is gone too)** | 01 AI reader |
| [CL-024](#cl-024) | DOES_NOTHING | DOES NOTHING | Email and phone detection (kinds not in the catalog; output dropped) | 01 rules |
| [CL-025](#cl-025) | CONTRACT | IN USE again (0291 national ID; 0317 kinds list) | `RedactionCatalog.DetectionMethod.PATTERN` | 01 rules |
| [CL-026](#cl-026) | STORED_VALUE | DOES NOTHING | `TenantRedactionPolicy.lockedItemsOn` / `locked_items_on` (API always sends true; screen branches for false never show; DTO comment out of date) | 01 rules, 08 #4 |
| [CL-027](#cl-027) | DEAD | DOES NOTHING | OCR guard patterns `FULL_SSN`, `DOB`, `FULL_PAN` **(removed in 0143)** | 01 OCR |
| [CL-028](#cl-028) | DOES_NOTHING | DOES NOTHING | `WordRow` block/paragraph/line/word fields (only in `toString`) | 01 OCR |
| [CL-029](#cl-029) | DEAD | NOT CALLED (main) | Two `OcrProcessingException` constructors `(code, retryable, msg)` and `(code, retryable, msg, cause)` **(removed in 0143)** | 01 OCR |
| [CL-030](#cl-030) | DOES_NOTHING | DOES NOTHING | `VerificationResult.hasExtractableText` / `failureReason` (set, never read) | 01 redaction |
| [CL-031](#cl-031) | TEST_ONLY | NOT CALLED | `RedactionOptions.SEARCHABLE` | 01 redaction |
| [CL-032](#cl-032) | DOES_NOTHING | DOES NOTHING | Outbox: `OutboxDomainEventPublisher`, `outbox_events`, entity and repo, its two indexes, and the seven detection/redaction events written to it | 03 #4, 12, 15 #3, 01 redaction, 01 DETECTION-MAP |
| [CL-033](#cl-033) | STORED_VALUE | NOT CALLED | `markInvestigationHold` beyond the 0115 leftovers: `ProcessingIncidentStatus.ESCALATED` and event ESCALATED (no writer) | 11 |
| [CL-034](#cl-034) | STORED_VALUE | NOT CALLED | 23 audit actions never written (PACKAGE_VAULTED, FINDING_DETECTED/REDACTED/OVERRIDDEN, REVIEW_REJECTED/ESCALATED, VAULT_ENTRY_SEALED, ACCESS_REVOKED, TENANT_*, CAPABILITY_CHANGED, POLICY_*, LICENSE_* ...) | 11, 07 (RETENTION_HOLD_EXTENDED) |
| [CL-035](#cl-035) | STORED_VALUE | DOES NOTHING | `AuditOutcome.PARTIAL` | 11 |
| [CL-036](#cl-036) | DEAD | NOT CALLED | `AuditService.recordFailureIndependently` **(removed in 0143)** | 11, IR (checked) |
| [CL-037](#cl-037) | DEAD | NOT CALLED | `SpringDataAuditRecordRepository.findByTenantIdOrderByOccurredAtDesc` **(removed in 0143)** | 11 |
| [CL-038](#cl-038) | TEST_ONLY | NOT CALLED | `PersonFacingStateException` and its handler | 11, IR (checked) |
| [CL-039](#cl-039) | DOES_NOTHING | DOES NOTHING | `NotificationsProperties.checkIntervalMs` (getter unread) | 11 |
| [CL-040](#cl-040) | DEAD | NOT CALLED | `Checksum.md5` **(removed in 0143)** | 07 |
| [CL-041](#cl-041) | TEST_ONLY | NOT CALLED | `Artifact.markFailed` | 07 |
| [CL-042](#cl-042) | STORED_VALUE | DOES NOTHING | Artifact types OCR_TEXT, THUMBNAIL, EXTRACTED_DATA, ANNOTATED (never created) | 07 |
| [CL-043](#cl-043) | TEST_ONLY | NOT CALLED | `ProcessingStorageConfigurationRepository.providerHasArtifactReferences` | 07, IR (checked) |
| [CL-044](#cl-044) | STORED_VALUE | NOT CALLED | `PackageStatus.VAULTED` / `DocumentPackage.vault()` (never set; still tested in several places) | 04 C2, 07 |
| [CL-045](#cl-045) | TEST_ONLY | NOT CALLED | `PackageLifecycle.nextExportCycle()` (no-arg) and `recordSuccessfulExport(int, Instant, policy)` (3-arg) | 04 C6 |
| [CL-046](#cl-046) | DEAD | NOT CALLED | `PackageRepository.countByTenantId` **(removed in 0143)** | 04 C7, 12 |
| [CL-047](#cl-047) | STORED_VALUE | DOES NOTHING | `DocumentType` WORD/SPREADSHEET/TEXT/EMAIL/IMAGE/OTHER (upload accepts PDF only) | 04 C11 |
| [CL-048](#cl-048) | DEAD | NOT CALLED | Domain policy model: `Policy`, `PolicyVersion`, `PolicyRule`, `PolicyDecisionRecord`, `PolicyEvaluator`, ids `PolicyId`, `PolicyVersionId`; `PolicyDecision.FLAG/INDETERMINATE` **(removed in 0143)** | 08 #1, 10 |
| [CL-049](#cl-049) | TEST_ONLY | NOT CALLED | Tenant lifecycle and capability editing: `Tenant.create/activate/suspend/deactivate/updateCapabilityProfile`, `TenantCapabilityProfile.empty/defaultProfile/withCapability/...`, `TenantRepository.findBySlug` | 09, 12 |
| [CL-050](#cl-050) | STORED_VALUE | DOES NOTHING | Tenant capabilities other than DOCUMENT_UPLOAD (stored, never checked; four never used), `CapabilityStatus.TRIAL/PENDING_CONFIGURATION` | 09, 10 |
| [CL-051](#cl-051) | DOES_NOTHING | DOES NOTHING | `LicenseValidationStatus.NOT_ENFORCED, UNSUPPORTED_SCHEMA, MALFORMED` and codes `LICENSE_UNSUPPORTED_SCHEMA`, `LICENSE_MALFORMED` | 09 |
| [CL-052](#cl-052) | CONTRACT | DOES NOTHING | `SecurityProperties.Oidc.browserClientId` (getter unused) | 10 |
| [CL-053](#cl-053) | DEAD | NOT CALLED | `AuthenticatedPrincipal.toTenantContext` and record `TenantContext` **(removed in 0143)** | 10, IR (checked) |
| [CL-054](#cl-054) | DOES_NOTHING | NOT CALLED | `RequireRole` + `RoleAuthorizationInterceptor` (a `@Component`, not registered) | 10, IR (checked), ChatGPT section 6 |
| [CL-055](#cl-055) | STORED_VALUE | NOT CALLED | Retired tables `tenant_license_records`, `tenant_license_assignments`, `enterprise_identity_connection_history` | 10, 12, 15 #9 |
| [CL-056](#cl-056) | CONFIG_DEPENDENT | NOT CALLED | Legacy vault: `app/vault/**`, `dom/vault/**`, `VaultService`, `ArtifactAccessService`, `VaultEntryController`, `ArtifactAccessRequestController`, vault/access persistence and tables, download chain (`DownloadArtifactUseCase` etc.), `RetentionPolicy.indefinite()`, frontend types `AccessRequestResult`/`VaultEntryResult`, `downloadRedactedArtifact` | 07, 10, 12, 15 #2, 13b #1-#2 |
| [CL-057](#cl-057) | DEAD | NOT CALLED | Unused repository methods: `AccessRequestRepository.findByVaultEntryIdAndTenantId/findByStatusAndTenantId`, `ReviewTaskRepository.findByStatusAndTenantId`, `VaultEntryRepository.findBy{Artifact,Package,Document}IdAndTenantId`, `SpringDataDeliverySubmissionDocumentRepository.deleteBySubmissionId`, `SpringDataTenantCapabilityRepository.deleteByTenantId`, `TenantMapper.toEntity/toCapabilityEntities` **(removed in 0143)** | 12, 06 |
| [CL-058](#cl-058) | STORED_VALUE | NOT CALLED | Indexes no query uses: `idx_outbox_events_*`, `idx_integration_connections_tenant_health`, `idx_polling_runs_tenant_status`, `idx_review_tasks_status`, vault/access-request indexes, document-intelligence lookup index; likely also `idx_findings_entity_type`, `idx_watched_folder_leases_expiry` | 12 |
| [CL-059](#cl-059) | DOES_NOTHING | DOES NOTHING | Write-only tables `delivery_attempts`, `derived_delivery_attempts`; column `document_packages.dashboard_hidden_by` | 06, 12 |
| [CL-060](#cl-060) | STORED_VALUE | DOES NOTHING | `IntegrationHealthStatus.UNAVAILABLE`, `IntegrationAcknowledgementMode.HTTP_SUCCESS` | 06 |
| [CL-061](#cl-061) | CONTRACT | DOES NOTHING | `enabled` in PUT `/integrations/{id}` (kept from the stored flag) | 06 |
| [CL-062](#cl-062) | CONTRACT | DOES NOTHING | Connection `retryMaxAttempts` for deliveries (always one try in job mode); inline retry loops `deliverBatch` / `withRetry` | 06 |
| [CL-063](#cl-063) | DOES_NOTHING | DOES NOTHING | `DerivedDestinationDeliveryPort.DeliveryReceipt.location` (set, never read) | 06 |
| [CL-064](#cl-064) | DEAD | NOT CALLED | `DerivedDeliveryService.listAttention` **(removed in 0143)** | 06 |
| [CL-065](#cl-065) | DEAD | NOT CALLED | `ReviewTask.reject/escalate/addComment/cancel/isComplete` (not called even by the old API) **(removed in 0143)** | 05 |
| [CL-066](#cl-066) | CONTRACT | DOES NOTHING | Confirm/dismiss `reason` and task `comment` (sanitised, never stored) | 05 |
| [CL-067](#cl-067) | DEAD | NOT CALLED (main) | `ReviewPageRenderPort.render(InputStream,int,List)` default that ignores masks **(fixed in 0143)** | 05 |
| [CL-068](#cl-068) | DEAD | NOT CALLED | Value-object methods `FileName.extension/baseName`, `MimeType.png/jpeg/type/subtype` (`MimeType.plainText` tests only) **(removed in 0143)** | 15 #6 |
| [CL-069](#cl-069) | DEAD | NOT CALLED | Benchmark dead bits: `PageSpec.isRaster`, `VisionClient.promptTemplate()`, `VisionClient(Ollama)` constructor, empty dummy `Text` (`promptSha256`/`prompt(...)` test-only) **(removed in 0143)** | 15 #7 |
| [CL-070](#cl-070) | DEAD | NOT CALLED | `integration-reference/case-file/**` (46-50 files, old prototype copy, cannot build) **(removed in 0143)** | 08 #11, 15 #1 |
| [CL-071](#cl-071) | TEST_ONLY | NOT CALLED | Frontend cases screens: `caseRules.ts` `rowAction`, `nextStepText`, `RowAction`, `CAPS`; `words.ts` `NEXT_STEP`, `findingsToReview`, `ACTION_WORDS.review/approve/retry`; `exportRules.ts` `exportNextStep`, `destinationCodeLine`; `data.ts` `CASE_TILES` | 13a, IR (checked) |
| [CL-072](#cl-072) | DOES_NOTHING | DOES NOTHING | `CASE_GROUPS.stopped/delivered`, `WAITING_WORDS.nav`, `CONFIRM_COPY[*].confirm` | 13a |
| [CL-073](#cl-073) | DEAD | NOT CALLED | Scan Bridge client `getSession`, `listDeliveryItems`, `retryDelivery` (and direct `getConfiguration`) **(removed in 0143)** | 13a, IR (checked) |
| [CL-074](#cl-074) | DEAD | NOT CALLED | Client methods `triggerProcessing`, review-task methods (`createReviewTask` ... `updateFindingBoundingBox`) **(removed in 0143)** | 13a, 13b #1 |
| [CL-075](#cl-075) | TEST_ONLY | NOT CALLED | Frontend helpers `canAccessSurface`/`hasCapability` (tests only), `getCurrentCapabilities`, `hasCurrentCapability`, `clearSelectedOidcTenant`, `browserTimeZone` | 13b #3, IR (checked) |
| [CL-076](#cl-076) | DEAD | NOT CALLED | Dead CSS: `.cf-group-head`, `index.css` `.review-queue`/`.review-preview`/`button.small`/`--ui-sidebar-width`/empty media blocks, admin.css `cf-ad-*` unused classes, `cf-acct-entity`, `cf-acct-plain` **(removed in 0143)** | 13a, 13b #5 |
| [CL-077](#cl-077) | UNKNOWN | NOT CALLED | `scripts/test-lexavault-export-e2e.sh` (never runs the install steps; no caller) | 14 #3 |
| [CL-078](#cl-078) | UNKNOWN | NOT CALLED | `Invoke-LexaVault-FinalReleasePreflight.ps1` (always fails: 76 change sets expected, 140 exist) | 14 #4 |
| [CL-079](#cl-079) | UNKNOWN | NOT CALLED | Performance R1-R3 scripts (9 files incl. `Start-LexaVault-PerformanceCluster.ps1`) | 14 #5 |
| [CL-080](#cl-080) | UNKNOWN | NOT CALLED | `Test-LexaVault-R1D.ps1`, `Test-Security-Deps.ps1` (checks Jackson 2), `Simulate-LexaVault-Scan.ps1`, `stop-scanner-bridge.cmd`, `Start-Mock-AiServer.ps1` (was `Start-Mock-Ollama-Node.ps1`, renamed in 0139) | 14 #6, 14 #7 |
| [CL-081](#cl-081) | UNKNOWN | NOT CALLED | `Stage-GoldenPath-WatchedIntake.ps1` + `test-data/golden-path-watched-intake-template` (expects retired Document Intelligence and old duplicate handling) | 14 #8 |
| [CL-082](#cl-082) | UNKNOWN | NOT CALLED | `scripts/testing/Create-DerivedRoutingFixture.py`, `DerivedRoutingMockDestination.py` | 14 #11 |
| [CL-083](#cl-083) | TEST_ONLY | NOT CALLED (main) | `TechnicalFailureCode.publicCode()` (duplicate of `LvErrorCodes.forTechnicalFailure`) | 11 |
| [CL-084](#cl-084) | TEST_ONLY | NOT CALLED (main) | `PackageLifecycleRepository.findPurgedCompletedExportsNeedingDashboardHide` (@Deprecated default for fakes) | 04 C8, 07 |
| [CL-085](#cl-085) | TEST_ONLY | NOT CALLED (main) | Older overloads: `BusinessAdminConfigurationService.updateSensitiveDataPolicy` (all but the 17-parameter form), `CaseFieldSettings.Input` 21/15-arg and `Field` 3-arg constructors | 08 #6 |
| [CL-086](#cl-086) | TEST_ONLY | NOT CALLED (main) | `OidcTenantMembershipResolver.select/selectOnlyIfUnambiguous`, `IdentityAdmissionMapping.refusingAsSecurityContext(Runnable)`, `SecurityContextException(String)` | 10 |
| [CL-087](#cl-087) | TEST_ONLY | NOT CALLED (main) | `DocumentExportService` + `ExportRedactedDocumentUseCase` + command/result + `DeliveryPort.deliver` default (@Deprecated single-document export) | 06 |
| [CL-088](#cl-088) | TEST_ONLY | NOT CALLED (main) | `ExportJobSettings.workersTotal` (only without `ProcessingCapacity`), `DerivedRoutingService` null-scheduler path | 06 |
| [CL-089](#cl-089) | TEST_ONLY | NOT CALLED (main) | `StagedProcessingSettings` worker counts | 03 #15 |
| [CL-090](#cl-090) | TEST_ONLY | NOT CALLED (main) | `ArtifactStorageReference.local(...)`, `PackageLifecycle.isRedactedPurgeDue/isFinalPurgeDue` (duplicate of the SQL), `ExportRetentionRepository.none()` and the other `none()` fakes, five older `PackageLifecycleService` constructors | 07 |
| [CL-091](#cl-091) | TEST_ONLY | NOT CALLED (main) | Old detection/redaction overloads: `SensitiveDataDetectionService` constructors without checksum/vision and `vision == null` branches; `DocumentRedactionService` 10-arg constructor; 7-arg `FinalPatternCheck.run` and `SecondCheck.run`; `PdfRedactionPort.redact(..., RedactionOptions)`, `RedactionVerificationPort.verify` defaults | 01 orchestration, 01 redaction |
| [CL-092](#cl-092) | TEST_ONLY | NOT CALLED (main) | AI reader overloads: `SensitiveContentAnalysisPort.analyze(List<PageContent>)`, `AnalysisPolicy.v1Defaults()`, `AnalysisPolicy.secondCheck()`, `TenantRoutingSensitiveContentAnalysisPort` 2-arg and the connector's 3/7-arg constructors (0139; were Ollama 3/6-arg), `nodeSnapshots`/`NodeSnapshot`, `VisionModelAdapter.prompt()` | 01 AI reader, 01 OCR |
| [CL-093](#cl-093) | TEST_ONLY | NOT CALLED (main) | Review leftovers: `ListReviewItemsQuery.execute(TenantId, int)` default; `ReviewQueueResult` 2-arg and `ReviewItemSummary` 11-arg constructors | 05 |
| [CL-094](#cl-094) | CONFIG_DEPENDENT | NOT CALLED (default config) | Legacy worker: `ProcessingWorker`, `ProcessingWorkCoordinator`, `ProcessingWorkerConfig`, `WorkerModule`, settings `securedoc.worker.*` (whole `securedoc-worker` module); runs extract/detect/redact inline, bypassing jobs, review and export | 03 #2, 09, 01 orchestration, 01 redaction |
| [CL-095](#cl-095) | CONFIG_DEPENDENT | NOT CALLED (default config) | `LocalHeuristicSensitiveContentAnalysisAdapter` (dev fallback, knows only SSN/DOB/card/score) and the `api-key` setting (read only by the OpenAI adapter) | 01 AI reader |
| [CL-096](#cl-096) | CONFIG_DEPENDENT | DUPLICATE | `SensitiveContentPromptBuilder.build()` long prompt, used only by the non-default OpenAI adapter; says different things than `buildCompact` | 01 AI reader |
| [CL-097](#cl-097) | CONFIG_DEPENDENT | NOT CALLED | Unused profiles `local-document-store`, `local-qwen`, infrastructure `local-demo`, and `demo` in `CorsConfig` | 09 |
| [CL-098](#cl-098) | CONFIG_DEPENDENT | DUPLICATE | `CorsConfig` (profiles local/demo), broader than `SecurityConfig.corsConfigurationSource` | 10 |
| [CL-099](#cl-099) | CONFIG_DEPENDENT | NOT CALLED (main) | `ResilientOcrPort(primary, secondary, retry)` failover form; no secondary OCR is ever set | 01 OCR |
| [CL-100](#cl-100) | CONFIG_DEPENDENT | DOES NOTHING | Branding `secondaryColor` and `organizationName` fields; `--brand-accent` set at runtime to a constant; `branding_configurations.accent_color` | 13b #4, 08 #5 |
| [CL-101](#cl-101) | CONFIG_DEPENDENT | NOT CALLED | Ubuntu/WSL scripts `Start-LexaVault-Local.sh`, `Stop-LexaVault-Local.sh`, `scripts/lexavault-rolling-runner.py`, `Initialize-LexaVault-LocalDatabase.sh` **(removed in 0234)** | 14 #2 |
| [CL-102](#cl-102) | SUPERSEDED | IN USE today | Batch, holding-case and version code (tasks 0104/0124): `CaseBatchIntake`, `CaseBatchService`, `HeldBatchJoiner`, `CaseVersionLinks`, `CaseBatchStore`/`JdbcCaseBatchStore`, `CaseBatchHistoryController`, `DocumentVersionRecognition`, `DocumentPackage.isOpenForBatches/takesNextBatchNow`, `case_batches`/`case_batch_files`/`case_batch_holds` (changelog 094), screen `batchRules.ts` ("Link as new version") | owner Q3 19:17; 02, 04, 13a S9, CODE-003 |
| [CL-103](#cl-103) | SUPERSEDED | NOT CALLED | `CaseBatchStore.markNothingNew` and state NOTHING_NEW (and the `state <> 'NOTHING_NEW'` filters) | 02 D3, 04 C3 |
| [CL-104](#cl-104) | SUPERSEDED | DOES NOTHING | `case_batch_files.page_count` for later batches (always null, never read) | 02 D7, 04 C4 |
| [CL-105](#cl-105) | REMOVED (0141) | was IN USE | Task 0115 automatic stop and deletion of undelivered cases: `PackageLifecycleService.stopUndeliveredAtKeepLimit`, `UndeliveredExports`/`JdbcUndeliveredExports` stop and deletion-soon SQL, the Admin field "Keep stopped cases for", the Support refusal text, the UNDELIVERED_DELETION_SOON event. Removed in 0141; the stored setting is CL-184 | owner Q2 19:18; IR-5, 06, 03 owner-rule |
| [CL-106](#cl-106) | SUPERSEDED | DOES NOTHING | Technical-hold extension: `POST /packages/{id}/technical-hold`, `ExtendTechnicalHoldUseCase`, `ExtendTechnicalHoldCommand`, `apiClient.extendTechnicalHold` (`PackageLifecycle.extendTechnicalHold` removed in 0141; since 0141 there is no deletion time to extend) | 04 C1, 07, 11, 13a, 13b #1 |
| [CL-107](#cl-107) | SUPERSEDED | DOES NOTHING | PRESERVE_FOR_INVESTIGATION leftovers (the action itself removed in 0141): `holdDays` request field, parameter and telemetry value, MDC key, `ProcessingIncidentService.markInvestigationHold`, INVESTIGATING status, INVESTIGATION_HOLD_APPLIED event, `AuditAction.RETENTION_HOLD_EXTENDED` | 07, 11, 13b #4 |
| [CL-108](#cl-108) | REMOVED (0141) | was OUT OF DATE | Support action RELEASE_HOLD and its audit text "any investigation extension is released". Removed in 0141; leftovers are CL-187, CL-188 | 07, 11 |
| [CL-109](#cl-109) | SUPERSEDED (CHANGE, NOT DELETE) | OUT OF DATE | Scanner SIMULATOR as the bridge default and server acceptance in every profile; demo ids HOME-LAB / SCANNER-SIM-01 / demo tenant | 02 O4, X-2, IR-26 |
| [CL-110](#cl-110) | SUPERSEDED | OUT OF DATE | Design text: `docs/design/CASE_VERSIONS.md` (9.6 recommendation to turn a reused source revision into a new batch or version) | 02 O5 |
| [CL-111](#cl-111) | SUPERSEDED | OUT OF DATE | Comment "a scan operator's pick" on `DocumentVersionRecognition.Arrival.replaces` | 02 O2, 04 C10 |
| [CL-112](#cl-112) | SUPERSEDED | OUT OF DATE | `CaseBatchService` javadoc "Not yet wired into the intakes" | 02 O1, 04 C10 |
| [CL-113](#cl-113) | SUPERSEDED | OUT OF DATE | `case_batches.source` remark lists WATCHED_FOLDER, API, POLLING, SCAN or UPLOAD; code writes PUSH_API / SCANNER | 02 O3 |
| [CL-114](#cl-114) | SUPERSEDED | OUT OF DATE | `JdbcCaseBatchStore.openCaseFor` joins `package_lifecycles` but never uses it | 04 C10 |
| [CL-115](#cl-115) | SUPERSEDED | OUT OF DATE | Document Intelligence tables retired by task 0117: `document_intelligence_bundles`, `tenant_document_intelligence_policies`, `package_processing_intelligence_snapshots` (and their FKs and lookup index) | 12, 15 #9 |
| [CL-116](#cl-116) | SUPERSEDED | DOES NOTHING | Audit actions retired by 0117: DOCUMENT_INTELLIGENCE_CONFIGURATION_CHANGED, _LAST_KNOWN_GOOD_CHANGED, _ROLLED_BACK (also on the appendix allow-list) | 11 |
| [CL-117](#cl-117) | SUPERSEDED | DOES NOTHING | "AI fills in" / `extractable` switch and column for case fields | 08 #3, 13b #4 |
| [CL-118](#cl-118) | SUPERSEDED | OUT OF DATE | Qwen model names in defaults, scripts and docs (**0139:** gone from the code, defaults and scripts; left: the 023 seed text (cleared by migration 098), docs; `application-local-qwen.yml` removed with the owner's word) | 09, 14 #4, 14 #5, 14 #7, 14 docs, 15 #1 |
| [CL-119](#cl-119) | SUPERSEDED | OUT OF DATE | `demo-okta` provider id and "Northwind" fake company names | 09 (demo-okta), 15 #10 |
| [CL-120](#cl-120) | SUPERSEDED | OUT OF DATE | `<title>SecureDoc Platform</title>` and `index.css:108` comment naming another company | 13b #6 |
| [CL-121](#cl-121) | SUPERSEDED | OUT OF DATE | Test fixture `maximumRedactedCacheHours: 720` and titles "up to 30 days" | 13b #6 |
| [CL-122](#cl-122) | SUPERSEDED (CHANGE, NOT DELETE) | OUT OF DATE | `SHOW_REJECTED_ROWS = false` and its comment "until rejecting a case exists" | 11 |
| CL-123 | removed | | removed: see LV-206 (REGISTER.md) | 06 |
| [CL-124](#cl-124) | SUPERSEDED (NOT DELETABLE) | OUT OF DATE | `test-tools/lexavault-acceptance/` helpers (runner removed by 0117) except `Invoke-TestApi.ps1` and `Send-TestDocument.ps1`; README body | 14 #9, 14 docs |
| [CL-125](#cl-125) | OUT_OF_DATE | OUT OF DATE | `FileEncryption.java` comments: "No plain copy is ever written" and the class name `StorageEncryptionConfig` (it is `FileProtectionConfig`) **(fixed in 0143)** | X-1, 07 |
| [CL-126](#cl-126) | OUT_OF_DATE | OUT OF DATE | `MultipartUploadContent` javadoc "local/demo only" (it is the production path) **(fixed in 0143)** | 02 O7 |
| [CL-127](#cl-127) | OUT_OF_DATE | OUT OF DATE | `pollingTaskExecutor` javadoc "post-review continuation" **(fixed in 0143)** | 02 O8, 09 |
| [CL-128](#cl-128) | OUT_OF_DATE | OUT OF DATE | Trigger-file doc and `WatchedFolderSettingsService` comment promise levels/types per drop (not built) **(fixed in 0143)** | 02 O6 |
| [CL-129](#cl-129) | OUT_OF_DATE | OUT OF DATE | Pipeline "inline mode" comments after 0121 (staged only) **(fixed in 0143)** | 03 #17, 06, 12 |
| [CL-130](#cl-130) | OUT_OF_DATE | OUT OF DATE | `StageJobWorkers.java:42` comment describes behaviour no code does; `PipelineJobRepository.java:156` comment omits VISION **(fixed in 0143)** | 03 #13, 03 #17 |
| [CL-131](#cl-131) | OUT_OF_DATE | OUT OF DATE | Cases comments: `CaseViewStore`/`JdbcCaseViewStore` say migration 089 (it is 093); `PackageSummaryResponse` priority doc omits BULK; `DocumentPackage` "V1 business semantics are IntakeBatch" **(fixed in 0143)** | 04 C10, 12 |
| [CL-132](#cl-132) | OUT_OF_DATE | OUT OF DATE | Review docs describe `review_tasks` as live **(partly fixed in 0143)** | 05 |
| [CL-133](#cl-133) | OUT_OF_DATE | OUT OF DATE | Export comments: `LocalFolderDeliveryAdapter` "Local development delivery destination" **(fixed in 0143)** | 06 |
| [CL-134](#cl-134) | OUT_OF_DATE | OUT OF DATE | Retention wording: "any investigation extension is released"; `RetryTechnicalFailureService` "full tenant-configured investigation period"; `AuditService` "Strips potentially sensitive values"; `AuditAction` "nothing writes it yet" for COMPLIANCE_REPORT_CREATED and "notifications module (later)"; `PdfBoxComplianceReportAdapter` "four sections" **(fixed in 0143)** | 07, 11 |
| [CL-135](#cl-135) | OUT_OF_DATE | OUT OF DATE | `AppendixDetailAllowList` lists actions nothing writes, against its own comment **(fixed in 0143)** | 11 |
| [CL-136](#cl-136) | OUT_OF_DATE | OUT OF DATE | LV-DLV-009 and LV-DLV-015 marked reserved but given by `ExportJobService` **(fixed in 0143)** | 11 |
| [CL-137](#cl-137) | OUT_OF_DATE | OUT OF DATE | `ReviewMode` comment "Final-approval-after-redaction is intentionally deferred" **(fixed in 0143)** | 08 #7 |
| [CL-138](#cl-138) | OUT_OF_DATE | OUT OF DATE | `docs/install/CASE_FIELDS.md` says platform-fields 1.1.0; pom comment too (pom is 1.3.0) **(fixed in 0143)** | 08 #8 |
| [CL-139](#cl-139) | OUT_OF_DATE | OUT OF DATE | Dead regex `/^Choose exactly one Primary/` and comment "Mirrors BusinessAdminPage" **(fixed in 0143)** | 08 #9, 13b #6 |
| [CL-140](#cl-140) | OUT_OF_DATE | OUT OF DATE | Setup comments: `SchemaStep` (task 0038, `--runtime-user`, "never runs at startup"); `AiRuntimeProperties` / Gemma comments in local profiles **(fixed in 0143)** | 09 |
| [CL-141](#cl-141) | OUT_OF_DATE | OUT OF DATE | `docs/security/IDENTITY_AND_TENANCY.md` (library 0.2.0, group mapping, legacy tenant fallback) **(fixed in 0143)** | 10 |
| [CL-142](#cl-142) | OUT_OF_DATE | OUT OF DATE | Draft start, save and discard all audited as `ENTERPRISE_IDENTITY_DRAFT_SAVED` | 10 |
| [CL-143](#cl-143) | OUT_OF_DATE | OUT OF DATE | Database comments: watched-folder settings "no check constraint"; outbox comment names a messaging product **(fixed in 0143)** | 12 |
| [CL-144](#cl-144) | OUT_OF_DATE | OUT OF DATE | Frontend cases comments: `caseRules.ts` header, `caseActionRunner`/`CaseDrawer` "action button on the Cases row", `data.ts` "Mirrors PackageDetailPage", tile and action-column comments, orphaned `listPackages` doc **(fixed in 0143)** | 13a, 13b #6 |
| [CL-145](#cl-145) | OUT_OF_DATE | OUT OF DATE | Frontend admin comments and text: `CaseFileApp` legacy pages, `EntitySwitch` U002, misplaced doc comments, `ProblemDetail` keep-longer text, Reports card name, "tenant" wording, audit placeholder "Loan number", one-release marker, `UI/README.md` placeholder **(fixed in 0143)** | 13a, 13b #6 |
| [CL-146](#cl-146) | OUT_OF_DATE | OUT OF DATE | Detection docs and comments: `REDACTION_CATALOG.md` (pattern-only, dashes ignored), `SensitiveDataDetectionService` "run in parallel", `DetectSensitiveDataUseCase` javadoc, `PageRouter` javadoc numbers, `PdfBoxTextExtractionAdapter` "OCR deferred", `SensitiveCandidatePlausibilityPolicy` class comment and two test names, `DocumentRedactionService` step list, fail-closed comment and step numbering, `PdfBoxBurnFlatRedactionAdapter` "retained for compatibility" **(fixed in 0143)** | 01 rules, 01 AI reader, 01 orchestration, 01 OCR, 01 redaction, CODE-004 |
| [CL-147](#cl-147) | OUT_OF_DATE | OUT OF DATE | Detection rules out of date against owner decisions 1, 2 and 6: `aiAloneGoesToAPerson` (0.75), shape-only checks for opt-in kinds, fixed VISION_CONFIDENCE, GROUP_INCOMPLETE | 01 AI reader, 01 OCR |
| [CL-148](#cl-148) | OUT_OF_DATE | OUT OF DATE | Build, CI and project docs: root `README.md`, `docs/README.md`, `docs/continuity/CURRENT_STATE.md`, `docs/design/SECUREDOCS_UI_FRAMEWORK.md`, `docs/install/ci.md`, `docs/install/BUILD.md`, `CLAUDE.md` facts, `scripts/README.md`, `Setup-LexaVault.ps1` "Not wired yet", `test-tools/no-redacted-values/README.md`, `docs/operations/BUILD.md`, `check-product-names.sh` scope, build scripts printing platform-bom 1.1.0 **(fixed in 0143)** | 14 #14 |
| [CL-149](#cl-149) | OUT_OF_DATE | OUT OF DATE | Architecture docs list the empty modules **(fixed in 0143)** | 14 #1 |
| [CL-150](#cl-150) | OUT_OF_DATE | OUT OF DATE | Vision benchmark docs: "26 documents, 108 pages" (now 30/116), usage line omits `probe` and `--root`, `Truth.TEXT_PATH_TYPES` comment **(fixed in 0143)** | 15 #8 |
| [CL-151](#cl-151) | OUT_OF_DATE | OUT OF DATE | `.gitleaksignore` names a removed folder (still needed for the history scan) **(fixed in 0143)** | 14 #13 |
| [CL-152](#cl-152) | UNKNOWN | NOT CALLED | `EntityType` values ADDRESS, MEDICAL_RECORD, IP_ADDRESS, PHONE_NUMBER, EMAIL_ADDRESS | 01 rules |
| [CL-153](#cl-153) | UNKNOWN | NOT CALLED | Error codes no path gives: LV-RED-004, LV-AUT-009, LV-CFG-008 | 11 |
| [CL-154](#cl-154) | UNKNOWN | NOT CALLED (unsure) | `CreatePackageCommand.of(type, metadata, corr)`, `SubmitPackageCommand.of(packageId)`, `UploadDocumentCommand.of(..., content)` legacy factories | 04 C9 |
| [CL-155](#cl-155) | UNKNOWN | DOES NOTHING (unsure) | `PackageMetadata` "classification, tags" free map | 04 C12 |
| [CL-156](#cl-156) | UNKNOWN | OUT OF DATE | `tenant_oidc_group_grants` (read only by the one-off `IdentityMigration`) | 10, 12, 15 #9 |
| [CL-157](#cl-157) | UNKNOWN | NOT CALLED (screens) | Old review-task API: `ReviewController`, `FindingReviewController`, `ReviewWorkflowService`, `FindingReviewService`, seven commands, seven use cases, `ReviewTask*` domain/persistence, events, beans, frontend client methods, table `review_tasks`, LV-REV-005 | 05, 01 orchestration, 13b #1, 12 |
| [CL-158](#cl-158) | UNKNOWN | NOT CALLED (screens) | `packageId` filter of `GET /review-items` | 05 |
| [CL-159](#cl-159) | UNKNOWN | DOES NOTHING | `findings.person_reason` (stored, not used for behaviour) | 05 |
| [CL-160](#cl-160) | UNKNOWN | NOT CALLED (screens) | `GET /api/v1/intake/watched-folder/observations` | 02 D4, ChatGPT section 6 |
| [CL-161](#cl-161) | UNKNOWN | DUPLICATE | `POST /api/v1/intake/watched-folder/scan` = `POST /api/v1/platform-admin/watched-folder/scan` | 02 D5 |
| [CL-162](#cl-162) | UNKNOWN | NOT CALLED (screens) | `POST /packages/{id}/dashboard-hide` + `PackageDashboardVisibilityService` + `HidePackageFromDashboardUseCase` | 04 C5, 15 #4 |
| [CL-163](#cl-163) | UNKNOWN | OUT OF DATE | `/finalize` + `PackageFinalizationService` + `FinalizePackageUseCase` + `finalizePackage` client method (legacy approval, skips export and the 0107 check) | 03 S5, 03 #14, 15 #5, 13a, 13b #1 |
| [CL-164](#cl-164) | UNKNOWN | NOT CALLED (product) | `GET /operations/reports/export` (old CSV) and old `/operations/dashboard` (used only for sensitive search) | 11 |
| [CL-165](#cl-165) | UNKNOWN | IN USE (legacy data) | `TechnicalExceptionItem` "TECHNICAL_FAILURE" path and audit-based problem detail (for incidents before changelog 021) | 11 |
| [CL-166](#cl-166) | UNKNOWN | NOT CALLED | `Set-TestReviewPolicy.ps1` (targeted the running app by default; `-BaseUrl` required since 0136) | 15 #11, 15 #8 |
| [CL-167](#cl-167) | UNKNOWN | DUPLICATE | Root and `scripts/testing` copies of `Test-LexaVault-OidcSessionContinuity.ps1` and `Test-LexaVault-UiFramework.ps1` | 14 #10 |
| [CL-168](#cl-168) | UNKNOWN | DUPLICATE (in use) | Two generations of rules for SSN, DOB, card and score run side by side (`detectSsns` vs `detectSsnsByShape` etc.) | 01 rules |
| [CL-169](#cl-169) | UNKNOWN | DUPLICATE (in use) | Four business-label lists with different contents, two Luhn, two ITIN checks, three OCR digit maps, several SSN/DOB label patterns | 01 rules |
| [CL-170](#cl-170) | UNKNOWN | DUPLICATE (in use) | Box-overlap and clamping helpers in four classes; dark-pixel test in two | 01 OCR |
| [CL-171](#cl-171) | UNKNOWN | DUPLICATE (in use) | `PageRouter.MIN_NATIVE_CHARS = 32` vs setting `min-native-characters` | 01 OCR |
| [CL-172](#cl-172) | UNKNOWN | DUPLICATE (in use) | Hashing helpers `hasPdfMagic` / `sha256(Path)` copied in scanner classes; SHA-256-of-stream in three more | 02 D6 |
| [CL-173](#cl-173) | UNKNOWN | DUPLICATE (in use) | Stage list `('TEXT','FIND','REDACT')` in the lease adapter omits VISION, unlike the repository's list | 03 #18 |
| [CL-174](#cl-174) | UNKNOWN | DUPLICATE (in use) | Two stored-copy checksum checks | 06 |
| [CL-175](#cl-175) | UNKNOWN | DUPLICATE (in use) | Capability list, entity-row creation, "one customer" lookups, "product licensed" rule, inactive-entity refusal, telemetry event list, demo ids | 09 |
| [CL-176](#cl-176) | UNKNOWN | DUPLICATE (in use) | Audit sentences and sensitive-type names copied between Java and the screen; dashboard system columns; business-impact rule; model-server probing; MDC key lists | 11 |
| [CL-177](#cl-177) | UNKNOWN | DUPLICATE (in use) | Client copy of the sensitive-name rule | 08 #10 |
| [CL-178](#cl-178) | UNKNOWN | DUPLICATE (in use) | Frontend helpers: `humanize` x3, relative time x3, `everyText` x2, `durationText` x2 (different units), `isRecord` x2, month names x3, `STAGE_NAMES` two meanings, `ROLE_OPTIONS`/`ROLE_WORDS`, `BULK_WORDS` two meanings, capability tests spelled twice | 13a, 13b #7 |
| [CL-179](#cl-179) | UNKNOWN | DUPLICATE (in use) | Five copies of the `settings.xml` step in workflows; CI runs four backend builds and five `npm ci` | 14 #12, 14 #5 |
| [CL-180](#cl-180) | UNKNOWN | DUPLICATE (in use) | `getOperationalReports` accepts an old `{source,outcome}` shape no caller sends | 13b #7 |
| [CL-181](#cl-181) | UNKNOWN | DUPLICATE (by design) | Data dictionary checked twice in CI | 14 #6 |
| [CL-182](#cl-182) | UNKNOWN | OUT OF DATE | `unrecorded-files-keep-hours` accepts up to 8760 h | 09 |
| [CL-183](#cl-183) | SUPERSEDED | NOT CALLED | `TechnicalFailureCode.REDACTION_VALUE_LEFT_ON_CHECKED_PAGE` (LV-RED-002 for a value left on a finished page) is no longer thrown | 01 |
| [CL-184](#cl-184) | STORED_VALUE | DOES NOTHING | `tenant_lifecycle_policies.never_exported_hold_hours` (and its 72-168 check `ck_tenant_lifecycle_hold_hours`), `TenantLifecyclePolicy.neverExportedHoldHours` with `MIN_/DEFAULT_/MAX_NEVER_EXPORTED_HOLD_HOURS`, entity and adapter mapping, `PolicyHistory` "Stopped cases kept for" change line: no decision reads it since task 0141 | 07, 12 (task 0141) |
| [CL-185](#cl-185) | CONTRACT | DOES NOTHING | REST fields `neverExportedHoldHours` on `UpdateLifecyclePolicyRequest` (ignored) and `neverExportedHoldHours`, `minimumNeverExportedHoldHours`, `maximumNeverExportedHoldHours` on the lifecycle policy response; the matching UI types | 07, 13b #6 (task 0141) |
| [CL-186](#cl-186) | DOES_NOTHING | DOES NOTHING | `OperationalNotices.Sources.needsIt` (filled with `ExportJobService.needsItGroups`, read by nothing since the `export.cases-need-it` event was removed in 0141) | 11 (task 0141) |
| [CL-187](#cl-187) | DEAD | NOT CALLED | `ProcessingIncidentService.markInvestigationHoldReleased` (its only caller, RELEASE_HOLD, removed in 0141) | 11 (task 0141) |
| [CL-188](#cl-188) | STORED_VALUE | NOT CALLED | Audit actions no longer written since task 0141: `RETENTION_HOLD_RELEASED`, `UNDELIVERED_CASE_STOPPED` (older audit rows keep them; sentences and allow-list read them) | 11 (task 0141) |
| [CL-190](#cl-190) | STORED_VALUE | OUT OF DATE | The stored purpose value `DOCUMENT_STORE_DELIVERY` now means "main destination" (a document store or, since R27-C2, an entity's own folder) | 06 (R27-C2) |

## Entries

### CL-001

- Candidate: Empty Maven modules `securedoc-agent`, `securedoc-redaction` (`RedactionModule`), `securedoc-test-support`
- Label: DEAD (map kind: NOT CALLED). Sources: 03 #1, 14 #1, 01 redaction.
- **Status 2026-11-30:** Removed in 0143: the three modules and their module lines in `backend/pom.xml`; architecture docs updated (CL-149).
- Evidence: `backend/securedoc-agent/src/main/java/com/securedoc/platform/agent/AgentModule.java`, `backend/securedoc-redaction/src/main/java/com/securedoc/platform/redaction/RedactionModule.java`; `git grep -n "<artifactId>securedoc-\(agent\|redaction\|test-support\)</artifactId>" -- '*pom.xml'` -> own poms and the module list `backend/pom.xml:18` only. Architecture docs still list them. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -nE 'securedoc-(agent|redaction|test-support)' -- . ':!docs'` -> own poms and `backend/pom.xml` module list only; no script, workflow or test names them.

### CL-002

- Candidate: `AiModule` marker class
- Label: DEAD (map kind: NOT CALLED). Sources: 01 AI reader.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/AiModule.java`; `git grep -n AiModule -- backend tools` -> only the file. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n AiModule -- . ':!docs'` -> its own file only; not used as a scan base.

### CL-003

- Candidate: `DOM/workflow`: `WorkflowStateMachine`, `WorkflowTimeline`, `TimelineEntry`
- Label: DEAD (map kind: NOT CALLED). Sources: 03 #3, IR (checked).
- **Status 2026-11-30:** Removed in 0143 (the whole `domain/workflow` folder).
- Evidence: Whole-repo search `WorkflowStateMachine|WorkflowTimeline|TimelineEntry` outside that folder: no hit, no tests.
- Review 2026-11-29: kept DEAD. `git grep -nE 'WorkflowStateMachine|WorkflowTimeline|TimelineEntry' -- . ':!docs' ':!<domain/workflow>'` -> none (main, tests, frontend).

### CL-004

- Candidate: `ProcessingPolicyDefaults` (unused copy of the 0.80 threshold)
- Label: DEAD (map kind: NOT CALLED). Sources: 01 orchestration, 08 #2, IR (checked).
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `git grep -n "ProcessingPolicyDefaults\|AUTO_REDACT_THRESHOLD"` -> only its own file; real value `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/business/TenantRedactionPolicy.java:141`.
- Review 2026-11-29: kept DEAD. `git grep -n ProcessingPolicyDefaults -- . ':!docs'` -> its own file only.

### CL-005

- Candidate: `PackageVaultedEvent` (never created)
- Label: DOES_NOTHING (map kind: NOT CALLED). Sources: 03 #5, IR (checked).
- Evidence: Only `instanceof` checks in `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/event/OutboxDomainEventPublisher.java:1`; no constructor call in main.
- Review 2026-11-29: never created, but main code still names it: `instanceof` branches in `OutboxDomainEventPublisher.java:84` and `OutboxDomainEventPublisher.java:107`. Removing it means editing the publisher (goes with CL-032).

### CL-006

- Candidate: `FailDocumentProcessingUseCase` / `DocumentProcessingService.execute(FailDocumentProcessingCommand)` / `FailDocumentProcessingCommand`
- Label: DOES_NOTHING (map kind: NOT CALLED). Sources: 03 #6, IR (checked).
- Evidence: Bean definition only (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java:667`), never injected; `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/DocumentProcessingService.java:134-220`. Duplicate of `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/TriggerPackageProcessingService.java:271`. The bean definition goes with it.
- Review 2026-11-29: a bean is registered for it (`ApplicationServiceConfig.java:667`, framework registration) and `DocumentProcessingService` implements it; nothing injects it. Removing it is a change to the bean config and a live class.

### CL-007

- Candidate: `ExportDestinationStateRepository.recordTransientFailure` / `resetFailures` and ADD_FAILURE_SQL / PAUSE_SQL
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 03 #7, 06, IR (checked).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pipeline/JdbcExportDestinationStateRepository.java:73-91`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pipeline/JdbcExportDestinationStateRepository.java:137-161`; search -> port, adapter and a test fake only.
- Review 2026-11-29: `git grep -nE 'recordTransientFailure|resetFailures\(' -- backend` -> port, adapter, fake `InMemoryDestinationStates.java:55` and a caller in `JdbcPipelineJobRepositoryPostgresTest.java:160`.

### CL-008

- Candidate: `PipelineJobRepository.countOpenByDestination` (replaced by `countOpenByDestinationAndStatus`)
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 03 #8, IR (checked).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pipeline/JdbcPipelineJobRepository.java:698-707`; `git grep -n "countOpenByDestination("` -> interface and implementation only.
- Review 2026-11-29: `git grep -n 'countOpenByDestination('` -> port, adapter, fake and test callers `JdbcExportFollowupsPostgresTest.java:215-218`.

### CL-009

- Candidate: `ExportJobService.hasOpenJobs`, `StagedProcessingService.hasOpenJobs`, repo `hasOpenStageJobs` / `hasOpenExportJobs` (inline switch-back leftover)
- Label: DEAD (map kind: NOT CALLED). Sources: 03 #9, 06.
- **Status 2026-11-30:** Removed in 0143: both `hasOpenJobs()` and `hasOpenExportJobs` (port default and JDBC). `hasOpenStageJobs` stays: since the map was made `VisionMigrationPostgresTest.java:47` calls it (TEST_ONLY now).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java`; search `hasOpenJobs()` -> definitions only. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n 'hasOpenJobs()'` -> the two definitions only; `hasOpenStageJobs`/`hasOpenExportJobs` are called only from them; no test calls any of the four.

### CL-010

- Candidate: `PipelineJobStatus.PAUSED` (never set; still in OPEN_JOB and queue counts)
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 03 #11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:940-941`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pipeline/JdbcQueueWork.java:82`. Stored enum value: check no row holds it before removing.
- Review 2026-11-29: allowed by the check constraint `043-pipeline-jobs.xml:77`; read by `StagedProcessingService.java:979` and `JdbcQueueWork.java:82`. Needs a migration and a check that no row holds it.

### CL-011

- Candidate: `ProcessingCapacity.staged` and `!staged` branches; `Queue.staged` / `Capacity.staged` response fields (always true since 0121)
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 03 #12.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/ProcessingCapacity.java:94`; frontend still renders "not in steps" (`frontend/securedoc-ui/e2e-a11y/states0089.ts:284`). Response fields are an API contract.
- Review 2026-11-29: `Queue.staged` / `Capacity.staged` are REST response fields (the screen reads them); `ProcessingCapacity.java:94` hard-sets true. Dropping the branches is a code change; the fields need an API decision.

### CL-012

- Candidate: `StageJobWorkers.running/stopped`, `ExportJobWorkers.running/stopped` (written, never read)
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 03 #13, 06.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/StageJobWorkers.java:41-43`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/StageJobWorkers.java:80`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/ExportJobWorkers.java:37-38`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/ExportJobWorkers.java:76`.
- Review 2026-11-29: written in main code, never read. Removing is a code change in the worker classes.

### CL-013

- Candidate: `PackageFinalizationService.eventPublisher` (injected, never used)
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 03 #14.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/PackageFinalizationService.java:38`; no `publish` call.
- Review 2026-11-29: a constructor parameter injected by the bean config; removing it changes the wiring.

### CL-014

- Candidate: `TriggerPackageProcessingCommand.recovery` beyond the lease budget; javadoc "authorizes cleanup/replay" out of date
- Label: OUT_OF_DATE (map kind: DOES NOTHING). Sources: 03 #16.
- **Status 2026-11-30:** Fixed in 0143: the javadoc now says the flag only lets the dispatch lease take over an expired lease.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/DatabasePackageProcessingDispatchLease.java:63-65`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/command/TriggerPackageProcessingCommand.java:10-14`; search `recovery()` in `StagedProcessingService`: none.
- Review 2026-11-29: the field is live: `command.recovery()` is read at `DatabasePackageProcessingDispatchLease.java:65`, `DatabasePackageProcessingDispatchLease.java:76`, `DatabasePackageProcessingDispatchLease.java:82` and in `InProcessPackageProcessingDispatcher.java:136`. Only the javadoc "authorizes cleanup/replay" (`TriggerPackageProcessingCommand.java:13-15`) is out of date. Not a removal candidate; fix the comment.

### CL-015

- Candidate: Settings `export-jobs.retry-delay-ms`, `pause-after-failures` and `ExportJobSettings.retryDelay/pauseAfterFailures`
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 03 #10, 06, 09.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobSettings.java:23-30`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java:924-940`; own comment says unused. A setting is a config contract: remove from docs and defaults together.
- Review 2026-11-29: config keys in `application.yml:281-283` (env `SECUREDOC_EXPORT_JOBS_RETRY_DELAY_MS` etc.) that do nothing; an install may set them. Retire with docs and defaults.

### CL-016

- Candidate: `securedoc.processing.enabled` setting
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 09.
- Evidence: `backend/securedoc-api/src/main/resources/application.yml:255`; no reader (map 09 search).
- Review 2026-11-29: config key in `application.yml:247` with no reader (`git grep -nE 'processing\.enabled|PROCESSING_ENABLED' -- . ':!docs'` -> none); an install may set it. Retire with docs.

### CL-017

- Candidate: `LocalWatchedFolderSourceAdapter.stringList`
- Label: DEAD (map kind: NOT CALLED). Sources: 02 D1, IR (checked).
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/LocalWatchedFolderSourceAdapter.java`; `git grep -n "stringList("` -> declaration only. **Removed in 0143.**

### CL-018

- Candidate: `ExternalIntake.create(...)` (tests only)
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 02 D2.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/intake/ExternalIntake.java:69-76`; `git grep -n "ExternalIntake.create("` -> tests only.
- Review 2026-11-29: `git grep -n 'ExternalIntake.create('` -> `ExternalIntakeMaintenanceServiceTest.java:29`, `ExternalIntakeMaintenanceServiceTest.java:69`, `ExternalIntakeTest.java:59`, `ExternalIntakeTest.java:66`; no main caller.

### CL-019

- Candidate: `DetectSensitiveDataResult.requiresRedaction` / `overallDecision` / `findingsByType` in the live flow; `PolicyDecision` computed but unused
- Label: CONFIG_DEPENDENT (map kind: NOT CALLED). Sources: 01 orchestration.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:744` drops the return; only reader is the legacy worker (`backend/securedoc-worker/src/main/java/com/securedoc/platform/worker/processing/ProcessingWorkCoordinator.java:123-130`). Goes with the legacy worker.
- Review 2026-11-29: read in main code by the legacy worker (`ProcessingWorkCoordinator.java:129`), which runs with a supported setting (CL-094). Goes with CL-094.

### CL-020

- Candidate: `FindingReviewCommand`
- Label: DEAD (map kind: NOT CALLED). Sources: 01 orchestration, 05.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `git grep -n "\bFindingReviewCommand\b"` -> only its own file. Duplicate of Confirm/Dismiss commands.
- Review 2026-11-29: kept DEAD. `git grep -n '\bFindingReviewCommand\b' -- . ':!docs'` -> its own file only.

### CL-021

- Candidate: `Finding.updateLocation`, `Finding.isActionable`, `EvidenceRecord.hasReason`
- Label: DEAD (map kind: NOT CALLED). Sources: 01 orchestration.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/finding/Finding.java`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/finding/Finding.java`; `git grep -n "\.updateLocation(\|\.isActionable(\|\.hasReason("` -> no hits outside the domain files. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -nE 'updateLocation\(|isActionable\(|hasReason\(' -- . ':!docs'` -> the three definitions only (no tests).

### CL-022

- Candidate: `FindingPlacement.How.GENEROUS_COVER` (never produced)
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 01 orchestration.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/finding/FindingPlacement.java:52`; `git grep -n GENEROUS_COVER` -> enum and a column comment only. Stored enum: check data first.
- Review 2026-11-29: a value of the stored column `findings.placement` (column remark `090-schema-comments.xml:157`). Needs a data check and a migration note.

### CL-023

- Candidate: `OllamaSensitiveContentAnalysisAdapter.formatRate`
- Label: DEAD (map kind: NOT CALLED). Sources: 01 AI reader.
- **Status 2026-11-30:** Removed in 0143. **0139:** the whole class is gone (its logic is in `OpenAiCompatibleSensitiveContentAnalysisAdapter`).
- Evidence (before 0139 and 0143): the method was defined in `OllamaSensitiveContentAnalysisAdapter.java` (lines 605-609); `git grep -n formatRate -- backend` -> definition only. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n formatRate -- . ':!docs'` -> definition only.
- **0139:** done. `OllamaSensitiveContentAnalysisAdapter` was removed and the one connector has no `formatRate` (`git grep -n formatRate -- backend` -> nothing).

### CL-024

- Candidate: Email and phone detection (kinds not in the catalog; output dropped)
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 01 rules.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/business/TenantRedactionPolicy.java:125-127`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/business/RedactionCatalog.java:48-67`; `git grep -n '"PHONE_NUMBER"\|"EMAIL_ADDRESS"' -- 'backend/*/src/main/*'` -> `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:368-369`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:360` only. Side effect: blocks a CVV hit inside a phone number (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LockedItemDetector.java@1f51b926:123-125`), so not purely dead; class comment `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:23-24` out of date.
- Review 2026-11-29: runs in main code (rules write PHONE_NUMBER/EMAIL_ADDRESS hits) but the output is dropped; one side effect (CVV inside a phone number). Removing is a code change.

### CL-025

- Candidate: `RedactionCatalog.DetectionMethod.PATTERN` (kept on purpose per its comment)
- Label: CONTRACT (map kind: NOT CALLED). Sources: 01 rules.
- Evidence (task 0317): the catalog is read from `backend/securedoc-domain/src/main/resources/detection/kinds/kinds.properties`; `NATIONAL_ID_NUMBER` has `detection=pattern` there (task 0291), so PATTERN is in use again.
- Review 2026-11-29: PATTERN is a possible value of the REST field `detectionMethod` (`BusinessAdminConfigurationResponse.java:86`); screen test fixtures send it (`states0089.ts:48`). The catalog comment keeps it on purpose. Not free to remove.

### CL-026

- Candidate: `TenantRedactionPolicy.lockedItemsOn` / `locked_items_on` (API always sends true; screen branches for false never show; DTO comment out of date)
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 01 rules, 08 #4.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/business/TenantRedactionPolicy.java:21-22`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/BusinessAdminController.java:206-207`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/dto/BusinessAdminConfigurationResponse.java:71`. Column and DTO field are contracts.
- Review 2026-11-29: column `locked_items_on` is stored and the DTO field is in the REST response (`BusinessAdminConfigurationResponse.java:71`). Needs a migration and an API change.

### CL-027

- Candidate: OCR guard patterns `FULL_SSN`, `DOB`, `FULL_PAN`
- Label: DEAD (map kind: DOES NOTHING). Sources: 01 OCR.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/OcrSensitiveFieldSafetyPolicy.java`; only the declarations. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. Private constants; `grep -n 'FULL_SSN\|FULL_PAN\|\bDOB\b' OcrSensitiveFieldSafetyPolicy.java` -> declarations `OcrSensitiveFieldSafetyPolicy.java` only; private, so no outside reader or reflection. **Removed in 0143.**

### CL-028

- Candidate: `WordRow` block/paragraph/line/word fields (only in `toString`). **Task 0168: block, paragraph and line are now read (the row rebuild groups by Tesseract's own lines); only `word` is left.**
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 01 OCR.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/TesseractOcrAdapter.java:443-467`.
- Review 2026-11-29: set and printed by `toString` only. Removing is a code change.

### CL-029

- Candidate: Two `OcrProcessingException` constructors `(code, retryable, msg)` and `(code, retryable, msg, cause)`
- Label: DEAD (map kind: NOT CALLED (main)). Sources: 01 OCR.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/OcrProcessingException.java`; `git grep -n "new OcrProcessingException(" -- 'backend/*/src/main/*'` -> other forms only. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n 'new OcrProcessingException('` (main and tests) -> four calls, all the lvCode or page forms (`HybridPdfTextExtractionAdapter.java:213`, `HybridPdfTextExtractionAdapter.java:231`, `HybridPdfTextExtractionAdapter.java:236`, `TesseractOcrAdapter.java:309`); no subclass calls `super`.

### CL-030

- Candidate: `VerificationResult.hasExtractableText` / `failureReason` (set, never read)
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 01 redaction.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/RedactionVerificationPort.java:140-158`; `git grep -n "hasExtractableText()\|failureReason()" -- 'backend/*/src/main/*'` -> an unrelated field only.
- Review 2026-11-29: set in main code, never read. Removing is a code change.

### CL-031

- Candidate: `RedactionOptions.SEARCHABLE`
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 01 redaction.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/PdfRedactionPort.java:57`; search -> declaration only.
- Review 2026-11-29: `git grep -n SEARCHABLE -- backend` -> declaration plus tests `SearchableRedactedPagesTest.java:115`, `SecondCheckSamplesTest.java:111`, `SearchableRedactionTimingTest.java:66`.

### CL-032

- Candidate: Outbox: `OutboxDomainEventPublisher`, `outbox_events`, entity and repo, its two indexes, and the seven detection/redaction events written to it
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 03 #4, 12, 15 #3, 01 redaction, 01 DETECTION-MAP.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/event/OutboxDomainEventPublisher.java:35-38` ("events stay in outbox for future relay"), `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/event/OutboxDomainEventPublisher.java:54-68`; indexes `backend/securedoc-infrastructure/src/main/resources/db/changelog/001-initial-schema.xml:297-302`; no reader anywhere. 19 publish calls must be removed or replaced (audit already covers them). Register: LV-103.
- Review 2026-11-29: written by 19 publish calls, never read. Removing is a code change; the table and its two indexes also need a migration (STORED_VALUE part).

### CL-033

- Candidate: `markInvestigationHold` beyond the 0115 leftovers: `ProcessingIncidentStatus.ESCALATED` and event ESCALATED (no writer)
- Label: STORED_VALUE (map kind: NOT CALLED). Sources: 11.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/processing/ProcessingIncidentStatus.java:11`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/processing/ProcessingIncidentEventType.java:17`.
- Review 2026-11-29: values of the stored columns `processing_incidents.status` and `processing_incident_events.event_type` (remarks `090-schema-comments.xml:766`, `090-schema-comments.xml:796`). Needs a data check.

### CL-034

- Candidate: 23 audit actions never written (PACKAGE_VAULTED, FINDING_DETECTED/REDACTED/OVERRIDDEN, REVIEW_REJECTED/ESCALATED, VAULT_ENTRY_SEALED, ACCESS_REVOKED, TENANT_*, CAPABILITY_CHANGED, POLICY_*, LICENSE_* ...)
- Label: STORED_VALUE (map kind: NOT CALLED). Sources: 11, 07 (RETENTION_HOLD_EXTENDED).
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/audit/AuditAction.java:1`; per value `git grep "AuditAction\.<NAME>" -- 'backend/*/src/main/*.java'` excluding the lists. Some are still counted (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:385`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:391`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/audit/JdbcCaseReviewers.java:20`) and old rows may hold them: keep readable, stop counting.
- Review 2026-11-29: audit actions are stored strings and read even if never written: `ComplianceReportService.java:385` (FINDING_OVERRIDDEN), `ComplianceReportService.java:391` (REVIEW_REJECTED), the reporting trigger `025-reporting-package-facts.xml:86` and `025-reporting-package-facts.xml:282`, the AuditController allow-list `AuditController.java:61` and `AuditController.java:68` (a REST filter, so also CONTRACT), `AuditSentences.java:32`, and the screen `auditRules.ts:153`. Old rows may hold them. Keep readable; a migration and API note are needed before any value goes.

### CL-035

- Candidate: `AuditOutcome.PARTIAL`
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 11.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/audit/AuditOutcome.java:18`; `git grep "AuditOutcome.PARTIAL"` -> 0.
- Review 2026-11-29: a value of the stored column `audit_records.outcome` (remark `090-schema-comments.xml:47`). Needs a data check.

### CL-036

- Candidate: `AuditService.recordFailureIndependently`
- Label: DEAD (map kind: NOT CALLED). Sources: 11, IR (checked).
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/AuditService.java`; definition only. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n recordFailureIndependently` -> definition only.

### CL-037

- Candidate: `SpringDataAuditRecordRepository.findByTenantIdOrderByOccurredAtDesc`
- Label: DEAD (map kind: NOT CALLED). Sources: 11.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataAuditRecordRepository.java`. Spring Data derives the query from the name; no caller. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n findByTenantIdOrderByOccurredAtDesc` -> declaration only. Spring Data reads the name to build the query, but nothing looks the method up, so removal cannot break a caller.

### CL-038

- Candidate: `PersonFacingStateException` and its handler
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 11, IR (checked).
- Evidence: `git grep "PersonFacingStateException("` -> its own constructor only; handler `backend/securedoc-api/src/main/java/com/securedoc/platform/api/exception/GlobalExceptionHandler.java:300-307` reached only by tests.
- Review 2026-11-29: never thrown in main; its `@ExceptionHandler` (`GlobalExceptionHandler.java:300-307`, a framework registration) is reached by `GlobalExceptionHandlerSafeMessagesTest.java:84` only.

### CL-039

- Candidate: `NotificationsProperties.checkIntervalMs` (getter unread)
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 11.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/NotificationsProperties.java:23`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/NotificationsProperties.java:57-63`.
- Review 2026-11-29: the bound field and getter are unread, but the key `securedoc.notifications.check-interval-ms` is live through `@Scheduled` placeholders (`DeliveryApprovals.java:150`, `OperationalNotices.java:118`). Remove only the field; the key stays.

### CL-040

- Candidate: `Checksum.md5`
- Label: DEAD (map kind: NOT CALLED). Sources: 07.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/vo/Checksum.java`; search: none. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n 'md5('` -> the definition; the other hits are SQL `md5()` in tests and a script, not this method.

### CL-041

- Candidate: `Artifact.markFailed`
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 07.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/artifact/Artifact.java:81-87`; `git grep -n "\.markFailed()" -- backend/*/src/main` -> none.
- Review 2026-11-29: `git grep -n 'markFailed('` -> `ReviewFoundTextReaderTest.java:157` calls `Artifact.markFailed`; other hits are a different class.

### CL-042

- Candidate: Artifact types OCR_TEXT, THUMBNAIL, EXTRACTED_DATA, ANNOTATED (never created)
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 07.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/artifact/ArtifactType.java:27-42`; `git grep -n "ArtifactType\.<name>"` in main: none. Stored enum: check data.
- Review 2026-11-29: values of the stored column `artifacts.artifact_type` (remark `090-schema-comments.xml:26`), still mapped in `EraseRecord.java:49-50`. Needs a data check and an erase-map change.

### CL-043

- Candidate: `ProcessingStorageConfigurationRepository.providerHasArtifactReferences`
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 07, IR (checked).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/JdbcProcessingStorageConfigurationRepository.java:183-190`; port and implementation only. Register LV-125 may want to call it instead.
- Review 2026-11-29: `git grep -n providerHasArtifactReferences` -> port, adapter, a fake and a caller `ProcessingStorageConfigurationServiceTest.java:122`. Register LV-125 may want to call it.

### CL-044

- Candidate: `PackageStatus.VAULTED` / `DocumentPackage.vault()` (never set; still tested in several places)
- Label: STORED_VALUE (map kind: NOT CALLED). Sources: 04 C2, 07.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:332-338`; `git grep -n -F ".vault()" -- 'backend/*/src/main/java/*'` -> none. Checks at `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:492`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/vault/service/VaultService.java:82`. Stored status value: check data.
- Review 2026-11-29: `document_packages.status` is a stored string; VAULTED is read in main (its check in `PackageLifecycleService.stopUndeliveredAtKeepLimit` was removed in 0141; `app/port/out/PackageLifecycleRepository.java:18` (`PURGE_STATUSES`, task 0137), `VaultService.java:82`) and named in the reporting remark `090-schema-comments.xml:892`. Needs a data check.

### CL-045

- Candidate: `PackageLifecycle.nextExportCycle()` (no-arg) and `recordSuccessfulExport(int, Instant, policy)` (3-arg)
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 04 C6.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:55-57`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:74-76`; main calls only the batch-aware forms. Tests may use them (then TEST_ONLY); batch-aware forms change with owner Q3.
- Review 2026-11-29: both forms are called by tests only: `BatchExportCycleLimitTest.java:29-30`, `RetentionTimersTest.java:33`, `HeldBatchJoinerTest.java:153`, `WatchedFolderBatchTest.java:207`.

### CL-046

- Candidate: `PackageRepository.countByTenantId`
- Label: DEAD (map kind: NOT CALLED). Sources: 04 C7, 12.
- **Status 2026-11-30:** Removed in 0143: port, JPA adapter, Spring Data method, and the override in 22 test fakes.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataDocumentPackageRepository.java:66`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java`; no caller outside the adapter. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n '\.countByTenantId('` -> the adapter's own call to Spring Data only; test hits are fakes overriding the port, not callers.

### CL-047

- Candidate: `DocumentType` WORD/SPREADSHEET/TEXT/EMAIL/IMAGE/OTHER (upload accepts PDF only)
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 04 C11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/UploadDocumentService.java:50`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/UploadDocumentService.java:250-272`. Stored enum: check data.
- Review 2026-11-29: values of the stored column `documents.document_type` (remark `090-schema-comments.xml:122`). Needs a data check.

### CL-048

- Candidate: Domain policy model: `Policy`, `PolicyVersion`, `PolicyRule`, `PolicyDecisionRecord`, `PolicyEvaluator`, ids `PolicyId`, `PolicyVersionId`; `PolicyDecision.FLAG/INDETERMINATE`
- Label: DEAD (map kind: NOT CALLED). Sources: 08 #1, 10.
- **Status 2026-11-30:** Removed in 0143: the six domain policy classes, `PolicyId`, `PolicyVersionId`, and `PolicyDecision.FLAG`/`INDETERMINATE` (`REDACT`, `REVIEW`, `ALLOW` stay; the detection result uses them).
- Evidence: `git grep -nE 'PolicyEvaluator|PolicyVersionId|PolicyDecisionRecord|PolicyRule\b|PolicyVersion\b'` outside `domain/policy` -> only the id classes. Wildcard imports not searched exhaustively.
- Review 2026-11-29: kept DEAD. `git grep -nE 'PolicyEvaluator|PolicyVersionId|PolicyDecisionRecord|PolicyRule\b|PolicyVersion\b|\bPolicyId\b|domain\.policy\.(Policy;|\*)' -- . ':!docs'` outside `domain/policy` and the two id files -> none; no test imports `domain.policy`. FLAG/INDETERMINATE: no column holds a PolicyDecision.

### CL-049

- Candidate: Tenant lifecycle and capability editing: `Tenant.create/activate/suspend/deactivate/updateCapabilityProfile`, `TenantCapabilityProfile.empty/defaultProfile/withCapability/...`, `TenantRepository.findBySlug`
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 09, 12.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/tenant/Tenant.java:33-88`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/tenant/TenantCapabilityProfile.java:25-77`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaTenantRepositoryAdapter.java:34-38`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataTenantRepository.java:11`; entity status goes through `EntitySlotStore.mirror`.
- Review 2026-11-29: `Tenant.create` / `activate` are called by tests (`OidcTenantDiscoveryControllerTest.java:44-47` and others), `TenantCapabilityProfile.defaultProfile` by `NoRedactedValueSavedTest.java:234`, `findBySlug` by fakes and tests. `deactivate`, `updateCapabilityProfile`, `withCapability` have no caller at all.

### CL-050

- Candidate: Tenant capabilities other than DOCUMENT_UPLOAD (stored, never checked; four never used), `CapabilityStatus.TRIAL/PENDING_CONFIGURATION`
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 09, 10.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/tenant/Capability.java:13-41`; count of `Capability.<NAME>` in main = 0 except DOCUMENT_UPLOAD (3 calls). Stored rows: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/identity/EntitySlotStore.java:40-42`.
- Review 2026-11-29: capability names and statuses are stored in `tenant_capabilities` rows (`EntitySlotStore.java:40-42`; remark `090-schema-comments.xml:913`). Needs a migration.

### CL-051

- Candidate: `LicenseValidationStatus.NOT_ENFORCED, UNSUPPORTED_SCHEMA, MALFORMED` and codes `LICENSE_UNSUPPORTED_SCHEMA`, `LICENSE_MALFORMED`
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 09.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/licensing/LicenseValidationStatus.java:5`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/licensing/LicenseValidationStatus.java:12-13`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/error/LvErrorCodes.java:384-385`; `backend/securedoc-api/src/main/java/com/securedoc/platform/api/licensing/PlatformLicence.java:151-196` produces the others only.
- Review 2026-11-29: named in main code (`LvErrorCodes.java:318`, `LvErrorCodes.java:320`, `LvErrorCodes.java:384`) but never produced. Removing is a code change.

### CL-052

- Candidate: `SecurityProperties.Oidc.browserClientId` (getter unused)
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 10.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/SecurityProperties.java:1` (map 10 search). Config key: remove from docs too.
- Review 2026-11-29: config key `securedoc.security.oidc.browser-client-id`, set by the script a person runs: `Start-LexaVault-OIDC.ps1:343`. Getter unused, key live.

### CL-053

- Candidate: `AuthenticatedPrincipal.toTenantContext` and record `TenantContext`
- Label: DEAD (map kind: NOT CALLED). Sources: 10, IR (checked).
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/context/AuthenticatedPrincipal.java`; search -> definitions only. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -nE 'toTenantContext|\bTenantContext\b'` -> the two definitions only (no tests).

### CL-054

- Candidate: `RequireRole` + `RoleAuthorizationInterceptor` (a `@Component`, not registered)
- Label: DOES_NOTHING (map kind: NOT CALLED). Sources: 10, IR (checked), ChatGPT section 6.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/WebMvcConfig.java:29-37` registers other interceptors; `git grep -n "RequireRole\|RoleAuthorizationInterceptor"` -> the two files and docs. Spring creates the bean but no MVC registration uses it.
- Review 2026-11-29: `RoleAuthorizationInterceptor` is a `@Component` (Spring creates it: framework registration) but no MVC registration adds it; `RequireRole` is on no controller. Removing is a code change.

### CL-055

- Candidate: Retired tables `tenant_license_records`, `tenant_license_assignments`, `enterprise_identity_connection_history`
- Label: STORED_VALUE (map kind: NOT CALLED). Sources: 10, 12, 15 #9.
- Evidence: Comments in changelog 090 say retired; no reader or writer. Drop with a migration.
- Review 2026-11-29: tables in the database; removal is a drop migration, not a deletion.

### CL-056

- Candidate: Legacy vault: `app/vault/**`, `dom/vault/**`, `VaultService`, `ArtifactAccessService`, `VaultEntryController`, `ArtifactAccessRequestController`, vault/access persistence and tables, download chain (`DownloadArtifactUseCase` etc.), `RetentionPolicy.indefinite()`, frontend types `AccessRequestResult`/`VaultEntryResult`, `downloadRedactedArtifact`
- Label: CONFIG_DEPENDENT (map kind: NOT CALLED). Sources: 07, 10, 12, 15 #2, 13b #1-#2.
- Evidence: LOCAL-only; `git grep -nw DownloadArtifactUseCase` -> interface and `backend/securedoc-application/src/main/java/com/securedoc/platform/application/vault/service/VaultService.java:43`; request endpoints have no rule (register LV-143). Endpoints exist only in LOCAL mode, so this is close to CONFIG_DEPENDENT; owner 0117 removed the screens. Tables need a migration.
- Review 2026-11-29: `VaultEntryController.java:27` and `ArtifactAccessRequestController.java:35` are `@ConditionalOnProperty(securedoc.security.mode=LOCAL)`: live in LOCAL mode. Tables need a migration (STORED_VALUE part).

### CL-057

- Candidate: Unused repository methods: `AccessRequestRepository.findByVaultEntryIdAndTenantId/findByStatusAndTenantId`, `ReviewTaskRepository.findByStatusAndTenantId`, `VaultEntryRepository.findBy{Artifact,Package,Document}IdAndTenantId`, `SpringDataDeliverySubmissionDocumentRepository.deleteBySubmissionId`, `SpringDataTenantCapabilityRepository.deleteByTenantId`, `TenantMapper.toEntity/toCapabilityEntities`
- Label: DEAD (map kind: NOT CALLED). Sources: 12, 06.
- **Status 2026-11-30:** Removed in 0143: every method listed, with its adapter and Spring Data declaration.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaAccessRequestRepositoryAdapter.java:54-63`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaReviewTaskRepositoryAdapter.java:58`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaVaultEntryRepositoryAdapter.java:46`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/mapper/TenantMapper.java`; search `git grep -n "\b<name>\b" -- backend frontend` -> interface, adapter and fakes only. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. Per name `git grep -nE '<name>' -- backend frontend` -> interface, adapter and Spring Data declaration only (e.g. `deleteBySubmissionId` -> `SpringDataDeliverySubmissionDocumentRepository.java` only); no test caller. **Removed in 0143.**

### CL-058

- Candidate: Indexes no query uses: `idx_outbox_events_*`, `idx_integration_connections_tenant_health`, `idx_polling_runs_tenant_status`, `idx_review_tasks_status`, vault/access-request indexes, document-intelligence lookup index; likely also `idx_findings_entity_type`, `idx_watched_folder_leases_expiry`
- Label: STORED_VALUE (map kind: NOT CALLED). Sources: 12.
- Evidence: Changelogs 001, 005, 006, 014, 016, 023, 002, 024 (map 12 gives the lines). The last two are unsure (UNKNOWN).
- Review 2026-11-29: indexes in the database; removal is a drop migration.

### CL-059

- Candidate: Write-only tables `delivery_attempts`, `derived_delivery_attempts`; column `document_packages.dashboard_hidden_by`
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 06, 12.
- Evidence: No read in main. Keep if wanted as audit evidence (owner call).
- Review 2026-11-29: written by main code, never read; dropping the tables and column also needs a migration (STORED_VALUE part).

### CL-060

- Candidate: `IntegrationHealthStatus.UNAVAILABLE`, `IntegrationAcknowledgementMode.HTTP_SUCCESS`
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 06.
- Evidence: Never set or required (map 06 searches). Stored enums: check data.
- Review 2026-11-29: values of stored columns; HTTP_SUCCESS is also offered on the screen (`integrationRules.ts:260`) and accepted by the REST request (CONTRACT too).

### CL-061

- Candidate: `enabled` in PUT `/integrations/{id}` (kept from the stored flag)
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 06.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/integration/IntegrationConnectionController.java:180`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/integration/IntegrationConnection.java:315-326`. API field: document or drop.
- Review 2026-11-29: a REST request field of PUT `/integrations/{id}` (`IntegrationConnectionController.java:180`).

### CL-062

- Candidate: Connection `retryMaxAttempts` for deliveries (always one try in job mode); inline retry loops `deliverBatch` / `withRetry`
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 06.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/DestinationDeliveryConfig.java:56-57`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/DerivedDestinationDeliveryAdapter.java:44`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/ProfileDestinationDeliveryAdapter.java:126-143`. Polling may still read it (unsure).
- Review 2026-11-29: `retryMaxAttempts` is a REST request field and a stored column (`IntegrationConnectionController.java:176`); the inline retry loops are DOES_NOTHING code.

### CL-063

- Candidate: `DerivedDestinationDeliveryPort.DeliveryReceipt.location` (set, never read)
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 06.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/DerivedDestinationDeliveryAdapter.java:90`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedDeliveryService.java:108`.
- Review 2026-11-29: set in main code, never read. Removing is a code change.

### CL-064

- Candidate: `DerivedDeliveryService.listAttention`
- Label: DEAD (map kind: NOT CALLED). Sources: 06.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedDeliveryService.java`; search `\.listAttention(` -> only the query's method (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/routing/DerivedDeliveryController.java:28`). **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -n listAttention` -> the controller calls `DerivedDeliveryAttentionQuery.listAttention` (`DerivedDeliveryController.java:28`), not this one; `DerivedDeliveryService.listAttention` has no caller in main or tests.

### CL-065

- Candidate: `ReviewTask.reject/escalate/addComment/cancel/isComplete` (not called even by the old API)
- Label: DEAD (map kind: NOT CALLED). Sources: 05.
- **Status 2026-11-30:** Removed in 0143 (the `ReviewStatus`/`ReviewAction` values stay: stored values, not in scope).
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/review/ReviewTask.java`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/review/ReviewTask.java`; `git grep -n -e "\.escalate(" -e "\.addComment(" ...` -> none. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -nE '\.reject\(|\.escalate\(|\.addComment\(|\.cancel\(|\.isComplete\(\)' -- backend` -> only calls on other classes (packages, futures).

### CL-066

- Candidate: Confirm/dismiss `reason` and task `comment` (sanitised, never stored)
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 05.
- Evidence: Frontend sends fixed strings (`frontend/securedoc-ui/src/api/client.ts:922`, `frontend/securedoc-ui/src/api/client.ts:938`). Either store them or stop sending them.
- Review 2026-11-29: REST request fields of the confirm/dismiss endpoints; the screen sends them (`client.ts:922`, `client.ts:938`).

### CL-067

- Candidate: `ReviewPageRenderPort.render(InputStream,int,List)` default that ignores masks
- Label: DEAD (map kind: NOT CALLED (main)). Sources: 05.
- **Status 2026-11-30:** Fixed in 0143: the default body is gone; the 3-argument `render` is abstract, so an adapter that drops masks no longer compiles.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/ReviewPageRenderPort.java:18-19`; the only adapter overrides it (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/review/PdfBoxReviewPageRenderAdapter.java:40`). A trap for a future adapter: masks silently dropped.
- Review 2026-11-29: kept DEAD. The 3-arg method is called, but the default body never runs: the adapter and the only test fake (`ReviewPagePreviewServiceTest.java:111`) both override it.

### CL-068

- Candidate: Value-object methods `FileName.extension/baseName`, `MimeType.png/jpeg/type/subtype` (`MimeType.plainText` tests only)
- Label: DEAD (map kind: NOT CALLED). Sources: 15 #6.
- **Status 2026-11-30:** Removed in 0143 (`MimeType.plainText` stays: tests use it).
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/vo/FileName.java`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/vo/FileName.java`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/vo/MimeType.java:29-30`. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -nE '\.extension\(\)|\.baseName\(\)|MimeType\.(png|jpeg)\(|\.subtype\(\)' -- backend tools` -> none.

### CL-069

- Candidate: Benchmark dead bits: `PageSpec.isRaster`, `VisionClient.promptTemplate()`, `VisionClient(Ollama)` constructor, empty dummy `Text` (`promptSha256`/`prompt(...)` test-only)
- Label: DEAD (map kind: NOT CALLED). Sources: 15 #7.
- **Status 2026-11-30:** Removed in 0143.
- Evidence: `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/samples/PageSpec.java`, `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/samples/PageSpec.java:323-325`, `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/vision/VisionClient.java`, `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/vision/VisionClient.java`; `git grep -nF isRaster(` -> definition only. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -nE 'isRaster\(|promptTemplate\('` -> definitions only; `new VisionClient(` calls (main and tests) all use the 3-arg form. The empty dummy `Text` is skipped by `PageSpec.java:324` (a one-line code change, removed with the rest).

### CL-070

- Candidate: `integration-reference/case-file/**` (46-50 files, old prototype copy, cannot build)
- Label: DEAD (map kind: NOT CALLED). Sources: 08 #11, 15 #1.
- **Status 2026-11-30:** Removed in 0143 (owner's round-6 task): the whole `integration-reference/case-file/` folder. `integration-reference/FUNCTIONAL_GAPS.md` stays as history and says so.
- Evidence: Not built; 50 missing imports (map 15). "Kept as history" (`integration-reference/FUNCTIONAL_GAPS.md:3`). Owner to say whether the history stays; it also holds Northwind demo assets.
- Review 2026-11-29: kept DEAD. `git grep -n 'integration-reference' -- . ':!integration-reference' ':!docs'` -> none; not in any pom, workflow or script. Owner to say whether the history stays.

### CL-071

- Candidate: Frontend cases screens: `caseRules.ts` `rowAction`, `nextStepText`, `RowAction`, `CAPS`; `words.ts` `NEXT_STEP`, `findingsToReview`, `ACTION_WORDS.review/approve/retry`; `exportRules.ts` `exportNextStep`, `destinationCodeLine`; `data.ts` `CASE_TILES`
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 13a, IR (checked).
- Evidence: `frontend/securedoc-ui/src/studio/caseRules.ts:16-69`, `frontend/securedoc-ui/src/studio/words.ts:548-571`, `frontend/securedoc-ui/src/studio/exportRules.ts:150-158`, `frontend/securedoc-ui/src/studio/exportRules.ts:371`, `frontend/securedoc-ui/src/studio/data.ts:47-48`; `git grep -nE "rowAction|nextStepText" frontend/securedoc-ui/src ':!*.test.ts'` -> definitions only. Remove the matching tests (`frontend/securedoc-ui/src/studio/caseRules.test.ts:13-61`, `frontend/securedoc-ui/src/studio/exportRules.test.ts:311`).
- Review 2026-11-29: used by tests: `caseRules.test.ts:13-27` (rowAction, nextStepText), `exportRules.test.ts:9`, `exportRules.test.ts:183` (exportNextStep), `exportRules.test.ts:311` (CASE_TILES). No main caller.

### CL-072

- Candidate: `CASE_GROUPS.stopped/delivered`, `WAITING_WORDS.nav`, `CONFIRM_COPY[*].confirm`
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 13a.
- Evidence: `frontend/securedoc-ui/src/studio/words.ts:88-89`, `frontend/securedoc-ui/src/studio/exportRules.ts:198`, `frontend/securedoc-ui/src/studio/caseActionRunner.ts:9-14`; searches -> none.
- Review 2026-11-29: object fields defined in screen code and never read. Removing is a code change.

### CL-073

- Candidate: Scan Bridge client `getSession`, `listDeliveryItems`, `retryDelivery` (and direct `getConfiguration`)
- Label: DEAD (map kind: NOT CALLED). Sources: 13a, IR (checked).
- **Status 2026-11-30:** Removed in 0143: `getSession`, `listDeliveryItems`, `retryDelivery`, the `getConfiguration` member and the then unused `ScannerDeliveryItem` type (`refreshConfigurationToken` stays; the token retry uses it).
- Evidence: `frontend/securedoc-ui/src/api/scanBridgeClient.ts:187-195`; definitions only.
- Review 2026-11-29: kept DEAD. `git grep -nE 'getSession|listDeliveryItems|retryDelivery' -- frontend` -> definitions only (`scanBridgeClient.ts:194-195`).

### CL-074

- Candidate: Client methods `triggerProcessing`, review-task methods (`createReviewTask` ... `updateFindingBoundingBox`)
- Label: DEAD (map kind: NOT CALLED). Sources: 13a, 13b #1.
- **Status 2026-11-30:** Removed in 0143: `triggerProcessing` and all seven legacy review methods (create/assign/start/complete task, confirm, dismiss, bounding box) with the then unused `ReviewTaskResult` type. The backend endpoints stay (CL-157, UNKNOWN; its "frontend client methods" part is done).
- Evidence: `frontend/securedoc-ui/src/api/client.ts`, `frontend/securedoc-ui/src/api/client.ts` (also `docs/work/0117-report.md:45`). Go with the old review API. **Removed in 0143.**
- Review 2026-11-29: kept DEAD. `git grep -nE 'triggerProcessing|createReviewTask|updateFindingBoundingBox' -- frontend` -> definitions only.

### CL-075

- Candidate: Frontend helpers `canAccessSurface`/`hasCapability` (tests only), `getCurrentCapabilities`, `hasCurrentCapability`, `clearSelectedOidcTenant`, `browserTimeZone`
- Label: TEST_ONLY (map kind: NOT CALLED). Sources: 13b #3, IR (checked).
- Evidence: `frontend/securedoc-ui/src/security/uiAuthorization.ts:12-28`, `frontend/securedoc-ui/src/api/config.ts:40-41`, `frontend/securedoc-ui/src/api/tenantContext.ts:34`, `frontend/securedoc-ui/src/studio/compliance/complianceRules.ts:82`.
- Review 2026-11-29: `canAccessSurface`/`hasCapability` are called by `uiAuthorization.test.ts:15` and `uiAuthorization.test.ts:54`; `getCurrentCapabilities`, `hasCurrentCapability`, `clearSelectedOidcTenant`, `browserTimeZone` have no caller at all.

### CL-076

- Candidate: Dead CSS: `.cf-group-head`, `index.css` `.review-queue`/`.review-preview`/`button.small`/`--ui-sidebar-width`/empty media blocks, admin.css `cf-ad-*` unused classes, `cf-acct-entity`, `cf-acct-plain`
- Label: DEAD (map kind: NOT CALLED). Sources: 13a, 13b #5.
- **Status 2026-11-30:** Removed in 0143: every listed class and rule, the three `index.css` overrides of `--ui-sidebar-width` (read nowhere; the `tokens.css` definition stays) and the empty `@media` blocks.
- Evidence: No `.ts/.tsx` contains the names (`git grep -n cf-group-head frontend/securedoc-ui/src -- '*.tsx'` -> none); unsure only if names are built dynamically.
- Review 2026-11-29: kept DEAD. `git grep -nE 'cf-group-head|cf-acct-entity|cf-acct-plain|review-queue|review-preview' -- src ':!*.css'` -> only SWR cache keys `'review-queue'`/`'review-preview'` (not classes); no template-built `cf-ad-`/`cf-acct-` class names.

### CL-077

- Candidate: `scripts/test-lexavault-export-e2e.sh` (never runs the install steps; no caller)
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 14 #3.
- Evidence: PowerShell twin `scripts/Test-LexaVault-ExportE2E.ps1:107-111` runs them.
- Review 2026-11-29: a script a person may run by hand; no caller in code is not proof it is unused.

### CL-078

- Candidate: `Invoke-LexaVault-FinalReleasePreflight.ps1` (always fails: 76 change sets expected, 140 exist)
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 14 #4.
- Evidence: `scripts/Invoke-LexaVault-FinalReleasePreflight.ps1:7`; referenced only in scripts/README. **0139:** its model check now reads `lexavault-ai.properties` (`scripts/Invoke-LexaVault-FinalReleasePreflight.ps1:122-128`); the change-set count still fails.
- Review 2026-11-29: a script a person may run by hand (named in `scripts/README.md`).

### CL-079

- Candidate: Performance R1-R3 scripts (9 files incl. `Start-LexaVault-PerformanceCluster.ps1`)
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 14 #5.
- Evidence: `scripts/Start-LexaVault-PerformanceCluster.ps1:235`; `scripts/README.md:54` names an R3 README that is not in the repository. **0139:** the cluster script names no model (`scripts/Start-LexaVault-PerformanceCluster.ps1:29-36`).
- Review 2026-11-29: scripts a person may run by hand.

### CL-080

- Candidate: `Test-LexaVault-R1D.ps1`, `Test-Security-Deps.ps1` (checks Jackson 2), `Simulate-LexaVault-Scan.ps1`, `stop-scanner-bridge.cmd`, `Start-Mock-AiServer.ps1` (was `Start-Mock-Ollama-Node.ps1`; task 0139 renamed it and moved it to the connector's format, `Start-Mock-AiServer.ps1:3`; two docs still name the old file)
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 14 #6, 14 #7.
- Evidence: `Test-Security-Deps.ps1:22`; no caller (map 14 search).
- Review 2026-11-29: root scripts a person may run by hand.

### CL-081

- Candidate: `Stage-GoldenPath-WatchedIntake.ps1` + `test-data/golden-path-watched-intake-template` (expects retired Document Intelligence and old duplicate handling)
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 14 #8.
- Evidence: `Stage-GoldenPath-WatchedIntake.ps1:2`, `Stage-GoldenPath-WatchedIntake.ps1:12-21`.
- Review 2026-11-29: a script and template a person may run by hand.

### CL-082

- Candidate: `scripts/testing/Create-DerivedRoutingFixture.py`, `DerivedRoutingMockDestination.py`
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 14 #11.
- Evidence: Named only in a Kiro verification doc.
- Review 2026-11-29: test scripts a person may run by hand.

### CL-083

- Candidate: `TechnicalFailureCode.publicCode()` (duplicate of `LvErrorCodes.forTechnicalFailure`)
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/exception/TechnicalFailureCode.java:66-68`; one test.

### CL-084

- Candidate: `PackageLifecycleRepository.findPurgedCompletedExportsNeedingDashboardHide` (@Deprecated default for fakes)
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 04 C8, 07.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/PackageLifecycleRepository.java:44-48`.

### CL-085

- Candidate: Older overloads: `BusinessAdminConfigurationService.updateSensitiveDataPolicy` (all but the 17-parameter form), `CaseFieldSettings.Input` 21/15-arg and `Field` 3-arg constructors
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 08 #6.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/business/admin/BusinessAdminConfigurationService.java:120-241`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/CaseFieldSettings.java:77-110`; `git grep updateSensitiveDataPolicy(` -> five tests.

### CL-086

- Candidate: `OidcTenantMembershipResolver.select/selectOnlyIfUnambiguous`, `IdentityAdmissionMapping.refusingAsSecurityContext(Runnable)`, `SecurityContextException(String)`
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 10.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/oidc/OidcTenantMembershipResolver.java:142-148`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/oidc/IdentityAdmissionMapping.java:88-93`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/context/SecurityContextException.java:25-27`; tests only.

### CL-087

- Candidate: `DocumentExportService` + `ExportRedactedDocumentUseCase` + command/result + `DeliveryPort.deliver` default (@Deprecated single-document export)
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 06.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/export/service/DocumentExportService.java:26-37`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/in/ExportRedactedDocumentUseCase.java:12`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/DeliveryPort.java:30-38`; used only by `ExportAuditNoFileNameTest`.

### CL-088

- Candidate: `ExportJobSettings.workersTotal` (only without `ProcessingCapacity`), `DerivedRoutingService` null-scheduler path
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 06.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/ExportJobWorkers.java:79`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedRoutingService.java:36`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedRoutingService.java:167-169`.

### CL-089

- Candidate: `StagedProcessingSettings` worker counts
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 03 #15.
- Evidence: See map 03 settings; tests only.

### CL-090

- Candidate: `ArtifactStorageReference.local(...)`, `PackageLifecycle.isRedactedPurgeDue/isFinalPurgeDue` (duplicate of the SQL), `ExportRetentionRepository.none()` and the other `none()` fakes, five older `PackageLifecycleService` constructors
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 07.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/artifact/ArtifactStorageReference.java:27-29`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:166-178`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:72-160`; production uses the 13-argument constructor (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/CaseMemoryConfig.java:24-27`).

### CL-091

- Candidate: Old detection/redaction overloads: `SensitiveDataDetectionService` constructors without checksum/vision and `vision == null` branches; `DocumentRedactionService` 10-arg constructor; 7-arg `FinalPatternCheck.run` and `SecondCheck.run`; `PdfRedactionPort.redact(..., RedactionOptions)`, `RedactionVerificationPort.verify` defaults
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 01 orchestration, 01 redaction.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:132-166`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:107-119`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java:180-188`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:154-160`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/PdfRedactionPort.java:41-49`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/RedactionVerificationPort.java:30-52`; main calls the full forms. The vision benchmark tool uses some constructors (`tools/vision-benchmark/src/main/java/com/securedoc/benchmark/textpath/TextPathRunner.java:137`), see 15.

### CL-092

- Candidate: AI reader overloads: `SensitiveContentAnalysisPort.analyze(List<PageContent>)`, `AnalysisPolicy.v1Defaults()`, `AnalysisPolicy.secondCheck()`, `TenantRoutingSensitiveContentAnalysisPort` 2-arg and the connector's 3/7-arg constructors (0139; were Ollama 3/6-arg), `nodeSnapshots`/`NodeSnapshot`, `VisionModelAdapter.prompt()` (0139; was `OllamaVisionModelAdapter.prompt()`)
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 01 AI reader, 01 OCR.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/SensitiveContentAnalysisPort.java:41-43`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/SensitiveContentAnalysisPort.java:85-87`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/SensitiveContentAnalysisPort.java:119-121`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:79-91`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/AiServerPoolSensitiveContentAnalysisAdapter.java:249-251`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:382-384`; tests only (the benchmark now uses the 11-arg constructor). Owner Q18 replaced the Ollama code in 0139; these overloads moved over with it.

### CL-093

- Candidate: Review leftovers: `ListReviewItemsQuery.execute(TenantId, int)` default; `ReviewQueueResult` 2-arg and `ReviewItemSummary` 11-arg constructors
- Label: TEST_ONLY (map kind: NOT CALLED (main)). Sources: 05.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/in/ListReviewItemsQuery.java:12-14` (controller uses the 3-arg form, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/FocusedReviewController.java:71`); constructors unsure (not searched in tests exhaustively).

### CL-094

- Candidate: Legacy worker: `ProcessingWorker`, `ProcessingWorkCoordinator`, `ProcessingWorkerConfig`, `WorkerModule`, settings `securedoc.worker.*` (whole `securedoc-worker` module); runs extract/detect/redact inline, bypassing jobs, review and export
- Label: CONFIG_DEPENDENT (map kind: NOT CALLED (default config)). Sources: 03 #2, 09, 01 orchestration, 01 redaction.
- Evidence: Bean only when `securedoc.worker.enabled=true` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java:1613-1620`), false in `backend/securedoc-api/src/main/resources/application.yml:333-334`; `git grep -n pollAndProcess` -> `backend/securedoc-worker/src/main/java/com/securedoc/platform/worker/processing/ProcessingWorker.java:28`, `:51` and `docs/work/0022-failure-inventory.md:501` only; no tests. `securedoc-api` depends on it (`backend/securedoc-api/pom.xml:55`). Reachable only with the setting; owner decision 0121 says staged pipeline only.

### CL-095

- Candidate: `LocalHeuristicSensitiveContentAnalysisAdapter` (dev fallback, knows only SSN/DOB/card/score) and the `api-key` setting (read only by the OpenAI adapter; **0139:** now read by the one connector, so only the heuristic adapter is left here)
- Label: CONFIG_DEPENDENT (map kind: NOT CALLED (default config)). Sources: 01 AI reader.
- Evidence: `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/LocalHeuristicSensitiveContentAnalysisAdapter.java:54-66`; `git grep -n LocalHeuristic -- backend/*/src/test` -> none. Selected by provider name. Owner Q18: one OpenAI-compatible connector replaces the Ollama-only code, which decides both. **0139:** done for `api-key`; the heuristic adapter stays as the `heuristic` provider for tests and tools (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:135-140`).

### CL-096

- Candidate: `SensitiveContentPromptBuilder.build()` long prompt, used only by the non-default OpenAI adapter; says different things than `buildCompact`
- Label: CONFIG_DEPENDENT (map kind: DUPLICATE). Sources: 01 AI reader.
- Evidence: `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/SensitiveContentPromptBuilder.java:80-243`. Decide under owner Q18 (one connector, one prompt). **0139:** the one connector uses `buildCompact`; `build()` is now called by tests only (`TenantAiPolicyAndRoutingTest`), so it is TEST_ONLY in main code.

### CL-097

- Candidate: Unused profiles `local-document-store`, `local-qwen`, infrastructure `local-demo`, and `demo` in `CorsConfig`
- Label: CONFIG_DEPENDENT (map kind: NOT CALLED). Sources: 09.
- Evidence: No start script or doc activates them (map 09 search). Profiles are a supported setting, so only the owner can retire them.
- **0139:** `local-qwen` (`application-local-qwen.yml`) removed with the owner's word (30 Nov).

### CL-098

- Candidate: `CorsConfig` (profiles local/demo), broader than `SecurityConfig.corsConfigurationSource`
- Label: CONFIG_DEPENDENT (map kind: DUPLICATE). Sources: 10.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/CorsConfig.java:1`; no `demo` profile file exists. Comment says not for production.

### CL-099

- Candidate: `ResilientOcrPort(primary, secondary, retry)` failover form; no secondary OCR is ever set
- Label: CONFIG_DEPENDENT (map kind: NOT CALLED (main)). Sources: 01 OCR.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/resilience/ResilientOcrPort.java:21-37`; `git grep -n "new ResilientOcrPort("` -> `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/resilience/ResilientOcrAdapter.java:21` (2-arg) and one test.

### CL-100

- Candidate: Branding `secondaryColor` and `organizationName` fields; `--brand-accent` set at runtime to a constant; `branding_configurations.accent_color`
- Label: CONFIG_DEPENDENT (map kind: DOES NOTHING). Sources: 13b #4, 08 #5.
- Evidence: `frontend/securedoc-ui/src/branding/BrandingContext.tsx:43-44`; column kept on purpose by task 0038. Visible name will come from one setting (owner Q4).

### CL-101

- Candidate: Ubuntu/WSL scripts `Start-LexaVault-Local.sh`, `Stop-LexaVault-Local.sh`, `scripts/lexavault-rolling-runner.py`, `Initialize-LexaVault-LocalDatabase.sh`
- Label: CONFIG_DEPENDENT (map kind: NOT CALLED). Sources: 14 #2.
- Evidence: Ubuntu retired for development; keep `Build-LexaVault-All.sh` (CI) and install `.sh` wrappers (Linux customers). Start script lacks the model checks of the PowerShell one.
- **Removed in 0234** (owner yes, 30 Nov 12:14); references in README, `install/demo/README.md`, `scripts/README.md` and maps 09, 10, 11, 14 fixed.

### CL-102

- Candidate: Batch, holding-case and version code (tasks 0104/0124): `CaseBatchIntake`, `CaseBatchService`, `HeldBatchJoiner`, `CaseVersionLinks`, `CaseBatchStore`/`JdbcCaseBatchStore`, `CaseBatchHistoryController`, `DocumentVersionRecognition`, `DocumentPackage.isOpenForBatches/takesNextBatchNow`, `case_batches`/`case_batch_files`/`case_batch_holds` (changelog 094), screen `batchRules.ts` ("Link as new version")
- Label: SUPERSEDED (map kind: IN USE today). Sources: owner Q3 19:17; 02, 04, 13a S9, CODE-003.
- Evidence: Every scan/upload becomes its own case, so joining, holding and versioning go. Entry points: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/CaseBatchIntake.java:149-152`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/HeldBatchJoiner.java:107`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:211-221`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/version/DocumentVersionRecognition.java:29`, `frontend/securedoc-ui/src/studio/batchRules.ts:69-86`, `backend/securedoc-infrastructure/src/main/resources/db/changelog/094-case-batches-versions.xml:56-58`. Search `git grep -n "openCaseFor\|takesNextBatchNow\|isOpenForBatches" -- 'backend/*/src/main/*'` also hits `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckDecisions.java:275-277` (contract move) and `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/UploadDocumentService.java:161`, which must be reworked, not just deleted. Build independent cases and the fingerprint rule first.

### CL-103

- Candidate: `CaseBatchStore.markNothingNew` and state NOTHING_NEW (and the `state <> 'NOTHING_NEW'` filters)
- Label: SUPERSEDED (map kind: NOT CALLED). Sources: 02 D3, 04 C3.
- Evidence: `git grep -n markNothingNew -- backend/*/src/main` -> `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/CaseBatchStore.java:141` and `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/JdbcCaseBatchStore.java:393-397` only; filters at `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/JdbcCaseBatchStore.java:305`, `:404`. Dead today and part of the batch code (owner Q3 19:17).

### CL-104

- Candidate: `case_batch_files.page_count` for later batches (always null, never read)
- Label: SUPERSEDED (map kind: DOES NOTHING). Sources: 02 D7, 04 C4.
- Evidence: See map 02 tables; goes with the batch tables (owner Q3 19:17).

### CL-105

- Candidate: Task 0115 automatic stop and deletion of undelivered cases: `PackageLifecycleService.stopUndeliveredAtKeepLimit`, `UndeliveredExports`/`JdbcUndeliveredExports` stop and deletion-soon SQL, the `never_exported_hold_hours` setting and its Admin field, the Support refusal text, the UNDELIVERED_DELETION_SOON event (removed in 0141)
- Label: REMOVED (0141) (was SUPERSEDED, map kind: IN USE). Sources: owner Q2 19:18; IR-5, 06 (PackageLifecycleService comment 3-7 days), 03 owner-rule.
- **Removed in 0141:** `stopUndeliveredAtKeepLimit` and `withUndeliveredExports` (`PackageLifecycleService`), the port `UndeliveredExports` and `JdbcUndeliveredExports` (files deleted, with `JdbcUndeliveredExportsPostgresTest`), the wiring in `ApplicationServiceConfig`, the Admin field "Keep stopped cases for" (`PolicyArea.tsx`, help text `keepStopped`), the Support refusal text, and the events `retention.undelivered-a-day` / `retention.undelivered-deletion-soon` (now only in `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/LexaVaultEvents.java:66-68`, `RETIRED`). The grouped alerts (owner Q12) have their own SQL in `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/StoredNotices.java:129-149`. Left: the stored setting `never_exported_hold_hours` (CL-184) and its REST fields (CL-185).

### CL-106

- Candidate: Technical-hold extension: `POST /packages/{id}/technical-hold`, `ExtendTechnicalHoldUseCase`, `ExtendTechnicalHoldCommand`, `apiClient.extendTechnicalHold` (`PackageLifecycle.extendTechnicalHold` removed in 0141)
- Label: SUPERSEDED (map kind: DOES NOTHING). Sources: 04 C1, 07, 11, 13a, 13b #1.
- Evidence: Always refuses (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:282-287`, text since 0141: "A case that is not delivered is kept until IT acts; there is no deletion time to extend"); `git grep -n extendTechnicalHold -- frontend/securedoc-ui/src` -> only `frontend/securedoc-ui/src/api/client.ts:834`. Since task 0141 (owner Q2) a case not delivered has no deletion time, so the endpoint has nothing to act on. Clean-up candidate (with `TECHNICAL_HOLD_MANAGE` on it, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/PackageLifecycleController.java:91-103`). REST endpoint: check no outside caller.

### CL-107

- Candidate: PRESERVE_FOR_INVESTIGATION leftovers (the action itself removed in 0141): `holdDays` request field, parameter and telemetry value, MDC key, `ProcessingIncidentService.markInvestigationHold`, INVESTIGATING status, INVESTIGATION_HOLD_APPLIED event, `AuditAction.RETENTION_HOLD_EXTENDED`
- Label: SUPERSEDED (map kind: DOES NOTHING). Sources: 07, 11, 13b #4.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/support/service/SupportIncidentActionService.java:59` (parameter), `backend/securedoc-application/src/main/java/com/securedoc/platform/application/support/service/SupportIncidentActionService.java:93` (telemetry, always null since 0141), `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/SupportIncidentController.java:116`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/observability/StructuredLogContext.java:35`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/ProcessingIncidentService.java:191-201`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/processing/ProcessingIncident.java:83-85`; `git grep -n "markInvestigationHold("` -> declaration only. The action was refused by task 0115 and removed in 0141 (unknown action LV-CFG-001).

### CL-108

- Candidate: Support action RELEASE_HOLD (no screen offers it) and its audit text "any investigation extension is released"
- Label: REMOVED (0141) (was SUPERSEDED, map kind: OUT OF DATE). Sources: 07, 11.
- **Removed in 0141:** the RELEASE_HOLD case in `SupportIncidentActionService` and `PackageLifecycleService.restartTechnicalAttentionRetention` with its audit text. Left: `ProcessingIncidentService.markInvestigationHoldReleased` (CL-187) and the audit action `RETENTION_HOLD_RELEASED` (CL-188).

### CL-109

- Candidate: Scanner SIMULATOR as the bridge default and server acceptance in every profile; demo ids HOME-LAB / SCANNER-SIM-01 / demo tenant
- Label: SUPERSEDED (CHANGE, NOT DELETE) (map kind: OUT OF DATE). Sources: 02 O4, X-2, IR-26.
- Evidence: `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/config/ScanBridgeProperties.java:12-16`, `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/config/ScanBridgeProperties.java:45`, `backend/securedoc-scan-bridge/src/main/resources/application.yml:40-45`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:214-217`. Owner Q8 19:21: real by default, simulator only in the local profile/build; so the simulator is kept for local but leaves the product build (CONFIG_DEPENDENT afterwards).
- Review 2026-11-29: CHANGE, NOT DELETE: owner Q8 keeps the simulator for the local build; the change is the default and the product-build acceptance.

### CL-110

- Candidate: Design text: `docs/design/CASE_VERSIONS.md` (9.6 recommendation to turn a reused source revision into a new batch or version)
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 02 O5.
- Evidence: `docs/design/CASE_VERSIONS.md:113`; code refuses with 409 (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:325-327`). Owner Q3 19:17 removes batches and versions; the whole design doc is superseded.

### CL-111

- Candidate: Comment "a scan operator's pick" on `DocumentVersionRecognition.Arrival.replaces`
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 02 O2, 04 C10.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/version/DocumentVersionRecognition.java:66-67`; goes with the version code (owner Q3 19:17).

### CL-112

- Candidate: `CaseBatchService` javadoc "Not yet wired into the intakes"
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 02 O1, 04 C10.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/CaseBatchService.java:33` (it is wired at `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/CaseBatchIntake.java:108`). Goes with the batch code.

### CL-113

- Candidate: `case_batches.source` remark lists WATCHED_FOLDER, API, POLLING, SCAN or UPLOAD; code writes PUSH_API / SCANNER
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 02 O3.
- Evidence: `backend/securedoc-infrastructure/src/main/resources/db/changelog/094-case-batches-versions.xml:191`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:614`. Goes with the batch tables.

### CL-114

- Candidate: `JdbcCaseBatchStore.openCaseFor` joins `package_lifecycles` but never uses it
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 04 C10.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/JdbcCaseBatchStore.java:51-55`.

### CL-115

- Candidate: Document Intelligence tables retired by task 0117: `document_intelligence_bundles`, `tenant_document_intelligence_policies`, `package_processing_intelligence_snapshots` (and their FKs and lookup index)
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 12, 15 #9.
- Evidence: Changelog 096 line 14 records the drop decision; FKs in `backend/securedoc-infrastructure/src/main/resources/db/changelog/023-document-intelligence-foundation.xml:51-83`, index at line 87. Drop with a migration.

### CL-116

- Candidate: Audit actions retired by 0117: DOCUMENT_INTELLIGENCE_CONFIGURATION_CHANGED, _LAST_KNOWN_GOOD_CHANGED, _ROLLED_BACK (also on the appendix allow-list)
- Label: SUPERSEDED (map kind: DOES NOTHING). Sources: 11.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/audit/AuditAction.java:1`; `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/AppendixDetailAllowList.java:42`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/AppendixDetailAllowList.java:50-51`. Existing audit rows may hold them: keep the enum values readable.

### CL-117

- Candidate: "AI fills in" / `extractable` switch and column for case fields
- Label: SUPERSEDED (map kind: DOES NOTHING). Sources: 08 #3, 13b #4.
- Evidence: `frontend/securedoc-ui/src/studio/admin/FieldsArea.tsx:44` (draft default; the switch and column are gone since 0132), `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/CaseFieldSettings.java:40`, `backend/securedoc-api/src/main/java/com/securedoc/install/CaseFieldCarryOver.java:89`, DTOs `backend/securedoc-api/src/main/java/com/securedoc/platform/api/dto/IdentifierDefinitionResponse.java:12`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/dto/UpdateBusinessIdentifiersRequest.java:14`. Owner decision (V2): remove from screens. DTO fields are an API contract.
- Task 0132 (owner D2): the switch and the column are removed from the screens. The stored value, its API fields and the carry-over stay until the owner decides on the clean-up.

### CL-118

- Candidate: Qwen model names in defaults, scripts and docs (`AiRuntimeProperties` fallback `qwen2.5:7b`, `application-local-qwen.yml`, `local-qwen` profile, performance/mock/preflight scripts, docs naming `qwen3.5:4b`)
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 09, 14 #4, 14 #5, 14 #7, 14 docs, 15 #1.
- Evidence (before 0139): the `AiRuntimeProperties` fallback (line 19), `application-local-qwen.yml` (line 3), the mock's default model (`Start-Mock-Ollama-Node.ps1` line 3) and the preflight's default model (`Invoke-LexaVault-FinalReleasePreflight.ps1` line 5); `git grep -l qwen3.5:4b -- docs ':!docs/work'`. Owner Q1 19:4: remove all Qwen wording; the product names no model.
- **0139:** the product names no model: no fallback (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/AiRuntimeProperties.java:23-25`), the mock uses a placeholder (`Start-Mock-AiServer.ps1:3`), the preflight takes the model from `lexavault-ai.properties` (`scripts/Invoke-LexaVault-FinalReleasePreflight.ps1:5-6`). Left: `application-local-qwen.yml` is to be removed (owner step, QUEUE-A); changelog 023 keeps its seed text (never edited; 098 clears the stored value); old owner-run result files (history) and docs outside the code (`docs/operations/LOCAL_AI_SETUP.md`, `AI_PROVIDER_CONFIGURATION.md`, `LOCAL_RUN.md`, `PROCESSING_LOGS.md` and others) still name models.

### CL-119

- Candidate: `demo-okta` provider id and "Northwind" fake company names
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 09 (demo-okta), 15 #10.
- Evidence: `install/demo/signin-demo.json:5`, `install/demo/README.md:38`, `frontend/securedoc-ui/src/studio/admin/platformRules.ts:228`. Owner Q4 20:52: local testing only, removed from the repo.

### CL-120

- Candidate: `<title>SecureDoc Platform</title>` and `index.css:108` comment naming another company
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 13b #6.
- Evidence: `frontend/securedoc-ui/index.html:6`. Owner Q4 19:29-19:34: visible name from one setting; other companies' names removed.

### CL-121

- Candidate: Test fixture `maximumRedactedCacheHours: 720` and titles "up to 30 days"
- Label: SUPERSEDED (map kind: OUT OF DATE). Sources: 13b #6.
- Evidence: `frontend/securedoc-ui/e2e-oidc/adminBusiness.spec.ts:118`, `frontend/securedoc-ui/e2e-oidc/adminBusiness.spec.ts:135-142`. Owner Q17 20:52: both copies at most 7 days.

### CL-122

- Candidate: `SHOW_REJECTED_ROWS = false` and its comment "until rejecting a case exists"
- Label: SUPERSEDED (CHANGE, NOT DELETE) (map kind: OUT OF DATE). Sources: 11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:78`. Owner Q13 19:26: show rejected cases. Changes the fingerprint.
- Review 2026-11-29: CHANGE, NOT DELETE: owner Q13 flips the switch to true; the constant and comment change, nothing is deleted.

### CL-123

removed: see LV-206

### CL-124

- Candidate: `test-tools/lexavault-acceptance/` helpers (runner removed by 0117) except `Invoke-TestApi.ps1` and `Send-TestDocument.ps1`; README body
- Label: SUPERSEDED (NOT DELETABLE) (map kind: OUT OF DATE). Sources: 14 #9, 14 docs.
- Evidence: `test-tools/lexavault-acceptance/helpers/Common-Config.ps1:81`, `test-tools/lexavault-acceptance/helpers/Invoke-TestDbQuery.ps1:52`; README describes the removed runner. Owner C5 19:10: throwaway container default and refusal of protected containers if kept: done in 0136 (no default container, protected ones refused; REGISTER LV-015).
- Review 2026-11-29: NOT DELETABLE: owner C5 keeps the helpers, made safe (throwaway container default, refuse protected containers). Only the README body is out of date.

### CL-125

- Candidate: `FileEncryption.java` comments: "No plain copy is ever written" and the class name `StorageEncryptionConfig` (it is `FileProtectionConfig`)
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: X-1, 07.
- **Status 2026-11-30:** Fixed in 0143: stored files are never plain; the comment now names the plain temp copies (X-1, task 0144) and `FileProtectionConfig`.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/FileEncryption.java:23-24`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/FileEncryption.java:42`.

### CL-126

- Candidate: `MultipartUploadContent` javadoc "local/demo only" (it is the production path)
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 02 O7.
- **Status 2026-11-30:** Fixed in 0143.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/upload/MultipartUploadContent.java:17`.

### CL-127

- Candidate: `pollingTaskExecutor` javadoc "post-review continuation"
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 02 O8, 09.
- **Status 2026-11-30:** Fixed in 0143: the javadoc describes the polling intake executor.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java:1019-1022`.

### CL-128

- Candidate: Trigger-file doc and `WatchedFolderSettingsService` comment promise levels/types per drop (not built)
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 02 O6.
- **Status 2026-11-30:** Fixed in 0143: the `WatchedFolderSettingsService` comment and the trigger-file doc say per-drop levels are not built.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderSettingsService.java:17`; `docs/work/watched-folder-trigger-file.md`.

### CL-129

- Candidate: Pipeline "inline mode" comments after 0121 (staged only)
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 03 #17, 06, 12.
- **Status 2026-11-30:** Fixed in 0143: `ExportJobService`, `StagedProcessingService` (the misplaced comment now describes `aiOutage`), `MasterExportCompletion`, `JdbcPackageProcessingLeaseAdapter`, `DashboardItemResponse`, `PipelineStage`, `PipelineJobStatus`, and the comments outside the changeSets of changelogs 043, 049 and 050 (checksums unchanged). Not changed: the test fixture name `INLINE_EXPORT` in `exportFixtures.ts` (a code name in tests).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:68`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:1220`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:421`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/MasterExportCompletion.java:19-20`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/processing/JdbcPackageProcessingLeaseAdapter.java:106-111`, `backend/securedoc-infrastructure/src/main/resources/db/changelog/043-pipeline-jobs.xml:11-12`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/dto/DashboardItemResponse.java:21`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/pipeline/PipelineStage.java:4-6`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/pipeline/PipelineJobStatus.java:8`; changelogs 049/050 "only with pipeline-mode staged"; `exportFixtures.ts` INLINE_EXPORT (15 #10).

### CL-130

- Candidate: `StageJobWorkers.java:42` comment describes behaviour no code does; `PipelineJobRepository.java:156` comment omits VISION
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 03 #13, 03 #17.
- **Status 2026-11-30:** Fixed in 0143: the `StageJobWorkers.stopped` comment says nothing reads it (CL-012); the `hasStageJobs` comment names VISION and says the in-memory default leaves it out.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/StageJobWorkers.java:42`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/PipelineJobRepository.java:156`.

### CL-131

- Candidate: Cases comments: `CaseViewStore`/`JdbcCaseViewStore` say migration 089 (it is 093); `PackageSummaryResponse` priority doc omits BULK; `DocumentPackage` "V1 business semantics are IntakeBatch"
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 04 C10, 12.
- **Status 2026-11-30:** Fixed in 0143.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/CaseViewStore.java:9`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JdbcCaseViewStore.java:15`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:16-17`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:69`.

### CL-132

- Candidate: Review docs describe `review_tasks` as live
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 05.
- **Status 2026-11-30:** Partly fixed in 0143: `docs/product/REPORTING.md` corrected. Left: the `review_tasks` line of `docs/data/DATA-DICTIONARY.md` comes from the table's remarks in changelog 005; changing it needs a new remarks changeSet (a migration, ask first).
- Evidence: `docs/data/DATA-DICTIONARY.md:78`, `docs/product/REPORTING.md:46`.

### CL-133

- Candidate: Export comments: `LocalFolderDeliveryAdapter` "Local development delivery destination"
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 06.
- **Status 2026-11-30:** Fixed in 0143.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/LocalFolderDeliveryAdapter.java:33`; it is a product destination.

### CL-134

- Candidate: Retention wording: "any investigation extension is released"; `RetryTechnicalFailureService` "full tenant-configured investigation period"; `AuditService` "Strips potentially sensitive values"; `AuditAction` "nothing writes it yet" for COMPLIANCE_REPORT_CREATED and "notifications module (later)"; `PdfBoxComplianceReportAdapter` "four sections"
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 07, 11.
- **Status 2026-11-30:** Fixed in 0143, including the audit detail text "any investigation extension is released" (dropped; no test or reader uses it).
- Evidence: (the first two texts were removed in 0141 with RELEASE_HOLD and the retry hold restart); `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/AuditService.java:169`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/audit/AuditAction.java:143-146`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/audit/AuditAction.java:212`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/compliance/PdfBoxComplianceReportAdapter.java:32`.

### CL-135

- Candidate: `AppendixDetailAllowList` lists actions nothing writes, against its own comment
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 11.
- **Status 2026-11-30:** Fixed in 0143: the comment now says most unwritten actions are left off and a few are listed (CL-034).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/AppendixDetailAllowList.java:21`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/AppendixDetailAllowList.java:93`.

### CL-136

- Candidate: LV-DLV-009 and LV-DLV-015 marked reserved but given by `ExportJobService`
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 11.
- **Status 2026-11-30:** Fixed in 0143: both codes are no longer reserved (registry flag, `docs/work/lv-error-codes.md`, `docs/api/error-codes.md`, the generated frontend file). Test `LvErrorCodeRegistryTest.reservedCodesAreTheTwoLeftOfTheThreeTheDesignNames` became `noCodeIsReserved`.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/error/LvErrorCode.java:360-362`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/error/LvErrorCode.java:378-380`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:754`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:823-826`; also `docs/work/lv-error-codes.md`.

### CL-137

- Candidate: `ReviewMode` comment "Final-approval-after-redaction is intentionally deferred"
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 08 #7.
- **Status 2026-11-30:** Fixed in 0143.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/business/ReviewMode.java:8-9`.

### CL-138

- Candidate: `docs/install/CASE_FIELDS.md` says platform-fields 1.1.0; pom comment too (pom is 1.3.0)
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 08 #8.
- **Status 2026-11-30:** Fixed in 0143: the guide and the pom comment point to the version in `backend/pom.xml`.
- Evidence: `docs/install/CASE_FIELDS.md:4`, `backend/pom.xml:28-30`.

### CL-139

- Candidate: Dead regex `/^Choose exactly one Primary/` and comment "Mirrors BusinessAdminPage"
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 08 #9, 13b #6.
- **Status 2026-11-30:** Fixed in 0143: the dead regex branch is gone (it never matched, so nothing changes) and the comment no longer names BusinessAdminPage.
- Evidence: `frontend/securedoc-ui/src/studio/admin/FieldsArea.tsx:50`, `frontend/securedoc-ui/src/studio/admin/FieldsArea.tsx:199`, `frontend/securedoc-ui/src/studio/admin/FieldsArea.tsx:54`.

### CL-140

- Candidate: Setup comments: `SchemaStep` (task 0038, `--runtime-user`, "never runs at startup"); `AiRuntimeProperties` / Gemma comments in local profiles
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 09.
- **Status 2026-11-30:** Fixed in 0143: the `SchemaStep` comments and the Gemma comments in `application-local.yml` and `application-local-qwen.yml`. 0143 left the `AiRuntimeProperties` default model `qwen2.5:7b` (a code default, not a comment); **0139:** that default is gone (no model is named anywhere), the AI comment in `application-local.yml` now names the settings file (lines 45-46), and `application-local-qwen.yml` is removed (owner, 30 Nov).
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/install/SchemaStep.java:22`, `backend/securedoc-api/src/main/java/com/securedoc/install/SchemaStep.java:30-31`, `backend/securedoc-api/src/main/java/com/securedoc/install/SchemaStep.java:43-45`, `backend/securedoc-api/src/main/resources/application-local.yml:45-46`.

### CL-141

- Candidate: `docs/security/IDENTITY_AND_TENANCY.md` (library 0.2.0, group mapping, legacy tenant fallback)
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 10.
- **Status 2026-11-30:** Fixed in 0143: library, roles from stored grants, no fallback path, ADMIN, and a note that the lifecycle section records the R1 design.
- Evidence: `docs/security/IDENTITY_AND_TENANCY.md:13`, `docs/security/IDENTITY_AND_TENANCY.md:41`; code refuses everyone when lookup is off (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/context/RequestContextResolver.java:245-247`).

### CL-142

- Candidate: Draft start, save and discard all audited as `ENTERPRISE_IDENTITY_DRAFT_SAVED`
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 10.
- **Status 2026-11-30:** Not changed in 0143: fixing it needs two new audit actions (stored values) in the sign-in administration, a frozen area. Left for the owner.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/LoginConnectionService.java:106`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/LoginConnectionService.java:113`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/LoginConnectionService.java:131`.

### CL-143

- Candidate: Database comments: watched-folder settings "no check constraint"; outbox comment names a messaging product
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 12.
- **Status 2026-11-30:** Fixed in 0143.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaWatchedFolderSettingsRepositoryAdapter.java:38`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/event/OutboxDomainEventPublisher.java:37`.

### CL-144

- Candidate: Frontend cases comments: `caseRules.ts` header, `caseActionRunner`/`CaseDrawer` "action button on the Cases row", `data.ts` "Mirrors PackageDetailPage", tile and action-column comments, orphaned `listPackages` doc
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 13a, 13b #6.
- **Status 2026-11-30:** Fixed in 0143: `caseRules.ts` header, `caseActionRunner`, `CaseDrawer`, `data.ts` (tiles, `tileOf`, `caseActions`), `exportRules.ts`, the `studio.css` action-column comments, and the `listPackages` doc moved onto `listPackages`.
- Evidence: `frontend/securedoc-ui/src/studio/caseRules.ts:1-7`, `frontend/securedoc-ui/src/studio/caseActionRunner.ts:8`, `frontend/securedoc-ui/src/studio/CaseDrawer.tsx:49`, `frontend/securedoc-ui/src/studio/data.ts:50-54`, `frontend/securedoc-ui/src/studio/data.ts:119-123`, `frontend/securedoc-ui/src/studio/exportRules.ts:114-117`, `frontend/securedoc-ui/src/api/client.ts:712`.

### CL-145

- Candidate: Frontend admin comments and text: `CaseFileApp` legacy pages, `EntitySwitch` U002, misplaced doc comments, `ProblemDetail` keep-longer text, Reports card name, "tenant" wording, audit placeholder "Loan number", one-release marker, `UI/README.md` placeholder
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 13a, 13b #6.
- **Status 2026-11-30:** Fixed in 0143: `CaseFileApp`, `EntitySwitch`, the misplaced doc comments (`client.ts`, `words.ts`, `types/index.ts`), `ProblemDetail` text ("Retry is for IT Administrators"), the Reports note ("Report targets"), "entity" in `HealthArea` and `App.tsx`, the audit placeholder "Case ID", `index.html` title, the company name in an `index.css` comment, and `UI/README.md`. Three specs that check those texts changed with them (`support.spec.ts`, `reports.spec.ts`, `adminAudit.spec.ts`). Not changed: `TIME_SAVED_SETTING_IS_NEW` (removing it hides the "New" pill, a screen change) and the 720 h fixture in `adminBusiness.spec.ts` (test data).
- Evidence: `frontend/securedoc-ui/src/studio/CaseFileApp.tsx:193`, `frontend/securedoc-ui/src/studio/EntitySwitch.tsx:7`, `frontend/securedoc-ui/src/api/client.ts`, `frontend/securedoc-ui/src/api/client.ts`, `frontend/securedoc-ui/src/studio/words.ts:613-617`, `frontend/securedoc-ui/src/studio/support/ProblemDetail.tsx:145`, `frontend/securedoc-ui/src/studio/reports/Reports.tsx:459`, `frontend/securedoc-ui/src/studio/admin/HealthArea.tsx:166`, `frontend/securedoc-ui/src/studio/admin/AuditArea.tsx:190`, `frontend/securedoc-ui/src/studio/reports/timeSavedRules.ts:12`.

### CL-146

- Candidate: Detection docs and comments: `REDACTION_CATALOG.md` (pattern-only, dashes ignored), `SensitiveDataDetectionService` "run in parallel", `DetectSensitiveDataUseCase` javadoc, `PageRouter` javadoc numbers, `PdfBoxTextExtractionAdapter` "OCR deferred", `SensitiveCandidatePlausibilityPolicy` class comment and two test names, `DocumentRedactionService` step list, fail-closed comment and step numbering, `PdfBoxBurnFlatRedactionAdapter` "retained for compatibility"
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 01 rules, 01 AI reader, 01 orchestration, 01 OCR, 01 redaction, CODE-004.
- **Status 2026-11-30:** Fixed in 0143: `REDACTION_CATALOG.md` (opt-in kinds AI and pattern), the `SensitiveDataDetectionService`, `DetectSensitiveDataUseCase`, `PageRouter`, `PdfBoxTextExtractionAdapter`, `SensitiveCandidatePlausibilityPolicy` and `PdfBoxBurnFlatRedactionAdapter` comments, the `DocumentRedactionService` step numbers, fail-closed comment and a note on the checks the step list leaves out; test `rejectsBusinessIdentifierThatOnlyLooksLikePan` renamed (the other test name no longer exists).
- Evidence: `docs/operations/REDACTION_CATALOG.md:5-21`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:87`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/in/DetectSensitiveDataUseCase.java:12-16`, `PageRouter.java:41-62`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PdfBoxTextExtractionAdapter.java:27-32`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:16-25`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:62-74`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:749`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:568`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxBurnFlatRedactionAdapter.java:41`.

### CL-147

- Candidate: Detection rules out of date against owner decisions 1, 2 and 6: `aiAloneGoesToAPerson` (0.75), shape-only checks for opt-in kinds, fixed VISION_CONFIDENCE, GROUP_INCOMPLETE
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 01 AI reader, 01 OCR.
- **Status 2026-11-30:** Not changed in 0143 (behaviour, not text; tracked in REGISTER).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:651-671`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:103-123`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:48`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:219-263`. Behaviour, not text: fixed in the register entries, not deleted.

### CL-148

- Candidate: Build, CI and project docs: root `README.md`, `docs/README.md`, `docs/continuity/CURRENT_STATE.md`, `docs/design/SECUREDOCS_UI_FRAMEWORK.md`, `docs/install/ci.md`, `docs/install/BUILD.md`, `CLAUDE.md` facts, `scripts/README.md`, `Setup-LexaVault.ps1` "Not wired yet", `test-tools/no-redacted-values/README.md`, `docs/operations/BUILD.md`, `check-product-names.sh` scope, build scripts printing platform-bom 1.1.0
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 14 #14.
- **Status 2026-11-30:** Fixed in 0143: root `README.md`, `docs/README.md`, a history note on `CURRENT_STATE.md`, `docs/install/ci.md` (version; the guard skips all of `docs/`), `docs/install/BUILD.md`, `CLAUDE.md` facts (platform-core instead of the Enterprise Identity install, CI exists, `RUN_EICAR_TESTS` not read or set, test counts dated), `scripts/README.md`, `Setup-LexaVault.ps1` list, `test-tools/no-redacted-values/README.md`, the `check-product-names.sh` header, the platform-bom version printed by both build scripts, `docs/operations/BUILD.md`, `test-tools/lexavault-acceptance/README.md`, and the qwen3.5:4b docs (current model 9b; historical records marked "at the time"). `SECUREDOCS_UI_FRAMEWORK.md` already had its history note. Not changed: the guard script still prints "SecureDocs UI Framework contract" (`Test-LexaVault-UiFramework.ps1`).
- Evidence: `README.md:13-14`, `README.md:30`, `docs/continuity/CURRENT_STATE.md:5`, `docs/install/ci.md:12-15`, `docs/install/BUILD.md:3`, `CLAUDE.md:102`, `scripts/Setup-LexaVault.ps1:25-26`, `scripts/ci/check-product-names.sh:23`, `Build-LexaVault-All.ps1:75`.

### CL-149

- Candidate: Architecture docs list the empty modules
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 14 #1.
- **Status 2026-11-30:** Fixed in 0143 (with CL-001).
- Evidence: `docs/architecture/00-target-architecture.md:22-25`, `docs/architecture/01-module-boundaries.md:14`.

### CL-150

- Candidate: Vision benchmark docs: "26 documents, 108 pages" (now 30/116), usage line omits `probe` and `--root`, `Truth.TEXT_PATH_TYPES` comment
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 15 #8.
- **Status 2026-11-30:** Fixed in 0143: README count (30 documents, 116 pages, as map 15 found), the usage line names `probe` and `--root`, the `TEXT_PATH_TYPES` comment.
- Evidence: `tools/vision-benchmark/README.md:52`, `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/samples/SampleGenerator.java:174-179`, `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/BenchmarkMain.java:40`, `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/BenchmarkMain.java:57`, `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/truth/Truth.java:32-34`.

### CL-151

- Candidate: `.gitleaksignore` names a removed folder (still needed for the history scan)
- Label: OUT_OF_DATE (map kind: OUT OF DATE). Sources: 14 #13.
- **Status 2026-11-30:** Fixed in 0143: a comment says the folder is gone and why the entry stays. The entry itself stays.
- Evidence: `.gitleaksignore` lines 6-7. Not a delete candidate; history.

### CL-152

- Candidate: `EntityType` values ADDRESS, MEDICAL_RECORD, IP_ADDRESS, PHONE_NUMBER, EMAIL_ADDRESS
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 01 rules.
- Evidence: `git grep` in backend main finds them only in `EntityType.java`. Names are stored in findings: a data check is needed before removing enum values.

### CL-153

- Candidate: Error codes no path gives: LV-RED-004, LV-AUT-009, LV-CFG-008
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 11.
- Evidence: Only in `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/error/LvErrorCode.java:1` and the generated frontend file. Keep if planned; otherwise mark reserved. Public code list: an external contract.

### CL-154

- Candidate: `CreatePackageCommand.of(type, metadata, corr)`, `SubmitPackageCommand.of(packageId)`, `UploadDocumentCommand.of(..., content)` legacy factories
- Label: UNKNOWN (map kind: NOT CALLED (unsure)). Sources: 04 C9.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/command/CreatePackageCommand.java:92-96`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/command/SubmitPackageCommand.java:37-39`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/command/UploadDocumentCommand.java:61-64`; not searched per method. Likely TEST_ONLY.

### CL-155

- Candidate: `PackageMetadata` "classification, tags" free map
- Label: UNKNOWN (map kind: DOES NOTHING (unsure)). Sources: 04 C12.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:659` is the only writer; readers of specific keys not searched.

### CL-156

- Candidate: `tenant_oidc_group_grants` (read only by the one-off `IdentityMigration`)
- Label: UNKNOWN (map kind: OUT OF DATE). Sources: 10, 12, 15 #9.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/install/IdentityMigration.java:152`; drop once the migration is retired.

### CL-157

- Candidate: Old review-task API: `ReviewController`, `FindingReviewController`, `ReviewWorkflowService`, `FindingReviewService`, seven commands, seven use cases, `ReviewTask*` domain/persistence, events, beans, frontend client methods, table `review_tasks`, LV-REV-005
- Label: UNKNOWN (map kind: NOT CALLED (screens)). Sources: 05, 01 orchestration, 13b #1, 12.
- Evidence: No screen or tool calls them (map 05 search; `frontend/securedoc-ui/src/api/client.ts` only definitions). Bean definitions `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:316-337`. REST endpoints are reachable and bypass review rules (register LV-026), so removal also fixes a risk; external API callers cannot be ruled out. Touches `GlobalExceptionHandlerSafeMessagesTest:43`, `AuthorizationEndpointContractTest:25-28`. **Removed in 0143.**

### CL-158

- Candidate: `packageId` filter of `GET /review-items`
- Label: UNKNOWN (map kind: NOT CALLED (screens)). Sources: 05.
- Evidence: Prefer using it from `Review.tsx` (fixes LV-025) rather than removing it.

### CL-159

- Candidate: `findings.person_reason` (stored, not used for behaviour)
- Label: UNKNOWN (map kind: DOES NOTHING). Sources: 05.
- Evidence: Keep for queries or show it as the held reason (register LV-111).

### CL-160

- Candidate: `GET /api/v1/intake/watched-folder/observations`
- Label: UNKNOWN (map kind: NOT CALLED (screens)). Sources: 02 D4, ChatGPT section 6.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/WatchedFolderIntakeController.java:39-48`; no caller in frontend, test-tools or scripts. External API consumers may exist.

### CL-161

- Candidate: `POST /api/v1/intake/watched-folder/scan` = `POST /api/v1/platform-admin/watched-folder/scan`
- Label: UNKNOWN (map kind: DUPLICATE). Sources: 02 D5.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/WatchedFolderIntakeController.java:32-37`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformAdminController.java:57-62`; only `test-tools/intake-paths/intake-paths.mjs:639` uses the first.

### CL-162

- Candidate: `POST /packages/{id}/dashboard-hide` + `PackageDashboardVisibilityService` + `HidePackageFromDashboardUseCase`
- Label: UNKNOWN (map kind: NOT CALLED (screens)). Sources: 04 C5, 15 #4.
- Evidence: No product screen calls it; doc WORKFLOW_AND_LIFECYCLE.md section 7 "older screens do" is out of date (0117).

### CL-163

- Candidate: `/finalize` + `PackageFinalizationService` + `FinalizePackageUseCase` + `finalizePackage` client method (legacy approval, skips export and the 0107 check)
- Label: UNKNOWN (map kind: OUT OF DATE). Sources: 03 S5, 03 #14, 15 #5, 13a, 13b #1.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/PackageFinalizationService.java:54-115`; `frontend/securedoc-ui/src/api/client.ts:880-882` not called; test tools call it (`test-tools/install-proof/install-proof.mjs:537-538`, `test-tools/owner-run/owner-run.mjs:897-899`), so fix those first. Register: LV-031.

### CL-164

- Candidate: `GET /operations/reports/export` (old CSV) and old `/operations/dashboard` (used only for sensitive search)
- Label: UNKNOWN (map kind: NOT CALLED (product)). Sources: 11.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/OperationsController.java:120-185`; used by tests, `integration-reference/`, `test-tools/`; `frontend/securedoc-ui/src/studio/data.ts:258`. Move test tools to the tab exports first.

### CL-165

- Candidate: `TechnicalExceptionItem` "TECHNICAL_FAILURE" path and audit-based problem detail (for incidents before changelog 021)
- Label: UNKNOWN (map kind: IN USE (legacy data)). Sources: 11.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformHealthService.java:146-195`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/TechnicalExceptionQueryService.java:102-179`. Candidate once no pre-021 data exists.

### CL-166

- Candidate: `Set-TestReviewPolicy.ps1` (targeted the running app by default; `-BaseUrl` required since 0136)
- Label: UNKNOWN (map kind: NOT CALLED). Sources: 15 #11, 15 #8.
- Evidence: `test-tools/lexavault-acceptance/helpers/Common-Config.ps1:74`, `test-tools/lexavault-acceptance/helpers/Common-Config.ps1:78`. Keep only with a throwaway-stack guard (owner C5): done in 0136 (`test-tools/lexavault-acceptance/helpers/Set-TestReviewPolicy.ps1:37-38`, REGISTER LV-015).

### CL-167

- Candidate: Root and `scripts/testing` copies of `Test-LexaVault-OidcSessionContinuity.ps1` and `Test-LexaVault-UiFramework.ps1`
- Label: UNKNOWN (map kind: DUPLICATE). Sources: 14 #10.
- Evidence: Kept identical by `frontend/securedoc-ui/src/security/uiFrameworkContract.test.ts:39-45`, `frontend/securedoc-ui/src/security/uiFrameworkContract.test.ts:73-79`. The OIDC one is broken (register LV-057).

### CL-168

- Candidate: Two generations of rules for SSN, DOB, card and score run side by side (`detectSsns` vs `detectSsnsByShape` etc.)
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 01 rules.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:572`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:646`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:784`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:852` vs `@1f51b926:885`, `:362`, `@1f51b926:928`, `@1f51b926:1004`. Label rules can disagree; merging changes detection and needs the benchmark.

### CL-169

- Candidate: Four business-label lists with different contents, two Luhn, two ITIN checks, three OCR digit maps, several SSN/DOB label patterns (0130: one shared business-label list, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/BusinessIdentifierLabels.java`, for the rule readers and the AI-path check; `OptInPatternDetector`'s two lists remain: there a label competes as one kind among others.)
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 01 rules.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:87-89`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:453-457`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:100-103`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:341-345`, Luhn `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:1157` and `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java@1f51b926:785`.

### CL-170

- Candidate: Box-overlap and clamping helpers in four classes; dark-pixel test in two
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 01 OCR.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/vision/VisionPageReader.java:60-64`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:379-383`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HiddenNativeText.java:103-109`, `PageRouter.java:407-413,559-566`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java:273-294`.

### CL-171

- Candidate: `PageRouter.MIN_NATIVE_CHARS = 32` vs setting `min-native-characters`
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 01 OCR.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java:233` (register LV-196).
- Done in 0164: the constant is gone; the router reads the setting (`PageRouter.minNativeChars`).

### CL-172

- Candidate: Hashing helpers `hasPdfMagic` / `sha256(Path)` copied in scanner classes; SHA-256-of-stream in three more
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 02 D6.
- Evidence: `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/service/ScannerSimulatorService.java:349-383`, `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/service/PhysicalScannerAcquisitionAdapter.java:187-221`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:588-600`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/polling/HttpPollingSourceAdapter.java:91-108`. Relevant to the new fingerprint rule (one helper).

### CL-173

- Candidate: Stage list `('TEXT','FIND','REDACT')` in the lease adapter omits VISION, unlike the repository's list
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 03 #18.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/processing/JdbcPackageProcessingLeaseAdapter.java:122-123`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pipeline/JdbcPipelineJobRepository.java:594-600`. Harmless today.

### CL-174

- Candidate: Two stored-copy checksum checks
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 06.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/export/service/PackageDocumentExportService.java:282-307`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedDeliveryService.java:58-80`.

### CL-175

- Candidate: Capability list, entity-row creation, "one customer" lookups, "product licensed" rule, inactive-entity refusal, telemetry event list, demo ids
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 09.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/identity/EntitySlotStore.java:40-42`, `backend/securedoc-api/src/main/java/com/securedoc/install/DemoAppRecords.java:52-54`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/identity/EntitySlotStore.java:100-119`, `backend/securedoc-api/src/main/java/com/securedoc/install/DemoAppRecords.java:81-101`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/licensing/PlatformUsageMeter.java:99`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/ProductTelemetryController.java:31-38`, `backend/securedoc-api/src/main/resources/application.yml:117-119`.

### CL-176

- Candidate: Audit sentences and sensitive-type names copied between Java and the screen; dashboard system columns; business-impact rule; model-server probing; MDC key lists
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/AuditSentences.java:1`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/operations/service/DashboardColumnConfigurationService.java:25-34`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/operations/JpaOperationsReadAdapter.java:708-715`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/support/service/SupportIncidentQueryService.java:117-124`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/support/JdbcSupportIncidentSearchRepository.java:132-135`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformHealthService.java:216-275`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/monitoring/ModelServerCheck.java:71-123`. No test keeps the copies equal.

### CL-177

- Candidate: Client copy of the sensitive-name rule
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 08 #10.
- Evidence: `frontend/securedoc-ui/src/studio/admin/FieldsArea.tsx:41` vs `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/CaseFieldSettings.java:359`.

### CL-178

- Candidate: Frontend helpers: `humanize` x3, relative time x3, `everyText` x2, `durationText` x2 (different units), `isRecord` x2, month names x3, `STAGE_NAMES` two meanings, `ROLE_OPTIONS`/`ROLE_WORDS`, `BULK_WORDS` two meanings, capability tests spelled twice
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 13a, 13b #7.
- Evidence: `frontend/securedoc-ui/src/studio/data.ts:163-169`, `frontend/securedoc-ui/src/studio/admin/shared.tsx:312`, `frontend/securedoc-ui/src/studio/admin/integrationRules.ts:52`, `frontend/securedoc-ui/src/studio/support/supportRules.ts:161`, `frontend/securedoc-ui/src/studio/admin/adminRules.ts:42`, `frontend/securedoc-ui/src/studio/admin/platformRules.ts:49`, `frontend/securedoc-ui/src/studio/caseRules.ts:12-16`, `frontend/securedoc-ui/src/studio/data.ts:75-94`, `frontend/securedoc-ui/src/studio/rejectRules.ts:28-29`.

### CL-179

- Candidate: Five copies of the `settings.xml` step in workflows; CI runs four backend builds and five `npm ci`
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 14 #12, 14 #5.
- Evidence: `.github/workflows/ci.yml:50-67`, `.github/workflows/install-proof.yml:55-72`. A composite action would make one.

### CL-180

- Candidate: `getOperationalReports` accepts an old `{source,outcome}` shape no caller sends
- Label: UNKNOWN (map kind: DUPLICATE (in use)). Sources: 13b #7.
- Evidence: `frontend/securedoc-ui/src/api/client.ts:317`.

### CL-181

- Candidate: Data dictionary checked twice in CI
- Label: UNKNOWN (map kind: DUPLICATE (by design)). Sources: 14 #6.
- Evidence: `.github/workflows/ci.yml:73-86` (deliberate per `.github/workflows/ci.yml:74`).

### CL-182

- Candidate: `unrecorded-files-keep-hours` accepts up to 8760 h
- Label: UNKNOWN (map kind: OUT OF DATE). Sources: 09.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/UnrecordedFileSweepService.java:32-33`, `backend/securedoc-api/src/main/resources/application.yml:247`. Orphan files; owner Q2/Q17 caps are for exported copies, so unsure whether this must be capped.

### CL-183

- Candidate: `TechnicalFailureCode.REDACTION_VALUE_LEFT_ON_CHECKED_PAGE`, its LV-RED-002 mapping and its taxonomy sentence
- Label: SUPERSEDED (map kind: NOT CALLED). Sources: 01 (task 0131).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/exception/TechnicalFailureCode.java:62`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/error/LvErrorCodes.java:271`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/TechnicalFailureTaxonomy.java:70`. Task 0131 (owner) sends a value left on a finished page back to a person instead of failing the document, so nothing throws it. Search: `git grep -n REDACTION_VALUE_LEFT_ON_CHECKED_PAGE -- backend/*/src/main` → only these three. Incidents already stored may carry the code: keep the taxonomy sentence until they age out.

### CL-184

- Candidate: `tenant_lifecycle_policies.never_exported_hold_hours` with its check `ck_tenant_lifecycle_hold_hours` (72-168), `TenantLifecyclePolicy.neverExportedHoldHours` and `MIN_/DEFAULT_/MAX_NEVER_EXPORTED_HOLD_HOURS`, the entity and adapter mapping, and the `PolicyHistory` change line "Stopped cases kept for"
- Label: STORED_VALUE (map kind: DOES NOTHING). Sources: 07, 12 (task 0141).
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/TenantLifecyclePolicy.java:16,22-23,28,40-44`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaTenantLifecyclePolicyRepositoryAdapter.java:32`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/PolicyHistory.java:156-158`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/business/admin/BusinessAdminConfigurationService.java:416,433`. Since task 0141 (owner Q2) no decision reads it: a case not delivered has no deletion time, and the API keeps the stored value on save (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/BusinessAdminController.java:154-159`). Removing it needs a migration (column and check) and the owner's OK.

### CL-185

- Candidate: REST fields `neverExportedHoldHours` on `UpdateLifecyclePolicyRequest` (accepted, ignored) and `neverExportedHoldHours`, `minimumNeverExportedHoldHours`, `maximumNeverExportedHoldHours` on `BusinessAdminConfigurationResponse.LifecyclePolicyResponse`; the UI type fields
- Label: CONTRACT (map kind: DOES NOTHING). Sources: 07, 13b #6 (task 0141).
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/dto/UpdateLifecyclePolicyRequest.java:7`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/dto/BusinessAdminConfigurationResponse.java:97,103-104`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/BusinessAdminController.java:210-214`, `frontend/securedoc-ui/src/types/index.ts:97,103-104`. No screen reads them since 0141 (`git grep -n neverExportedHoldHours -- frontend/securedoc-ui/src` -> only the type). REST contract: check outside callers.

### CL-186

- Candidate: `OperationalNotices.Sources.needsIt`
- Label: DOES_NOTHING (map kind: DOES NOTHING). Sources: 11 (task 0141).
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/OperationalNotices.java:56-57` (record component), `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/OperationalNotices.java:83` (filled with `exports::needsItGroups`). Its reader, the `export.cases-need-it` (`EXPORTS_NEED_IT`) event, was removed in 0141; `git grep -n "needsIt()" -- backend` finds nothing. `ExportJobService.needsItGroups` itself stays in use (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/pipeline/ExportJobController.java:83`).

### CL-187

- Candidate: `ProcessingIncidentService.markInvestigationHoldReleased`
- Label: DEAD (map kind: NOT CALLED). Sources: 11 (task 0141).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/ProcessingIncidentService.java:203`; `git grep -n markInvestigationHoldReleased -- backend` -> the declaration only. Its only caller, the Support action RELEASE_HOLD, was removed in 0141.

### CL-188

- Candidate: Audit actions `RETENTION_HOLD_RELEASED` and `UNDELIVERED_CASE_STOPPED`, no longer written since task 0141
- Label: STORED_VALUE (map kind: NOT CALLED). Sources: 11 (task 0141).
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/audit/AuditAction.java:33,36`; still read for older rows: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/AuditSentences.java:51,53`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/AppendixDetailAllowList.java:42-43`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/AuditController.java:77`. Older audit rows hold them, so they stay while such rows can be shown.

### CL-189

- Candidate: the rule readers replaced by task 0162: `LocalRuleBasedDetectionAdapter` `detectSsns`, `detectSsnsByShape`, `detectDatesOfBirth`, `detectDatesByShape`, `detectCreditCards`, `detectCardsByShape`, `detectCreditScores`, `detectScoresByLabel` and their patterns; `OptInPatternDetector.detect` and its label binding (the MICR check-line part stays in use); `LockedItemDetector` (whole class).
- Label: DEAD (map kind: NOT CALLED). Sources: 01 (task 0162).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:362-372` (`detectInPage` calls only email, phone, `OptInPatternDetector.detectCheckLinesOnly` and `OwnLabelRuleReader.detect`); `git grep -n "lockedItems\|optInPatterns.detect(" -- backend/*/src/main` finds no caller. `LockedItemDetectorTest` still tests the class directly. `LRB.validate` and `LRB.ownLabelOnLine` (AI path, 0163) still use some of the old patterns.

### CL-190

- Candidate: the stored purpose value `DOCUMENT_STORE_DELIVERY` (`integration_connections.purpose`), which since R27-C2 means "main destination": a document store or an entity's own folder (FILE_SHARE).
- Label: STORED_VALUE (map kind: OUT OF DATE). Sources: 06 (R27-C2; design chat 18 Dec 08:29: the stored value stays for now, renaming it isn't worth a migration in that item).
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/integration/IntegrationConnection.java:307-314` (`isMainDestinationFolder`, `isMainDestination`); the partial unique index `uk_integration_connection_enabled_document_store` and the frontend's `IntegrationPurpose` use the value.
- Removal: a migration renaming the value (data, index and check), the enum and the frontend type together; code and screens already say "main destination".
