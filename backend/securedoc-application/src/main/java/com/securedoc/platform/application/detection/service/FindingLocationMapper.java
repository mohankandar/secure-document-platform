package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation;

import java.util.List;
import java.util.Optional;

/**
 * Maps a detected character range on a page to a normalized bounding box by
 * unioning the positional spans that overlap the range.
 *
 * <p>Provider-neutral: any extraction/OCR provider that emits {@link TextSpan}
 * positional data (top-left normalized coordinates) can use this mapper.
 */
public final class FindingLocationMapper {

    /** Task 0394: see {@link #marginCut}; set at start from {@code securedoc.detection.cover-margin-trim.enabled}. */
    private static volatile boolean coverMarginTrim;

    /** Task 0394: switches it (the detection service's wiring at start; tests set and reset it). */
    static void coverMarginTrim(boolean on) {
        coverMarginTrim = on;
    }

    /**
     * Task 0394 (pkg/DOB-1; ts1w-39's Oregon licence, b1 rounds 212813 to 000103): on a card whose rows stand closer than
     * OCR's word boxes are tall, the date of birth's cover, its word box plus the glyph margin, lay over a tenth of the
     * document discriminator's box on the row below (a wrong cover). The margin's top and bottom edges now stop at a word
     * of another row: a word that is no part of the value, lies across the value's width, and has its middle above the
     * value's own words (it cuts the top) or below them (the bottom). The edges never move inside the value's own word
     * boxes, so the value stays covered whole. Returns the new {top, bottom}.
     */
    static double[] marginCut(List<TextSpan> spans, int startOffset, int endOffset, double ownLeft, double ownTop,
                              double ownRight, double ownBottom, double top, double bottom) {
        for (TextSpan span : spans) {
            if (span.startOffset() < endOffset && span.endOffset() > startOffset) continue;
            if (Math.min(span.left() + span.width(), ownRight) - Math.max(span.left(), ownLeft) <= 0) continue;
            double middle = span.top() + span.height() / 2;
            if (middle > ownBottom && span.top() < bottom) bottom = Math.max(ownBottom, span.top());
            if (middle < ownTop && span.top() + span.height() > top) top = Math.min(ownTop, span.top() + span.height());
        }
        return new double[] {top, bottom};
    }

    private FindingLocationMapper() {
        // utility
    }

    /** Above and below the font's full height: the characters' outline, not their box, reaches it. */
    static final double GLYPH_MARGIN_POINTS = 0.3;

    /**
     * Resolves a bounding box for a finding on the given page.
     *
     * @param page        the extracted page with positional spans
     * @param startOffset finding start offset (inclusive) into the page text
     * @param endOffset   finding end offset (exclusive) into the page text
     * @return the union bounding box, or empty if no spans overlap the range
     */
    public static Optional<FindingLocation.BoundingBox> resolveBoundingBox(
            PageText page, int startOffset, int endOffset) {

        List<TextSpan> spans = page.spans();
        if (spans.isEmpty() || endOffset <= startOffset) {
            return Optional.empty();
        }

        double minLeft = Double.MAX_VALUE;
        double minTop = Double.MAX_VALUE;
        double maxRight = -Double.MAX_VALUE;
        double maxBottom = -Double.MAX_VALUE;
        boolean matched = false;
        boolean glyphHeightKnown = false;

        for (TextSpan span : spans) {
            // Overlap test between [startOffset, endOffset) and [span.start, span.end)
            if (span.startOffset() < endOffset && span.endOffset() > startOffset) {
                matched = true;
                glyphHeightKnown |= span.glyphHeightKnown();
                minLeft = Math.min(minLeft, span.left());
                minTop = Math.min(minTop, span.coverTop());
                maxRight = Math.max(maxRight, span.left() + span.width());
                maxBottom = Math.max(maxBottom, span.coverBottom());
            }
        }

        if (!matched) {
            return Optional.empty();
        }

        double left = clamp(minLeft);
        double top = clamp(minTop);
        double width = clamp(maxRight - minLeft);
        double height = clamp(maxBottom - minTop);

        // Small padding to fully cover glyph edges, clamped to page bounds. Up and down, a span with the font's full
        // height already reaches the characters' edges, so a small margin is enough and never reaches the next line.
        double pad = 0.002;
        double padUpDown = glyphHeightKnown && page.height() > 0 ? GLYPH_MARGIN_POINTS / page.height() : pad;
        left = clamp(left - pad);
        top = clamp(top - padUpDown);
        width = clamp(width + 2 * pad);
        height = clamp(height + 2 * padUpDown);
        if (left + width > 1.0) width = 1.0 - left;
        if (top + height > 1.0) height = 1.0 - top;
        if (coverMarginTrim) {
            double[] cut = marginCut(spans, startOffset, endOffset, minLeft, minTop, maxRight, maxBottom, top,
                    top + height);
            top = cut[0];
            height = cut[1] - cut[0];
        }

        if (width <= 0 || height <= 0) {
            return Optional.empty();
        }

        return Optional.of(FindingLocation.BoundingBox.of(left, top, width, height));
    }

