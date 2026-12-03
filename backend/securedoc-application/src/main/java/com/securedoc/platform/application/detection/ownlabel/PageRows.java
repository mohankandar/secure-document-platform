package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0162 (owner decision D4): the one definition of "the same row", used by label binding and by the OCR row
 * rebuild. Two boxes are on one row when they share at least {@value #MIN_OVERLAP} of the smaller height, or their
 * centres are within {@value #CENTRE_TOLERANCE} of the larger height. Was two definitions: label binding 0.4 / 0.5,
 * the OCR row rebuild 0.35 / 0.65 (with a 4-pixel floor). Unit-free: page fractions, pixels or text lines.
 */
public final class PageRows {

    public static final double MIN_OVERLAP = 0.35;
    public static final double CENTRE_TOLERANCE = 0.6;

    private PageRows() {
    }

    public static boolean sameRow(double topA, double heightA, double topB, double heightB) {
        double overlap = Math.min(topA + heightA, topB + heightB) - Math.max(topA, topB);
        double smaller = Math.min(heightA, heightB);
        if (smaller > 0 && overlap / smaller >= MIN_OVERLAP) return true;
        double centreGap = Math.abs((topA + heightA / 2) - (topB + heightB / 2));
        return centreGap <= CENTRE_TOLERANCE * Math.max(heightA, heightB);
    }

    public static boolean sameRow(PageWord a, PageWord b) {
        return sameRow(a.top(), a.height(), b.top(), b.height());
    }
}
