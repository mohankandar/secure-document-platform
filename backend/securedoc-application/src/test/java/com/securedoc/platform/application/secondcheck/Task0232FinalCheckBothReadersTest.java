package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0232 (design chat 5 Dec 22:33): with the Python reading on, the final check (before review and before keeping)
 * runs its rules on the pages it reads again with both readings, Tesseract's and the Python one's: a value is held when
 * either reading finds it left readable, never fewer holds than the standard reading alone. The standard platform is
 * unchanged. Made-up values.
 */
class Task0232FinalCheckBothReadersTest {

    private static final String SSN = "412-56-7788";
    private static final String MISREAD = "AI2-SG-ZZ88";
    private static final Pattern SSN_SHAPE = Pattern.compile("\\d{3}-\\d{2}-\\d{4}");

    /** A page read again: "Employee SSN" and what that reading made of the value. */
    private static PageText read(String value) {
        String text = "Employee SSN " + value;
        return new PageText(1, 612, 792, text, List.of(
                new TextSpan(0, 8, 0.100, 0.300, 0.060, 0.012, 0.9),
                new TextSpan(9, 12, 0.165, 0.300, 0.022, 0.012, 0.9),
                new TextSpan(13, text.length(), 0.195, 0.300, 0.080, 0.012, 0.9)), ExtractionSource.OCR, 0.85);
    }

    /** The finished file: its stored text is too little to be checked as text (a picture page), so it is read again. */
    private static final class Readings implements TextExtractionPort {
        final PageText standard;
        final PageText python;
        final boolean pythonFails;
        final List<ReadingEngine> byOcr = new ArrayList<>();

        Readings(PageText standard, PageText python, boolean pythonFails) {
            this.standard = standard;
            this.python = python;
            this.pythonFails = pythonFails;
        }

        @Override
        public TextExtractionOutput extract(InputStream content, String mimeType) {
            PageText blank = new PageText(1, 612, 792, "", List.of(), ExtractionSource.NATIVE_PDF_TEXT, 1.0);
            return new TextExtractionOutput(List.of(blank), 0, false, true);
        }

        @Override
        public TextExtractionOutput extractByOcr(InputStream content, String mimeType, Set<Integer> pages) {
            byOcr.add(ReadingScope.current());
            PageText page = standard;
            if (ReadingScope.current() == ReadingEngine.PYTHON) {
                if (pythonFails) throw new IllegalStateException("the reading failed");
                page = python;
            }
            return new TextExtractionOutput(List.of(page), page.text().length(), false, true);
        }
    }

    /** The rules: an SSN wherever its shape is, as the own-label rule would find it under "Employee SSN". */
    private static final SensitiveDataDetectionPort RULES = pages -> {
        List<SensitiveDataDetectionPort.DetectedEntity> out = new ArrayList<>();
        for (SensitiveDataDetectionPort.PageInput page : pages) {
            Matcher m = SSN_SHAPE.matcher(page.text());
            while (m.find()) {
                out.add(new SensitiveDataDetectionPort.DetectedEntity("SSN", page.pageNumber(), m.start(), m.end(), 0.99,
                        "own-label-rule", "test"));
            }
        }
        return new SensitiveDataDetectionPort.DetectionOutput(out);
    };

    private static List<Finding> held(Readings readings, ReadingEngine platform, FinalPatternCheck.Moment moment) {
        TenantId tenant = TenantId.generate();
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true,
                new VisionSettings(false, 0.85));
        return new FinalPatternCheck(readings, RULES).withPlatformReading(platform)
                .run(tenant, DocumentId.generate(), policy, InputStream::nullInputStream, List.of(), List.of(), List.of(),
                        Set.of(), List.of(), moment, null)
                .pagesToCheck();
    }

    private static long ssns(List<Finding> held) {
        return held.stream().filter(f -> f.entityType() == EntityType.SSN).count();
    }

    @Test
    void aValueOnlyTesseractReadsIsStillHeld() {
        Readings readings = new Readings(read(SSN), read(MISREAD), false);
        assertEquals(1, ssns(held(readings, ReadingEngine.PYTHON, FinalPatternCheck.Moment.BEFORE_KEEPING)));
        assertEquals(List.of(ReadingEngine.STANDARD, ReadingEngine.PYTHON), readings.byOcr, "both readings");
    }

    @Test
    void aValueOnlyThePythonReadingReadsIsHeldTooBeforeKeepingAndBeforeReview() {
        // The red side: before 0232 only the standard reading's words were searched, and this value went through.
        for (FinalPatternCheck.Moment moment : FinalPatternCheck.Moment.values()) {
            Readings readings = new Readings(read(MISREAD), read(SSN), false);
            assertEquals(1, ssns(held(readings, ReadingEngine.PYTHON, moment)), String.valueOf(moment));
        }
    }

    @Test
    void aValueBothReadingsFindIsHeldOnce() {
        assertEquals(1, ssns(held(new Readings(read(SSN), read(SSN), false), ReadingEngine.PYTHON,
                FinalPatternCheck.Moment.BEFORE_KEEPING)));
    }

    @Test
    void aValueBothReadingsFindCoveredIsKept() {
        assertEquals(List.of(), held(new Readings(read(MISREAD), read("Signature"), false), ReadingEngine.PYTHON,
                FinalPatternCheck.Moment.BEFORE_KEEPING));
    }

    @Test
    void theStandardPlatformReadsOnceTheStandardWayAsBefore() {
        Readings readings = new Readings(read(MISREAD), read(SSN), false);
        assertEquals(List.of(), held(readings, ReadingEngine.STANDARD, FinalPatternCheck.Moment.BEFORE_KEEPING),
                "the standard platform never asks the Python reading");
        assertEquals(List.of(ReadingEngine.STANDARD), readings.byOcr);
    }

    @Test
    void whenThePythonReadingFailsTheStandardHoldsStand() {
        Readings readings = new Readings(read(SSN), read(SSN), true);
        assertEquals(1, ssns(held(readings, ReadingEngine.PYTHON, FinalPatternCheck.Moment.BEFORE_KEEPING)));
        assertTrue(readings.byOcr.contains(ReadingEngine.PYTHON), "it was asked");
    }
}