    /**
     * A card whose last group the reading cut short ("6011 1111 1111.1": three digits under a stamp were not read): its box
     * as read, reaching right by the characters the last group misses, at the width of the characters of its own last
     * word. The group's full length is 5 after a 4-6 run (an American Express card's 4-6-5), else 4. It never reaches
     * into the next word on its row. Empty when the value is no such run; the caller then takes the box as read.
     */
    static Optional<FindingLocation.BoundingBox> resolveCutTailBox(PageText page, int startOffset, int endOffset) {
        CutTailReach reach = cutTailReach(page, startOffset, endOffset);
        return reach == null ? Optional.empty() : Optional.of(reach.box());
    }

    /**
     * Whether a cut-tail card's cover stops short of the characters its last group misses: the next word on its row, or
     * the page's edge, is nearer. Its cover is then what fits, and a person checks it ({@link #resolveCutTailBox}).
     */
    public static boolean cutTailStopsShort(PageText page, int startOffset, int endOffset, String detectorName) {
        if (!isCutTail(detectorName) || page == null) return false;
        CutTailReach reach = cutTailReach(page, startOffset, endOffset);
        return reach != null && !reach.full();
    }

    private static boolean isCutTail(String detectorName) {
        return detectorName != null && java.util.Arrays.asList(detectorName.split("\\+")).contains(
                com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR);
    }

    /** A cut-tail card's box and whether it holds every missing character. */
    record CutTailReach(FindingLocation.BoundingBox box, boolean full) { }

    static CutTailReach cutTailReach(PageText page, int startOffset, int endOffset) {
        Optional<FindingLocation.BoundingBox> read = resolveBoundingBox(page, startOffset, endOffset);
        if (read.isEmpty() || page.text() == null || endOffset > page.text().length()) return null;
        String value = page.text().substring(startOffset, endOffset);
        java.util.regex.Matcher m = CUT_TAIL.matcher(value);
        if (!m.matches()) return null;
        String[] groups = m.group(1).split("[ -]");
        boolean amex = groups.length == 2 && groups[0].length() == 4 && groups[1].length() == 6;
        int missing = (amex ? 5 : 4) - m.group(2).length();
        if (missing <= 0) return new CutTailReach(read.get(), true);
        TextSpan last = null;
        for (TextSpan span : page.spans()) {
            if (span.startOffset() < endOffset && span.endOffset() > startOffset
                    && (last == null || span.endOffset() > last.endOffset())) last = span;
        }
        // No word to measure a character by: the box as read, which does not hold the missing characters.
        if (last == null || last.endOffset() <= last.startOffset()) return new CutTailReach(read.get(), false);
        double each = last.width() / (last.endOffset() - last.startOffset());
        FindingLocation.BoundingBox box = read.get();
        double wanted = box.left() + box.width() + missing * each;
        double right = wanted;
        for (TextSpan span : page.spans()) {
            boolean sameRow = Math.abs(span.top() - last.top()) < last.height();
            if (sameRow && span.startOffset() >= endOffset && span.left() > last.left()) {
                right = Math.min(right, span.left() - 0.002);
            }
        }
        right = Math.min(1.0, right);
        boolean full = right >= wanted;
        if (right <= box.left() + box.width()) return new CutTailReach(box, full);
        return new CutTailReach(FindingLocation.BoundingBox.of(box.left(), box.top(), right - box.left(), box.height()),
                full);
    }

