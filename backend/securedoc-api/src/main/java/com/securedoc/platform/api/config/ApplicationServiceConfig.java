package com.securedoc.platform.api.config;

import com.securedoc.platform.application.audit.RequestActorDisplayName;
import com.securedoc.platform.application.storage.ProcessingStorageConfigurationService;
import com.securedoc.platform.application.business.admin.BusinessAdminConfigurationService;
import com.securedoc.platform.application.port.out.ReportingConfigurationRepository;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.port.out.PackageLifecycleRepository;
import com.securedoc.platform.application.port.out.PackageExportRecordRepository;
import com.securedoc.platform.application.intake.watched.WatchedFolderIntakeService;
import com.securedoc.platform.application.intake.external.ExternalIntakeService;
import com.securedoc.platform.application.intake.polling.PollingIntakeService;
import com.securedoc.platform.application.intake.external.ExternalIntakeMaintenanceService;
import com.securedoc.platform.application.port.out.WatchedFolderSourcePort;
import com.securedoc.platform.application.port.out.WatchedFolderLeasePort;
import com.securedoc.platform.application.port.out.IntakeObservationRepository;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.ExternalIntakeRepository;
import com.securedoc.platform.application.port.out.PdfIntakeValidationPort;
import com.securedoc.platform.application.port.out.PollingRunRepository;
import com.securedoc.platform.application.port.out.PollingSourcePort;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.integration.DocumentStoreConnectionTestService;
import com.securedoc.platform.application.routing.service.RoutingRuleService;
import com.securedoc.platform.application.routing.service.DerivedRoutingService;
import com.securedoc.platform.application.routing.service.DerivedDeliveryService;
import com.securedoc.platform.application.routing.service.DerivedConnectionTestService;
import com.securedoc.platform.application.port.in.ProcessDerivedRoutingUseCase;
import com.securedoc.platform.application.port.out.RoutingRuleRepository;
import com.securedoc.platform.application.port.out.DerivedDeliveryRepository;
import com.securedoc.platform.application.port.out.RoutingMarkerDetectionPort;
import com.securedoc.platform.application.port.out.DerivedPdfBuilderPort;
import com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort;
import com.securedoc.platform.application.port.out.DocumentStoreConnectionTestPort;
import com.securedoc.platform.infrastructure.intake.WatchedFolderProperties;
import com.securedoc.platform.application.port.in.CreatePackageUseCase;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.audit.service.AuditQueryService;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.in.ExtractDocumentTextUseCase;
import com.securedoc.platform.application.port.in.FailDocumentProcessingUseCase;
import com.securedoc.platform.application.port.in.GetPackageQuery;
import com.securedoc.platform.application.port.in.HidePackageFromDashboardUseCase;
import com.securedoc.platform.application.port.in.GetReviewPagePreviewQuery;
import com.securedoc.platform.application.port.in.StartManualFallbackUseCase;
import com.securedoc.platform.application.port.in.GetManualFallbackQuery;
import com.securedoc.platform.application.port.in.AddManualRedactionRegionUseCase;
import com.securedoc.platform.application.port.in.RemoveManualRedactionRegionUseCase;
import com.securedoc.platform.application.port.in.GetManualFallbackPagePreviewQuery;
import com.securedoc.platform.application.port.in.SubmitManualFallbackUseCase;
import com.securedoc.platform.application.port.in.ListPackagesQuery;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.in.StartDocumentProcessingUseCase;
import com.securedoc.platform.application.port.in.StartPackageProcessingUseCase;
import com.securedoc.platform.application.port.in.SubmitPackageUseCase;
import com.securedoc.platform.application.port.in.TriggerPackageProcessingUseCase;
import com.securedoc.platform.application.port.in.ReprocessPackageUseCase;
import com.securedoc.platform.application.port.in.GetTechnicalExceptionQuery;
import com.securedoc.platform.application.port.in.RetryTechnicalFailureUseCase;
import com.securedoc.platform.application.port.in.ApproveFinalDeliveryUseCase;
import com.securedoc.platform.application.port.in.UploadDocumentUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.AuditPort;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageDashboardVisibilityPort;
import com.securedoc.platform.application.port.out.OperationsReadPort;
import com.securedoc.platform.application.port.out.DashboardColumnSettingsRepository;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
import com.securedoc.platform.application.port.out.ProcessingLockPort;
import com.securedoc.platform.application.port.out.ProcessingIncidentRepository;
import com.securedoc.platform.application.port.out.SupportIncidentSearchRepository;
import com.securedoc.platform.application.port.out.CasePrimaryIdentifierLookup;
import com.securedoc.platform.application.routing.service.DerivedDeliveryAttentionQuery;
import com.securedoc.platform.application.port.out.ProcessingFingerprintProvider;
import com.securedoc.platform.application.port.out.ReviewTaskRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.RedactionVerificationPort;
import com.securedoc.platform.application.port.out.ReviewPageRenderPort;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.branding.BrandingConfigurationRepository;
import com.securedoc.platform.application.branding.BrandingService;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.AccessRequestRepository;
import com.securedoc.platform.application.port.out.VaultEntryRepository;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.extraction.service.TextExtractionService;
import com.securedoc.platform.application.redaction.service.DocumentRedactionService;
import com.securedoc.platform.application.resilience.ResilientSensitiveContentAnalysisPort;
import com.securedoc.platform.application.resilience.TenantRoutingSensitiveContentAnalysisPort;
import com.securedoc.platform.application.resilience.SelectiveRetryExecutor;
import com.securedoc.platform.application.review.service.FindingReviewService;
import com.securedoc.platform.application.review.service.FocusedReviewService;
import com.securedoc.platform.application.review.service.ReviewFoundTextReader;
import com.securedoc.platform.application.review.service.ReviewWorkflowService;
import com.securedoc.platform.application.review.service.ReviewPagePreviewService;
import com.securedoc.platform.application.manual.service.ManualFallbackService;
import com.securedoc.platform.application.manual.service.ManualFallbackPagePreviewService;
import com.securedoc.platform.application.processing.service.DocumentProcessingService;
import com.securedoc.platform.application.processing.service.PackageFinalizationService;
import com.securedoc.platform.application.processing.service.PackageProcessingService;
import com.securedoc.platform.application.processing.service.PackageProcessingRecoveryService;
import com.securedoc.platform.application.processing.service.TriggerPackageProcessingService;
import com.securedoc.platform.application.operations.service.OperationsQueryService;
import com.securedoc.platform.application.operations.service.PackageDashboardVisibilityService;
import com.securedoc.platform.application.operations.service.DashboardColumnConfigurationService;
import com.securedoc.platform.application.export.service.PackageDocumentExportService;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.lifecycle.service.ReprocessPackageService;
import com.securedoc.platform.application.lifecycle.service.FinalDeliveryApprovalService;
import com.securedoc.platform.application.technical.service.TechnicalExceptionQueryService;
import com.securedoc.platform.application.technical.service.RetryTechnicalFailureService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.application.support.service.SupportIncidentQueryService;
import com.securedoc.platform.application.support.service.SupportIncidentActionService;
import com.securedoc.platform.application.port.in.ExportPackageDocumentsUseCase;
import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DeliverySubmissionRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.vault.service.ArtifactAccessService;
import com.securedoc.platform.application.vault.service.VaultService;
import com.securedoc.platform.application.service.CapabilityEnforcementService;
import com.securedoc.platform.application.service.CreatePackageService;
import com.securedoc.platform.application.service.GetPackageQueryService;
import com.securedoc.platform.application.service.ListPackagesQueryService;
import com.securedoc.platform.application.service.SubmitPackageService;
import com.securedoc.platform.application.service.TenantContextService;
import com.securedoc.platform.application.service.UploadDocumentService;
import com.securedoc.platform.ai.analysis.LocalHeuristicSensitiveContentAnalysisAdapter;
import com.securedoc.platform.ai.analysis.AiNotConfiguredAnalysisAdapter;
import com.securedoc.platform.ai.analysis.AiServerPoolSensitiveContentAnalysisAdapter;
import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.api.processing.InProcessPackageProcessingDispatcher;
import com.securedoc.platform.api.processing.PackageProcessingDispatchLease;
import com.securedoc.platform.api.storage.ProcessingStorageNodeReadiness;
import com.securedoc.platform.api.observability.MdcTaskDecorator;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.resilience.TechnicalResilienceProperties;
import com.securedoc.platform.worker.processing.ProcessingWorkCoordinator;
import com.securedoc.platform.worker.processing.ProcessingWorker;
import com.securedoc.platform.worker.processing.ProcessingWorkerConfig;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Wires application services with infrastructure adapters.
 * Application classes remain framework-free — Spring instantiation happens here at the edge.
 */
@Configuration
public class ApplicationServiceConfig {

    /** Task 0338: test runs only; false (with a licence for tests) keeps the vision model off the finished file. */
    public static final String FINAL_CHECK_VISION = "securedoc.test.final-check-vision.enabled";

    /** Task 0338: off only while the property is false and the licence is one for tests, asked at each check. */
    static java.util.function.BooleanSupplier finalCheckVisionOff(boolean property,
                                                                  java.util.function.BooleanSupplier licenceForTests) {
        return () -> !property && licenceForTests.getAsBoolean();
    }

    /**
     * Task 0317: the kinds list, checked at startup against the finders and proof checks this release holds, with the
     * switch on and off (a broken list refuses startup either way). With the switch on the rules read their kind facts
     * from it; off, they keep their built-in facts.
     */
    @Bean
    public com.securedoc.platform.domain.kinds.KindsList kindsList(
            @org.springframework.beans.factory.annotation.Value(
                    "${" + com.securedoc.platform.domain.kinds.KindsList.SWITCH + ":"
                            + com.securedoc.platform.domain.kinds.KindsList.ON_UNLESS_SET + "}") boolean kindsListEnabled) {
        var list = com.securedoc.platform.application.detection.kinds.KindsListCheck.verify(
                com.securedoc.platform.domain.kinds.KindsList.builtIn());
        // Owner 9 Dec 16:14: with the switch on nothing is locked and a new entity starts from the suggested settings.
        com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(kindsListEnabled);
        org.slf4j.LoggerFactory.getLogger(ApplicationServiceConfig.class).info(
                "KINDS_LIST version={} kinds={} presets={} switch={}", list.version(), list.kinds().size(),
                list.presets().size(), kindsListEnabled ? "on" : "off");
        return list;
    }

    @Bean
    public BrandingService brandingService(BrandingConfigurationRepository brandingConfigurationRepository,
                                           TenantRepository tenantRepository,
                                           AuditService auditService) {
        return new BrandingService(brandingConfigurationRepository, tenantRepository, auditService);
    }

    @Bean
    public ProcessingStorageConfigurationService processingStorageConfigurationService(
            ProcessingStorageConfigurationRepository repository,
            TenantRepository tenantRepository) {
        return new ProcessingStorageConfigurationService(repository, tenantRepository);
    }

    @Bean
    public TenantContextService tenantContextService(TenantRepository tenantRepository) {
        return new TenantContextService(tenantRepository);
    }

    @Bean
    public ProcessingFingerprintProvider processingFingerprintProvider(
            Environment environment) {
        return (tenantId, packageId) -> {
            Map<String, String> fingerprint = new LinkedHashMap<>();
            putIfPresent(fingerprint, "applicationVersion", environment.getProperty("securedoc.build.version", "0.1.0-SNAPSHOT"));
            putIfPresent(fingerprint, "aiProvider", environment.getProperty("securedoc.ai.provider"));
            putIfPresent(fingerprint, "aiModel", environment.getProperty("securedoc.ai.model"));
            putIfPresent(fingerprint, "profile", environment.getProperty("spring.profiles.active", "default"));
            // Task 0117: the Document intelligence snapshot is retired; the fingerprint is the build and AI settings.
            return Map.copyOf(fingerprint);
        };
    }

    @Bean
    public ProductTelemetryService productTelemetryService(
            @org.springframework.beans.factory.annotation.Value("${securedoc.product-telemetry.mode:OFF}") String mode,
            @org.springframework.beans.factory.annotation.Value("${securedoc.product-telemetry.installation-id:}") String installationId,
            @org.springframework.beans.factory.annotation.Value("${securedoc.product-telemetry.application-version:unknown}") String applicationVersion) {
        return new ProductTelemetryService(mode, installationId, applicationVersion);
    }

    @Bean
    public ProcessingIncidentService processingIncidentService(ProcessingIncidentRepository processingIncidentRepository,
                                                               ProcessingFingerprintProvider processingFingerprintProvider,
                                                               ProductTelemetryService productTelemetryService,
                                                               com.securedoc.platform.api.error.EntityFailures entityFailures) {
        return new ProcessingIncidentService(processingIncidentRepository, processingFingerprintProvider,
                productTelemetryService)
                // Task 0150: the failure line also says what really happened (type, SQLSTATE, table, correlation).
                // Task 0271: recorded with the case's entity, for that entity's Support page only.
                .withEntityFailureReferences((tenant, code, technical) -> entityFailures.record(
                        new com.securedoc.platform.api.error.LvPlatformCode(code, technical), tenant));
    }

    /** Task 0271: which entity each recorded failure belongs to (one per server, like the failure log). */
    @Bean
    public com.securedoc.platform.api.error.EntityFailures entityFailures() {
        return new com.securedoc.platform.api.error.EntityFailures();
    }



    @Bean
    public SupportIncidentActionService supportIncidentActionService(
            ProcessingIncidentRepository processingIncidentRepository,
            PackageLifecycleService packageLifecycleService,
            ProcessingIncidentService processingIncidentService,
            RetryTechnicalFailureService retryTechnicalFailureUseCase,
            AuditService auditService,
            ProductTelemetryService productTelemetryService) {
        return new SupportIncidentActionService(processingIncidentRepository, packageLifecycleService,
                processingIncidentService, retryTechnicalFailureUseCase, auditService, productTelemetryService);
    }

    @Bean
    public SupportIncidentQueryService supportIncidentQueryService(
            SupportIncidentSearchRepository supportIncidentSearchRepository,
            ProcessingIncidentRepository processingIncidentRepository,
            PackageLifecycleRepository packageLifecycleRepository,
            DocumentRepository documentRepository) {
        return new SupportIncidentQueryService(supportIncidentSearchRepository, processingIncidentRepository,
                packageLifecycleRepository, documentRepository);
    }

    /** Task 0154: the scans waiting for IT as each Scan Bridge reports them (in memory; not known until reported). */
    @Bean
    public com.securedoc.platform.application.intake.external.ScannerAttentionReports scannerAttentionReports(
            IntegrationConnectionService integrationConnectionService) {
        return new com.securedoc.platform.application.intake.external.ScannerAttentionReports(integrationConnectionService);
    }

    @Bean
    public IntegrationConnectionService integrationConnectionService(
            IntegrationConnectionRepository integrationConnectionRepository,
            AuditService auditService,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones,
            com.securedoc.platform.application.port.out.DestinationProfilePort destinationProfiles,
            com.securedoc.platform.application.port.out.SecretReferenceRule secretReferences, com.securedoc.platform.infrastructure.intake.WatchedFolderPaths watchedFolderPaths) {
        return new IntegrationConnectionService(integrationConnectionRepository, auditService).withWatchedFolderPaths(watchedFolderPaths)
                .withEntityTimeZones(entityTimeZones)
                .withDestinationProfiles(destinationProfiles)
                .withSecretReferences(secretReferences);
    }

