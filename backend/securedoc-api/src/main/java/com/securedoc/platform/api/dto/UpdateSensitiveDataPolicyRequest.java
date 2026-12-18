package com.securedoc.platform.api.dto;

import java.util.Set;

public record UpdateSensitiveDataPolicyRequest(
        Set<String> enabledEntityTypes,
        double autoRedactThreshold,
        String reviewMode,
        Boolean maskSsnLastFour,
        /* Task 0044: null keeps the stored value. */
        Boolean searchableRedactedPages,
        /* Task 0049: null keeps the stored value. */
        Integer pageBatchSize,
        Integer pageBatchOverlap,
        /* Task 0062: regulation packs in force; null keeps the stored ones. */
        Set<String> enabledPacks,
        /* Task 0062: kinds whose last four digits stay visible; null keeps the stored ones. */
        Set<String> keepLastFourKinds,
        /* Task 0064: null keeps the stored value. */
        Boolean visionEnabled,
        Double visionOcrThreshold,
        /* Task 0083: null keeps the stored value (a pack newly turned on can turn it on). */
        Boolean secondCheckEnabled,
        /* Task 0065: the case instructions box on New case and the case panel; null keeps the stored value. */
        Boolean caseInstructionsEnabled,
        /* Task 0119: the final check reads picture pages again (on by default); null keeps the stored value. */
        Boolean finalCheckRereadEnabled,
        /* The earlier name of caseInstructionsEnabled, still read for one release; both given and different is refused. */
        Boolean documentContextEnabled
) {
    /** Without the earlier name (how every caller in this release builds it). */
    public UpdateSensitiveDataPolicyRequest(Set<String> enabledEntityTypes, double autoRedactThreshold,
                                            String reviewMode, Boolean maskSsnLastFour,
                                            Boolean searchableRedactedPages, Integer pageBatchSize,
                                            Integer pageBatchOverlap, Set<String> enabledPacks,
                                            Set<String> keepLastFourKinds, Boolean visionEnabled,
                                            Double visionOcrThreshold, Boolean secondCheckEnabled,
                                            Boolean caseInstructionsEnabled, Boolean finalCheckRereadEnabled) {
        this(enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, searchableRedactedPages,
                pageBatchSize, pageBatchOverlap, enabledPacks, keepLastFourKinds, visionEnabled, visionOcrThreshold,
                secondCheckEnabled, caseInstructionsEnabled, finalCheckRereadEnabled, null);
    }

    /**
     * The case instructions setting asked for: the current name, else the earlier one; null keeps the stored value.
     * Both names given with different values is unclear, so it is refused rather than one of them picked.
     */
    public Boolean caseInstructions() {
        if (caseInstructionsEnabled != null && documentContextEnabled != null
                && !caseInstructionsEnabled.equals(documentContextEnabled)) {
            throw new IllegalArgumentException(
                    "caseInstructionsEnabled and its earlier name documentContextEnabled disagree; send one");
        }
        return caseInstructionsEnabled != null ? caseInstructionsEnabled : documentContextEnabled;
    }
}
