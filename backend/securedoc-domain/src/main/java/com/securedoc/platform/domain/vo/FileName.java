package com.securedoc.platform.domain.vo;

import java.util.Objects;

/**
 * Represents a validated file name.
 * Enforces that file names are non-blank and do not contain path separators.
 */
public record FileName(String value) {

    private static final int MAX_LENGTH = 255;

    public FileName {
        Objects.requireNonNull(value, "FileName must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException("FileName must not be blank");
        }
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "FileName must not exceed " + MAX_LENGTH + " characters, got: " + value.length());
        }
        if (value.contains("/") || value.contains("\\")) {
            throw new IllegalArgumentException("FileName must not contain path separators");
        }
    }

    public static FileName of(String value) {
        return new FileName(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
