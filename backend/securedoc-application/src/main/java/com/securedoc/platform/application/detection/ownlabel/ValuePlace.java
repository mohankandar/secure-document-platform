package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0162: where a candidate value is on its page: text offsets (rule readers, the text AI) or a box in page
 * fractions (vision). One of the two is set.
 */
public record ValuePlace(int start, int end, double left, double top, double width, double height, boolean isBox) {

    public static ValuePlace ofText(int start, int end) {
        if (start < 0 || end <= start) throw new IllegalArgumentException("A value place needs start < end");
        return new ValuePlace(start, end, 0, 0, 0, 0, false);
    }

    public static ValuePlace ofBox(double left, double top, double width, double height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("A box needs a width and a height");
        return new ValuePlace(-1, -1, left, top, width, height, true);
    }

    @Override
    public String toString() {
        return isBox ? "ValuePlace[box]" : "ValuePlace[" + start + "-" + end + "]";
    }
}