    /** Digit groups apart by a space or dash, then a dot and the last group's digits as read. */
    private static final java.util.regex.Pattern CUT_TAIL =
            java.util.regex.Pattern.compile("([0-9]{3,6}(?:[ -][0-9]{3,6}){1,4})\\.([0-9]{1,6})");

    /**
     * Task 0169: the box of a finding by its detector. A value read from a passport's MRZ line
     * ({@link com.securedoc.platform.application.port.out.SensitiveDataDetectionPort#MRZ_DETECTOR}) gets its share of
     * the line ({@link #resolveMrzBox}); everything else, and an MRZ line not read as 44 characters, the union of its
     * spans ({@link #resolveBoundingBox(PageText, int, int)}).
     */
    public static Optional<FindingLocation.BoundingBox> resolveBoundingBox(
            PageText page, int startOffset, int endOffset, String detectorName) {
        if (com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_DETECTOR.equals(detectorName)) {
            Optional<FindingLocation.BoundingBox> share = resolveMrzBox(page, startOffset, endOffset);
            if (share.isPresent()) return share;
            WholeLineDate date = mrzDateInWholeLineWord(page, startOffset, endOffset);
            if (date != null) return date.box();
        }
        // Task 0291: a value of a confirmed zone, its share of its line by the line's own count (30, 36 or 44).
        if (com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(detectorName)) {
            Optional<FindingLocation.BoundingBox> share = resolveMrzShare(page, startOffset, endOffset,
                    n -> n == 30 || n == 36 || n == 44);
            if (share.isPresent()) return share;
        }
        if (isCutTail(detectorName)) {
            Optional<FindingLocation.BoundingBox> reached = resolveCutTailBox(page, startOffset, endOffset);
            if (reached.isPresent()) return reached;
        }
        if (com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_WORD_DETECTOR.equals(detectorName)) {
            Optional<FindingLocation.BoundingBox> share = resolveMrzWordBox(page, startOffset, endOffset);
            if (share.isPresent()) return share;
        }
        return resolveBoundingBox(page, startOffset, endOffset);
    }

    /** Task 0224: the MRZ date of birth, printed characters 14-19 (counted from 1). */
    static final int MRZ_DATE_FIRST = 13;
    static final int MRZ_DATE_LAST = 18;
    /** Task 0224: the box may hold characters 11-20 (nationality to the date's check digit), never the number or the sex. */
    static final int MRZ_DATE_ROOM_FIRST = 10;
    static final int MRZ_DATE_ROOM_LAST = 19;
    /** Task 0224 (design chat): characters added on each side beyond the count error. */
    static final int MRZ_DATE_EXTRA_WIDENING = 0;

    /** Task 0224: the date's place in a whole-line word; an empty box means a person places it. */
    record WholeLineDate(Optional<FindingLocation.BoundingBox> box) { }

