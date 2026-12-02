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

    private FindingLocationMapper() {
        // utility
    }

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

        for (TextSpan span : spans) {
            // Overlap test between [startOffset, endOffset) and [span.start, span.end)
            if (span.startOffset() < endOffset && span.endOffset() > startOffset) {
                matched = true;
                minLeft = Math.min(minLeft, span.left());
                minTop = Math.min(minTop, span.top());
                maxRight = Math.max(maxRight, span.left() + span.width());
                maxBottom = Math.max(maxBottom, span.top() + span.height());
            }
        }

        if (!matched) {
            return Optional.empty();
        }

        double left = clamp(minLeft);
        double top = clamp(minTop);
        double width = clamp(maxRight - minLeft);
        double height = clamp(maxBottom - minTop);

        // Small padding to fully cover glyph edges, clamped to page bounds.
        double pad = 0.002;
        left = clamp(left - pad);
        top = clamp(top - pad);
        width = clamp(width + 2 * pad);
        height = clamp(height + 2 * pad);
        if (left + width > 1.0) width = 1.0 - left;
        if (top + height > 1.0) height = 1.0 - top;

        if (width <= 0 || height <= 0) {
            return Optional.empty();
        }

        return Optional.of(FindingLocation.BoundingBox.of(left, top, width, height));
    }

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
        }
        return resolveBoundingBox(page, startOffset, endOffset);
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
        int lineCharacters = com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.MRZ_LINE_CHARACTERS;
        if (characters != lineCharacters || first < 0) return Optional.empty();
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
