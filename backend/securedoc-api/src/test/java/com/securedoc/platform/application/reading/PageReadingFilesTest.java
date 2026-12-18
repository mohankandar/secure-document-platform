package com.securedoc.platform.application.reading;

import com.securedoc.platform.application.find.MemoryFiles;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The saved page readings: read back equal, one per page, replaced when a page is read again, refused when changed. */
class PageReadingFilesTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final DocumentId DOCUMENT = DocumentId.generate();
    private static final PackageId CASE = PackageId.generate();
    private static final PageReading.Stamp OCR = new PageReading.Stamp("PYTHON", "doctr", "0.10.0", 220, "page,sparse");
    private static final PageReading.Stamp OWN_TEXT = new PageReading.Stamp("NATIVE", "pdfbox", "3.0.5", 0, "text");

    private static final AiModel MODEL = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));

    private final MemoryFiles memory = new MemoryFiles();
    private final PageReadingFiles files = memory.pageReadingFiles();

    /** A made-up scanned page: an OCR span (no glyph height), a field span, a dark box, and the picture AI's item. */
    private static PageReading scanned(int page) {
        String text = "SSN 589-26-2241";
        PageText pageText = new PageText(page, 612, 792, text, List.of(
                new TextSpan(0, 3, 0.1, 0.2, 0.05, 0.02, 0.91),
                new TextSpan(4, 15, 0.16, 0.2, 0.2, 0.02, 0.88, true, 0.195, 0.222)),
                List.of(new VisualRegion(VisualRegionType.SOLID_DARK_RECTANGLE, 0.5, 0.5, 0.1, 0.03, 0.9)),
                ExtractionSource.OCR, 0.87);
        VisionPageResult vision = new VisionPageResult(page, true, null, null,
                MODEL,
                List.of(new VisionPageResult.Item(VisionPageResult.Kind.SSN, BoundingBox.of(0.16, 0.2, 0.2, 0.02),
                        false, "589-26-2241", "SSN")), false);
        return new PageReading(page, OCR, pageText, vision);
    }

    private static PageReading ownText(int page, String text) {
        return new PageReading(page, OWN_TEXT, new PageText(page, 612, 792, text,
                List.of(new TextSpan(0, text.length(), 0.1, 0.1, 0.3, 0.02, 1.0)), ExtractionSource.NATIVE_PDF_TEXT, 1.0),
                null);
    }

    private void keep(PageReading reading) {
        files.keep(CASE, TENANT, DOCUMENT, CorrelationId.generate(), reading);
    }

    @Test
    void aKeptReadingIsReadBackEqualWithItsStampPlacesAndPictureResult() {
        PageReading one = scanned(1);
        PageReading two = ownText(2, "Account statement");
        keep(one);
        keep(two);
        assertEquals(Map.of(1, one, 2, two), files.kept(TENANT, DOCUMENT));
    }

    @Test
    void readingAPageAgainReplacesOnlyThatPage() {
        keep(ownText(1, "first"));
        keep(ownText(2, "second"));
        PageReading again = scanned(1);
        keep(again);
        Map<Integer, PageReading> kept = files.kept(TENANT, DOCUMENT);
        assertEquals(again, kept.get(1));
        assertEquals("second", kept.get(2).text().text());
        assertEquals(2, kept.size());
    }

    @Test
    void addingThePictureResultKeepsTheTextAsItWas() {
        PageReading text = ownText(3, "Name Date");
        keep(text);
        PageReading withVision = text.withVision(new VisionPageResult(3, true, null, null, MODEL, List.of(), false));
        keep(withVision);
        assertEquals(withVision, files.kept(TENANT, DOCUMENT).get(3));
        assertEquals(text.text(), files.kept(TENANT, DOCUMENT).get(3).text());
    }

    @Test
    void thePagesTextKeptAgainKeepsWhatThePictureAiFoundThere() {
        PageReading withVision = scanned(1);
        keep(withVision);
        PageReading textAgain = new PageReading(1, withVision.stamp(), withVision.text(), null);
        keep(textAgain);
        assertEquals(withVision.vision(), files.kept(TENANT, DOCUMENT).get(1).vision());
    }

    @Test
    void aRefusedPageIsLeftOutAndTheOthersAreStillUsed() {
        keep(ownText(1, "first"));
        keep(ownText(2, "second"));
        String pageTwo = memory.stored().keySet().stream().filter(k -> k.contains("/p2-")).findFirst().orElseThrow();
        memory.stored().computeIfPresent(pageTwo, (k, bytes) -> {
            byte[] changed = bytes.clone();
            changed[changed.length - 1] ^= 1;
            return changed;
        });
        assertThrows(IllegalStateException.class, () -> files.kept(TENANT, DOCUMENT, java.util.Set.of(1, 2)));
        Map<Integer, PageReading> each = files.keptEach(TENANT, DOCUMENT, java.util.Set.of(1, 2));
        assertEquals(java.util.Set.of(1), each.keySet());
        assertEquals("first", each.get(1).text().text());
    }

    @Test
    void aDocumentWithNoReadingHasNoneAndDiscardLetsAllGo() {
        assertTrue(files.kept(TENANT, DOCUMENT).isEmpty());
        keep(scanned(1));
        files.discard(TENANT, DOCUMENT);
        assertTrue(files.kept(TENANT, DOCUMENT).isEmpty());
    }

    @Test
    void aChangedFileIsRefused() {
        keep(scanned(1));
        memory.stored().replaceAll((path, bytes) -> {
            byte[] changed = bytes.clone();
            changed[changed.length - 1] ^= 1;
            return changed;
        });
        assertThrows(IllegalStateException.class, () -> files.kept(TENANT, DOCUMENT));
    }

    @Test
    void aReadingOfAnotherFormatIsRefused() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PageReadingFiles.write(new DataOutputStream(bytes), scanned(1));
        byte[] other = bytes.toByteArray();
        other[3] = (byte) (PageReadingFiles.FORMAT + 1);
        assertThrows(IllegalStateException.class,
                () -> PageReadingFiles.read(new DataInputStream(new ByteArrayInputStream(other))));
    }

    @Test
    void aStampHoldsCodesAndVersionsNeverPageText() {
        assertThrows(IllegalArgumentException.class, () -> new PageReading.Stamp("PYTHON", "doctr", "589 26 2241", 220, "page"));
        assertThrows(IllegalArgumentException.class, () -> new PageReading.Stamp("PYTHON", "", "1", 220, "page"));
        assertThrows(IllegalArgumentException.class, () -> new PageReading.Stamp("PYTHON", "doctr", "1", -1, "page"));
    }

    @Test
    void aReadingOfAnotherPageIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> new PageReading(2, OWN_TEXT, new PageText(1, 612, 792, "x"), null));
        assertThrows(IllegalArgumentException.class,
                () -> ownText(2, "x").withVision(new VisionPageResult(1, true, null, null, MODEL, List.of(), false)));
    }
}
