package com.securedoc.platform.api.dto;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public record BusinessAdminConfigurationResponse(
        List<BusinessIdentifierAdminResponse> identifiers,
        List<DashboardAdminColumnResponse> dashboardColumns,
        SensitiveDataPolicyResponse sensitiveDataPolicy,
        LifecyclePolicyResponse lifecyclePolicy,
        DocumentIntelligenceResponse documentIntelligence,
        ReportingConfigurationResponse reportingConfiguration,
        RedactionCatalogResponse redactionCatalog,
        /* Task 0061: fields switched off (never deleted); each can be switched on again. */
        List<BusinessIdentifierAdminResponse> switchedOffIdentifiers,
        /* Task 0061: a key service is set up, so a field can be sensitive. */
        boolean sensitiveFieldsAvailable
) {
    public record BusinessIdentifierAdminResponse(
            UUID id,
            String key,
            String label,
            boolean required,
            boolean primary,
            boolean searchable,
            boolean extractable,
            boolean displayable,
            int displayOrder,
            @com.fasterxml.jackson.annotation.JsonUnwrapped CaseFieldRules rules,
            /* Task 0061: values exist, so type, sensitive, primary and several-values stay. */
            boolean locked,
            /* Task 0107: marked "not printed in documents", or a list (never printed): the check before export skips it. */
            boolean notPrintedInDocuments,
            boolean neverPrinted
    ) {
        public static BusinessIdentifierAdminResponse of(com.securedoc.platform.application.casefields.CaseFieldSettings.Field f) {
            var spec = f.spec();
            return new BusinessIdentifierAdminResponse(f.id(), f.key(), spec.label(), spec.required(), spec.primary(),
                    spec.searchable(), f.extractable(), spec.displayable(), spec.displayOrder(), CaseFieldRules.of(spec),
                    f.locked(), f.notPrinted(),
                    com.securedoc.platform.application.casefields.check.CaseFieldCheckKinds.neverPrinted(spec));
        }
    }

    public record DashboardAdminColumnResponse(
            String key,
            String label,
            String kind,
            boolean primary,
            boolean allowed,
            boolean defaultVisible,
            int displayOrder
    ) {}

    public record SensitiveDataPolicyResponse(
            Set<String> enabledEntityTypes,
            double autoRedactThreshold,
            String reviewMode,
            boolean maskSsnLastFour,
            /* Task 0044: invisible OCR text on redacted pages (on by default). */
            boolean searchableRedactedPages,
            /* Task 0049: page batches of large documents (defaults 20 pages, 2 shared). */
            int pageBatchSize,
            int pageBatchOverlap,
            /* Task 0062: regulation packs in force and the kinds whose last four digits stay visible. */
            Set<String> enabledPacks,
            Set<String> keepLastFourKinds,
            /* Task 0062: false for an entity from before the catalog, until its policy is saved. */
            boolean lockedItemsOn,
            /* Task 0064: routed pages are read by the vision model (on by default), and the routing threshold. */
            boolean visionEnabled,
            double visionOcrThreshold,
            /* Task 0083: a second AI reads the finished file (off by default). */
            boolean secondCheckEnabled,
            boolean documentContextEnabled,
            /* Task 0119: the final check reads picture pages no person looked at again (on by default). */
            boolean finalCheckRereadEnabled
    ) {}

    /** Task 0062: the redaction catalog and the regulation packs; the same for every entity. */
    public record RedactionCatalogResponse(List<CatalogKindResponse> kinds, List<RegulationPackResponse> packs) {}

    public record CatalogKindResponse(String key, String name, String detectionMethod, String defaultStyle,
                                      boolean locked, boolean lastFourAllowed) {}

    /** @param suggestedKinds task 0072: kinds that fit the rule; they stay off until turned on by hand */
    public record RegulationPackResponse(String key, String name, String covers, String notCovered,
                                         List<String> kinds, List<String> suggestedKinds, boolean secondCheck,
                                         boolean suggestsDocumentContext) {}

    public record LifecyclePolicyResponse(
            int originalRetentionHours,
            int redactedCacheHours,
            int neverExportedHoldHours,
            boolean finalApprovalRequired,
            int maximumSuccessfulExportCycles,
            int maximumRedactedCacheHours,
            /** Task 0115: originals and a stopped case's files are kept at most 7 days (168 hours). */
            int maximumOriginalRetentionHours,
            int minimumNeverExportedHoldHours,
            int maximumNeverExportedHoldHours
    ) {}

    public record DocumentIntelligenceResponse(
            String mode,
            String activeBundleVersion,
            String lastKnownGoodBundleVersion,
            int configurationVersion,
            boolean baselineDiscoveryRequired,
            List<IntelligenceBundleResponse> availableBundles
    ) {}

    public record IntelligenceBundleResponse(
            String version,
            String status,
            String modelVersion,
            String promptVersion,
            String detectorVersion,
            String ocrRulesVersion,
            String profileVersion,
            String validationRulesVersion,
            String thresholdsVersion,
            String description,
            /** When the bundle was released (promoted); null for a bundle that never was. */
            java.time.Instant promotedAt
    ) {}
    public record ReportingConfigurationResponse(
            List<ReportingDimensionResponse> dimensions,
            int deliveryTargetMinutes,
            double deliveryTargetPercent,
            double straightThroughTargetPercent,
            int reviewWaitTargetMinutes,
            int reviewWaitTargetPercent,
            double minutesPerPage
    ) {}

    public record ReportingDimensionResponse(
            UUID definitionId, String key, String label, boolean enabled, int displayOrder
    ) {}

}