    @Bean
    public com.securedoc.platform.application.integration.DraftConnectionTestService draftConnectionTestService(
            IntegrationConnectionService integrationConnectionService,
            org.springframework.beans.factory.ObjectProvider<DocumentStoreConnectionTestPort> documentStoreConnectionTestPort,
            PollingSourcePort pollingSourcePort,
            DerivedDestinationDeliveryPort derivedDestinationDeliveryPort,
            AuditService auditService) {
        return new com.securedoc.platform.application.integration.DraftConnectionTestService(integrationConnectionService,
                documentStoreConnectionTestPort.getIfAvailable(), pollingSourcePort, derivedDestinationDeliveryPort,
                new com.securedoc.platform.application.integration.OutboundAddressGuard(), auditService);
    }

    @Bean
    @ConditionalOnProperty(name = "securedoc.delivery.type", havingValue = "document-store")
    public DocumentStoreConnectionTestService documentStoreConnectionTestService(
            IntegrationConnectionService integrationConnectionService,
            DocumentStoreConnectionTestPort documentStoreConnectionTestPort,
            AuditService auditService) {
        return new DocumentStoreConnectionTestService(integrationConnectionService, documentStoreConnectionTestPort, auditService);
    }

    /** Task 0111: cases without documents are closed as expired after this many days (default 7). */
    @Bean
    public com.securedoc.platform.application.lifecycle.service.EmptyCaseExpiryService emptyCaseExpiryService(
            PackageRepository packageRepository, AuditService auditService,
            PackageDashboardVisibilityPort packageDashboardVisibilityPort,
            com.securedoc.platform.application.casepage.CasePageSettingsService casePageSettings) {
        // Task 0108: each entity's own time (Cases page settings); securedoc.cases.empty-case-expiry-days is the default.
        return new com.securedoc.platform.application.lifecycle.service.EmptyCaseExpiryService(packageRepository,
                packageDashboardVisibilityPort, auditService, casePageSettings::emptyCaseExpiry,
                casePageSettings::shortestEmptyCaseExpiry);
    }

    @Bean
    public ExternalIntakeMaintenanceService externalIntakeMaintenanceService(
            ExternalIntakeRepository externalIntakeRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            com.securedoc.platform.application.port.out.ErasurePort erasure,
            AuditService auditService,
            PackageDashboardVisibilityPort packageDashboardVisibilityPort,
            com.securedoc.platform.application.intake.batch.HeldBatchJoiner heldBatchJoiner,
            PackageLifecycleService packageLifecycleService) {
        return new ExternalIntakeMaintenanceService(externalIntakeRepository, packageRepository,
                artifactRepository, erasure, auditService).withDashboardVisibility(packageDashboardVisibilityPort)
                .withHeldBatches(heldBatchJoiner).withCancelledCases(packageLifecycleService::recordCancelled);
    }

    /** Task 0104: a machine intake for a contract with an open case joins it once all its documents have arrived. */
    @Bean
    public com.securedoc.platform.application.intake.batch.HeldBatchJoiner heldBatchJoiner(
            com.securedoc.platform.application.port.out.CaseBatchStore caseBatchStore,
            com.securedoc.platform.application.intake.batch.CaseBatchIntake caseBatchIntake,
            PackageRepository packageRepository, ArtifactRepository artifactRepository,
            com.securedoc.platform.application.port.out.StoragePort storagePort,
            com.securedoc.platform.application.port.out.ErasurePort erasure,
            PackageDashboardVisibilityPort packageDashboardVisibilityPort,
            PackageProcessingDispatcher packageProcessingDispatcher,
            PackageLifecycleService packageLifecycleService) {
        return new com.securedoc.platform.application.intake.batch.HeldBatchJoiner(caseBatchStore, caseBatchIntake,
                packageRepository, artifactRepository, storagePort, erasure, packageDashboardVisibilityPort,
                packageProcessingDispatcher).withCancelledCases(packageLifecycleService::recordCancelled);
    }

    @Bean
    public ExternalIntakeService externalIntakeService(
            TenantRedactionPolicyRepository tenantRedactionPolicyRepositoryForDuplicates,
            com.securedoc.platform.application.intake.CaseInstructionsService caseInstructionsService,
            com.securedoc.platform.application.port.out.IntakeRefusalPort intakeRefusals,
            IntegrationConnectionService integrationConnectionService,
            ExternalIntakeRepository externalIntakeRepository,
            PackageRepository packageRepository,
            CreatePackageUseCase createPackageUseCase,
            UploadDocumentUseCase uploadDocumentUseCase,
            SubmitPackageUseCase submitPackageUseCase,
            PackageProcessingDispatcher packageProcessingDispatcher,
            ChecksumPort checksumPort,
            PdfIntakeValidationPort pdfIntakeValidationPort,
            com.securedoc.platform.application.port.out.PdfDecryptionPort pdfDecryptionPort,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            com.securedoc.platform.application.port.out.PackageRejectionRepository packageRejectionRepository,
            AuditService auditService,
            ExternalIntakeMaintenanceService maintenanceService,
            RequestActorDisplayName requestActorDisplayName,
            com.securedoc.platform.application.intake.batch.CaseBatchIntake caseBatchIntake,
            com.securedoc.platform.application.intake.batch.HeldBatchJoiner heldBatchJoiner) {
        return new ExternalIntakeService(integrationConnectionService, externalIntakeRepository, packageRepository,
                createPackageUseCase, uploadDocumentUseCase, submitPackageUseCase, packageProcessingDispatcher,
                checksumPort, pdfIntakeValidationPort, auditService, maintenanceService, requestActorDisplayName)
                .withPdfDecryption(pdfDecryptionPort).withRejections(packageRejectionRepository)
                .withCaseFields(caseFields).withRefusals(intakeRefusals).withInstructions(caseInstructionsService)
                .withBatches(caseBatchIntake, heldBatchJoiner,
                        (tenant, fields) -> caseFields.resolveOrCreate(tenant, fields).businessRecordId().value(),
                        caseFields::contractKeys)
                .withDuplicateSetting(acceptsDuplicates(tenantRedactionPolicyRepositoryForDuplicates));
    }

    /**
     * Task 0223: the entity's "Accept duplicate documents", read at each arrival (a Business Admin change applies to the
     * next drop or request). No stored policy: the default, on.
     */
    /** Task 0227: the entity's "Accept a drop folder name used before", read at each drop. No stored policy: on. */
    static java.util.function.Predicate<com.securedoc.platform.domain.identity.TenantId> acceptsRepeatedDropNames(
            TenantRedactionPolicyRepository policies) {
        return tenant -> policies.findByTenantId(tenant)
                .map(com.securedoc.platform.domain.business.TenantRedactionPolicy::acceptRepeatedDropNames).orElse(true);
    }

    static java.util.function.Predicate<com.securedoc.platform.domain.identity.TenantId> acceptsDuplicates(
            TenantRedactionPolicyRepository policies) {
        return tenant -> policies.findByTenantId(tenant)
                .map(com.securedoc.platform.domain.business.TenantRedactionPolicy::acceptDuplicateDocuments).orElse(true);
    }

    @Bean
    public PollingIntakeService pollingIntakeService(
            com.securedoc.platform.application.port.out.IntakeRefusalPort intakeRefusals,
            IntegrationConnectionService integrationConnectionService,
            PollingRunRepository pollingRunRepository,
            PollingSourcePort pollingSourcePort,
            ExternalIntakeService externalIntakeService,
            AuditService auditService,
            IntakeLicence intakeLicence,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones,
            com.securedoc.platform.application.intake.IntakeGate intakeGate) {
        return new PollingIntakeService(integrationConnectionService, pollingRunRepository, pollingSourcePort,
                externalIntakeService, auditService).withLicence(intakeLicence).withEntityTimeZones(entityTimeZones)
                .withGate(intakeGate).withRefusals(intakeRefusals);
    }

    /** Task 0308 (R11): migration work lists, fetched on {@code migrationTaskExecutor} by {@code MigrationListScheduler}. */
    @Bean
    public com.securedoc.platform.application.intake.migration.MigrationListService migrationListService(
            com.securedoc.platform.application.port.out.MigrationListRepository migrationLists,
            IntegrationConnectionService integrationConnectionService,
            com.securedoc.platform.application.port.out.SourceIntakeTypes sourceIntakeTypes,
            TenantRepository tenantRepository,
            com.securedoc.platform.application.intake.migration.WorkListReaderPort workListReader,
            com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort discovery,
            PollingSourcePort pollingSourcePort,
            PollingIntakeService pollingIntakeService,
            AuditService auditService,
            IntakeLicence intakeLicence,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones,
            com.securedoc.platform.application.intake.IntakeGate intakeGate,
            @org.springframework.beans.factory.annotation.Qualifier("migrationTaskExecutor")
            org.springframework.core.task.TaskExecutor migrationTaskExecutor) {
        return new com.securedoc.platform.application.intake.migration.MigrationListService(migrationLists,
                integrationConnectionService, sourceIntakeTypes, tenantRepository, workListReader, discovery,
                pollingSourcePort, pollingIntakeService, auditService, java.time.Clock.systemUTC())
                .withExecutor(migrationTaskExecutor).withLicence(intakeLicence).withEntityTimeZones(entityTimeZones)
                .withGate(intakeGate);
    }

    /**
     * Task 0308: where work-list rows are fetched. Each list takes at most its own "at a time" (10 at most); a full
     * queue runs the fetch on the scheduler's thread rather than dropping a claimed row.
     */
    @Bean(name = "migrationTaskExecutor")
    public ThreadPoolTaskExecutor migrationTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("migration-list-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.initialize();
        return executor;
    }

    @Bean
    public CapabilityEnforcementService capabilityEnforcementService() {
        return new CapabilityEnforcementService();
    }

    /** The current request's display name for audit records (task 0016); filled by RequestContextResolver. */
    @Bean
    public RequestActorDisplayName requestActorDisplayName() {
        return new RequestActorDisplayName();
    }

    @Bean
    public AuditService auditService(AuditPort auditPort, RequestActorDisplayName requestActorDisplayName) {
        return new AuditService(auditPort, requestActorDisplayName);
    }

    @Bean
    public AuditQueryService auditQueryService(AuditQueryPort auditQueryPort) {
        return new AuditQueryService(auditQueryPort);
    }

    @Bean
    public BusinessAdminConfigurationService businessAdminConfigurationService(
            com.securedoc.platform.application.casefields.CaseFieldSettings caseFieldSettings,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            TenantLifecyclePolicyRepository tenantLifecyclePolicyRepository,
            ReportingConfigurationRepository reportingConfigurationRepository,
            AuditService auditService,
            com.securedoc.platform.application.port.out.ListKindSettings listKindSettings,
            AuditQueryPort auditQueryPort,
            @org.springframework.beans.factory.annotation.Value(
                    "${" + com.securedoc.platform.domain.kinds.KindsList.SWITCH + ":"
                            + com.securedoc.platform.domain.kinds.KindsList.ON_UNLESS_SET + "}") boolean kindsListEnabled) {
        // Task 0317: the data-only kinds of the kinds list are switched by key, only with the kinds-list switch on.
        // Task 0322 Q2: the audit history tells settings kept at upgrade (changelog 121) from a person's save.
        return new BusinessAdminConfigurationService(
                caseFieldSettings, tenantRedactionPolicyRepository, tenantLifecyclePolicyRepository,
                reportingConfigurationRepository, auditService).withListKinds(listKindSettings, kindsListEnabled)
                .withAuditQuery(auditQueryPort);
    }

    /** Task 0079. */
    @Bean
    public com.securedoc.platform.application.intake.BulkSourceService bulkSourceService(
            com.securedoc.platform.application.port.out.BulkSourceRepository bulkSourceRepository,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones, AuditService auditService) {
        return new com.securedoc.platform.application.intake.BulkSourceService(bulkSourceRepository, entityTimeZones,
                auditService, java.time.Clock.systemUTC());
    }

    /** Task 0073. */
    @Bean
    public com.securedoc.platform.application.intake.CasePriorityService casePriorityService(
            com.securedoc.platform.application.port.out.CasePriorityRepository casePriorityRepository,
            PackageRepository packageRepository, AuditService auditService,
            com.securedoc.platform.application.intake.BulkSourceService bulkSourceService) {
        return new com.securedoc.platform.application.intake.CasePriorityService(casePriorityRepository, packageRepository,
                auditService).withBulk(bulkSourceService);
    }

    /** Task 0065. */
    @Bean
    public com.securedoc.platform.application.intake.CaseInstructionsService caseInstructionsService(
            com.securedoc.platform.application.port.out.CaseInstructionsRepository caseInstructionsRepository,
            StoragePort storagePort, PackageRepository packageRepository,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            com.securedoc.platform.application.port.out.PackageLifecycleRepository packageLifecycleRepository,
            com.securedoc.platform.application.port.out.TransactionPort transactionPort, AuditService auditService) {
        return new com.securedoc.platform.application.intake.CaseInstructionsService(caseInstructionsRepository, storagePort,
                packageRepository, tenantRedactionPolicyRepository, packageLifecycleRepository, transactionPort, auditService);
    }

    /** Task 0307 (R12): each intake source is Live or Migration (Admin, Integrations; audited). */
    @Bean
    public com.securedoc.platform.application.intake.type.SourceIntakeTypeService sourceIntakeTypeService(
            IntegrationConnectionRepository integrationConnectionRepository,
            com.securedoc.platform.application.port.out.SourceIntakeTypes sourceIntakeTypes, AuditService auditService) {
        return new com.securedoc.platform.application.intake.type.SourceIntakeTypeService(integrationConnectionRepository,
                sourceIntakeTypes, auditService);
    }

    @Bean
    public CreatePackageUseCase createPackageUseCase(
            com.securedoc.platform.application.intake.CaseInstructionsService caseInstructionsService,
            org.springframework.transaction.PlatformTransactionManager transactionManager,
            com.securedoc.platform.application.intake.CasePriorityService casePriorityService,
            TenantContextService tenantContextService,
            CapabilityEnforcementService capabilityEnforcementService,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            IntakeLicence intakeLicence,
            PackageRepository packageRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            com.securedoc.platform.application.port.out.CaseBatchStore caseBatchStore,
            com.securedoc.platform.application.port.out.SourceIntakeTypes sourceIntakeTypes) {
        return new CreatePackageService(
                tenantContextService, capabilityEnforcementService, caseFields, intakeLicence,
                packageRepository, eventPublisher, auditService).withPriorities(casePriorityService)
                .withInstructions(caseInstructionsService)
                // Task 0104: the contract's keyed fingerprint stays with the case after its values are erased.
                .withContractKeys(caseBatchStore)
                // Task 0307 (R12): the case keeps its source's intake type (LIVE or MIGRATION).
                .withSourceIntakeTypes(sourceIntakeTypes)
                // Task 0061: the case's values and the case are stored together or not at all.
                .withUnit(new CreatePackageService.Unit() {
                    private final org.springframework.transaction.support.TransactionTemplate template =
                            new org.springframework.transaction.support.TransactionTemplate(transactionManager);
                    @Override
                    public <T> T run(java.util.function.Supplier<T> work) {
                        return template.execute(status -> work.get());
                    }
                });
    }