    /**
     * Task 0224 (design chat 5 Dec 08:20): a reader that reads a passport's MRZ line as one word (docTR) gave the line's
     * date of birth, when the line is not read as 44 characters, the box of that whole word, number included. Instead
     * the date is boxed by its share of the word's 44 printed characters (the box is the line's ink whatever the count read),
     * widened by the count error (|characters read - 44| on each side,
     * plus {@link #MRZ_DATE_EXTRA_WIDENING}), so a shifted read still covers the whole date. A box that would reach the
     * number and its check digit (characters 1-10) or the sex (21): no box, a person places it. Null when the value is
     * not the date in one word that holds the whole line (the rule before applies).
     */
    static WholeLineDate mrzDateInWholeLineWord(PageText page, int startOffset, int endOffset) {
        if (page == null || page.spans().isEmpty() || endOffset <= startOffset) return null;
        String text = page.text();
        if (startOffset < 0 || endOffset > text.length()) return null;
        int lineStart = text.lastIndexOf('\n', startOffset - 1) + 1;
        int newline = text.indexOf('\n', startOffset);
        int lineEnd = newline < 0 ? text.length() : newline;
        if (endOffset > lineEnd) return null;
        TextSpan word = null;
        for (TextSpan span : page.spans()) {
            if (span.startOffset() >= lineEnd || span.endOffset() <= lineStart) continue;
            if (word != null) return null;  // more than one word on the line
            word = span;
        }
        if (word == null || word.width() <= 0 || word.startOffset() > startOffset || word.endOffset() < endOffset) {
            return null;
        }
        int read = 0;
        int first = -1;
        int last = -1;
        for (int i = lineStart; i < lineEnd; i++) {
            if (Character.isWhitespace(text.charAt(i))) continue;
            if (i < word.startOffset() || i >= word.endOffset()) return null;  // a character outside the word
            if (i >= startOffset && i < endOffset) {
                if (first < 0) first = read;
                last = read;
            }
            read++;
        }
        if (first != MRZ_DATE_FIRST || last != MRZ_DATE_LAST) return null;
        int lineCharacters = com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_LINE_CHARACTERS;
        int error = Math.abs(read - lineCharacters);
        int from = first - error - MRZ_DATE_EXTRA_WIDENING;
        int to = last + error + MRZ_DATE_EXTRA_WIDENING;
        if (from < MRZ_DATE_ROOM_FIRST || to > MRZ_DATE_ROOM_LAST) return new WholeLineDate(Optional.empty());
        // The word's box is the printed line's ink, whatever the count read: 44 printed characters (as 0169).
        double pitch = word.width() / lineCharacters;
        double pad = 0.002;
        // The pad never reaches past characters 11-20 (the number's check digit, the sex).
        double left = clamp(Math.max(word.left() + MRZ_DATE_ROOM_FIRST * pitch, word.left() + from * pitch - pad));
        double right = clamp(Math.min(word.left() + (MRZ_DATE_ROOM_LAST + 1) * pitch, word.left() + (to + 1) * pitch + pad));
        double top = clamp(word.top() - pad);
        double bottom = clamp(word.top() + word.height() + pad);
        if (right <= left || bottom <= top) return new WholeLineDate(Optional.empty());
        return new WholeLineDate(Optional.of(FindingLocation.BoundingBox.of(left, top, right - left, bottom - top)));
    }

