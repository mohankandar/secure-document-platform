package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.PageReadingStampPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.reading.PageReading.Stamp;
import com.securedoc.platform.application.reading.ReadingScope;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Stamps a page reading: a page's own text is the PDF library's (its version); an OCR page is the engine the reader
 * reported for that page on this thread ({@link ReadingScope#reportedFor}), at the OCR resolution, with the
 * page mode and, on a page with a picture, the sparse mode too.
 */
@Component
public class ReadingStampAdapter implements PageReadingStampPort {

    static final String OCR_MODES = "page+sparse-on-picture";

    private final TesseractOcrProperties properties;

    public ReadingStampAdapter(TesseractOcrProperties properties) {
        this.properties = Objects.requireNonNull(properties);
    }

    @Override
    public Stamp stampOf(PageText page) {
        if (page.source() == ExtractionSource.NATIVE_PDF_TEXT) {
            return new Stamp("NATIVE", "pdfbox", code(org.apache.pdfbox.util.Version.getVersion()), 0, "text");
        }
        ReadingScope.Reported reported = ReadingScope.reportedFor(page.pageNumber());
        return new Stamp(ReadingScope.current().name(), code(reported == null ? null : reported.engine()),
                code(reported == null ? null : reported.version()), properties.getRenderDpi(), OCR_MODES);
    }

    /** A reported name or version as a stamp part: its letters, digits and . + - _ : only; "unknown" when none. */
    static String code(String reported) {
        if (reported == null) return Stamp.UNKNOWN;
        String kept = reported.strip().replaceAll("[^A-Za-z0-9.+\\-_:]", "");
        while (!kept.isEmpty() && !Character.isLetterOrDigit(kept.charAt(0))) kept = kept.substring(1);
        if (kept.length() > 80) kept = kept.substring(0, 80);
        return kept.isEmpty() ? Stamp.UNKNOWN : kept;
    }
}
