package com.securedoc.platform.api.platform;

import com.securedoc.platform.api.config.AiRuntimeProperties;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.api.config.AiServerPoolConfiguration;
import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.application.port.out.PackageLifecycleRepository;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.out.ProcessingIncidentRepository;
import com.securedoc.platform.application.audit.query.AuditRecordFilter;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.processing.ProcessingIncident;
import com.securedoc.platform.domain.processing.ProcessingIncidentStatus;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.delivery.LocalDeliveryProperties;
import com.securedoc.platform.infrastructure.intake.WatchedFolderProperties;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import com.securedoc.platform.infrastructure.resilience.TechnicalResilienceProperties;
import com.securedoc.platform.application.storage.ProcessingStorageConfigurationService;
import com.securedoc.platform.domain.storage.ProcessingStorageProvider;
import com.securedoc.platform.domain.storage.ProcessingStorageProviderType;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Unit 24 safe technical visibility. Secrets/tokens are never serialized; only configuration state is returned.
 */
@Service
public class PlatformHealthService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PlatformHealthService.class);

    /**
     * Task 0023 C7 (#336-#338): a failed health probe is logged with the component, a code and the exception type
     * only (never a message, URL or key): {@code PLATFORM_HEALTH_CHECK_FAILED component=<c> code=<CODE> type=<T>}.
     */
    private static void logProbeFailure(String component, String code, Exception cause) {
        // Task 0026: and the LexaVault code, LV-SYS-006 "Health check failed".
        log.warn("PLATFORM_HEALTH_CHECK_FAILED component={} code={} type={} lvCode={}", component, code,
                cause == null ? "none" : cause.getClass().getSimpleName(), LvErrorCode.SYS_006.code());
    }

    private final DataSource dataSource;
    private final AiRuntimeProperties ai;
    private final TesseractOcrProperties ocr;
    private final ProcessingStorageConfigurationService processingStorage;
    private final LocalDeliveryProperties localDelivery;
    private final IntegrationConnectionRepository integrationConnections;
    private final WatchedFolderProperties watchedFolder;
    private final TechnicalResilienceProperties resilience;
    private final Environment environment;
    private final PackageRepository packageRepository;
    private final PackageLifecycleRepository lifecycleRepository;
    private final AuditQueryPort auditQueryPort;
    private final ProcessingIncidentRepository processingIncidentRepository;
    private final WatchedFolderScheduler watchedFolderScheduler;
    /** Task 0345: the stages' work and this server's workers; absent in contexts without the stage workers. */
    private org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.api.processing.StageWorkCheck> stageWork;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void stageWork(org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.api.processing.StageWorkCheck> stageWork) {
        this.stageWork = stageWork;
    }

    public PlatformHealthService(DataSource dataSource,
                                 AiRuntimeProperties ai,
                                 TesseractOcrProperties ocr,
                                 ProcessingStorageConfigurationService processingStorage,
                                 LocalDeliveryProperties localDelivery,
                                 IntegrationConnectionRepository integrationConnections,
                                 WatchedFolderProperties watchedFolder,
                                 TechnicalResilienceProperties resilience,
                                 Environment environment,
                                 PackageRepository packageRepository,
                                 PackageLifecycleRepository lifecycleRepository,
                                 AuditQueryPort auditQueryPort,
                                 ProcessingIncidentRepository processingIncidentRepository,
                                 WatchedFolderScheduler watchedFolderScheduler) {
        this.dataSource = dataSource;
        this.ai = ai;
        this.ocr = ocr;
        this.processingStorage = processingStorage;
        this.localDelivery = localDelivery;
        this.integrationConnections = integrationConnections;
        this.watchedFolder = watchedFolder;
        this.resilience = resilience;
        this.environment = environment;
        this.packageRepository = packageRepository;
        this.lifecycleRepository = lifecycleRepository;
        this.auditQueryPort = auditQueryPort;
        this.processingIncidentRepository = processingIncidentRepository;
        this.watchedFolderScheduler = watchedFolderScheduler;
    }

    public PlatformAdminOverviewResponse overview(TenantId tenantId, boolean probe) {
        List<PlatformHealthItem> providers = new ArrayList<>();
        providers.add(databaseHealth(probe));
        providers.add(aiHealth(probe));
        providers.add(ocrHealth(probe));
        providers.add(storageHealth(probe));
        providers.add(deliveryHealth(tenantId, probe));
        var stages = stageWork == null ? null : stageWork.getIfAvailable();
        if (stages != null) providers.add(stageHealth(stages));

        int packageProcessingMaxAttempts;
        try {
            packageProcessingMaxAttempts = Math.max(2, Integer.parseInt(environment.getProperty(
                    "securedoc.processing.coordination.max-processing-attempts", "3")));
        } catch (NumberFormatException ignored) {
            packageProcessingMaxAttempts = 3;
        }
        var resilienceSummary = new PlatformAdminOverviewResponse.ResilienceSummary(
                resilience.getMaxAttempts(), resilience.getInitialBackoffMs(), packageProcessingMaxAttempts,
                ai.isSecondaryEnabled(), ai.getSecondaryProvider(), safe(ai.getSecondaryModel()));
        String deliveryType = environment.getProperty("securedoc.delivery.type", "local");
        String identityMode = environment.getProperty("securedoc.security.mode", "OIDC").trim().toUpperCase();
        boolean documentStoreConfigured = integrationConnections.findEnabledDocumentStoreByTenantId(tenantId)
                .filter(c -> c.isMainDestinationFolder() || c.destination() != null).isPresent(); // 0087: a store needs its profile; R27-C2: a folder none
        var integrationSummary = new PlatformAdminOverviewResponse.IntegrationSummary(
                deliveryType, documentStoreConfigured, identityMode, "OIDC".equals(identityMode));

        Map<String, TechnicalExceptionItem> exceptionByPackage = new LinkedHashMap<>();

        // Structured incidents are authoritative for new failures and remain visible even when
        // business completes through manual continuity. Legacy audit discovery below preserves
        // visibility for incidents created before migration 021.
        Map<String, ProcessingIncident> latestIncidentByPackage = new LinkedHashMap<>();
        processingIncidentRepository.findRecentByTenantId(tenantId, 100).forEach(incident ->
                latestIncidentByPackage.putIfAbsent(incident.packageId().toString(), incident));
        latestIncidentByPackage.values().stream()
                .filter(incident -> incident.status() != ProcessingIncidentStatus.RESOLVED
                        && incident.status() != ProcessingIncidentStatus.AUTO_CLOSED)
                .forEach(incident -> packageRepository.findByIdAndTenantId(incident.packageId(), tenantId)
                        .ifPresent(pkg -> exceptionByPackage.putIfAbsent(pkg.id().toString(), technicalExceptionItem(pkg, tenantId, incident))));

        packageRepository.findByTenantId(tenantId, 0, 250).stream()
                .filter(pkg -> pkg.status() == PackageStatus.FAILED)
                .filter(pkg -> processingIncidentRepository.findLatestByPackageIdAndTenantId(pkg.id(), tenantId)
                        .map(incident -> incident.status() != ProcessingIncidentStatus.RESOLVED
                                && incident.status() != ProcessingIncidentStatus.AUTO_CLOSED)
                        .orElse(true))
                .forEach(pkg -> exceptionByPackage.putIfAbsent(pkg.id().toString(), technicalExceptionItem(pkg, tenantId)));

        auditQueryPort.findByFilter(new AuditRecordFilter(tenantId,
                        AuditAction.BUSINESS_MANUAL_FALLBACK_STARTED.name(), null, "DocumentPackage", null,
                        null, null, null, null, 100, true)).stream()
                .map(record -> record.resourceId())
                .filter(resourceId -> resourceId != null && !resourceId.isBlank())
                .distinct()
                .forEach(resourceId -> {
                    try {
                        packageRepository.findByIdAndTenantId(PackageId.of(UUID.fromString(resourceId)), tenantId)
                                .ifPresent(pkg -> exceptionByPackage.putIfAbsent(resourceId, technicalExceptionItem(pkg, tenantId)));
                    } catch (IllegalArgumentException ignored) {
                        // Audit data is immutable; ignore a malformed legacy resource identifier rather than breaking admin overview.
                    }
                });
        var exceptions = List.copyOf(exceptionByPackage.values());

        return new PlatformAdminOverviewResponse(Instant.now(), providers,
                watchedFolderScheduler.status(), resilienceSummary, integrationSummary, exceptions);
    }

    private TechnicalExceptionItem technicalExceptionItem(com.securedoc.platform.domain.document.DocumentPackage pkg,
                                                         TenantId tenantId,
                                                         ProcessingIncident incident) {
        Instant holdUntil = lifecycleRepository.findByPackageIdAndTenantId(pkg.id(), tenantId)
                .flatMap(lifecycle -> lifecycle.technicalHoldUntil()).orElse(null);
        return new TechnicalExceptionItem(pkg.id().toString(), incident.reasonCode(),
                pkg.status().name(), pkg.documents().size(), incident.firstObservedAt(), holdUntil);
    }

    private TechnicalExceptionItem technicalExceptionItem(com.securedoc.platform.domain.document.DocumentPackage pkg,
                                                         TenantId tenantId) {
        Instant holdUntil = lifecycleRepository.findByPackageIdAndTenantId(pkg.id(), tenantId)
                .flatMap(lifecycle -> lifecycle.technicalHoldUntil()).orElse(null);
        Instant failedAt = auditQueryPort.findByFilter(new AuditRecordFilter(tenantId,
                        AuditAction.DOCUMENT_PROCESSING_FAILED.name(), null, "DocumentPackage", pkg.id().toString(),
                        null, null, null, null, 20, true)).stream()
                .map(record -> record.occurredAt())
                .max(Instant::compareTo)
                .orElse(pkg.updatedAt());
        return new TechnicalExceptionItem(pkg.id().toString(), "TECHNICAL_FAILURE",
                pkg.status().name(), pkg.documents().size(), failedAt, holdUntil);
    }

    private PlatformHealthItem databaseHealth(boolean probe) {
        if (!probe) return item("database", "PostgreSQL", "Database", "postgresql", "CONFIGURED", true,
                "Datasource configured");
        try (var connection = dataSource.getConnection()) {
            boolean ok = connection.isValid(2);
            if (!ok) logProbeFailure("database", "CONNECTION_INVALID", null);
            return item("database", "PostgreSQL", "Database", "postgresql", ok ? "HEALTHY" : "UNHEALTHY", true,
                    ok ? "Connection valid" : "Connection validation failed");
        } catch (Exception e) {
            logProbeFailure("database", "CONNECTION_UNAVAILABLE", e);
            return item("database", "PostgreSQL", "Database", "postgresql", "UNHEALTHY", true,
                    "Connection unavailable");
        }
    }

    /**
     * Task 0139: the one connector. NOT_CONFIGURED when no AI link or text model is set (the pages that need the AI then
     * go to a person); otherwise each server is asked for its models ({@code GET /v1/models}) and must offer the model.
     */
    private PlatformHealthItem aiHealth(boolean probe) {
        String provider = safe(ai.getProvider()).toLowerCase();
        boolean heuristic = ai.isHeuristic();
        boolean configured = heuristic || ai.isConfigured();
        if (!probe || heuristic || !configured) {
            return item("ai", "Sensitive-content AI", "AI", provider, configured ? "CONFIGURED" : "NOT_CONFIGURED",
                    configured, aiDetail());
        }
        try {
            var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            List<String> links = ai.isPoolEnabled()
                    ? AiServerPoolConfiguration.parse(ai.getPoolNodeUrls()).stream()
                            .map(AiServerPoolConfiguration.NodeTarget::baseUrl).toList()
                    : List.of(ai.getBaseUrl());
            int ready = 0;
            int reachable = 0;
            for (String link : links) {
                try {
                    HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(
                            OpenAiCompatibleSensitiveContentAnalysisAdapter.serverRoot(link) + "/v1/models"));
                    if (notBlank(ai.getApiKey())) request.header("Authorization", "Bearer " + ai.getApiKey());
                    var response = client.send(request.timeout(Duration.ofSeconds(3)).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() >= 200 && response.statusCode() < 300) {
                        reachable++;
                        if (offersModel(response.body(), ai.getModel())) ready++;
                        else logProbeFailure("ai", "MODEL_MISSING", null);
                    } else {
                        logProbeFailure("ai", "HTTP_" + response.statusCode(), null);
                    }
                } catch (Exception failure) {
                    // Aggregate health deliberately tolerates individual-server failure; the reason is logged.
                    logProbeFailure("ai", failure instanceof IllegalArgumentException ? "CONFIGURATION_INVALID"
                            : "UNREACHABLE", failure);
                }
            }
            String detail = ai.isPoolEnabled() ? aiDetail() + "; ready nodes: " + ready + "/" + links.size()
                    + "; reachable nodes: " + reachable + "/" + links.size() : aiDetail();
            return item("ai", "Sensitive-content AI", "AI", provider, ready > 0 ? "HEALTHY" : "UNHEALTHY", configured,
                    detail);
        } catch (Exception e) {
            logProbeFailure("ai", e instanceof IllegalArgumentException ? "CONFIGURATION_INVALID" : "UNREACHABLE", e);
            return item("ai", "Sensitive-content AI", "AI", provider, "UNHEALTHY", configured, aiDetail());
        }
    }

    private static boolean offersModel(String responseBody, String requiredModel) {
        if (responseBody == null || responseBody.isBlank() || requiredModel == null || requiredModel.isBlank()) {
            return false;
        }
        try {
            tools.jackson.databind.JsonNode root = tools.jackson.databind.json.JsonMapper.builderWithJackson2Defaults().build().readTree(responseBody);
            for (tools.jackson.databind.JsonNode candidate : root.path("data")) {
                if (requiredModel.equals(candidate.path("id").asString(""))) return true;
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }

    private String aiDetail() {
        String model = safe(ai.getModel());
        int tenantProfiles = ai.getTenantProfiles().size();
        String base = model.isBlank() ? "No AI model set" : "Default model: " + model;
        if (ai.isPoolEnabled()) {
            int configuredNodes;
            try {
                configuredNodes = AiServerPoolConfiguration.parse(ai.getPoolNodeUrls()).size();
            } catch (RuntimeException invalid) {
                // The pool parser writes its own fixed messages (no raw entry or URL user info, task 0023 B8).
                log.warn("AI_POOL_CONFIGURATION_INVALID type={} detail={}", invalid.getClass().getSimpleName(),
                        com.securedoc.platform.application.exception.AuthoredMessages.messageOr(invalid, "none"));
                configuredNodes = 0;
            }
            base += "; server pool: enabled; configured nodes: " + configuredNodes;
        } else {
            base += "; server pool: disabled";
        }
        return base + "; tenant profiles: " + tenantProfiles;
    }

    private PlatformHealthItem ocrHealth(boolean probe) {
        boolean configured = notBlank(ocr.getExecutable());
        if (!probe) return item("ocr", "OCR", "OCR", "tesseract", configured ? "CONFIGURED" : "NOT_CONFIGURED",
                configured, "Language: " + safe(ocr.getLanguage()));
        try {
            Process process = new ProcessBuilder(ocr.getExecutable(), "--version").redirectErrorStream(true).start();
            boolean finished = process.waitFor(3, TimeUnit.SECONDS);
            boolean ok = finished && process.exitValue() == 0;
            if (!finished) process.destroyForcibly();
            if (!ok) logProbeFailure("ocr", finished ? "EXIT_" + process.exitValue() : "TIMEOUT", null);
            return item("ocr", "OCR", "OCR", "tesseract", ok ? "HEALTHY" : "UNHEALTHY", configured,
                    "Language: " + safe(ocr.getLanguage()));
        } catch (Exception e) {
            logProbeFailure("ocr", "EXECUTABLE_UNAVAILABLE", e);
            return item("ocr", "OCR", "OCR", "tesseract", "UNHEALTHY", configured,
                    "Tesseract executable unavailable");
        }
    }

    private PlatformHealthItem storageHealth(boolean probe) {
        try {
            var overview = processingStorage.overview();
            if (overview.deploymentDefault() == null) {
                return item("storage", "Processing storage", "Storage", "managed", "NOT_CONFIGURED", false,
                        "Platform Operations setup required; document intake/processing is disabled");
            }
            ProcessingStorageProvider provider = overview.providers().stream()
                    .filter(p -> p.id().equals(overview.deploymentDefault().providerId()))
                    .findFirst().orElse(null);
            String providerType = provider == null ? "managed" : provider.providerType().name().toLowerCase();
            String status = overview.ready() ? "HEALTHY" : "UNHEALTHY";
            boolean unsafeLocalCluster = provider != null
                    && provider.providerType() == ProcessingStorageProviderType.LOCAL_FILESYSTEM
                    && overview.activeNodeCount() > 1;
            String detail = overview.ready()
                    ? "Configured and validated on every active node"
                    : unsafeLocalCluster
                        ? "LOCAL_FILESYSTEM is not permitted with multiple active application nodes; activate SHARED_FILESYSTEM"
                        : "Configured but not healthy on every active node";
            return item("storage", "Processing storage", "Storage", providerType, status, true, detail);
        } catch (Exception e) {
            logProbeFailure("storage", "CONFIGURATION_UNAVAILABLE", e);
            return item("storage", "Processing storage", "Storage", "managed", "UNHEALTHY", false,
                    "Processing storage configuration unavailable");
        }
    }

    private PlatformHealthItem deliveryHealth(TenantId tenantId, boolean probe) {
        String type = environment.getProperty("securedoc.delivery.type", "document-store").trim().toLowerCase();
        // R27-C2: the entity's own main destination, else the install's folder (when the install has one).
        var choice = com.securedoc.platform.application.export.MainDestination.choose(
                integrationConnections.findByTenantId(tenantId), "local".equals(type));
        switch (choice) {
            case com.securedoc.platform.application.export.MainDestination.EntityStore store -> {
                var c = store.connection();
                if (c.destination() == null) {
                    return item("delivery", "Final delivery", "Delivery", "document-store", "NOT_CONFIGURED", false,
                            "The destination's profile is not chosen; nothing is sent (Integrations)");
                }
                return item("delivery", "Final delivery", "Delivery", "document-store", c.healthStatus().name(), true,
                        "The entity's own document store; secrets are protected");
            }
            case com.securedoc.platform.application.export.MainDestination.EntityFolder folder -> {
                return item("delivery", "Final delivery", "Delivery", "entity-folder",
                        folder.connection().healthStatus().name(), true, "The entity's own folder");
            }
            case com.securedoc.platform.application.export.MainDestination.SwitchedOff off -> {
                return item("delivery", "Final delivery", "Delivery", "main-destination", "NOT_CONFIGURED", false,
                        "The entity's main destination is switched off; cases wait for IT (Integrations)");
            }
            case com.securedoc.platform.application.export.MainDestination.NotSetUp none -> {
                return item("delivery", "Final delivery", "Delivery", "main-destination", "NOT_CONFIGURED", false,
                        "No main destination for this entity, and this install has no export folder (Integrations)");
            }
            case com.securedoc.platform.application.export.MainDestination.InstallFolder install -> {
                // The install's export folder, below.
            }
        }
        Path output = Path.of(localDelivery.getOutputPath()).toAbsolutePath().normalize();
        if (!probe) return item("delivery", "Final delivery", "Delivery", "local", "CONFIGURED", true,
                "Local filesystem destination");
        try {
            Files.createDirectories(output);
            boolean ok = Files.isDirectory(output) && Files.isWritable(output);
            return item("delivery", "Final delivery", "Delivery", "local", ok ? "HEALTHY" : "UNHEALTHY", true,
                    "Local filesystem destination");
        } catch (Exception e) {
            logProbeFailure("delivery", "LOCAL_DESTINATION_UNAVAILABLE", e);
            return item("delivery", "Final delivery", "Delivery", "local", "UNHEALTHY", true,
                    "Local destination unavailable");
        }
    }

    /**
     * Task 0345: the processing stages: this server's workers per stage (alive/set), and the stages not taking work
     * (LV-SYS-018) from the check's last look.
     */
    public static PlatformHealthItem stageHealth(com.securedoc.platform.api.processing.StageWorkCheck stages) {
        var found = stages.lastFindings();
        String workers = stages.lastWorkers().entrySet().stream().map(e -> e.getKey() + " " + e.getValue())
                .collect(java.util.stream.Collectors.joining(", "));
        String detail = "Workers on this server, alive/set: " + (workers.isEmpty() ? "none yet" : workers)
                + (found.isEmpty() ? "" : ". Not taking work: " + found.stream()
                        .map(f -> f.stage() + " (" + f.reason() + ", " + f.waiting() + " waiting"
                                + (f.oldestWaitMinutes() == null ? "" : ", oldest " + f.oldestWaitMinutes() + " min") + ")")
                        .collect(java.util.stream.Collectors.joining(", ")));
        return new PlatformHealthItem("processing-stages", "Processing stages", "Processing", "lexavault",
                found.isEmpty() ? "HEALTHY" : "UNHEALTHY", true, detail, found.isEmpty() ? null : LvErrorCode.SYS_018.code());
    }

    private static PlatformHealthItem item(String key, String label, String category, String provider,
                                           String status, boolean configured, String detail) {
        // Task 0026: a failed check shows its code, LV-SYS-006.
        String lvCode = "UNHEALTHY".equals(status) ? LvErrorCode.SYS_006.code() : null;
        return new PlatformHealthItem(key, label, category, safe(provider), status, configured, detail, lvCode);
    }

    private static boolean notBlank(String value) { return value != null && !value.isBlank(); }
    private static String safe(String value) { return value == null ? "" : value; }
}
