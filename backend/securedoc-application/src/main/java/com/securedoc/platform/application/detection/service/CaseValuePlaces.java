package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.casefield.check.LooseValues;

import java.util.List;
import java.util.Set;

/**
 * Task 0147 (owner, defects D14 and D15): where a case's own field values stand in a page's text, matched loosely, as OCR
 * reads them. Letters and digits only (spaces, line breaks, dashes, dots and slashes between pieces are ignored, so
 * "61 0098955906" and "148936221 30" are one value each), and one character off is allowed: an OCR look-alike
 * (O for 0, l for 1 ...) or one other character. A value shorter than 6 characters is matched exactly only. An ID-like
 * finding over such a place is the case's own number, never a finding (task 0130 matched exact spans only).
 * <p>Task 0156: the matching itself is {@link LooseValues} (domain), shared with the case-field check.
 */
public final class CaseValuePlaces {

    private CaseValuePlaces() {
    }

    /** The spans [start, end) of the page text where one of the values stands (values as {@link CaseOwnValues#normalized}). */
    public static List<int[]> in(String text, Set<String> values) {
        return LooseValues.in(text, values);
    }

    /** Whether the span [start, end) overlaps one of the places. */
    public static boolean overlaps(List<int[]> places, int start, int end) {
        for (int[] p : places) if (p[0] < end && start < p[1]) return true;
        return false;
    }

    static boolean alike(String read, String value) {
        return LooseValues.alike(read, value);
    }
}