    @Bean
    public WatchedFolderIntakeService watchedFolderIntakeService(
            TenantRedactionPolicyRepository tenantRedactionPolicyRepositoryForDuplicates,
            WatchedFolderSourcePort sourcePort,
            WatchedFolderLeasePort watchedFolderLeasePort,
            IntakeObservationRepository observationRepository,
            PackageRepository packageRepository,
            CreatePackageUseCase createPackageUseCase,
            UploadDocumentUseCase uploadDocumentUseCase,
            SubmitPackageUseCase submitPackageUseCase,
            PackageProcessingDispatcher packageProcessingDispatcher,
            AuditService auditService,
            WatchedFolderProperties properties,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            IntakeLicence intakeLicence,
            com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService watchedFolderSettings,
            com.securedoc.platform.application.intake.IntakeGate intakeGate,
            PdfIntakeValidationPort pdfIntakeValidationPort,
            PackageDashboardVisibilityPort packageDashboardVisibilityPort,
            com.securedoc.platform.application.intake.batch.CaseBatchIntake caseBatchIntake,
            PackageLifecycleService packageLifecycleService) {
        return new WatchedFolderIntakeService(sourcePort, watchedFolderLeasePort, observationRepository, packageRepository,
                createPackageUseCase, uploadDocumentUseCase, submitPackageUseCase,
                packageProcessingDispatcher, auditService,
                Duration.ofMinutes(Math.max(0, properties.getIncompleteVisibilityMinutes())),
                Duration.ofMillis(Math.max(1000L, properties.getStaleClaimAfterMs())),
                tenant -> watchedFolderSettings.sensitivityLevel(tenant,
                        com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService.INSTALLED_FOLDER)).withLicence(intakeLicence)
                .withGate(intakeGate).withCaseFields(caseFields)
                .withFileCheck(pdfIntakeValidationPort).withDashboardVisibility(packageDashboardVisibilityPort)
                .withCancelledCases(packageLifecycleService::recordCancelled)
                .withBatches(caseBatchIntake,
                        (tenant, fields) -> caseFields.resolveOrCreate(tenant, fields).businessRecordId().value(),
                        caseFields::contractKeys)
                .withDuplicateSetting(acceptsDuplicates(tenantRedactionPolicyRepositoryForDuplicates))
                .withRepeatedNameSetting(acceptsRepeatedDropNames(tenantRedactionPolicyRepositoryForDuplicates));
    }

    /** Task 0104: an arrival for a contract with an open case joins it as the next batch. */
    @Bean
    public com.securedoc.platform.application.intake.batch.CaseBatchIntake caseBatchIntake(
            com.securedoc.platform.application.port.out.CaseBatchStore caseBatchStore,
            PackageRepository packageRepository,
            com.securedoc.platform.application.port.out.PackageLifecycleRepository packageLifecycleRepository,
            UploadDocumentUseCase uploadDocumentUseCase,
            SubmitPackageUseCase submitPackageUseCase,
            com.securedoc.platform.application.port.out.PdfFileIdentityPort pdfFileIdentityPort,
            com.securedoc.platform.application.port.out.SourceIntakeTypes sourceIntakeTypes,
            PackageDashboardVisibilityPort packageDashboardVisibilityPort,
            com.securedoc.platform.application.port.out.PendingWrites pendingWrites) {
        return new com.securedoc.platform.application.intake.batch.CaseBatchIntake(caseBatchStore, packageRepository,
                packageLifecycleRepository, uploadDocumentUseCase, submitPackageUseCase, pdfFileIdentityPort,
                java.time.Clock.systemUTC()).withVisibility(packageDashboardVisibilityPort).withPendingWrites(pendingWrites)
                // Task 0307 (R12): an arrival never joins an open case of the other intake type.
                .withIntakeTypes(sourceIntakeTypes);
    }

    /** Task 0124: "Link as new version" for a possible version. */
    @Bean
    public com.securedoc.platform.application.intake.batch.CaseVersionLinks caseVersionLinks(
            com.securedoc.platform.application.port.out.CaseBatchStore caseBatchStore, AuditService auditService) {
        return new com.securedoc.platform.application.intake.batch.CaseVersionLinks(caseBatchStore, auditService);
    }

    /** Task 0021: the watched folder's sensitivity level, set by Tenant IT. */
    @Bean
    public com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService watchedFolderSettingsService(
            com.securedoc.platform.application.port.out.WatchedFolderSettingsRepository repository,
            AuditService auditService) {
        return new com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService(
                repository, auditService, java.time.Clock.systemUTC());
    }

    /** Task 0293: each entity watched folder's trigger file mapping (versions, go back, Test). */
    @Bean
    public com.securedoc.platform.application.intake.watched.trigger.TriggerMappingService triggerMappingService(
            com.securedoc.platform.application.port.out.TriggerMappingRepository repository,
            com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort reader,
            com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort discovery,
            com.securedoc.platform.application.casefields.CaseFieldService caseFieldService,
            AuditService auditService,
            com.securedoc.platform.infrastructure.intake.WatchedFolderProperties watchedFolderProperties) {
        return new com.securedoc.platform.application.intake.watched.trigger.TriggerMappingService(repository, reader,
                caseFieldService::active, auditService, java.time.Clock.systemUTC(),
                watchedFolderProperties.getTriggerFileName(), discovery);
    }

    @Bean
    public UploadDocumentUseCase uploadDocumentUseCase(
            TenantContextService tenantContextService,
            CapabilityEnforcementService capabilityEnforcementService,
            IntakeLicence intakeLicence,
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            ChecksumPort checksumPort,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            PdfIntakeValidationPort pdfIntakeValidationPort) {
        return new UploadDocumentService(
                tenantContextService, capabilityEnforcementService, intakeLicence,
                packageRepository, documentRepository, artifactRepository,
                storagePort, checksumPort, eventPublisher, auditService, pdfIntakeValidationPort);
    }

    @Bean
    public SubmitPackageUseCase submitPackageUseCase(
            TenantContextService tenantContextService,
            CapabilityEnforcementService capabilityEnforcementService,
            IntakeLicence intakeLicence,
            PackageRepository packageRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService) {
        return new SubmitPackageService(
                tenantContextService, capabilityEnforcementService, intakeLicence,
                packageRepository, eventPublisher, auditService);
    }

    @Bean
    public GetPackageQuery getPackageQuery(PackageRepository packageRepository,
                                           com.securedoc.platform.application.casefields.CaseFieldService caseFields,
                                           com.securedoc.platform.api.security.ProductAuthorizationPolicy authorization) {
        return new GetPackageQueryService(packageRepository, caseFields).withSensitiveFor(principal -> authorization.has(
                principal, com.securedoc.platform.api.security.UserCapability.CASE_FIELD_SENSITIVE_VIEW));
    }

    @Bean
    public ListPackagesQuery listPackagesQuery(PackageRepository packageRepository, com.securedoc.platform.application.casefields.CaseFieldService caseFields,
                                               ProcessingIncidentRepository processingIncidentRepository,
            com.securedoc.platform.application.port.out.PackageRejectionRepository packageRejectionRepository) {
        return new ListPackagesQueryService(packageRepository, caseFields, processingIncidentRepository)
                .withRejections(packageRejectionRepository);
    }

    @Bean
    public OperationsQueryService operationsQueryService(OperationsReadPort operationsReadPort) {
        return new OperationsQueryService(operationsReadPort);
    }

    /** Task 0105: Reports › Automation. */
    @Bean
    public com.securedoc.platform.application.operations.automation.AutomationReportService automationReportService(
            com.securedoc.platform.application.port.out.AutomationReportPort port,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones) {
        return new com.securedoc.platform.application.operations.automation.AutomationReportService(port, entityTimeZones,
                java.time.Clock.systemUTC());
    }

    /** Task 0081: Reports › Daily intake and delivery. */
    @Bean
    public com.securedoc.platform.application.operations.daily.DailyReportService dailyReportService(
            com.securedoc.platform.application.port.out.DailyReportPort dailyReportPort,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones,
            com.securedoc.platform.application.intake.BulkSourceService bulkSources,
            com.securedoc.platform.infrastructure.intake.WatchedFolderProperties folder,
            com.securedoc.platform.api.platform.PlatformAdminProperties platformAdmin) {
        return new com.securedoc.platform.application.operations.daily.DailyReportService(dailyReportPort, entityTimeZones,
                bulkSources::mayTakeIn, java.time.Clock.systemUTC()).withWatchedFolder(tenant -> folder.isEnabled()
                && platformAdmin.isWatchedFolderSchedulingEnabled()
                && tenant.value().toString().equalsIgnoreCase(String.valueOf(platformAdmin.getWatchedFolderTenantId()).trim()));
    }

    /** Task 0017: the compliance report PDF. */
    @Bean
    public com.securedoc.platform.application.compliance.ComplianceReportService complianceReportService(
            com.securedoc.platform.application.port.out.ComplianceReportReadPort complianceReportReadPort,
            com.securedoc.platform.application.port.out.ComplianceReportPdfPort complianceReportPdfPort,
            OperationsQueryService operationsQueryService,
            TenantRepository tenantRepository,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            TenantLifecyclePolicyRepository tenantLifecyclePolicyRepository,
            AuditService auditService,
            RequestActorDisplayName requestActorDisplayName,
            IntakeLicence intakeLicence,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones,
            // Task 0060: checked by platform-core (30 to 90, else the app does not start).
            @org.springframework.beans.factory.annotation.Value("${platform.erase-log.backup-retention-days:35}") int backupRetentionDays) {
        return new com.securedoc.platform.application.compliance.ComplianceReportService(complianceReportReadPort,
                complianceReportPdfPort, operationsQueryService, tenantRepository, tenantRedactionPolicyRepository,
                tenantLifecyclePolicyRepository, auditService, requestActorDisplayName,
                tenant -> intakeLicence.customerName(), java.time.Clock.systemUTC()).withEntityTimeZones(entityTimeZones)
                .withBackupRetention(backupRetentionDays);
    }

    /** Task 0303 (R7): the trial report PDF (reads only; audited TRIAL_REPORT_CREATED). */
    @Bean
    public com.securedoc.platform.application.trial.TrialReportService trialReportService(
            com.securedoc.platform.application.port.out.TrialReportReadPort trialReportReadPort,
            com.securedoc.platform.application.port.out.TrialReportPdfPort trialReportPdfPort,
            TenantRepository tenantRepository,
            AuditService auditService,
            com.securedoc.platform.application.port.out.EntityTimeZonePort entityTimeZones) {
        return new com.securedoc.platform.application.trial.TrialReportService(trialReportReadPort, trialReportPdfPort,
                tenantRepository, auditService, entityTimeZones, java.time.Clock.systemUTC());
    }

    /** Task 0019: the policy estimate (counts only, read-only). */
    @Bean
    public com.securedoc.platform.application.business.admin.PolicyEstimateService policyEstimateService(
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            com.securedoc.platform.application.port.out.PolicyEstimateReadPort policyEstimateReadPort) {
        return new com.securedoc.platform.application.business.admin.PolicyEstimateService(
                tenantRedactionPolicyRepository, policyEstimateReadPort, java.time.Clock.systemUTC());
    }

    @Bean
    public DashboardColumnConfigurationService dashboardColumnConfigurationService(
            com.securedoc.platform.application.casefields.CaseFieldSettings caseFieldSettings,
            DashboardColumnSettingsRepository dashboardColumnSettingsRepository,
            AuditService auditService) {
        return new DashboardColumnConfigurationService(
                caseFieldSettings, dashboardColumnSettingsRepository, auditService);
    }


    // --- Processing services ---

    @Bean
    public StartPackageProcessingUseCase startPackageProcessingUseCase(
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService) {
        return new PackageProcessingService(
                packageRepository, documentRepository, eventPublisher, auditService);
    }

    @Bean
    public DocumentProcessingService documentProcessingService(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ProcessingLockPort processingLockPort,
            DomainEventPublisher eventPublisher,
            AuditService auditService) {
        return new DocumentProcessingService(
                documentRepository, packageRepository, processingLockPort, eventPublisher, auditService);
    }

    @Bean
    public StartDocumentProcessingUseCase startDocumentProcessingUseCase(
            DocumentProcessingService documentProcessingService) {
        return documentProcessingService;
    }

    @Bean
    public FailDocumentProcessingUseCase failDocumentProcessingUseCase(
            DocumentProcessingService documentProcessingService) {
        return documentProcessingService;
    }

    // --- Text extraction service ---

    @Bean
    public ExtractDocumentTextUseCase extractDocumentTextUseCase(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            TextExtractionPort textExtractionPort,
            ChecksumPort checksumPort,
            ProcessingLockPort processingLockPort,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            com.securedoc.platform.application.port.out.PageRouteRepository pageRouteRepository,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository) {
        // Task 0064: the pages are routed while their text is read.
        return new TextExtractionService(
                documentRepository, packageRepository, artifactRepository,
                storagePort, textExtractionPort, checksumPort,
                processingLockPort, eventPublisher, auditService,
                new TextExtractionService.PageRouting(pageRouteRepository, tenantRedactionPolicyRepository));
    }

    @Bean
    @ConfigurationProperties(prefix = "securedoc.ai")
    public AiRuntimeProperties aiRuntimeProperties() {
        return new AiRuntimeProperties();
    }

    @Bean
    public SelectiveRetryExecutor selectiveRetryExecutor(TechnicalResilienceProperties properties) {
        return new SelectiveRetryExecutor(
                Math.max(1, properties.getMaxAttempts()),
                Duration.ofMillis(Math.max(0L, properties.getInitialBackoffMs())));
    }

    /** Task 0149: {@code securedoc.ai.reasoning-effort}, applied to every text connector built below; empty: not sent. */
    private String aiReasoningEffort = "";

