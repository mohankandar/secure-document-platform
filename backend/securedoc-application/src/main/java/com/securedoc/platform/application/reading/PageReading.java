package com.securedoc.platform.application.reading;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.vision.VisionPageResult;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One page of the original as it was read, once, for the whole case: its text and the place of every character (from
 * the page's own text or from OCR), and, on a page the picture AI reads, what it found there. Every step that reads
 * the original takes its reading from here; nothing that reads the finished file does (Verify reads it on its own).
 *
 * <p>It holds page text and the picture AI's characters, so it is stored like every file of the document: encrypted
 * with the customer's key, never downloaded, erased with the case ({@link PageReadingFiles}).
 *
 * @param page   the page, from 1
 * @param stamp  how it was read
 * @param text   the page's text and character places
 * @param vision what the picture AI found on it; null when the page was not read by the picture AI
 */
public record PageReading(int page, Stamp stamp, PageText text, VisionPageResult vision) {

    public PageReading {
        if (page < 1) throw new IllegalArgumentException("page counts from 1");
        Objects.requireNonNull(stamp, "stamp");
        Objects.requireNonNull(text, "text");
        if (text.pageNumber() != page) throw new IllegalArgumentException("the text is of another page");
        if (vision != null && vision.page() != page) throw new IllegalArgumentException("the vision result is of another page");
    }

    /** The same reading with what the picture AI found on the page. */
    public PageReading withVision(VisionPageResult result) {
        return new PageReading(page, stamp, text, Objects.requireNonNull(result, "result"));
    }

    /**
     * How a page was read: the reader (the platform reading service, the standard engine or the page's own text), the
     * engine and its version as the reader reports them, the resolution OCR ran at (0 when the page's own text was
     * used), and the modes OCR ran (page, sparse). Versions and codes only, never page text; "unknown" where a reader
     * does not say.
     */
    public record Stamp(String reader, String engine, String engineVersion, int dpi, String modes) {
        private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.+\\-_:,]{0,79}");
        public static final String UNKNOWN = "unknown";

        public Stamp {
            for (String part : new String[]{reader, engine, engineVersion, modes}) {
                if (part == null || !VERSION.matcher(part).matches()) {
                    throw new IllegalArgumentException("a stamp holds codes and versions only");
                }
            }
            if (dpi < 0) throw new IllegalArgumentException("dpi");
        }
    }
}