    /**
     * Task 0179: an MRZ value on a line not read as 44 characters, so the line's share can't be used. The reader takes
     * the line's first 28 characters only as printed (number, check digits, nationality, dates, sex), so OCR's extra or
     * missing characters are all in the rest. The value must lie in one OCR word whose printed characters are known: a
     * word that ends within the first 28 has as many as OCR read; a word that holds the line's whole rest has those
     * plus 44 less the line's length as read. Any other word: empty. The box covers the value's share of that word's
     * printed characters and its share of the whole line, with the usual 0.002 pad (the characters beside it, as on
     * a 44-character line, stay readable when the two agree); on a passport the number and its check digit end three
     * characters before the date of birth, and a box reaching within half a character of them, or into the expiry,
     * is empty (a person). Empty also when the
     * value's characters occur more than once in the word (design chat 10:30, M1) or there are no spans: the reader
     * then leaves the value with a person.
     */
    public static Optional<FindingLocation.BoundingBox> resolveMrzWordBox(PageText page, int startOffset, int endOffset) {
        if (page == null || page.spans().isEmpty() || endOffset <= startOffset) return Optional.empty();
        String text = page.text();
        if (startOffset < 0 || endOffset > text.length()) return Optional.empty();
        TextSpan word = null;
        for (TextSpan span : page.spans()) {
            if (span.startOffset() >= endOffset || span.endOffset() <= startOffset) continue;
            if (word != null) return Optional.empty();
            word = span;
        }
        if (word == null || word.startOffset() > startOffset || word.endOffset() < endOffset
                || word.endOffset() > text.length() || word.width() <= 0) return Optional.empty();
        int lineStart = text.lastIndexOf('\n', startOffset - 1) + 1;
        int newline = text.indexOf('\n', startOffset);
        int lineEnd = newline < 0 ? text.length() : newline;
        if (word.startOffset() < lineStart || word.endOffset() > lineEnd) return Optional.empty();
        int read = 0;          // characters of the line, as read
        int wordFrom = -1;     // the word's first character, counted in the line
        int wordTo = -1;       // after the word's last character
        int first = -1;        // the value's first and last character, counted in the word
        int last = -1;
        for (int i = lineStart; i < lineEnd; i++) {
            if (Character.isWhitespace(text.charAt(i))) continue;
            if (i >= word.startOffset() && i < word.endOffset()) {
                if (wordFrom < 0) wordFrom = read;
                wordTo = read + 1;
                if (i >= startOffset && i < endOffset) {
                    if (first < 0) first = read - wordFrom;
                    last = read - wordFrom;
                }
            }
            read++;
        }
        if (first < 0 || wordFrom < 0) return Optional.empty();
        // Design chat 10:30 (M1): the value's characters are found exactly once in the word.
        String wordCharacters = text.substring(word.startOffset(), word.endOffset()).replaceAll("\\s", "");
        String valueCharacters = text.substring(startOffset, endOffset).replaceAll("\\s", "");
        int found = wordCharacters.indexOf(valueCharacters);
        if (found < 0 || wordCharacters.indexOf(valueCharacters, found + 1) >= 0) return Optional.empty();
        int fixed = com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_FIXED_CHARACTERS;
        int lineCharacters = com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_LINE_CHARACTERS;
        int inWord = wordTo - wordFrom;
        int printed;
        if (wordTo <= fixed) printed = inWord;
        else if (wordTo == read && wordFrom <= fixed) printed = inWord + lineCharacters - read;
        else return Optional.empty();
        if (printed <= last) return Optional.empty();
        double pitch = word.width() / printed;
        double wordRight = word.left() + word.width();
        double left = Math.max(word.left(), word.left() + first * pitch);
        double right = Math.min(wordRight, word.left() + (last + 1) * pitch);
        // The value's share of the whole line too (its first 28 characters are as printed, so the value's place in the
        // line is its printed place; the line runs from its first span to its last over 44 characters). OCR's word
        // boxes don't always split where its characters do (v6d-08: "32361087" was boxed two characters wider than it
        // read, so the next word's box began two characters late); the box covers both estimates. If together they
        // would reach more than half into the third character before the value (on a passport the number's check digit
        // is the fourth) or into the third after it (the expiry), the estimates disagree too much: empty, a person.
        double lineLeft = Double.MAX_VALUE;
        double lineRight = -Double.MAX_VALUE;
        for (TextSpan span : page.spans()) {
            if (span.startOffset() >= lineEnd || span.endOffset() <= lineStart) continue;
            lineLeft = Math.min(lineLeft, span.left());
            lineRight = Math.max(lineRight, span.left() + span.width());
        }
        if (lineRight <= lineLeft) return Optional.empty();
        double linePitch = (lineRight - lineLeft) / lineCharacters;
        int valueFrom = wordFrom + first;
        int valueTo = wordFrom + last;
        double pad = 0.002;
        left = Math.min(left, lineLeft + valueFrom * linePitch) - pad;
        right = Math.max(right, lineLeft + (valueTo + 1) * linePitch) + pad;
        if (left < lineLeft + (valueFrom - 2.5) * linePitch || right > lineLeft + (valueTo + 3) * linePitch) {
            return Optional.empty();
        }
        double top = clamp(word.top() - pad);
        double bottom = clamp(word.top() + word.height() + pad);
        if (right <= left || bottom <= top) return Optional.empty();
        return Optional.of(FindingLocation.BoundingBox.of(left, top, right - left, bottom - top));
    }

