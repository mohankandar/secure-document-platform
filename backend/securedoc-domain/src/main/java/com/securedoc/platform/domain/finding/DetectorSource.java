package com.securedoc.platform.domain.finding;

import java.util.Objects;

/**
 * Identifies what detector produced a finding.
 * Captures both the detector type and version for traceability.
 *
 * <p>Task 0150 (D21): the version is stored in {@code findings.detector_version}, {@value #MAX_VERSION_LENGTH}
 * characters. A longer version is refused here, before the database refuses it and stops the case. A version that can
 * legitimately grow (a list of kinds, a model's stated version) is cut to fit with {@link #fitted(String)}.
 */
public record DetectorSource(String detectorName, String version) {

    /** The width of {@code findings.detector_version} (changelog 101). */
    public static final int MAX_VERSION_LENGTH = 120;
    /** The last character of a version {@link #fitted} had to cut. */
    public static final String CUT_MARK = "~";

    public DetectorSource {
        Objects.requireNonNull(detectorName, "Detector name must not be null");
        if (detectorName.isBlank()) {
            throw new IllegalArgumentException("Detector name must not be blank");
        }
        if (version != null && version.length() > MAX_VERSION_LENGTH) {
            throw new IllegalArgumentException("Detector version longer than " + MAX_VERSION_LENGTH + " characters");
        }
    }

    public static DetectorSource of(String name, String version) {
        return new DetectorSource(name, version);
    }

    public static DetectorSource of(String name) {
        return new DetectorSource(name, null);
    }

    /** {@code version} as it is when it fits, otherwise cut to {@link #MAX_VERSION_LENGTH} ending in {@link #CUT_MARK}. */
    public static String fitted(String version) {
        return fitted(version, MAX_VERSION_LENGTH);
    }

    /** {@code version} as it is when it has at most {@code max} characters, otherwise cut to {@code max} ending in {@link #CUT_MARK}. */
    public static String fitted(String version, int max) {
        if (max < 1) throw new IllegalArgumentException("max must be at least 1");
        if (version == null || version.length() <= max) return version;
        return version.substring(0, max - CUT_MARK.length()) + CUT_MARK;
    }

    @Override
    public String toString() {
        if (version == null) {
            return detectorName;
        }
        return detectorName + ":" + version;
    }
}
