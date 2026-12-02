package com.securedoc.platform.application.detection.ownlabel;

import java.util.Locale;

/**
 * Task 0162: one word of a page with its place. {@code start}/{@code end} are offsets into the page text; the box
 * ({@code left}, {@code top}, {@code width}, {@code height}) is in page units (0-1 for read pages; text lines and
 * character columns for a page known only as text). {@code confidence} 0-1 (1 for typed text). The word may be a
 * value: {@code toString} shows offsets only.
 */
public record PageWord(String text, int start, int end, double left, double top, double width, double height,
                       double confidence) {

    public PageWord {
        if (text == null) text = "";
        if (end < start) throw new IllegalArgumentException("Word end before its start");
    }

    public double right() {
        return left + width;
    }

    public double bottom() {
        return top + height;
    }

    public double centre() {
        return top + height / 2;
    }

    /** Lower case, without marks around it ("SSN:" → "ssn", "(DOB)" → "dob"). */
    public String norm() {
        return text.toLowerCase(Locale.ROOT).replaceAll("^[^\\p{L}\\p{N}#]+|[^\\p{L}\\p{N}#]+$", "");
    }

    public boolean hasDigit() {
        return text.chars().anyMatch(Character::isDigit);
    }

    /** True when this word's box and {@code other}'s share some width (one column). */
    public boolean overlapsHorizontally(PageWord other) {
        return Math.min(right(), other.right()) > Math.max(left, other.left());
    }

    @Override
    public String toString() {
        return "PageWord[" + start + "-" + end + "]";
    }
}
