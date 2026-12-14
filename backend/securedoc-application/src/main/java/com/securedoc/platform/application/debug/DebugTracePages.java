package com.securedoc.platform.application.debug;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Task 0181: a page's reading as plain values for the debug trace (words with confidence and box, rows, text). */
public final class DebugTracePages {

    private DebugTracePages() {
    }

    /** Records how {@code page} was read ({@code step} names where). Off: nothing. */
    public static void read(String step, PageText page, PageText textLayer) {
        if (!DebugTrace.on() || page == null) return;
        DebugTrace.record(page.pageNumber(), step, DebugTrace.data(
                "source", page.source().name(),
                "sourceConfidence", page.sourceConfidence(),
                "size", List.of(page.width(), page.height()),
                "rows", page.text().lines().toList(),
                "words", words(page),
                "textLayer", textLayer == null || textLayer == page ? null : textLayer.text().lines().toList(),
                "visualRegions", page.visualRegions().size()));
    }

    /** The words of {@code page}: text, confidence and box (places 0-1, top-left origin). */
    public static List<Map<String, Object>> words(PageText page) {
        List<Map<String, Object>> words = new ArrayList<>(page.spans().size());
        String text = page.text();
        for (TextSpan span : page.spans()) {
            int end = Math.min(span.endOffset(), text.length());
            int start = Math.min(span.startOffset(), end);
            words.add(DebugTrace.data(
                    "text", text.substring(start, end),
                    "at", List.of(span.startOffset(), span.endOffset()),
                    "confidence", round(span.confidence()),
                    "box", box(span.left(), span.top(), span.width(), span.height()),
                    "fromField", span.fromField() ? Boolean.TRUE : null));
        }
        return words;
    }

    public static List<Double> box(double left, double top, double width, double height) {
        return List.of(round(left), round(top), round(width), round(height));
    }

    /** Full precision, so a test can be written from the trace with the exact places (B, 0176). */
    static double round(double value) {
        return value;
    }
}
