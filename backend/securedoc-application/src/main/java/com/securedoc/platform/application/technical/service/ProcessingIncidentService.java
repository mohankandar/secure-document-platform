package com.securedoc.platform.application.technical.service;

import com.securedoc.platform.application.port.out.ProcessingFingerprintProvider;
import com.securedoc.platform.application.port.out.ProcessingIncidentRepository;
import com.securedoc.platform.application.resilience.TechnicalFailureClassifier;
import com.securedoc.platform.application.observability.StructuredLogContext;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.processing.*;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Records and advances privacy-safe structured processing incidents.
 *
 * <p>This service is deliberately provider/stage neutral. AI is only one current producer;
 * OCR, routing, delivery and future document-profile processors use the same incident model.
 */
public final class ProcessingIncidentService {
    private static final Logger log = LoggerFactory.getLogger(ProcessingIncidentService.class);
    private final ProcessingIncidentRepository repository;
    private final ProcessingFingerprintProvider fingerprintProvider;
    private final ProductTelemetryService productTelemetryService;

    public ProcessingIncidentService(ProcessingIncidentRepository repository,
                                     ProcessingFingerprintProvider fingerprintProvider) {
        this(repository, fingerprintProvider, ProductTelemetryService.noop());
    }

    public ProcessingIncidentService(ProcessingIncidentRepository repository,
                                     ProcessingFingerprintProvider fingerprintProvider,
                                     ProductTelemetryService productTelemetryService) {
        this.repository = Objects.requireNonNull(repository);
        this.fingerprintProvider = Objects.requireNonNull(fingerprintProvider);
        this.productTelemetryService = Objects.requireNonNull(productTelemetryService);
    }

    public static ProcessingIncidentService noop() {
        return new ProcessingIncidentService(ProcessingIncidentRepository.none(), ProcessingFingerprintProvider.empty(),
                ProductTelemetryService.noop());
    }

    /** Task 0057: the same service; {@code references} logs a failure's code and gives its reference. */
    public ProcessingIncidentService withFailureReferences(
            java.util.function.Function<com.securedoc.platform.domain.error.LvErrorCode, String> references) {
        Objects.requireNonNull(references);
        this.failureReferences = (code, technical) -> references.apply(code);
        return this;
    }

    /**
     * Task 0150: as above; {@code references} also gets what the failure really was, safe to log
     * ({@link #technicalDetail}), for the failure line.
     */
    public ProcessingIncidentService withFailureReferences(
            java.util.function.BiFunction<com.securedoc.platform.domain.error.LvErrorCode, String, String> references) {
        this.failureReferences = Objects.requireNonNull(references);
        return this;
    }

    private java.util.function.BiFunction<com.securedoc.platform.domain.error.LvErrorCode, String, String> failureReferences =
            (code, technical) -> null;

    /** Task 0271: records a failure for an entity and gives its reference. */
    @FunctionalInterface
    public interface EntityFailureReferences {
        String record(TenantId tenantId, com.securedoc.platform.domain.error.LvErrorCode code, String technical);
    }

    private EntityFailureReferences entityFailureReferences;

    /** Task 0271: as above, with the case's entity, so Support shows the failure only to that entity. */
    public ProcessingIncidentService withEntityFailureReferences(EntityFailureReferences references) {
        this.entityFailureReferences = Objects.requireNonNull(references);
        return this;
    }

    /**
     * Task 0150 (owner: "we need proper logging"): what the failure really was, for the failure line:
     * {@code type=<class> sqlState=<state> table=<table> correlation=<id>}; SQLSTATE and table only for a database
     * failure, and the table only when the driver names it. The same correlation id is on the database driver's own
     * line (logger {@code org.hibernate.orm.jdbc.error}). Never the failure's message or a value.
     */
    static String technicalDetail(Throwable failure, CorrelationId correlationId) {
        StringBuilder text = new StringBuilder();
        java.util.Optional<com.securedoc.platform.application.error.DatabaseFailure> database =
                com.securedoc.platform.application.error.DatabaseFailure.of(failure);
        if (database.isPresent()) {
            text.append(database.get().logText());
        } else if (failure != null) {
            text.append("type=").append(failure.getClass().getSimpleName());
        }
        if (correlationId != null) text.append(text.isEmpty() ? "" : " ").append("correlation=").append(correlationId.value());
        return text.isEmpty() ? null : text.toString();
    }

