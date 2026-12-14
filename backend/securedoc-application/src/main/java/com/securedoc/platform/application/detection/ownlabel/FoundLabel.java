package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;

/**
 * Task 0162: a label found for a value. {@code words} is the label phrase as printed (never the value);
 * {@code kind} is the kind the label names, or null for the label of something else ("Ref", "Loan #", "Member").
 */
public record FoundLabel(String words, LabelPlace place, EntityType kind) {
    public FoundLabel {
        if (words == null || words.isBlank()) throw new IllegalArgumentException("Label words must not be blank");
        if (place == null) throw new IllegalArgumentException("Label place must not be null");
    }
}
