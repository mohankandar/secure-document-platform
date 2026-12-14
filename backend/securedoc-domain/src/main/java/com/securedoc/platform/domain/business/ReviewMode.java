package com.securedoc.platform.domain.business;

/**
 * Business review posture for sensitive-content findings.
 *
 * <p>UNCERTAIN_ONLY is the recommended straight-through default. REVIEW_ALL is a
 * temporary trust-building mode that routes every enabled finding to Manual Review.
 * Approval of the finished case before delivery is a separate lifecycle setting
 * ({@code finalApprovalRequired}), not a review mode.
 */
public enum ReviewMode {
    UNCERTAIN_ONLY,
    REVIEW_ALL
}
