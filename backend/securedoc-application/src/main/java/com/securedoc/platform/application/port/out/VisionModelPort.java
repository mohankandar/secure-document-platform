package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.vision.VisionPageResult;

/**
 * Task 0064: the local vision model. It answers with kinds and boxes; what it wrote is never kept. A page it cannot
 * read for any reason (no model, the wrong model, an unusable answer) is a "not read" result, never an exception: the
 * page then goes to a person.
 */
public interface VisionModelPort {

    /** The longer side of the page image the model is asked with. */
    int IMAGE_LONG_SIDE = 1400;

    VisionPageResult read(PageImagePort.PageImage image, int page);

    /**
     * Task 0283b (P1, owner 8 Dec 08:24): the model's profile says {@code placement=characters}. Then an item with
     * characters (at least three, with a digit) is placed on every place its characters stand on the page's words and
     * its box is never used; in the final check such an item is let go only when its characters equal those of a value
     * covered on the same page, of its kind or one standing in for it. False (every model before): the box picks the row.
     */
    default boolean placesByCharacters() {
        return false;
    }
}