    @Bean
    public SensitiveContentAnalysisPort sensitiveContentAnalysisPort(
            AiRuntimeProperties properties,
            SelectiveRetryExecutor selectiveRetryExecutor) {
        aiReasoningEffort = properties.getReasoningEffort();
        SensitiveContentAnalysisPort defaultProfile = buildResilientAnalysisProfile(
                properties.getProvider(), properties.getBaseUrl(), properties.getModel(), properties.getApiKey(),
                properties.getTimeoutSeconds(), properties.getParallelism(), properties.getPageMaxAttempts(),
                properties.getPageRetryBackoffMs(),
                properties.isStructuredOutput(), properties.getMaxOutputTokens(),
                properties.getPageBatchSize(), properties.getPageBatchMaxCharacters(),
                properties.isPoolEnabled(), properties.getPoolNodeUrls(), properties.getPoolMaxConcurrentPerNode(),
                properties.getPoolMaxNodeAttempts(), properties.getPoolHealthProbeTimeoutMs(),
                properties.getPoolHealthCheckIntervalMs(), properties.getPoolCircuitOpenMs(), properties.getPoolQueueWaitMs(),
                properties.isSecondaryEnabled(), properties.getSecondaryProvider(),
                properties.getSecondaryBaseUrl(), properties.getSecondaryModel(), properties.getSecondaryApiKey(),
                properties.getSecondaryTimeoutSeconds(),
                selectiveRetryExecutor, true);

        Map<TenantId, SensitiveContentAnalysisPort> tenantProfiles = new LinkedHashMap<>();
        for (Map.Entry<String, AiRuntimeProperties.TenantProfile> entry : properties.getTenantProfiles().entrySet()) {
            final TenantId tenantId;
            try {
                tenantId = TenantId.fromString(entry.getKey());
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid tenant UUID in securedoc.ai.tenant-profiles: " + entry.getKey(), e);
            }
            AiRuntimeProperties.TenantProfile profile = entry.getValue();
            if (profile == null) {
                throw new IllegalArgumentException("AI tenant profile must not be null for tenant " + tenantId);
            }

            int timeoutSeconds = positiveOrDefault(profile.getTimeoutSeconds(), properties.getTimeoutSeconds());
            int parallelism = positiveOrDefault(profile.getParallelism(), properties.getParallelism());
            int pageMaxAttempts = positiveOrDefault(profile.getPageMaxAttempts(), properties.getPageMaxAttempts());
            long pageBackoffMs = profile.getPageRetryBackoffMs() >= 0
                    ? profile.getPageRetryBackoffMs()
                    : properties.getPageRetryBackoffMs();
            int secondaryTimeout = positiveOrDefault(profile.getSecondaryTimeoutSeconds(), timeoutSeconds);
            boolean structuredOutput = booleanOrDefault(profile.getStructuredOutput(), properties.isStructuredOutput());
            int maxOutputTokens = nonNegativeOrDefault(profile.getMaxOutputTokens(), properties.getMaxOutputTokens());
            int pageBatchSize = positiveOrDefault(profile.getPageBatchSize(), properties.getPageBatchSize());
            int pageBatchMaxCharacters = positiveOrDefault(profile.getPageBatchMaxCharacters(), properties.getPageBatchMaxCharacters());
            boolean poolEnabled = booleanOrDefault(profile.getPoolEnabled(), properties.isPoolEnabled());
            String poolNodeUrls = stringOrDefault(profile.getPoolNodeUrls(), properties.getPoolNodeUrls());
            int poolMaxConcurrentPerNode = positiveOrDefault(profile.getPoolMaxConcurrentPerNode(), properties.getPoolMaxConcurrentPerNode());
            int poolMaxNodeAttempts = positiveOrDefault(profile.getPoolMaxNodeAttempts(), properties.getPoolMaxNodeAttempts());
            long poolHealthProbeTimeoutMs = nonNegativeOrDefault(profile.getPoolHealthProbeTimeoutMs(), properties.getPoolHealthProbeTimeoutMs());
            long poolHealthCheckIntervalMs = nonNegativeOrDefault(profile.getPoolHealthCheckIntervalMs(), properties.getPoolHealthCheckIntervalMs());
            long poolCircuitOpenMs = nonNegativeOrDefault(profile.getPoolCircuitOpenMs(), properties.getPoolCircuitOpenMs());
            long poolQueueWaitMs = nonNegativeOrDefault(profile.getPoolQueueWaitMs(), properties.getPoolQueueWaitMs());

            SensitiveContentAnalysisPort tenantProfile = buildResilientAnalysisProfile(
                    stringOrDefault(profile.getProvider(), AiRuntimeProperties.CONNECTOR), profile.getBaseUrl(),
                    profile.getModel(), profile.getApiKey(),
                    timeoutSeconds, parallelism, pageMaxAttempts, pageBackoffMs,
                    structuredOutput, maxOutputTokens, pageBatchSize, pageBatchMaxCharacters,
                    poolEnabled, poolNodeUrls, poolMaxConcurrentPerNode, poolMaxNodeAttempts,
                    poolHealthProbeTimeoutMs, poolHealthCheckIntervalMs, poolCircuitOpenMs, poolQueueWaitMs,
                    profile.isSecondaryEnabled(), profile.getSecondaryProvider(), profile.getSecondaryBaseUrl(),
                    profile.getSecondaryModel(), profile.getSecondaryApiKey(), secondaryTimeout,
                    selectiveRetryExecutor, false);
            tenantProfiles.put(tenantId, tenantProfile);
        }

        return new TenantRoutingSensitiveContentAnalysisPort(
                defaultProfile, tenantProfiles, properties.isRequireTenantProfile());
    }

    private SensitiveContentAnalysisPort buildResilientAnalysisProfile(
            String provider,
            String baseUrl,
            String model,
            String apiKey,
            int timeoutSeconds,
            int parallelism,
            int pageMaxAttempts,
            long pageRetryBackoffMs,
            boolean structuredOutput,
            int maxOutputTokens,
            int pageBatchSize,
            int pageBatchMaxCharacters,
            boolean poolEnabled,
            String poolNodeUrls,
            int poolMaxConcurrentPerNode,
            int poolMaxNodeAttempts,
            long poolHealthProbeTimeoutMs,
            long poolHealthCheckIntervalMs,
            long poolCircuitOpenMs,
            long poolQueueWaitMs,
            boolean secondaryEnabled,
            String secondaryProvider,
            String secondaryBaseUrl,
            String secondaryModel,
            String secondaryApiKey,
            int secondaryTimeoutSeconds,
            SelectiveRetryExecutor selectiveRetryExecutor,
            boolean allowHeuristic) {
        SensitiveContentAnalysisPort primary = buildPrimaryAnalysisProvider(
                provider, baseUrl, model, apiKey, timeoutSeconds, parallelism,
                pageMaxAttempts, pageRetryBackoffMs, structuredOutput, maxOutputTokens,
                pageBatchSize, pageBatchMaxCharacters,
                poolEnabled, poolNodeUrls, poolMaxConcurrentPerNode, poolMaxNodeAttempts,
                poolHealthProbeTimeoutMs, poolHealthCheckIntervalMs, poolCircuitOpenMs, poolQueueWaitMs,
                allowHeuristic);
        SensitiveContentAnalysisPort secondary = null;
        if (secondaryEnabled) {
            secondary = buildAnalysisProvider(
                    secondaryProvider, secondaryBaseUrl, secondaryModel, secondaryApiKey,
                    secondaryTimeoutSeconds, parallelism, pageMaxAttempts, pageRetryBackoffMs,
                    structuredOutput, maxOutputTokens, pageBatchSize, pageBatchMaxCharacters, false);
        }
        return new ResilientSensitiveContentAnalysisPort(primary, secondary, selectiveRetryExecutor);
    }

    private SensitiveContentAnalysisPort buildPrimaryAnalysisProvider(
            String providerValue,
            String baseUrl,
            String model,
            String apiKey,
            int timeoutSeconds,
            int parallelism,
            int pageMaxAttempts,
            long pageRetryBackoffMs,
            boolean structuredOutput,
            int maxOutputTokens,
            int pageBatchSize,
            int pageBatchMaxCharacters,
            boolean poolEnabled,
            String poolNodeUrls,
            int poolMaxConcurrentPerNode,
            int poolMaxNodeAttempts,
            long poolHealthProbeTimeoutMs,
            long poolHealthCheckIntervalMs,
            long poolCircuitOpenMs,
            long poolQueueWaitMs,
            boolean allowHeuristic) {
        String provider = providerValue == null ? "" : providerValue.trim().toLowerCase();
        if (!poolEnabled || AiRuntimeProperties.HEURISTIC.equals(provider)) {
            return buildAnalysisProvider(providerValue, baseUrl, model, apiKey, timeoutSeconds, parallelism,
                    pageMaxAttempts, pageRetryBackoffMs, structuredOutput, maxOutputTokens,
                    pageBatchSize, pageBatchMaxCharacters, allowHeuristic);
        }
        if (model == null || model.isBlank() || poolNodeUrls == null || poolNodeUrls.isBlank()) {
            return new AiNotConfiguredAnalysisAdapter();
        }

        Duration timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        int boundedParallelism = Math.max(1, Math.min(16, parallelism));
        int boundedPageAttempts = Math.max(1, Math.min(5, pageMaxAttempts));
        Duration pageBackoff = Duration.ofMillis(Math.max(0L, pageRetryBackoffMs));
        int boundedMaxConcurrent = Math.max(1, Math.min(64, poolMaxConcurrentPerNode));
        List<AiServerPoolSensitiveContentAnalysisAdapter.NodeDefinition> nodes =
                AiServerPoolConfiguration.parse(poolNodeUrls).stream()
                        .map(node -> new AiServerPoolSensitiveContentAnalysisAdapter.NodeDefinition(
                                node.id(), node.baseUrl(), boundedMaxConcurrent))
                        .toList();

        return new AiServerPoolSensitiveContentAnalysisAdapter(
                nodes, model, timeout, boundedParallelism, boundedPageAttempts, pageBackoff,
                apiKey, structuredOutput, Math.max(0, maxOutputTokens),
                Math.max(1, Math.min(8, pageBatchSize)),
                Math.max(1_000, Math.min(200_000, pageBatchMaxCharacters)),
                Duration.ofMillis(Math.max(100L, poolHealthProbeTimeoutMs)),
                Duration.ofMillis(Math.max(0L, poolHealthCheckIntervalMs)),
                Duration.ofMillis(Math.max(0L, poolCircuitOpenMs)),
                Duration.ofMillis(Math.max(0L, poolQueueWaitMs)),
                Math.max(1, Math.min(nodes.size(), poolMaxNodeAttempts))).withReasoningEffort(aiReasoningEffort);
    }

