package com.securedoc.platform.application.detection.service;

import java.util.Locale;

/** Task 0168 part 3a: one spelling of a label, for the recurrence count. Label words only, never a value. */
public final class LabelSpelling {

    private LabelSpelling() {
    }

    /**
     * One spelling whatever its case, dots, colons and extra spaces ("Driver Lic. No." = "DRIVER LIC NO" =
     * "Driver Lic No:", owner 2 Dec 08:10). Null when nothing is left.
     */
    public static String normalise(String labelWords) {
        if (labelWords == null) return null;
        String s = labelWords.toLowerCase(Locale.ROOT).replaceAll("[.:]", " ").replaceAll("\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