    /**
     * Task 0169: a value inside a passport's MRZ line 2. The line is printed in a fixed-width font (OCR-B), so each of its
     * 44 characters is 1/44 of the line's width: the box covers only the value's characters, not the OCR word (on a scan
     * OCR often reads the whole line as one word; covering it would cover the expiry, nationality and sex too). The
     * line is the text line holding the value, its characters counted without spaces; its width runs from the first
     * span's left to the last span's right; the height is that of the spans under the value (a sloping line's words
     * each keep their own height). Empty unless the line holds exactly 44 characters and has spans.
     */
    public static Optional<FindingLocation.BoundingBox> resolveMrzBox(PageText page, int startOffset, int endOffset) {
        int lineCharacters = com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_LINE_CHARACTERS;
        return resolveMrzShare(page, startOffset, endOffset, n -> n == lineCharacters);
    }

    /**
     * Task 0291: {@link #resolveMrzBox} for a line of any count {@code lineCount} accepts: the line's characters as read
     * are its printed characters (a confirmed zone's check digits prove it), each 1/count of its width.
     */
    static Optional<FindingLocation.BoundingBox> resolveMrzShare(PageText page, int startOffset, int endOffset,
                                                                 java.util.function.IntPredicate lineCount) {
        if (page == null || page.spans().isEmpty() || endOffset <= startOffset) return Optional.empty();
        String text = page.text();
        if (startOffset < 0 || endOffset > text.length()) return Optional.empty();
        int lineStart = text.lastIndexOf('\n', startOffset - 1) + 1;
        int newline = text.indexOf('\n', startOffset);
        int lineEnd = newline < 0 ? text.length() : newline;
        if (endOffset > lineEnd) return Optional.empty();
        int characters = 0;
        int first = -1;
        int last = -1;
        for (int i = lineStart; i < lineEnd; i++) {
            if (Character.isWhitespace(text.charAt(i))) continue;
            if (i >= startOffset && i < endOffset) {
                if (first < 0) first = characters;
                last = characters;
            }
            characters++;
        }
        if (!lineCount.test(characters) || first < 0) return Optional.empty();
        int lineCharacters = characters;
        double lineLeft = Double.MAX_VALUE;
        double lineRight = -Double.MAX_VALUE;
        double top = Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        boolean underValue = false;
        for (TextSpan span : page.spans()) {
            if (span.startOffset() >= lineEnd || span.endOffset() <= lineStart) continue;
            lineLeft = Math.min(lineLeft, span.left());
            lineRight = Math.max(lineRight, span.left() + span.width());
            if (span.startOffset() < endOffset && span.endOffset() > startOffset) {
                underValue = true;
                top = Math.min(top, span.top());
                bottom = Math.max(bottom, span.top() + span.height());
            }
        }
        if (!underValue || lineRight <= lineLeft) return Optional.empty();
        double pitch = (lineRight - lineLeft) / lineCharacters;
        double left = lineLeft + first * pitch;
        double right = lineLeft + (last + 1) * pitch;
        // The same small pad as any box (a fixed-width character's ink sits inside its cell); more would clip the
        // characters beside the value (the nationality before the date of birth).
        double pad = 0.002;
        left = clamp(left - pad);
        right = clamp(right + pad);
        top = clamp(top - pad);
        bottom = clamp(bottom + pad);
        if (right <= left || bottom <= top) return Optional.empty();
        return Optional.of(FindingLocation.BoundingBox.of(left, top, right - left, bottom - top));
    }

    /**
     * Returns the average confidence of positional spans overlapping a finding.
     * Native PDF spans default to 1.0; OCR spans carry provider recognition confidence.
     */
    public static Optional<Double> resolveSpanConfidence(
            PageText page, int startOffset, int endOffset) {
        if (page == null || page.spans().isEmpty() || endOffset <= startOffset) {
            return Optional.empty();
        }
        double total = 0.0;
        int count = 0;
        for (TextSpan span : page.spans()) {
            if (span.startOffset() < endOffset && span.endOffset() > startOffset) {
                total += span.confidence();
                count++;
            }
        }
        return count == 0 ? Optional.empty() : Optional.of(clamp(total / count));
    }

    private static double clamp(double v) {
        if (v < 0.0) return 0.0;
        if (v > 1.0) return 1.0;
        return v;
    }
}
