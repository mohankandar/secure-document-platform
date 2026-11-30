package com.securedoc.platform.application.port.out;

import java.util.Objects;

/**
 * Deterministic validation evidence for a sensitive-content candidate that was already
 * discovered by AI/semantic analysis.
 *
 * <p>This port does not discover candidates and must never gate whether AI analysis runs.
 * It provides controlled supporting or contradicting evidence for structured categories.
 * Raw candidate text is transient input only and must not be logged or persisted.
 */
public interface SensitiveDataValidationPort {

    ValidationEvidence validate(Candidate candidate);

    /**
     * Task 0130 (owner decision 2): whether a label of the value's own kind owns it on its own line, as the rule readers
     * bind a value to its label ("SSN: 287-65-4321", "Routing number 021000021"). {@code start} and {@code end} are the
     * value's place in {@code pageText}. The default knows no labels and says no, so nothing is raised (fail closed).
     */
    default boolean ownLabelOnLine(String entityType, String pageText, int start, int end) {
        return false;
    }

    record Candidate(String entityType, String matchedText, String contextText) {
        public Candidate {
            if (entityType == null || entityType.isBlank()) {
                throw new IllegalArgumentException("Entity type must not be blank");
            }
            if (matchedText == null || matchedText.isBlank()) {
                throw new IllegalArgumentException("Matched text must not be blank");
            }
            if (contextText == null) {
                contextText = "";
            }
        }

        /** Type only: a stray log line must never print the candidate value (task 0015). */
        @Override
        public String toString() {
            return "Candidate[entityType=" + entityType + "]";
        }
    }

    enum ValidationOutcome {
        SUPPORTS,
        CONTRADICTS,
        NOT_APPLICABLE
    }

    record ValidationEvidence(ValidationOutcome outcome, String validatorName, String validatorVersion) {
        public ValidationEvidence {
            Objects.requireNonNull(outcome, "Validation outcome must not be null");
            if (validatorName == null || validatorName.isBlank()) {
                validatorName = "unknown-validator";
            }
            if (validatorVersion == null || validatorVersion.isBlank()) {
                validatorVersion = "unknown";
            }
        }

        public static ValidationEvidence supports(String name, String version) {
            return new ValidationEvidence(ValidationOutcome.SUPPORTS, name, version);
        }

        public static ValidationEvidence contradicts(String name, String version) {
            return new ValidationEvidence(ValidationOutcome.CONTRADICTS, name, version);
        }

        public static ValidationEvidence notApplicable(String name, String version) {
            return new ValidationEvidence(ValidationOutcome.NOT_APPLICABLE, name, version);
        }
    }
}
