package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0162 (owner decision D1): what the page shows about one candidate value. {@code ownLabel} and
 * {@code otherLabel} are null when absent. {@code charactersUnsure}: some of the value's characters were guessed
 * (OCR letters read as digits, a word read with low confidence). Holds no value.
 */
public record Evidence(FoundLabel ownLabel, ValueShape shape, FoundLabel otherLabel, boolean charactersUnsure) {
    public Evidence {
        if (shape == null) throw new IllegalArgumentException("Shape must not be null");
    }

    public boolean hasOwnLabel() {
        return ownLabel != null;
    }

    public boolean hasOtherLabel() {
        return otherLabel != null;
    }
}
