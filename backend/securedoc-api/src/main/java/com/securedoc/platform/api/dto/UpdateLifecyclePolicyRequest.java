package com.securedoc.platform.api.dto;

/** Task 0141: {@code neverExportedHoldHours} ("Keep stopped cases for") is no longer a setting; a value sent is ignored. */
public record UpdateLifecyclePolicyRequest(
        int originalRetentionHours,
        int redactedCacheHours,
        Integer neverExportedHoldHours,
        boolean finalApprovalRequired
) {
}