    public ProcessingIncident recordFailure(TenantId tenantId,
                                            PackageId packageId,
                                            DocumentId documentId,
                                            ProcessingStage preferredStage,
                                            Throwable failure,
                                            CorrelationId correlationId,
                                            String safeSummary,
                                            Map<String, String> safeMetadata) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(packageId);
        Objects.requireNonNull(failure);
        Objects.requireNonNull(correlationId);
        var classification = TechnicalFailureClassifier.classify(failure);
        ProcessingStage stage = TechnicalFailureTaxonomy.stage(
                classification.dependency(), classification.failureCode(), preferredStage);
        String component = classification.dependency().name();
        String reasonCode = classification.failureCode().name();
        String category = TechnicalFailureTaxonomy.category(reasonCode, component);
        Instant now = Instant.now();

        Map<String, String> metadata = new LinkedHashMap<>();
        if (safeMetadata != null) metadata.putAll(safeMetadata);
        metadata.putIfAbsent("scope", documentId == null ? "PACKAGE" : "DOCUMENT");
        metadata.putIfAbsent("preferredStage", preferredStage == null ? ProcessingStage.UNKNOWN.name() : preferredStage.name());
        // Task 0025: the LexaVault code, which can be more precise than the reason code (for example DELIVERY_IO).
        metadata.put("lvCode", classification.lvCode().code());
        // Task 0057: one reference for the log line, the recent failures and the incident (nothing without a source of them).
        String reference = entityFailureReferences != null
                ? entityFailureReferences.record(tenantId, classification.lvCode(), technicalDetail(failure, correlationId))
                : failureReferences.apply(classification.lvCode(), technicalDetail(failure, correlationId));
        if (reference != null) metadata.put("reference", reference);
        // Task 0039: the page a text-reading failure happened on, as a whole number only.
        TechnicalFailureClassifier.page(failure).ifPresent(page -> metadata.put("page", Integer.toString(page)));

