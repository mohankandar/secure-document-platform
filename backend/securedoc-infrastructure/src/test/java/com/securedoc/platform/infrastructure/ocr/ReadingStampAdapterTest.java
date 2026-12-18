package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.reading.PageReading.Stamp;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** A page reading's stamp: the PDF library for a page's own text; for OCR, the engine the reader reported. */
class ReadingStampAdapterTest {

    private final ReadingStampAdapter stamps = new ReadingStampAdapter(new TesseractOcrProperties());

    @AfterEach
    void forget() {
        ReadingScope.forget();
    }

    @Test
    void aPagesOwnTextIsThePdfLibrarysWithNoResolution() {
        Stamp stamp = stamps.stampOf(new PageText(1, 612, 792, "Statement", List.of(), ExtractionSource.NATIVE_PDF_TEXT, 1.0));
        assertEquals("NATIVE", stamp.reader());
        assertEquals("pdfbox", stamp.engine());
        assertNotEquals(Stamp.UNKNOWN, stamp.engineVersion());
        assertEquals(0, stamp.dpi());
    }

    @Test
    void anOcrPageIsTheEngineTheReaderReportedForThatPage() {
        PageText ocr = new PageText(2, 612, 792, "SSN", List.of(), ExtractionSource.OCR, 0.8);
        Stamp stamp = ReadingScope.using(ReadingEngine.PYTHON, () -> {
            ReadingScope.reported(2, "doctr", "0.10.0");
            return stamps.stampOf(ocr);
        });
        assertEquals(new Stamp("PYTHON", "doctr", "0.10.0", 220, ReadingStampAdapter.OCR_MODES), stamp);
    }

    @Test
    void eachPageIsStampedWithTheEngineThatReadItWhenTheReaderChangesBetweenPages() {
        PageText first = new PageText(1, 612, 792, "a", List.of(), ExtractionSource.OCR, 0.8);
        PageText second = new PageText(2, 612, 792, "b", List.of(), ExtractionSource.OCR, 0.8);
        ReadingScope.reported(1, "doctr", "0.10.0");
        ReadingScope.reported(2, "tesseract", "5.4.0");
        assertEquals("doctr", stamps.stampOf(first).engine());
        assertEquals("0.10.0", stamps.stampOf(first).engineVersion());
        assertEquals("tesseract", stamps.stampOf(second).engine());
        assertEquals(Stamp.UNKNOWN, stamps.stampOf(new PageText(3, 612, 792, "c", List.of(), ExtractionSource.OCR, 0.8))
                .engine(), "a page no engine reported");
    }

    @Test
    void anEngineThatSaysNothingIsUnknownAndOddCharactersAreDropped() {
        PageText ocr = new PageText(2, 612, 792, "", List.of(), ExtractionSource.OCR, 0.8);
        Stamp none = stamps.stampOf(ocr);
        assertEquals("STANDARD", none.reader());
        assertEquals(Stamp.UNKNOWN, none.engine());
        assertEquals(Stamp.UNKNOWN, none.engineVersion());
        assertEquals("5.4.0-1", ReadingStampAdapter.code(" v5.4.0 (1)".replace("v", "").replace(" (", "-").replace(")", "")));
        assertEquals("tesseract5.4", ReadingStampAdapter.code("tesseract 5.4"));
        assertEquals(Stamp.UNKNOWN, ReadingStampAdapter.code(" () "));
    }
}