    /**
     * Task 0139: the one connector (the OpenAI-compatible chat format), or the rules alone ({@code heuristic}, tests and
     * tools). No link or no model: the AI is not configured and the pages that need it go to a person.
     */
    private SensitiveContentAnalysisPort buildAnalysisProvider(String providerValue,
                                                               String baseUrl,
                                                               String model,
                                                               String apiKey,
                                                               int timeoutSeconds,
                                                               int parallelism,
                                                               int pageMaxAttempts,
                                                               long pageRetryBackoffMs,
                                                               boolean structuredOutput,
                                                               int maxOutputTokens,
                                                               int pageBatchSize,
                                                               int pageBatchMaxCharacters,
                                                               boolean allowHeuristic) {
        String provider = providerValue == null || providerValue.isBlank()
                ? AiRuntimeProperties.CONNECTOR : providerValue.trim().toLowerCase();
        Duration timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        int boundedParallelism = Math.max(1, Math.min(16, parallelism));
        int boundedPageAttempts = Math.max(1, Math.min(5, pageMaxAttempts));
        Duration pageBackoff = Duration.ofMillis(Math.max(0L, pageRetryBackoffMs));

        return switch (provider) {
            case AiRuntimeProperties.CONNECTOR -> baseUrl == null || baseUrl.isBlank() || model == null || model.isBlank()
                    ? new AiNotConfiguredAnalysisAdapter()
                    : new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                            baseUrl, model, apiKey, timeout, boundedParallelism, boundedPageAttempts, pageBackoff,
                            structuredOutput, Math.max(0, maxOutputTokens),
                            Math.max(1, Math.min(8, pageBatchSize)),
                            Math.max(1_000, Math.min(200_000, pageBatchMaxCharacters)))
                            .withReasoningEffort(aiReasoningEffort);
            case AiRuntimeProperties.HEURISTIC -> {
                if (!allowHeuristic) {
                    throw new IllegalArgumentException("Heuristic adapter cannot be configured for a tenant or AI failover");
                }
                yield new LocalHeuristicSensitiveContentAnalysisAdapter();
            }
            default -> throw new IllegalArgumentException("Unsupported securedoc.ai provider: " + providerValue
                    + " (use " + AiRuntimeProperties.CONNECTOR + ")");
        };
    }

    private int positiveOrDefault(int value, int fallback) {
        return value > 0 ? value : fallback;
    }

    private int nonNegativeOrDefault(int value, int fallback) {
        return value >= 0 ? value : fallback;
    }

    private long nonNegativeOrDefault(long value, long fallback) {
        return value >= 0L ? value : fallback;
    }

    private String stringOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private boolean booleanOrDefault(Boolean value, boolean fallback) {
        return value == null ? fallback : value;
    }

    // --- Detection service ---

    /**
     * Task 0295 (Source A): the context layer's table-cell source from {@code securedoc.detection.context-layer.regions}:
     * {@code reader-lines} (default) none, the pages' lines only; {@code docling} the reading service's
     * {@code /v1/regions} at {@code securedoc.detection.context-layer.regions-url} (by default
     * {@code securedoc.reading.python.url}). Any other value, or docling without an address,
     * stops the start (refused, never guessed).
     */
    static com.securedoc.platform.application.port.out.PageRegionsPort pageRegions(String setting, String url) {
        String value = setting == null ? "" : setting.strip().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty() || value.equals("reader-lines")) return null;
        if (!value.equals("docling")) {
            throw new IllegalStateException("securedoc.detection.context-layer.regions must be reader-lines or docling");
        }
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("securedoc.detection.context-layer.regions=docling needs "
                    + "securedoc.detection.context-layer.regions-url or securedoc.reading.python.url "
                    + "(a reading service started with --regions docling)");
        }
        return new com.securedoc.platform.infrastructure.regions.ReadingServicePageRegions(url, Duration.ofSeconds(5),
                Duration.ofSeconds(60));
    }

    @Bean
    public DetectSensitiveDataUseCase detectSensitiveDataUseCase(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            SensitiveContentAnalysisPort semanticAnalysisPort,
            SensitiveDataDetectionPort detectionPort,
            SensitiveDataValidationPort validationPort,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            TextExtractionPort textExtractionPort,
            FindingRepository findingRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            ChecksumPort checksumPort,
            com.securedoc.platform.application.port.out.PageRouteRepository pageRouteRepository,
            com.securedoc.platform.application.port.out.PageImagePort pageImagePort,
            com.securedoc.platform.application.port.out.VisionModelPort visionModelPort,
            com.securedoc.platform.application.intake.CaseInstructionsService caseInstructionsService,
            ProcessingLockPort processingLockPort,
            com.securedoc.platform.application.port.out.TransactionPort transactionPort,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.ai.empty-answer.long-page-characters:8000}") int emptyAnswerLongPage,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.other-label-beats-shape.enabled:false}") boolean otherLabelBeatsShape,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.date-role.enabled:false}") boolean dateRole,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.date-of-birth-place.enabled:false}") boolean dateOfBirthPlace,
            org.springframework.beans.factory.ObjectProvider<CaseFieldConfig.Parts> caseFieldParts,
            @org.springframework.beans.factory.annotation.Value(
                    "${" + com.securedoc.platform.domain.kinds.KindsList.SWITCH + ":"
                            + com.securedoc.platform.domain.kinds.KindsList.ON_UNLESS_SET + "}") boolean kindsListEnabled,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.ListKindSettings>
                    listKindSettings,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.evidence-record.enabled:false}") boolean evidenceRecord,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.same-value.enabled:false}") boolean sameValueCopies,
            // Task 0295 (R3): the context layer's confirm step (default off; named on STARTUP_SETTINGS).
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.context-layer.enabled:false}") boolean contextLayer,
            // Task 0295 (Source A; owner 9 Dec 08:50): where the layer's table cells come from (default reader-lines).
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.context-layer.regions:reader-lines}") String contextRegions,
            // Its address: a service started with --regions docling (by default the reading service's own address).
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.context-layer.regions-url:${securedoc.reading.python.url:}}") String regionsUrl) {
        // Task 0049: the checksum port is the page batch results'. Task 0064: routed pages are read by vision.
        return new SensitiveDataDetectionService(
                documentRepository, packageRepository, artifactRepository,
                storagePort, semanticAnalysisPort, detectionPort, validationPort, tenantRedactionPolicyRepository, textExtractionPort, findingRepository,
                eventPublisher, auditService, checksumPort,
                new SensitiveDataDetectionService.Vision(pageRouteRepository,
                        new com.securedoc.platform.application.vision.VisionPageReader(artifactRepository, storagePort,
                                pageImagePort, visionModelPort)))
                // Task 0065.
                .withContext(new com.securedoc.platform.application.detection.service.DocumentContext(semanticAnalysisPort,
                        artifactRepository, storagePort, checksumPort, caseInstructionsService, processingLockPort,
                        transactionPort))
                // Task 0295 (R3): a held value whose context names its kind and whose own check passes is covered.
                .withContextLayer(contextLayer)
                .withPageRegions(contextLayer ? pageRegions(contextRegions, regionsUrl) : null)
                // Task 0140 (LV-009): "nothing found" on a long page or one with words written to a model: a person.
                .withEmptyAnswerCheck(new com.securedoc.platform.application.detection.service.EmptyAnswerCheck(
                        Math.max(0, emptyAnswerLongPage)))
                // Task 0298: every other copy of a found value (same letters and digits) is covered with it.
                .withSameValueCopies(sameValueCopies)
                // Task 0130 (owner decision 6): the case's own field values; a Sensitive one is never opened here.
                .withOwnCaseValues((tenantId, packageId) -> packageRepository.findByIdAndTenantId(packageId, tenantId)
                        .flatMap(com.securedoc.platform.domain.document.DocumentPackage::businessRecordId)
                        .map(record -> caseFields.get(record, tenantId).values().stream()
                                .filter(value -> !value.sensitive())
                                .map(com.securedoc.platform.application.casefields.CaseFieldSnapshot.Value::value)
                                .filter(java.util.Objects::nonNull)
                                .toList())
                        .orElse(java.util.List.of()))
                // Task 0313: a business's own number is no SSN (a); a date's role decides its kind (b). Both default off.
                .withOtherLabelBeatsShape(otherLabelBeatsShape)
                // Task 0313 (a): with keys, SSN and ITIN findings carry a keyed fingerprint for the case gate.
                .withValueFingerprints(otherLabelBeatsShape ? valueFingerprints(caseFieldParts.getIfAvailable()) : null)
                // Task 0318 fix: with the evidence record on and keys set, every text finding's value fingerprint, for
                // the case gate's 'rep' slot (recorded only).
                .withRepeatFingerprints(evidenceRecord ? valueFingerprints(caseFieldParts.getIfAvailable()) : null)
                .withDateRole(dateRole)
                .withDateOfBirthPlace(dateOfBirthPlace)
                // Task 0317: with the kinds-list switch on, the data-only kinds an entity has on are looked for.
                .withListKindsWhen(kindsListEnabled, com.securedoc.platform.domain.kinds.KindsList.builtIn(),
                        listKindSettings.getIfAvailable())
                // Task 0318: every finding of the text path carries its evidence record (recorded only). Default off.
                .withEvidenceRecord(evidenceRecord);
    }

    /**
     * Task 0313 (a): a keyed fingerprint of an SSN's or ITIN's digits, for the case gate only; null without keys (a local
     * development start), and then the business holds are let go within their document. A fingerprint that cannot be
     * made is null, which keeps the hold.
     */
    static com.securedoc.platform.application.detection.service.CaseBusinessNumbers.Fingerprints valueFingerprints(
            CaseFieldConfig.Parts parts) {
        if (parts == null || parts.fingerprinter() == null || parts.customer() == null) return null;
        var fingerprinter = parts.fingerprinter();
        var customer = parts.customer();
        return (tenant, digits) -> {
            try {
                return fingerprinter.fingerprint(customer, "lexavault-finding-ssn:" + tenant.value(), digits).text();
            } catch (com.documentplatform.crypto.CryptoException refused) {
                return null;
            }
        };
    }

    /**
     * Task 0064, task 0139: the vision model, through the one connector's format. Its link is the AI link unless it has
     * its own. No link or no vision model: the routed pages go to a person. Local only when the pin option is on.
     */
    @Bean
    public com.securedoc.platform.application.port.out.VisionModelPort visionModelPort(
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.base-url:}") String baseUrl,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.model:}") String model,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.timeout-seconds:180}") int timeoutSeconds,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.max-output-tokens:4096}") int maxOutputTokens,
            AiRuntimeProperties ai) {
        return new com.securedoc.platform.ai.analysis.VisionModelAdapter(visionLink(baseUrl, ai), model, ai.getApiKey(),
                Duration.ofSeconds(Math.max(1, timeoutSeconds)), ai.isPinEnabled())
                .withReasoningEffort(ai.getReasoningEffort()).withMaxOutputTokens(maxOutputTokens);
    }

    /** Task 0139: the vision model's link: its own when set, else the AI link. */
    static String visionLink(String visionBaseUrl, AiRuntimeProperties ai) {
        return visionBaseUrl == null || visionBaseUrl.isBlank() ? ai.getBaseUrl() : visionBaseUrl.trim();
    }

    // --- Redaction service ---

    @Bean
    public RedactDocumentUseCase redactDocumentUseCase(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            FindingRepository findingRepository,
            StoragePort storagePort,
            PdfRedactionPort pdfRedactionPort,
            RedactionVerificationPort redactionVerificationPort,
            ChecksumPort checksumPort,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            TextExtractionPort textExtractionPort,
            com.securedoc.platform.application.licensing.UsageMeter usageMeter,
            com.securedoc.platform.api.licensing.PlatformLicence licence,
            SensitiveContentAnalysisPort semanticAnalysisPort,
            com.securedoc.platform.application.port.out.PageImagePort pageImagePort,
            SensitiveDataDetectionPort detectionPort,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.base-url:}") String visionUrl,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.model:}") String visionModel,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.timeout-seconds:180}") int visionTimeoutSeconds,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.max-output-tokens:4096}") int visionMaxOutputTokens,
            AiRuntimeProperties ai,
            com.securedoc.platform.application.port.out.PageRouteRepository pageRouteRepository,
            com.securedoc.platform.application.port.out.AuditQueryPort auditQueryPort,
            @org.springframework.beans.factory.annotation.Value("${securedoc.reading.engine:STANDARD}") String readingEngine,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.evidence-record.enabled:false}") boolean evidenceRecord,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.redaction.before-review-reading.enabled:false}") boolean beforeReviewReading,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.BeforeReviewReadings>
                    beforeReviewReadings,
            // Task 0327b: the same setting and default as detection's (MrzCheckSetting); was its own copy, default off.
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.VALUE) boolean mrzCheck,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.OCR_TOLERANT_VALUE)
            boolean mrzOcrTolerant,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.redaction.turned-line-copies.enabled:false}") boolean turnedLineCopies,
            com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties tesseract,
            // Task 0338 (owner 12 Dec 11:25): test runs only; honoured only under a licence for tests.
            @org.springframework.beans.factory.annotation.Value(
                    "${" + FINAL_CHECK_VISION + ":true}") boolean finalCheckVision) {
        // Task 0338: with the property false and a licence for tests, the finished file is not read by the vision model
        // (asked at each check, so a licence changed while running counts). Any other licence: read as always.
        java.util.function.BooleanSupplier finalCheckVisionOff = finalCheckVisionOff(finalCheckVision, licence::testEnvironment);
        if (!finalCheckVision) {
            org.slf4j.LoggerFactory.getLogger(ApplicationServiceConfig.class).warn(
                    "FINAL_CHECK_VISION_OFF_FOR_TESTS property={} honouredOnlyUnderALicenceForTests=true", FINAL_CHECK_VISION);
        }
        // Task 0083: the second check's vision prompt, for a finished file. Not a bean: Find must never get it.
        com.securedoc.platform.ai.analysis.VisionModelAdapter finishedFileVision =
                new com.securedoc.platform.ai.analysis.VisionModelAdapter(visionLink(visionUrl, ai), visionModel,
                        ai.getApiKey(), Duration.ofSeconds(Math.max(1, visionTimeoutSeconds)), ai.isPinEnabled(),
                        com.securedoc.platform.ai.analysis.VisionModelAdapter.SECOND_CHECK_VERSION)
                .withReasoningEffort(ai.getReasoningEffort()).withMaxOutputTokens(visionMaxOutputTokens);
        // Task 0147 (D14, D15): the case's own field values (a Sensitive field's value is never opened here, as in
        // detection); task 0165: for the final check and the second check alike.
        java.util.function.BiFunction<com.securedoc.platform.domain.identity.TenantId,
                com.securedoc.platform.domain.identity.DocumentId, java.util.Set<String>> caseOwnValues =
                (tenantId, documentId) -> documentRepository
                        .findByIdAndTenantId(documentId, tenantId)
                        .flatMap(document -> packageRepository.findByIdAndTenantId(document.packageId(), tenantId))
                        .flatMap(com.securedoc.platform.domain.document.DocumentPackage::businessRecordId)
                        .map(record -> caseFields.get(record, tenantId).values().stream()
                                .filter(value -> !value.sensitive())
                                .map(com.securedoc.platform.application.casefields.CaseFieldSnapshot.Value::value)
                                .filter(java.util.Objects::nonNull)
                                .map(com.securedoc.platform.application.detection.service.CaseOwnValues::normalized)
                                .filter(value -> value.length() >= 4)
                                .collect(java.util.stream.Collectors.toSet()))
                        .orElse(java.util.Set.of());
        // Task 0044: the entity policy (searchable redacted pages) and the same text extraction as the detection.
        return new DocumentRedactionService(
                documentRepository, packageRepository, artifactRepository,
                findingRepository, storagePort, pdfRedactionPort, redactionVerificationPort, checksumPort,
                eventPublisher, auditService, tenantRedactionPolicyRepository, textExtractionPort)
                .withUsageMeter(usageMeter).withNonProductionMark(licence::testEnvironment)
                // Task 0099: the pattern rules search the finished file again, for every entity. Task 0103: and the
                // vision model reads the pages that were pictures in the original.
                .withFinalCheck(new com.securedoc.platform.application.secondcheck.FinalPatternCheck(
                        textExtractionPort, detectionPort).withVision(pageRouteRepository, pageImagePort,
                        finishedFileVision)
                        // Task 0147 (D14, D15): the case's own field values are never a value left behind.
                        .withOwnCaseValues(caseOwnValues)
                        .withVisionOffForTests(finalCheckVisionOff)
                        // Task 0228 (2): a vision item the standard reading has nowhere is placed on the platform's
                        // other reading of the finished page; its holds and rules stay the standard reading's.
                        .withPlatformReading(com.securedoc.platform.application.reading.ReadingEngine.of(readingEngine)))
                // Task 0083: the same models, each with the second check's own prompt.
                .withSecondCheck(new com.securedoc.platform.application.secondcheck.SecondCheck(textExtractionPort,
                        semanticAnalysisPort, pageImagePort, finishedFileVision)
                        // Task 0165 (0160 F46): on its text path too.
                        .withOwnCaseValues(caseOwnValues)
                        .withVisionOffForTests(finalCheckVisionOff))
                // Task 0119: the pages a person finished in Review are read from the audit trail.
                .withPersonDecisions(auditQueryPort)
                // Task 0228: the covered values are read with the reading Find used (logged once by the staged worker).
                .withFindReading(com.securedoc.platform.application.reading.ReadingEngine.of(readingEngine))
                // Task 0318: the page checks and values left behind carry their evidence record.
                .withEvidenceRecord(evidenceRecord)
                // Task 0316 (LV-077): one Review stop; pages read clean before review and unchanged are not read again.
                .withBeforeReviewReadings(beforeReviewReading ? beforeReviewReadings.getIfAvailable() : null)
                // Task 0323: a cover in a confirmed machine-readable zone carries the zone's known lines (zone check on).
                .withMrzZone(mrzCheck, mrzOcrTolerant)
                // Task 0328 (R1/R3): a turned copy of a covered value, read as the final check reads, is covered too.
                .withTurnedLines(turnedLineCopies
                        ? new com.securedoc.platform.infrastructure.redaction.TesseractTurnedLines(tesseract) : null);
    }

    @Bean
    public HidePackageFromDashboardUseCase hidePackageFromDashboardUseCase(
            PackageRepository packageRepository,
            PackageDashboardVisibilityPort packageDashboardVisibilityPort,
            AuditService auditService) {
        return new PackageDashboardVisibilityService(packageRepository, packageDashboardVisibilityPort, auditService);
    }

    // --- Review services ---

    @Bean
    public ReviewWorkflowService reviewWorkflowService(
            ReviewTaskRepository reviewTaskRepository,
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            FindingRepository findingRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService) {
        return new ReviewWorkflowService(
                reviewTaskRepository, packageRepository, documentRepository,
                findingRepository, eventPublisher, auditService);
    }

    @Bean
    public FindingReviewService findingReviewService(
            FindingRepository findingRepository,
            ReviewTaskRepository reviewTaskRepository,
            DocumentRepository documentRepository,
            AuditService auditService,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository) {
        return new FindingReviewService(findingRepository, reviewTaskRepository,
                documentRepository, auditService, tenantRedactionPolicyRepository);
    }

    @Bean
    public FocusedReviewService focusedReviewService(
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            FindingRepository findingRepository,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            PackageProcessingDispatcher packageProcessingDispatcher,
            AuditService auditService,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            com.securedoc.platform.application.intake.CasePriorityService casePriorityService,
            com.securedoc.platform.application.port.out.LabelSpellingStore labelSpellingStore) {
        return new FocusedReviewService(packageRepository, documentRepository, findingRepository,
                tenantRedactionPolicyRepository, packageProcessingDispatcher, auditService,
                new ReviewFoundTextReader(artifactRepository, storagePort)).withPriorities(casePriorityService)
                .withLabelSpellings(labelSpellingStore); // task 0168 part 3a
    }

    /** Task 0186 (with 0158, LV-025): the cases in Review, 50 a page, counted and paged in SQL. */
    @Bean
    public com.securedoc.platform.application.review.service.ReviewCasesService reviewCasesService(
            com.securedoc.platform.application.port.out.ReviewCaseQueue reviewCaseQueue) {
        return new com.securedoc.platform.application.review.service.ReviewCasesService(reviewCaseQueue);
    }

    @Bean
    public GetReviewPagePreviewQuery reviewPagePreviewQuery(
            FindingRepository findingRepository,
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            ReviewPageRenderPort reviewPageRenderPort,
            AuditService auditService) {
        return new ReviewPagePreviewService(
                findingRepository, documentRepository, packageRepository, artifactRepository,
                storagePort, reviewPageRenderPort, auditService);
    }

    @Bean
    public ManualFallbackService manualFallbackService(
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            FindingRepository findingRepository,
            ArtifactRepository artifactRepository,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            AuditQueryPort auditQueryPort,
            GetTechnicalExceptionQuery technicalExceptionQuery,
            PackageProcessingDispatcher packageProcessingDispatcher,
            AuditService auditService,
            ProcessingIncidentService processingIncidentService,
            StoragePort storagePort,
            com.securedoc.platform.application.port.out.OriginalPdfPagesPort originalPdfPagesPort) {
        return new ManualFallbackService(packageRepository, documentRepository, findingRepository,
                artifactRepository, tenantRedactionPolicyRepository, auditQueryPort, technicalExceptionQuery,
                packageProcessingDispatcher, auditService, processingIncidentService)
                // Task 0151: eligibility opens the kept original; pages never read come from the file.
                .withOriginalPages(storagePort, originalPdfPagesPort);
    }

    @Bean
    public GetManualFallbackPagePreviewQuery manualFallbackPagePreviewQuery(
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            FindingRepository findingRepository,
            ArtifactRepository artifactRepository,
            AuditQueryPort auditQueryPort,
            StoragePort storagePort,
            ReviewPageRenderPort reviewPageRenderPort,
            AuditService auditService) {
        return new ManualFallbackPagePreviewService(packageRepository, documentRepository, findingRepository,
                artifactRepository, auditQueryPort, storagePort, reviewPageRenderPort, auditService);
    }


    // --- Vault and access services ---

    @Bean
    public VaultService vaultService(
            VaultEntryRepository vaultEntryRepository,
            ArtifactRepository artifactRepository,
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            AccessRequestRepository accessRequestRepository,
            StoragePort storagePort,
            DomainEventPublisher eventPublisher,
            AuditService auditService) {
        return new VaultService(vaultEntryRepository, artifactRepository,
                documentRepository, packageRepository, accessRequestRepository,
                storagePort, eventPublisher, auditService);
    }

    @Bean
    public ArtifactAccessService artifactAccessService(
            AccessRequestRepository accessRequestRepository,
            VaultEntryRepository vaultEntryRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService) {
        return new ArtifactAccessService(accessRequestRepository, vaultEntryRepository,
                eventPublisher, auditService);
    }

    // --- Delivery lifecycle / retention ---

    @Bean
    public PackageLifecycleService packageLifecycleService(
            TenantLifecyclePolicyRepository tenantLifecyclePolicyRepository,
            PackageLifecycleRepository packageLifecycleRepository,
            PackageExportRecordRepository packageExportRecordRepository,
            PackageRepository packageRepository,
            PackageDashboardVisibilityPort packageDashboardVisibilityPort,
            DocumentRepository documentRepository,
            ArtifactRepository artifactRepository,
            com.securedoc.platform.application.port.out.ErasurePort erasure,
            AuditService auditService,
            ProcessingIncidentService processingIncidentService,
            ProductTelemetryService productTelemetryService,
            com.securedoc.platform.application.lifecycle.service.ExportRetentionService exportRetentionService,
            com.securedoc.platform.application.port.out.CaseBatchScope caseBatchScope) {
        return new PackageLifecycleService(tenantLifecyclePolicyRepository, packageLifecycleRepository,
                packageExportRecordRepository, packageRepository, packageDashboardVisibilityPort,
                documentRepository, artifactRepository, erasure, auditService, processingIncidentService,
                productTelemetryService, exportRetentionService, caseBatchScope);
    }

    /** Task 0028: retention per export destination (master and each split destination), set by the Business Admin. */
    @Bean
    public com.securedoc.platform.application.lifecycle.service.ExportRetentionService exportRetentionService(
            com.securedoc.platform.application.port.out.ExportRetentionRepository exportRetentionRepository,
            com.securedoc.platform.application.port.out.PipelineJobRepository pipelineJobRepository,
            com.securedoc.platform.application.port.out.DerivedDeliveryRepository derivedDeliveryRepository,
            ArtifactRepository artifactRepository,
            com.securedoc.platform.application.port.out.SplitCopyRetentionPort splitCopyRetentionPort,
            IntegrationConnectionRepository integrationConnectionRepository,
            TenantLifecyclePolicyRepository tenantLifecyclePolicyRepository,
            AuditService auditService) {
        return new com.securedoc.platform.application.lifecycle.service.ExportRetentionService(
                exportRetentionRepository, pipelineJobRepository, derivedDeliveryRepository, artifactRepository,
                splitCopyRetentionPort, integrationConnectionRepository, tenantLifecyclePolicyRepository,
                auditService);
    }

    /**
     * Task 0034: how long finished jobs and cleared reachability alerts are kept. A value outside its range stops
     * start-up (LV-SYS-005 by {@link StartupFailureLogger}).
     */
    @Bean
    public com.securedoc.platform.application.pipeline.FinishedJobCleanupSettings finishedJobCleanupSettings(
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.keep-finished-days:90}") int keepFinishedDays,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.cleanup-batch-size:1000}") int cleanupBatchSize) {
        return new com.securedoc.platform.application.pipeline.FinishedJobCleanupSettings(keepFinishedDays,
                cleanupBatchSize);
    }

    /** Task 0049: the sweep of stored files without a record, run by the retention purge scheduler. */
    @Bean
    public com.securedoc.platform.application.lifecycle.service.UnrecordedFileSweepService unrecordedFileSweepService(
            com.securedoc.platform.application.port.out.UnrecordedFileSweepPort unrecordedFileSweepPort,
            AuditService auditService,
            @org.springframework.beans.factory.annotation.Value("${securedoc.lifecycle.unrecorded-files-keep-hours:24}") int keepHours) {
        return new com.securedoc.platform.application.lifecycle.service.UnrecordedFileSweepService(
                unrecordedFileSweepPort, auditService, keepHours);
    }

    /** Task 0097: what a killed server left of a delivery to a folder, run by the retention purge scheduler. */
    @Bean
    public com.securedoc.platform.application.lifecycle.service.DeliveryLeftoverService deliveryLeftoverService(
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.DeliveryLeftoverPort> deliveryLeftoverPort,
            AuditService auditService,
            com.securedoc.platform.application.pipeline.ExportJobSettings exportJobSettings,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.coordination.lease-duration-ms:30000}") long processingLeaseMs) {
        return new com.securedoc.platform.application.lifecycle.service.DeliveryLeftoverService(
                java.util.Optional.ofNullable(deliveryLeftoverPort.getIfAvailable()), auditService,
                java.time.Duration.ofMillis(Math.max(processingLeaseMs, exportJobSettings.claimLease().toMillis())));
    }

    /** Task 0034: the clean-up of finished jobs, run by the retention purge scheduler. */
    @Bean
    public com.securedoc.platform.application.pipeline.FinishedJobCleanupService finishedJobCleanupService(
            com.securedoc.platform.application.port.out.FinishedJobCleanupPort finishedJobCleanupPort,
            AuditService auditService,
            com.securedoc.platform.application.pipeline.FinishedJobCleanupSettings finishedJobCleanupSettings) {
        return new com.securedoc.platform.application.pipeline.FinishedJobCleanupService(finishedJobCleanupPort,
                auditService, finishedJobCleanupSettings);
    }

    // --- Package finalization ---

    @Bean
    public PackageFinalizationService packageFinalizationService(
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            FindingRepository findingRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService) {
        return new PackageFinalizationService(packageRepository, documentRepository,
                findingRepository, eventPublisher, auditService);
    }

    @Bean
    public PackageProcessingRecoveryService packageProcessingRecoveryService(
            PackageRepository packageRepository,
            PackageLifecycleService packageLifecycleService,
            ProcessingIncidentService processingIncidentService,
            AuditService auditService,
            ProductTelemetryService productTelemetryService) {
        return new PackageProcessingRecoveryService(packageRepository, packageLifecycleService,
                processingIncidentService, auditService, productTelemetryService);
    }

    @Bean
    public TriggerPackageProcessingService triggerPackageProcessingService(
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            FindingRepository findingRepository,
            ArtifactRepository artifactRepository,
            ProcessingLockPort processingLockPort,
            PackageLifecycleService packageLifecycleService,
            AuditService auditService,
            ProcessingIncidentService processingIncidentService,
            com.securedoc.platform.application.pipeline.ExportJobQueue exportJobQueue,
            com.securedoc.platform.application.casefields.check.CaseFieldCheckService caseFieldCheck) {
        // Task 0121: the case-level steps the staged pipeline shares; there is no inline run any more.
        // Task 0107: with the case-field check before export.
        return new TriggerPackageProcessingService(packageRepository, documentRepository,
                findingRepository, artifactRepository, processingLockPort, packageLifecycleService,
                auditService, processingIncidentService, exportJobQueue,
                caseFieldCheck);
    }

    /**
     * Task 0048: {@code securedoc.processing.pipeline-mode}. Task 0121: staged only (Text, Find, Vision, Redact and
     * Export as jobs); empty means staged, and inline (or anything else) is refused at start (no silent fallback). The
     * same for {@code export-mode}: empty or job.
     */
    @Bean
    public com.securedoc.platform.application.pipeline.StagedProcessingSettings stagedProcessingSettings(
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.pipeline-mode:}") String pipelineMode,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-mode:}") String exportMode,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.stage-jobs.claim-lease-ms:120000}") long claimLeaseMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.stage-jobs.max-attempts:3}") int maxAttempts,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.stage-jobs.poll-interval-ms:1000}") long pollIntervalMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.stage-jobs.max-claim-expiries:6}") int maxWithServer) {
        var mode = com.securedoc.platform.application.pipeline.PipelineMode.parse(pipelineMode);
        com.securedoc.platform.application.pipeline.ExportMode.parse(exportMode);
        // Task 0067: the numbers of workers and of AI requests at once are ProcessingCapacity's.
        var defaults = com.securedoc.platform.application.pipeline.StagedProcessingSettings.defaults(mode);
        return new com.securedoc.platform.application.pipeline.StagedProcessingSettings(mode,
                java.time.Duration.ofMillis(claimLeaseMs), maxAttempts, defaults.textWorkers(), defaults.findWorkers(),
                defaults.redactWorkers(), java.time.Duration.ofMillis(pollIntervalMs), defaults.visionWorkers(),
                maxWithServer);
    }

    /** Task 0048: each staged step (and each gate) is one transaction of its own. */
    @Bean
    public com.securedoc.platform.application.port.out.TransactionPort transactionPort(
            org.springframework.transaction.PlatformTransactionManager transactionManager) {
        var template = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        template.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new com.securedoc.platform.application.port.out.TransactionPort() {
            @Override
            public <T> T inNewTransaction(java.util.function.Supplier<T> work) {
                return template.execute(status -> work.get());
            }
        };
    }

    @Bean
    public com.securedoc.platform.application.processing.service.StagedProcessingService stagedProcessingService(
            com.securedoc.platform.application.pipeline.StagedProcessingSettings stagedProcessingSettings,
            com.securedoc.platform.application.port.out.PipelineJobRepository pipelineJobRepository,
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            ProcessingLockPort processingLockPort,
            StartPackageProcessingUseCase startPackageProcessingUseCase,
            StartDocumentProcessingUseCase startDocumentProcessingUseCase,
            ExtractDocumentTextUseCase extractDocumentTextUseCase,
            DetectSensitiveDataUseCase detectSensitiveDataUseCase,
            RedactDocumentUseCase redactDocumentUseCase,
            PackageLifecycleService packageLifecycleService,
            ProcessingIncidentService processingIncidentService,
            PackageProcessingRecoveryService packageProcessingRecoveryService,
            AuditService auditService,
            ProductTelemetryService productTelemetryService,
            TriggerPackageProcessingService triggerPackageProcessingService,
            com.securedoc.platform.application.port.out.TransactionPort transactionPort,
            StoragePort storagePort,
            ArtifactRepository artifactRepository,
            com.securedoc.platform.application.port.out.PdfIntakeValidationPort pdfIntakeValidationPort,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            SensitiveContentAnalysisPort sensitiveContentAnalysisPort,
            AiRuntimeProperties ai,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.base-url:}") String visionUrl,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.model:}") String visionModel,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.outage.probe-seconds:60}") long outageProbeSeconds,
            @org.springframework.beans.factory.annotation.Value("${securedoc.reading.engine:STANDARD}") String readingEngine,
            @org.springframework.beans.factory.annotation.Value("${securedoc.reading.python.url:}") String readingServiceUrl, org.springframework.core.env.Environment readingSettings,
            FindingRepository findingRepository,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.other-label-beats-shape.enabled:false}") boolean otherLabelBeatsShape,
            org.springframework.beans.factory.ObjectProvider<CaseFieldConfig.Parts> caseFieldParts,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.DocumentReadingStore>
                    documentReadingStore,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.CaseKindsListVersion>
                    caseKindsListVersion,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.evidence-record.enabled:false}") boolean evidenceRecord) {
        // Task 0049: page batches. A page count that cannot be told means one job, whose step reports the problem.
        var batching = new com.securedoc.platform.application.processing.service.StagedProcessingService.PageBatching(
                tenant -> tenantRedactionPolicyRepository.findByTenantId(tenant)
                        .map(com.securedoc.platform.domain.business.TenantRedactionPolicy::pageBatches)
                        .orElse(com.securedoc.platform.domain.business.PageBatchSettings.DEFAULTS),
                document -> {
                    if (!"application/pdf".equals(document.mimeType().value())) return java.util.OptionalInt.empty();
                    var original = artifactRepository.findByDocumentIdAndTenantId(document.id(), document.tenantId())
                            .stream().filter(a -> a.isAvailable() && a.artifactType()
                                    == com.securedoc.platform.domain.artifact.ArtifactType.ORIGINAL).findFirst();
                    if (original.isEmpty()) return java.util.OptionalInt.empty();
                    try (var content = storagePort.retrieve(original.get().storageReference())) {
                        return java.util.OptionalInt.of(pdfIntakeValidationPort.inspect(content).pageCount());
                    } catch (java.io.IOException | RuntimeException unreadable) {
                        return java.util.OptionalInt.empty();
                    }
                },
                // Task 0052: shared pages only when one AI request may cover several pages.
                sensitiveContentAnalysisPort::mayCoverSeveralPages);
        return new com.securedoc.platform.application.processing.service.StagedProcessingService(
                stagedProcessingSettings, pipelineJobRepository, packageRepository, documentRepository,
                processingLockPort, startPackageProcessingUseCase, startDocumentProcessingUseCase,
                extractDocumentTextUseCase, detectSensitiveDataUseCase, redactDocumentUseCase, packageLifecycleService,
                processingIncidentService, packageProcessingRecoveryService, auditService,
                productTelemetryService, triggerPackageProcessingService, transactionPort, storagePort, batching)
                .withAiOutage(aiOutage(ai, visionUrl, visionModel, outageProbeSeconds))
                // Task 0218: the platform's reading, read and logged at start-up.
                .withReading(readingEngine(readingEngine, readingServiceUrl)).withReadingOutage(readingOutage(readingEngine, readingServiceUrl, readingSettings)) // 0270
                .withReadingBusyWait(readingBusyWait(readingSettings)) // 0297
                // Task 0263 part 2: which reading read each document's pages (internal only).
                .withReadingRecord(documentReadingStore.getIfAvailable(
                        () -> com.securedoc.platform.application.port.out.DocumentReadingStore.NONE))
                // Task 0142: a storage outage makes the work wait too; its probe asks the storage's own checks.
                .withStorageOutage(new com.securedoc.platform.application.processing.service.StorageOutage(
                        storagePort::ready, java.time.Clock.systemUTC(), Duration.ofSeconds(Math.max(5, outageProbeSeconds))))
                // Task 0313 (a): the case gate lets go of business holds; only with the switch on and keys set.
                .withCaseBusinessNumbers(otherLabelBeatsShape && valueFingerprints(caseFieldParts.getIfAvailable()) != null
                        ? new com.securedoc.platform.application.detection.service.CaseBusinessNumbers(findingRepository)
                        : null)
                // Task 0318 fix: the case gate fills the evidence record's 'rep' slot; only with the record on and keys set.
                .withCaseRepeats(evidenceRecord && valueFingerprints(caseFieldParts.getIfAvailable()) != null
                        ? new com.securedoc.platform.application.detection.service.CaseRepeats(findingRepository)
                        : null)
                // Task 0317: the kinds list version that searched each case (changelog 119), in both switch positions.
                .withKindsListVersion(caseKindsListVersion.getIfAvailable(),
                        com.securedoc.platform.domain.kinds.KindsList.builtIn().version());
    }

    /**
     * Task 0218 (owner 4 Dec 20:40): the platform's reading, {@code securedoc.reading.engine} (STANDARD by default), and
     * the reading service's address. Logged once at start-up; a name other than the two stops the start (fail closed).
     * PYTHON with no address still starts: every page is then read the standard way and logs READING_FALLBACK.
     */
    static com.securedoc.platform.application.reading.ReadingEngine readingEngine(String name, String serviceUrl) {
        var engine = com.securedoc.platform.application.reading.ReadingEngine.of(name);
        boolean service = serviceUrl != null && !serviceUrl.isBlank();
        var log = org.slf4j.LoggerFactory.getLogger(ApplicationServiceConfig.class);
        if (engine == com.securedoc.platform.application.reading.ReadingEngine.PYTHON && !service) {
            log.warn("READING_ENGINE engine=PYTHON service=NOT_CONFIGURED: every page is read the standard way "
                    + "(securedoc.reading.python.url)");
        } else {
            log.info("READING_ENGINE engine={} service={}", engine, service ? serviceUrl.strip() : "none");
            // Task 0263 (owner 6 Dec 18:13): whether the service answers now, UP or DOWN; DOWN is a loud warning. The
            // app starts either way: every page is then read the standard way until the service answers.
            if (engine == com.securedoc.platform.application.reading.ReadingEngine.PYTHON && service) {
                boolean up = new com.securedoc.platform.api.monitoring.ReadingServiceCheck(serviceUrl).check().code()
                        == com.documentplatform.monitoring.MonitoringCode.MON_WORKING;
                if (up) {
                    log.info("READING_SERVICE state=UP service={}", serviceUrl.strip());
                } else {
                    log.warn("""

                            ************************************************************************
                            READING_SERVICE state=DOWN service={}
                            The Python reading service does not answer. Cases wait until it does
                            (task 0270; the app starts it again where it can, and goes on by itself).
                            Start it (Start-LexaVault-Local.ps1 does) or see docs/install/READING-SERVICE.md.
                            ************************************************************************""",
                            serviceUrl.strip());
                }
            }
        }
        return engine;
    }

    /**
     * Task 0116: an AI server outage makes the work wait. The servers are down when none of them answers the check
     * monitoring uses (the text model's servers and the vision model's); without a model server nothing ever waits.
     */
    static com.securedoc.platform.application.processing.service.AiServerOutage aiOutage(AiRuntimeProperties ai,
            String visionUrl, String visionModel, long probeSeconds) {
        // Task 0139: no AI set up is not an outage; those pages go to a person instead of waiting.
        if (ai.isHeuristic() || !ai.isConfigured()) {
            return com.securedoc.platform.application.processing.service.AiServerOutage.never();
        }
        java.util.List<com.securedoc.platform.api.monitoring.ModelServerCheck> checks = new java.util.ArrayList<>();
        checks.add(new com.securedoc.platform.api.monitoring.ModelServerCheck(
                com.securedoc.platform.api.monitoring.MonitoringConfig.servers(ai), false));
        if (visionModel != null && !visionModel.isBlank()) {
            checks.add(new com.securedoc.platform.api.monitoring.ModelServerCheck(java.util.List.of(
                    com.securedoc.platform.api.monitoring.MonitoringConfig.server(visionLink(visionUrl, ai), visionModel,
                            ai.getApiKey())), false));
        }
        return new com.securedoc.platform.application.processing.service.AiServerOutage(
                () -> checks.stream().anyMatch(check -> check.check().state() == com.documentplatform.monitoring.CheckState.DOWN),
                java.time.Clock.systemUTC(), Duration.ofSeconds(Math.max(5, probeSeconds)));
    }

    /** Task 0027: export job settings. Task 0121: {@code securedoc.processing.export-mode} is empty or job. */
    @Bean
    public com.securedoc.platform.application.pipeline.ExportJobSettings exportJobSettings(
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-mode:}") String exportMode,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.retry-delay-ms:300000}") long retryDelayMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.max-attempts:3}") int maxAttempts,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.pause-after-failures:3}") int pauseAfterFailures,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.probe-interval-ms:300000}") long probeIntervalMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.claim-lease-ms:120000}") long claimLeaseMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.workers-per-destination:4}") int workersPerDestination,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.retry-schedule:5m,15m,1h,4h,12h}") String retrySchedule,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.rebuild-before-retry:3}") int rebuildBeforeRetry,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.failing-cases-to-pause:3}") int failingCasesToPause,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.failing-cases-window-ms:600000}") long failingCasesWindowMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.rate-limit-default-wait-ms:60000}") long rateLimitDefaultWaitMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.rate-limit-recovery-ms:600000}") long rateLimitRecoveryMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.all-unreachable-window-ms:120000}") long allUnreachableWindowMs,
            @org.springframework.beans.factory.annotation.Value("${securedoc.processing.export-jobs.max-claim-expiries:6}") int maxWithServer) {
        // Task 0028: retry-delay-ms and pause-after-failures are still read (and checked) but no longer used.
        return new com.securedoc.platform.application.pipeline.ExportJobSettings(
                com.securedoc.platform.application.pipeline.ExportMode.parse(exportMode),
                java.time.Duration.ofMillis(retryDelayMs), maxAttempts, pauseAfterFailures,
                java.time.Duration.ofMillis(probeIntervalMs), java.time.Duration.ofMillis(claimLeaseMs),
                // Task 0067: the number of workers is ProcessingCapacity's.
                workersPerDestination, Math.max(8, workersPerDestination),
                com.securedoc.platform.application.pipeline.ExportJobSettings.parseSchedule(retrySchedule),
                rebuildBeforeRetry, failingCasesToPause, java.time.Duration.ofMillis(failingCasesWindowMs),
                java.time.Duration.ofMillis(rateLimitDefaultWaitMs), java.time.Duration.ofMillis(rateLimitRecoveryMs),
                java.time.Duration.ofMillis(allUnreachableWindowMs), maxWithServer);
    }

    @Bean
    public com.securedoc.platform.application.pipeline.ExportJobQueue exportJobQueue(
            com.securedoc.platform.application.port.out.PipelineJobRepository pipelineJobRepository,
            DeliveryPort deliveryPort,
            AuditService auditService,
            com.securedoc.platform.application.pipeline.ExportJobSettings exportJobSettings) {
        return new com.securedoc.platform.application.pipeline.ExportJobQueue(pipelineJobRepository, deliveryPort,
                auditService, exportJobSettings, java.time.Clock.systemUTC());
    }

    /**
     * Task 0027: a paused destination is probed with the existing connection test for its kind. Task 0028: the same
     * check runs at once on a connection failure; the local export folder (its derived id) writes and deletes a test
     * file.
     */
    @Bean
    public com.securedoc.platform.application.port.out.ExportDestinationProbePort exportDestinationProbePort(
            IntegrationConnectionRepository integrationConnectionRepository,
            org.springframework.beans.factory.ObjectProvider<DocumentStoreConnectionTestPort> documentStoreConnectionTestPort,
            DerivedDestinationDeliveryPort derivedDestinationDeliveryPort,
            DeliveryPort deliveryPort) {
        return (tenantId, connectionId) -> {
            if (com.securedoc.platform.domain.pipeline.ExportDestinations.isLocalFolder(tenantId, connectionId)) {
                deliveryPort.checkDestination(tenantId);
                return;
            }
            var connection = integrationConnectionRepository.findByTenantIdAndId(tenantId, connectionId)
                    .orElseThrow(() -> new com.securedoc.platform.application.exception.NotFoundException(
                            "IntegrationConnection", connectionId.value().toString()));
            switch (connection.purpose()) {
                case DOCUMENT_STORE_DELIVERY -> {
                    DocumentStoreConnectionTestPort store = documentStoreConnectionTestPort.getIfAvailable();
                    if (store == null) throw new IllegalStateException("Document store delivery is not configured");
                    store.testConnection(connection);
                }
                case DERIVED_DOCUMENT_DELIVERY -> derivedDestinationDeliveryPort.testConnection(connection);
                default -> throw new IllegalStateException("Connection is not an export destination");
            }
        };
    }

    @Bean
    public com.securedoc.platform.application.pipeline.ExportJobService exportJobService(
            com.securedoc.platform.application.port.out.PipelineJobRepository pipelineJobRepository,
            com.securedoc.platform.application.port.out.ExportDestinationStateRepository exportDestinationStateRepository,
            ExportPackageDocumentsUseCase exportPackageDocumentsUseCase,
            DerivedDeliveryService derivedDeliveryService,
            PackageRepository packageRepository,
            PackageLifecycleService packageLifecycleService,
            ProcessDerivedRoutingUseCase processDerivedRoutingUseCase,
            ProcessingIncidentService processingIncidentService,
            AuditService auditService,
            com.securedoc.platform.application.port.out.ExportDestinationProbePort exportDestinationProbePort,
            IntegrationConnectionRepository integrationConnectionRepository,
            com.securedoc.platform.application.pipeline.ExportJobSettings exportJobSettings,
            com.securedoc.platform.application.port.out.ExportReachabilityAlertRepository exportReachabilityAlertRepository,
            com.securedoc.platform.application.port.in.RebuildPackageExportUseCase rebuildPackageExportUseCase,
            com.securedoc.platform.application.pipeline.ExportJobQueue exportJobQueue,
            CasePrimaryIdentifierLookup casePrimaryIdentifierLookup,
            DocumentRepository documentRepository, RoutingRuleRepository routingRuleRepository,
            DerivedDeliveryRepository derivedDeliveryRepository, ArtifactRepository artifactRepository,
            StoragePort storagePort, DeliveryPort deliveryPort, DeliverySubmissionRepository deliverySubmissionRepository,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields) {
        // Task 0312 (R13): the SPLITS part (splits also sent to the document store).
        var splitStore = new com.securedoc.platform.application.export.service.SplitStoreExportService(packageRepository,
                documentRepository, routingRuleRepository, derivedDeliveryRepository, artifactRepository, storagePort,
                deliveryPort, deliverySubmissionRepository, caseFields, auditService);
        return new com.securedoc.platform.application.pipeline.ExportJobService(pipelineJobRepository,
                exportDestinationStateRepository, exportReachabilityAlertRepository, exportPackageDocumentsUseCase,
                rebuildPackageExportUseCase, derivedDeliveryService, packageRepository, packageLifecycleService,
                new com.securedoc.platform.application.pipeline.MasterExportCompletion(packageRepository,
                        processDerivedRoutingUseCase, processingIncidentService, auditService),
                processingIncidentService, auditService, exportDestinationProbePort, integrationConnectionRepository,
                exportJobQueue, exportJobSettings, java.time.Clock.systemUTC(), casePrimaryIdentifierLookup)
                .withSplitStoreExport(splitStore);
    }


    /**
     * Bounded executor for polling intake: {@code PollingScheduler} runs each due source's poll here, off the
     * scheduler thread, so one slow source does not hold up the others.
     */
    @Bean(name = "pollingTaskExecutor")
    public ThreadPoolTaskExecutor pollingTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("polling-intake-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.initialize();
        return executor;
    }

    @Bean(name = "reviewResumeTaskExecutor")
    public ThreadPoolTaskExecutor reviewResumeTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setThreadNamePrefix("review-resume-");
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }

    @Bean
    public PackageProcessingDispatcher packageProcessingDispatcher(
            @Qualifier("reviewResumeTaskExecutor") TaskExecutor reviewResumeTaskExecutor,
            TriggerPackageProcessingUseCase triggerPackageProcessingUseCase,
            PackageProcessingDispatchLease packageProcessingDispatchLease,
            ProcessingStorageNodeReadiness processingStorageNodeReadiness,
            com.securedoc.platform.application.port.out.WorkGate workGate,
            PackageProcessingRecoveryService packageProcessingRecoveryService) {
        // Task 0023 C1: after 3 failed dispatches of the same case (at once for a licence denial),
        // the case is stopped as FAILED with a code and a Support incident instead of looping.
        return new InProcessPackageProcessingDispatcher(
                reviewResumeTaskExecutor, triggerPackageProcessingUseCase, packageProcessingDispatchLease,
                // Task 0060: nothing is dispatched while no work may be taken; the recovery takes it up afterwards.
                tenantId -> workGate.mayTakeWork() && processingStorageNodeReadiness.readyFor(tenantId),
                (command, failure, failedAttempts, maxAttempts) ->
                        packageProcessingRecoveryService.stopAfterDispatchFailure(
                                command.packageId(), command.tenantId(), failure, failedAttempts, maxAttempts,
                                command.correlationId()),
                3);
    }

    @Bean
    public ExportPackageDocumentsUseCase exportPackageDocumentsUseCase(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            DeliveryPort deliveryPort,
            DeliverySubmissionRepository deliverySubmissionRepository,
            PackageLifecycleService packageLifecycleService,
            AuditService auditService,
            com.securedoc.platform.application.record.RedactionRecordService redactionRecordService) {
        return new PackageDocumentExportService(documentRepository, packageRepository, caseFields,
                artifactRepository, storagePort, deliveryPort, deliverySubmissionRepository, packageLifecycleService, auditService,
                redactionRecordService);
    }

    /** Task 0294 (R7): the redaction record per delivered document. */
    @Bean
    public com.securedoc.platform.application.record.RedactionRecordService redactionRecordService(
            com.securedoc.platform.application.port.out.RedactionRecordRepository redactionRecordRepository,
            FindingRepository findingRepository,
            com.securedoc.platform.application.port.out.AuditQueryPort auditQueryPort,
            DocumentRepository documentRepository,
            AuditService auditService,
            com.securedoc.platform.application.port.out.RedactionRecordPdfPort redactionRecordPdfPort,
            com.securedoc.platform.application.port.out.CaseIntakeTypes caseIntakeTypes,
            RoutingRuleRepository routingRuleRepository,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.CaseKindsListVersion>
                    caseKindsListVersion,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.compliance.ComplianceReportService>
                    complianceReports) {
        return new com.securedoc.platform.application.record.RedactionRecordService(redactionRecordRepository,
                findingRepository, auditQueryPort, documentRepository, auditService, redactionRecordPdfPort)
                // Task 0307 (R12): a migration case's record says when routing skips live-only rules.
                .withRouting(caseIntakeTypes, routingRuleRepository)
                .withKindsListVersions(caseKindsListVersion.getIfAvailable()) // task 0317
                .withSettingsAt(settingsAt(complianceReports.getIfAvailable())); // task 0322
    }

    private static com.securedoc.platform.application.record.RedactionRecordService.SettingsAt settingsAt(
            com.securedoc.platform.application.compliance.ComplianceReportService reports) {
        return reports == null ? null : reports::settingsAt;
    }

    /** Task 0028: the export job's one rebuild, done by the same export service that owns the idempotency identities. */
    @Bean
    public com.securedoc.platform.application.port.in.RebuildPackageExportUseCase rebuildPackageExportUseCase(
            ExportPackageDocumentsUseCase exportPackageDocumentsUseCase) {
        if (exportPackageDocumentsUseCase instanceof com.securedoc.platform.application.port.in.RebuildPackageExportUseCase rebuild) {
            return rebuild;
        }
        throw new IllegalStateException("The export service can't rebuild an export");
    }


    @Bean
    public RoutingRuleService routingRuleService(RoutingRuleRepository routingRuleRepository,
                                                 IntegrationConnectionRepository integrationConnectionRepository,
                                                 AuditService auditService) {
        return new RoutingRuleService(routingRuleRepository, integrationConnectionRepository, auditService);
    }

    @Bean
    public DerivedDeliveryService derivedDeliveryService(DerivedDeliveryRepository derivedDeliveryRepository,
                                                         IntegrationConnectionRepository integrationConnectionRepository,
                                                         ArtifactRepository artifactRepository,
                                                         StoragePort storagePort,
                                                         DerivedDestinationDeliveryPort derivedDestinationDeliveryPort,
                                                         AuditService auditService,
                                                         PackageRepository packageRepository) {
        return new DerivedDeliveryService(derivedDeliveryRepository, integrationConnectionRepository,
                artifactRepository, storagePort, derivedDestinationDeliveryPort, auditService, packageRepository);
    }

    @Bean
    public DerivedDeliveryAttentionQuery derivedDeliveryAttentionQuery(DerivedDeliveryRepository derivedDeliveryRepository,
                                                                       CasePrimaryIdentifierLookup casePrimaryIdentifierLookup) {
        return new DerivedDeliveryAttentionQuery(derivedDeliveryRepository, casePrimaryIdentifierLookup);
    }

    @Bean
    public ProcessDerivedRoutingUseCase processDerivedRoutingUseCase(RoutingRuleRepository routingRuleRepository,
                                                                     DerivedDeliveryRepository derivedDeliveryRepository,
                                                                     IntegrationConnectionRepository integrationConnectionRepository,
                                                                     DocumentRepository documentRepository,
                                                                     ArtifactRepository artifactRepository,
                                                                     StoragePort storagePort,
                                                                     RoutingMarkerDetectionPort routingMarkerDetectionPort,
                                                                     DerivedPdfBuilderPort derivedPdfBuilderPort,
                                                                     DerivedDeliveryService derivedDeliveryService,
                                                                     AuditService auditService,
                                                                     com.securedoc.platform.application.pipeline.ExportJobQueue exportJobQueue,
                                                                     com.securedoc.platform.application.port.out.CaseBatchScope caseBatchScope,
                                                                     com.securedoc.platform.application.port.out.CaseIntakeTypes caseIntakeTypes) {
        // Task 0027: with export jobs on, each split document is queued as a SPLIT_EXPORT job instead of sent at once.
        // Task 0052: after a switch back to inline, so are those of a case that its own export job exported.
        return new DerivedRoutingService(routingRuleRepository, derivedDeliveryRepository,
                integrationConnectionRepository, documentRepository, artifactRepository, storagePort,
                routingMarkerDetectionPort, derivedPdfBuilderPort, derivedDeliveryService, auditService,
                exportJobQueue).withBatches(caseBatchScope)
                // Task 0307 (R12): a migration case routes only under rules that apply to it.
                .withIntakeTypes(caseIntakeTypes);
    }

    @Bean
    public DerivedConnectionTestService derivedConnectionTestService(IntegrationConnectionRepository integrationConnectionRepository,
                                                                     DerivedDestinationDeliveryPort derivedDestinationDeliveryPort,
                                                                     AuditService auditService) {
        return new DerivedConnectionTestService(integrationConnectionRepository, derivedDestinationDeliveryPort, auditService);
    }

    @Bean
    public GetTechnicalExceptionQuery getTechnicalExceptionQuery(
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            PackageLifecycleRepository packageLifecycleRepository,
            ArtifactRepository artifactRepository,
            AuditQueryPort auditQueryPort,
            ProcessingIncidentRepository processingIncidentRepository) {
        return new TechnicalExceptionQueryService(
                packageRepository, documentRepository, packageLifecycleRepository, artifactRepository, auditQueryPort,
                processingIncidentRepository);
    }

    @Bean
    public RetryTechnicalFailureService retryTechnicalFailureUseCase(
            GetTechnicalExceptionQuery technicalExceptionQuery,
            PackageRepository packageRepository,
            DocumentRepository documentRepository,
            FindingRepository findingRepository,
            ArtifactRepository artifactRepository,
            PackageLifecycleService packageLifecycleService,
            PackageProcessingDispatcher packageProcessingDispatcher,
            AuditService auditService,
            ProcessingIncidentService processingIncidentService,
            ProcessingLockPort processingLockPort) {
        return new RetryTechnicalFailureService(technicalExceptionQuery, packageRepository, documentRepository,
                findingRepository, artifactRepository, packageLifecycleService, packageProcessingDispatcher, auditService,
                processingIncidentService, processingLockPort);
    }

    /** Task 0297 (4): IT retries every case stopped as too busy (LV-PRC-012) since a time, through the per-case retry. */
    @Bean
    public com.securedoc.platform.application.technical.service.ReadingBusyRetryService readingBusyRetryService(
            ProcessingIncidentRepository processingIncidentRepository, PackageRepository packageRepository,
            RetryTechnicalFailureService retryTechnicalFailureUseCase, AuditService auditService) {
        return new com.securedoc.platform.application.technical.service.ReadingBusyRetryService(
                processingIncidentRepository, packageRepository, retryTechnicalFailureUseCase, auditService,
                java.time.Clock.systemUTC());
    }

    @Bean
    public ReprocessPackageUseCase reprocessPackageUseCase(
            PackageRepository packageRepository, DocumentRepository documentRepository,
            FindingRepository findingRepository, ArtifactRepository artifactRepository,
            PackageLifecycleService packageLifecycleService,
            PackageProcessingDispatcher packageProcessingDispatcher, AuditService auditService,
            IntakeLicence intakeLicence,
            com.securedoc.platform.application.port.out.CaseBatchScope caseBatchScope) {
        // Task 0104: "Process again" on a case of several batches processes its current batch only.
        return new ReprocessPackageService(packageRepository, documentRepository, findingRepository,
                artifactRepository, packageLifecycleService, packageProcessingDispatcher, auditService,
                intakeLicence).withBatches(caseBatchScope);
    }

    /** Task 0076. */
    @Bean
    public com.securedoc.platform.application.lifecycle.service.BulkApprovalService bulkApprovalService(
            ApproveFinalDeliveryUseCase approveFinalDeliveryUseCase, PackageLifecycleService packageLifecycleService,
            com.securedoc.platform.application.port.out.CaseReviewersPort caseReviewersPort, AuditService auditService) {
        return new com.securedoc.platform.application.lifecycle.service.BulkApprovalService(approveFinalDeliveryUseCase,
                packageLifecycleService, caseReviewersPort, auditService);
    }

    /** Task 0071. */
    @Bean
    public com.securedoc.platform.application.review.service.RejectCaseService rejectCaseService(
            PackageRepository packageRepository,
            com.securedoc.platform.application.port.out.PackageRejectionRepository packageRejectionRepository,
            PackageLifecycleService packageLifecycleService,
            com.securedoc.platform.application.port.out.PipelineJobRepository pipelineJobRepository,
            AuditService auditService) {
        return new com.securedoc.platform.application.review.service.RejectCaseService(packageRepository,
                packageRejectionRepository, packageLifecycleService, pipelineJobRepository, auditService);
    }

    @Bean
    public ApproveFinalDeliveryUseCase approveFinalDeliveryUseCase(
            PackageRepository packageRepository, PackageLifecycleService packageLifecycleService,
            PackageProcessingDispatcher packageProcessingDispatcher, AuditService auditService) {
        return new FinalDeliveryApprovalService(packageRepository, packageLifecycleService,
                packageProcessingDispatcher, auditService);
    }


    // --- Worker beans ---

    @Bean
    @ConfigurationProperties(prefix = "securedoc.worker")
    public ProcessingWorkerConfig processingWorkerConfig() {
        return new ProcessingWorkerConfig();
    }

    @Bean
    public ProcessingWorkCoordinator processingWorkCoordinator(
            StartPackageProcessingUseCase startPackageProcessingUseCase,
            StartDocumentProcessingUseCase startDocumentProcessingUseCase,
            ExtractDocumentTextUseCase extractDocumentTextUseCase,
            DetectSensitiveDataUseCase detectSensitiveDataUseCase,
            RedactDocumentUseCase redactDocumentUseCase) {
        return new ProcessingWorkCoordinator(startPackageProcessingUseCase,
                startDocumentProcessingUseCase, extractDocumentTextUseCase,
                detectSensitiveDataUseCase, redactDocumentUseCase);
    }

    @Bean
    @ConditionalOnProperty(name = "securedoc.worker.enabled", havingValue = "true", matchIfMissing = false)
    public ProcessingWorker processingWorker(
            PackageRepository packageRepository,
            ProcessingWorkCoordinator coordinator,
            ProcessingWorkerConfig config) {
        return new ProcessingWorker(packageRepository, coordinator, config);
    }
    private static void putIfPresent(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value.trim());
        }
    }


    /** Task 0274: where an entity's own watched folder may be (checked on save and before every scan). */
    @Bean
    public com.securedoc.platform.infrastructure.intake.WatchedFolderPaths watchedFolderPaths(WatchedFolderProperties properties,
            IntegrationConnectionRepository integrationConnectionRepository) {
        return new com.securedoc.platform.infrastructure.intake.WatchedFolderPaths(properties, integrationConnectionRepository);
    }

    static com.securedoc.platform.application.processing.service.ReadingBusyWait readingBusyWait(
            org.springframework.core.env.Environment settings) {
        // Task 0297 (design chat 9 Dec 01:10): a busy reading service makes the job wait, then fail closed (LV-PRC-012).
        // Internal switch, on by default; off = a page not read while the service answers fails at once, as before.
        // A wrong value stops the start (fail closed); logged once: READING_BUSY_WAIT_SETTING.
        String enabled = settings.getProperty("securedoc.reading.busy-wait.enabled", "true").strip();
        if (!enabled.equals("true") && !enabled.equals("false")) {
            throw new IllegalStateException("securedoc.reading.busy-wait.enabled must be true or false");
        }
        com.securedoc.platform.application.processing.service.ReadingBusyWait busyWait;
        try {
            busyWait = com.securedoc.platform.application.processing.service.ReadingBusyWait.of(Boolean.parseBoolean(enabled),
                    settings.getProperty("securedoc.reading.busy-wait.delays",
                            com.securedoc.platform.application.processing.service.ReadingBusyWait.DEFAULT_DELAYS));
        } catch (IllegalArgumentException wrong) {
            throw new IllegalStateException("securedoc.reading.busy-wait.delays: " + wrong.getMessage());
        }
        org.slf4j.LoggerFactory.getLogger(ApplicationServiceConfig.class).info("READING_BUSY_WAIT_SETTING {}", busyWait.describe());
        return busyWait;
    }

    /**
     * Task 0270 (owner 6 Dec 23:43, "Python reader only"; 7 Dec 07:13, the standard fallback removed): with the Python
     * reading, a page it does not read is never read the standard way: the work waits while the service is down
     * ({@link com.securedoc.platform.application.processing.service.ReadingOutage}; its check is the one IT monitoring
     * uses), and the app starts the service again where it can
     * ({@link com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceRestart}). PYTHON with no address stops the start
     * (fail closed), and so does the removed {@code securedoc.reading.standard-fallback=true}: a setting that no longer
     * does anything is never taken silently. Logged once: {@code READING_OUTAGE_SETTING probeSeconds= restart=}.
     */
    static com.securedoc.platform.application.processing.service.ReadingOutage readingOutage(String engineName,
            String serviceUrl, org.springframework.core.env.Environment settings) {
        var log = org.slf4j.LoggerFactory.getLogger(ApplicationServiceConfig.class);
        if (Boolean.parseBoolean(settings.getProperty("securedoc.reading.standard-fallback", "false").strip())) {
            throw new IllegalStateException("securedoc.reading.standard-fallback was removed (task 0270, owner 7 Dec): "
                    + "a page the reading service does not read is never read the standard way; remove the setting");
        }
        var engine = com.securedoc.platform.application.reading.ReadingEngine.of(engineName);
        boolean python = engine == com.securedoc.platform.application.reading.ReadingEngine.PYTHON;
        boolean service = serviceUrl != null && !serviceUrl.isBlank();
        if (python && !service) {
            throw new IllegalStateException("securedoc.reading.engine=PYTHON needs securedoc.reading.python.url "
                    + "(task 0270: no page is read the standard way instead)");
        }
        long probeSeconds = Math.max(5, settings.getProperty("securedoc.reading.outage.probe-seconds", Long.class, 15L));
        if (!python) {
            log.info("READING_OUTAGE_SETTING probeSeconds={} restart=off", probeSeconds);
            return com.securedoc.platform.application.processing.service.ReadingOutage.never();
        }
        String prefix = "securedoc.reading.python.restart.";
        var restart = com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceRestart.of(
                new com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceRestart.Settings(
                        settings.getProperty(prefix + "python", ""), settings.getProperty(prefix + "directory", ""),
                        settings.getProperty(prefix + "args", ""), settings.getProperty(prefix + "log-file", ""),
                        settings.getProperty(prefix + "pid-file", ""), settings.getProperty(prefix + "marker-file", ""),
                        settings.getProperty(prefix + "max-tries", Integer.class, 3),
                        settings.getProperty(prefix + "min-seconds", Integer.class, 60)), serviceUrl);
        log.info("READING_OUTAGE_SETTING probeSeconds={} restart={}", probeSeconds,
                restart.describe());
        String url = serviceUrl.strip();
        String expectedEngine = readingServiceEngine(url, settings.getProperty("securedoc.reading.python.engine", "doctr"),
                new com.securedoc.platform.api.monitoring.ReadingServiceCheck(url).answeredEngine());
        return new com.securedoc.platform.application.processing.service.ReadingOutage(
                () -> new com.securedoc.platform.api.monitoring.ReadingServiceCheck(url, expectedEngine).check().code()
                        != com.documentplatform.monitoring.MonitoringCode.MON_WORKING,
                java.time.Clock.systemUTC(), Duration.ofSeconds(probeSeconds)).withRestart(restart);
    }

    /**
     * Task C1 (design chat 11 Dec 19:48, R4/R6): the reading engine the service must run
     * ({@code securedoc.reading.python.engine}, doctr by default), checked once at start against what the service
     * answers now ({@code answered}; null when it does not answer yet: the app starts it, and every page's answer is
     * checked anyway). Blank, or a service already up with another engine, stops the start (fail closed): a customer's
     * install never reads with an engine no proof ran. Logged once: {@code READING_SERVICE_ENGINE expected= answered=}.
     */
    static String readingServiceEngine(String serviceUrl, String expected, String answered) {
        var log = org.slf4j.LoggerFactory.getLogger(ApplicationServiceConfig.class);
        if (expected == null || expected.isBlank()) {
            throw new IllegalStateException("securedoc.reading.python.engine is empty: say which reading engine the "
                    + "reading service must run (doctr)");
        }
        String engine = expected.strip();
        if (answered != null && !com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient.sameEngine(engine, answered)) {
            throw new IllegalStateException("the reading service at " + serviceUrl + " runs the engine '" + answered
                    + "', not '" + engine + "' (securedoc.reading.python.engine): start it with --engine " + engine
                    + " (docs/install/READING-SERVICE.md)");
        }
        log.info("READING_SERVICE_ENGINE expected={} answered={}", engine, answered == null ? "none-yet" : answered);
        return engine;
    }
}