        ProcessingIncident incident = ProcessingIncident.open(
                tenantId, packageId, documentId, stage, component, category, reasonCode,
                classification.retryable(), classification.attempts(), correlationId,
                sanitizeSummary(safeSummary), sanitizeMap(fingerprintProvider.currentFingerprint(tenantId, packageId)),
                sanitizeMap(metadata), now);
        try {
            repository.save(incident);
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.FAILURE_RECORDED,
                    classification.attempts(), documentId == null ? "PACKAGE" : "DOCUMENT",
                    reasonCode, classification.retryable(), correlationId,
                    Map.of("stage", stage.name(), "component", component), now));
            StructuredLogContext.warn(log, "PROCESSING_INCIDENT_RECORDED", Map.of(
                    "tenantId", tenantId, "packageId", packageId, "incidentId", incident.id(),
                    "stage", stage, "component", component, "failureCategory", category,
                    "reasonCode", reasonCode, "attempt", classification.attempts(),
                    "retryable", classification.retryable(), "status", incident.status()),
                    "Structured processing incident recorded");
        } catch (RuntimeException saveFailure) {
            // Incident persistence is support telemetry and must never mask the original processing failure.
            // Task 0023 C3 (#367): but it must not be silent either.
            logSaveFailure("RECORD_FAILURE", tenantId, packageId, reasonCode, saveFailure);
        }
        try {
            productTelemetryService.processingFailure(tenantId, packageId, stage.name(), component, category,
                    reasonCode, classification.retryable(), classification.attempts());
        } catch (RuntimeException ignored) {
            // Product telemetry is non-authoritative and must never mask the processing failure.
        }
        return incident;
    }

    /**
     * Task 0151: the reference IT was given for a case's latest incident (the one the failure line and Support show),
     * for "IT has been told (reference R-…)". Empty when there is none.
     */
    /** Task 0152: the LV code of a case's latest incident (for the CASE_FINISHED line of a stopped case). */
    public java.util.Optional<String> latestLvCode(PackageId packageId, TenantId tenantId) {
        return repository.findLatestByPackageIdAndTenantId(packageId, tenantId)
                .map(incident -> incident.safeMetadata().get("lvCode"))
                .filter(code -> !code.isBlank());
    }

    public java.util.Optional<String> latestReference(PackageId packageId, TenantId tenantId) {
        return repository.findLatestByPackageIdAndTenantId(packageId, tenantId)
                .map(incident -> incident.safeMetadata().get("reference"))
                .filter(reference -> !reference.isBlank());
    }

    public ProcessingIncident recordRecoveryExhausted(TenantId tenantId,
                                                       PackageId packageId,
                                                       int attempts,
                                                       int maxAttempts,
                                                       CorrelationId correlationId) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(packageId);
        Objects.requireNonNull(correlationId);
        Instant now = Instant.now();
        String reasonCode = "PROCESSING_RECOVERY_EXHAUSTED";
        ProcessingIncident incident = ProcessingIncident.open(
                tenantId, packageId, null, ProcessingStage.DOCUMENT_PROCESSING,
                "PACKAGE_PROCESSING_COORDINATION", "RECOVERY_EXHAUSTED", reasonCode,
                false, Math.max(1, attempts), correlationId,
                "Automatic package-processing recovery attempts exhausted",
                sanitizeMap(fingerprintProvider.currentFingerprint(tenantId, packageId)),
                Map.of("scope", "PACKAGE", "maxAttempts", String.valueOf(maxAttempts),
                        "lvCode", com.securedoc.platform.domain.error.LvErrorCode.PRC_008.code()), now);
        try {
            repository.save(incident);
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.PROCESSING_RECOVERY_EXHAUSTED,
                    Math.max(1, attempts), "PACKAGE", reasonCode, false, correlationId,
                    Map.of("maxAttempts", String.valueOf(maxAttempts)), now));
            StructuredLogContext.warn(log, "PROCESSING_RECOVERY_EXHAUSTED", Map.of(
                    "tenantId", tenantId, "packageId", packageId, "incidentId", incident.id(),
                    "reasonCode", reasonCode, "attempt", Math.max(1, attempts),
                    "maxAttempts", maxAttempts, "retryable", false, "status", incident.status()),
                    "Automatic package-processing recovery exhausted");
        } catch (RuntimeException saveFailure) {
            // Support telemetry must never prevent the authoritative package state transition.
            logSaveFailure("RECORD_RECOVERY_EXHAUSTED", tenantId, packageId, reasonCode, saveFailure);
        }
        return incident;
    }

    /**
     * Task 0112: a staged case that would never move again (its redaction run finished, nothing is planned). The same
     * kind of package incident as a stop after repeated failures, with its own reason and LV-PRC-011.
     */
    public ProcessingIncident recordNothingPlanned(TenantId tenantId, PackageId packageId,
                                                   CorrelationId correlationId) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(packageId);
        Objects.requireNonNull(correlationId);
        Instant now = Instant.now();
        String reasonCode = "NOTHING_PLANNED";
        ProcessingIncident incident = ProcessingIncident.open(
                tenantId, packageId, null, ProcessingStage.DOCUMENT_PROCESSING,
                "PACKAGE_PROCESSING_COORDINATION", "NOTHING_PLANNED", reasonCode,
                false, 1, correlationId,
                "Processing stopped: nothing was planned for a document waiting for redaction",
                sanitizeMap(fingerprintProvider.currentFingerprint(tenantId, packageId)),
                Map.of("scope", "PACKAGE",
                        "lvCode", com.securedoc.platform.domain.error.LvErrorCode.PRC_011.code()), now);
        try {
            repository.save(incident);
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.PROCESSING_RECOVERY_EXHAUSTED,
                    1, "PACKAGE", reasonCode, false, correlationId, Map.of(), now));
        } catch (RuntimeException saveFailure) {
            // Support telemetry must never prevent the authoritative package state transition.
            logSaveFailure("RECORD_NOTHING_PLANNED", tenantId, packageId, reasonCode, saveFailure);
        }
        return incident;
    }

    public void markInvestigationHold(PackageId packageId, TenantId tenantId, CorrelationId correlationId,
                                      int holdHours) {
        safelyAdvance(packageId, tenantId, incident -> {
            Instant now = Instant.now();
            repository.save(incident.investigating(now));
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.INVESTIGATION_HOLD_APPLIED,
                    null, "SUPPORT", incident.reasonCode(), null, correlationId,
                    Map.of("holdHours", String.valueOf(holdHours)), now));
        });
    }

    public void markInvestigationHoldReleased(PackageId packageId, TenantId tenantId, CorrelationId correlationId) {
        safelyAdvance(packageId, tenantId, incident -> {
            Instant now = Instant.now();
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.INVESTIGATION_HOLD_RELEASED,
                    null, "SUPPORT", incident.reasonCode(), null, correlationId, Map.of(), now));
        });
    }

    public void resolveNoReprocess(PackageId packageId, TenantId tenantId, CorrelationId correlationId,
                                   String outcome, boolean superseded) {
        safelyAdvanceAllActive(packageId, tenantId, incident -> {
            Instant now = Instant.now();
            String normalized = outcome == null || outcome.isBlank()
                    ? (superseded ? "SUPERSEDED" : "RESOLVED_NO_REPROCESS")
                    : outcome.trim().toUpperCase(java.util.Locale.ROOT);
            repository.save(incident.resolvedWithOutcome(normalized, now));
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, superseded ? ProcessingIncidentEventType.SUPERSEDED
                            : ProcessingIncidentEventType.RESOLVED_NO_REPROCESS,
                    null, "SUPPORT", incident.reasonCode(), null, correlationId,
                    Map.of("resolution", normalized), now));
        });
    }

    public void markTechnicalAttentionAutoClosed(PackageId packageId, TenantId tenantId, CorrelationId correlationId) {
        safelyAdvanceAllActive(packageId, tenantId, incident -> {
            Instant now = Instant.now();
            repository.save(incident.autoClosed("RETENTION_EXPIRED", now));
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.AUTO_CLOSED_BY_RETENTION,
                    null, "RETENTION", incident.reasonCode(), null, correlationId,
                    Map.of("resolution", "RETENTION_EXPIRED"), now));
        });
    }

    public void markRetryScheduled(PackageId packageId, TenantId tenantId, CorrelationId correlationId) {
        safelyAdvance(packageId, tenantId, incident -> {
            Instant now = Instant.now();
            repository.save(incident.retryScheduled(now));
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.RETRY_SCHEDULED,
                    null, "PACKAGE", incident.reasonCode(), incident.retryable(), correlationId,
                    Map.of(), now));
            StructuredLogContext.info(log, "PROCESSING_INCIDENT_RETRY_SCHEDULED", Map.of(
                    "tenantId", tenantId, "packageId", packageId, "incidentId", incident.id(),
                    "reasonCode", incident.reasonCode(), "status", ProcessingIncidentStatus.RETRY_SCHEDULED),
                    "Processing incident retry scheduled");
        });
    }

    public void markBusinessContinuityStarted(PackageId packageId, TenantId tenantId, CorrelationId correlationId) {
        safelyAdvance(packageId, tenantId, incident -> {
            Instant now = Instant.now();
            repository.save(incident.businessContinuityStarted(now));
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.BUSINESS_CONTINUITY_STARTED,
                    null, "BUSINESS", incident.reasonCode(), null, correlationId,
                    Map.of("businessOutcome", "IN_PROGRESS"), now));
            StructuredLogContext.info(log, "BUSINESS_CONTINUITY_STARTED", Map.of(
                    "tenantId", tenantId, "packageId", packageId, "incidentId", incident.id(),
                    "reasonCode", incident.reasonCode(), "status", ProcessingIncidentStatus.BUSINESS_CONTINUED,
                    "businessOutcome", "IN_PROGRESS"), "Business continuity started");
        });
    }

    public void markBusinessContinuitySubmitted(PackageId packageId, TenantId tenantId, CorrelationId correlationId) {
        safelyAdvance(packageId, tenantId, incident -> {
            Instant now = Instant.now();
            repository.save(incident.businessContinuitySubmitted(now));
            repository.saveEvent(ProcessingIncidentEvent.create(
                    incident.id(), tenantId, ProcessingIncidentEventType.BUSINESS_CONTINUITY_SUBMITTED,
                    null, "BUSINESS", incident.reasonCode(), null, correlationId,
                    Map.of("businessOutcome", "SUBMITTED"), now));
            StructuredLogContext.info(log, "BUSINESS_CONTINUITY_SUBMITTED", Map.of(
                    "tenantId", tenantId, "packageId", packageId, "incidentId", incident.id(),
                    "reasonCode", incident.reasonCode(), "status", ProcessingIncidentStatus.BUSINESS_CONTINUED,
                    "businessOutcome", "SUBMITTED"), "Business continuity submitted");
        });
    }

    /**
     * Marks an automatic recovery resolved, but deliberately leaves business-continuity incidents
     * open for IT investigation even after business delivery succeeds.
     */
    public void markProcessingCompleted(PackageId packageId, TenantId tenantId, CorrelationId correlationId) {
        try {
            Instant now = Instant.now();
            var incidents = repository.findRecentByPackageIdAndTenantId(packageId, tenantId, 20);
            for (ProcessingIncident incident : incidents) {
                if (incident.businessContinuityUsed() && !"COMPLETED".equals(incident.businessOutcome())) {
                    repository.save(incident.businessCompleted(now));
                    repository.saveEvent(ProcessingIncidentEvent.create(
                            incident.id(), tenantId, ProcessingIncidentEventType.BUSINESS_COMPLETED,
                            null, "BUSINESS", incident.reasonCode(), null, correlationId,
                            Map.of("businessOutcome", "COMPLETED"), now));
                    StructuredLogContext.info(log, "BUSINESS_CONTINUITY_COMPLETED", Map.of(
                            "tenantId", tenantId, "packageId", packageId, "incidentId", incident.id(),
                            "reasonCode", incident.reasonCode(), "status", ProcessingIncidentStatus.BUSINESS_CONTINUED,
                            "businessOutcome", "COMPLETED"), "Business continuity completed; technical incident remains open");
                }
            }
            incidents.stream()
                    .filter(incident -> !incident.businessContinuityUsed()
                            && incident.status() == ProcessingIncidentStatus.RETRY_SCHEDULED)
                    .findFirst()
                    .ifPresent(incident -> {
                        repository.save(incident.resolved(now));
                        repository.saveEvent(ProcessingIncidentEvent.create(
                                incident.id(), tenantId, ProcessingIncidentEventType.RESOLVED,
                                null, "AUTOMATIC_RECOVERY", incident.reasonCode(), null, correlationId,
                                Map.of("resolution", "AUTOMATIC_RETRY_SUCCEEDED"), now));
                        StructuredLogContext.info(log, "PROCESSING_INCIDENT_RESOLVED", Map.of(
                                "tenantId", tenantId, "packageId", packageId, "incidentId", incident.id(),
                                "reasonCode", incident.reasonCode(), "status", ProcessingIncidentStatus.RESOLVED,
                                "decision", "AUTOMATIC_RETRY_SUCCEEDED"), "Processing incident resolved after automatic recovery");
                    });
        } catch (RuntimeException saveFailure) {
            // Support telemetry must never block successful business completion.
            logSaveFailure("MARK_PROCESSING_COMPLETED", tenantId, packageId, null, saveFailure);
        }
    }

    private void safelyAdvance(PackageId packageId, TenantId tenantId, java.util.function.Consumer<ProcessingIncident> transition) {
        try {
            repository.findLatestByPackageIdAndTenantId(packageId, tenantId).ifPresent(transition);
        } catch (RuntimeException saveFailure) {
            // Support telemetry must never block retry, business continuity, redaction or delivery.
            logSaveFailure("ADVANCE_LATEST", tenantId, packageId, null, saveFailure);
        }
    }

    private void safelyAdvanceAllActive(PackageId packageId, TenantId tenantId,
                                        java.util.function.Consumer<ProcessingIncident> transition) {
        try {
            repository.findRecentByPackageIdAndTenantId(packageId, tenantId, 50).stream()
                    .filter(incident -> incident.status() != ProcessingIncidentStatus.RESOLVED
                            && incident.status() != ProcessingIncidentStatus.AUTO_CLOSED)
                    .forEach(transition);
        } catch (RuntimeException saveFailure) {
            // Support telemetry must never block package lifecycle completion.
            logSaveFailure("ADVANCE_ALL_ACTIVE", tenantId, packageId, null, saveFailure);
        }
    }

    /**
     * Task 0023 C3 (#367): a failed incident save leaves the case FAILED but missing from the
     * Support list, so IT must see it. Logs ids, the operation, the incident code and the exception
     * type only (never its message, which can hold SQL or values).
     */
    private void logSaveFailure(String operation, TenantId tenantId, PackageId packageId,
                                String incidentReasonCode, RuntimeException failure) {
        try {
            log.error("PROCESSING_INCIDENT_SAVE_FAILED operation={} tenant={} package={} incidentReasonCode={} failureType={}",
                    operation, tenantId, packageId, incidentReasonCode == null ? "n/a" : incidentReasonCode,
                    failure.getClass().getSimpleName());
        } catch (RuntimeException ignored) {
            // Logging must never mask the processing outcome.
        }
    }

    private String sanitizeSummary(String value) {
        if (value == null || value.isBlank()) return "Technical processing failure";
        String trimmed = value.trim();
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500);
    }

    private Map<String, String> sanitizeMap(Map<String, String> values) {
        if (values == null || values.isEmpty()) return Map.of();
        Map<String, String> safe = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null || value.isBlank()) return;
            String safeKey = key.trim();
            String normalizedKey = safeKey.toLowerCase(java.util.Locale.ROOT);
            if (normalizedKey.contains("prompt") || normalizedKey.contains("response")
                    || normalizedKey.contains("ocrtext") || normalizedKey.contains("documenttext")
                    || normalizedKey.contains("matchedtext") || normalizedKey.contains("content")
                    || normalizedKey.contains("ssn") || normalizedKey.contains("pan")
                    || normalizedKey.contains("dateofbirth") || normalizedKey.contains("dob")
                    || normalizedKey.contains("creditscore")) {
                return;
            }
            String safeValue = value.trim();
            if (safeKey.length() > 80) safeKey = safeKey.substring(0, 80);
            if (safeValue.length() > 200) safeValue = safeValue.substring(0, 200);
            safe.put(safeKey, safeValue);
        });
        return Map.copyOf(safe);
    }
}
