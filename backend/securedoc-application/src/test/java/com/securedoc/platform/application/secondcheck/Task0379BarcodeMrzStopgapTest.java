package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.domain.text.LookAlikes;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0379 (design chat 19:50, stopgap for the 0374 audit's ADR-001 gap until 0376): an ID page whose barcode still
 * decodes is held for a person, and so is a page whose barcode could not be decoded; a machine-readable zone's second
 * row whose date of birth still parses is held on any page. Made-up values only.
 */
class Task0379BarcodeMrzStopgapTest {
    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    /** TD3 row 2, ICAO's made-up specimen: birth 740812, expiry 120415. */
    private static final String PASSPORT_ROW_2 = "L898902C36UTO7408122F1204159ZE184226B<<<<<10";
    /** TD1 row 2: birth 740812 first. */
    private static final String CARD_ROW_2 = "7408122F1204159UTO<<<<<<<<<<<6";

    @Test
    void anIdPageWhoseBarcodeStillDecodesIsHeld() {
        FinalPatternCheck.Result result = run("Driver licence", Set.of(1), (pdf, page) -> List.of("PDF_417"));
        assertEquals(1, result.pagesToCheck().size());
        Finding held = result.pagesToCheck().get(0);
        assertEquals(EntityType.UNREAD_PAGE, held.entityType());
        assertEquals(List.of("ID"), FinalPatternCheck.kindsOf(held));
        assertEquals(FinalPatternCheck.BARCODE_DECODES, held.placement().reason());
    }

    @Test
    void anIdPageWithNothingDecodingIsNotHeld() {
        assertTrue(run("Driver licence", Set.of(1), (pdf, page) -> List.of()).pagesToCheck().isEmpty());
    }

    @Test
    void aPageWithoutAnIdFindingIsNotDecoded() {
        List<Integer> asked = new ArrayList<>();
        FinalPatternCheck.Result result = run("Invoice", Set.of(), (pdf, page) -> {
            asked.add(page);
            return List.of("QR_CODE");
        });
        assertTrue(result.pagesToCheck().isEmpty(), "a non-ID barcode stays as it is");
        assertTrue(asked.isEmpty());
    }

    @Test
    void aBarcodeThatCannotBeDecodedHoldsThePage() {
        FinalPatternCheck.Result result = run("Driver licence", Set.of(1), (pdf, page) -> {
            throw new IOException("not drawn");
        });
        assertEquals(1, result.pagesToCheck().size());
        assertEquals(FinalPatternCheck.BARCODE_NOT_CHECKED, result.pagesToCheck().get(0).placement().reason());
    }

    @Test
    void unknownIdPagesMeanEveryPageIsDecoded() {
        FinalPatternCheck check = check("Driver licence", (pdf, page) -> List.of("PDF_417"))
                .withIdPages((t, d) -> {
                    throw new IllegalStateException("findings unreadable");
                });
        assertEquals(1, run(check).pagesToCheck().size());
    }

    @Test
    void aMachineReadableZoneWhoseBirthDateParsesIsHeld() {
        for (String row : List.of(PASSPORT_ROW_2, CARD_ROW_2, "L898902C3 6UTO 7408122F 1204159ZE184226B<<<<<10")) {
            FinalPatternCheck.Result result = run("P<UTOERIKSSON<<ANNA<MARIA\n" + row, Set.of(), (pdf, page) -> List.of());
            assertEquals(1, result.pagesToCheck().size(), row);
            assertEquals(List.of("DOB"), FinalPatternCheck.kindsOf(result.pagesToCheck().get(0)));
            assertEquals(FinalPatternCheck.MRZ_DATE_READABLE, result.pagesToCheck().get(0).placement().reason());
        }
    }

    @Test
    void aCoveredOrNonDateZoneIsNotHeld() {
        assertFalse(MrzDates.readable("L898902C36UTO<<<<<<2F1204159ZE184226B<<<<<10"), "birth covered");
        assertFalse(MrzDates.readable("L898902C36UTO7413452F1204159ZE184226B<<<<<10"), "month 13 is no date");
        assertFalse(MrzDates.readable("Account 123456789012345678901234567890"), "no zone");
        assertFalse(MrzDates.readable(null));
        assertTrue(MrzDates.date("000229"), "29 February 2000");
        assertFalse(MrzDates.date("010229"));
    }

    /** A's look, 2(a): OCR gave row 2 in short pieces on separate lines (B's 0390 trace). */
    @Test
    void aZoneRowInPiecesOnSeparateLinesIsStillRead() {
        assertTrue(MrzDates.readable("P<UTOERIKSSON<<ANNA<MARIA\nL898902C3\n6UTO7408\n122F120\n4159ZE184226B<<<<<10"));
        assertTrue(MrzDates.readable("Name\n7408122F\n1204159UTO\n<<<<<<<<<<<6"), "an ID card's row in pieces");
        assertFalse(MrzDates.readable("L898902C3\n6UTO<<<<\n<<2F120\n4159ZE184226B<<<<<10"), "birth covered, in pieces");
        assertFalse(MrzDates.readable("L898902C3\nThe date was covered.\n6UTO7408\n122F1204159ZE184226B<<<<<10"),
                "a line of ordinary words breaks the run, and each part alone is too short");
    }

    /** A's look, 2(b): OCR's digit look-alikes in the birth date and the expiry. */
    @Test
    void digitLookAlikesStillReadAsADate() {
        assertTrue(MrzDates.readable("L898902C36UTO8O0115<F1204159ZE184226B<<<<<10"), "8O0115: O for 0");
        assertTrue(MrzDates.readable("L898902C36UTO74O8I22F12O4I59ZE184226B<<<<<10"), "birth and expiry misread");
        assertTrue(MrzDates.readable("7408122F12O4IS9UTO<<<<<<<<<<<6"), "an ID card's misread expiry");
        assertTrue(MrzDates.date("74O8I2"));
        assertFalse(MrzDates.date("7413B2"), "month 13 stays no date");
    }

    @Test
    void theZonesOtherLookAlikesForZeroAndSixAlsoReadAsADate() {
        assertTrue(MrzDates.readable("L898902C36UTO74D8I2<F12Q4IG9ZE184226B<<<<<10"), "D and Q for 0, G for 6");
        assertTrue(MrzDates.date("74D8I2"));
        for (char c : "ODQILZSGB".toCharArray()) {
            assertTrue(Character.isDigit(LookAlikes.loose(c)), c + " is a look-alike the date pattern lets in");
        }
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private interface Barcodes {
        List<String> decode(InputStream pdf, int page) throws IOException;
    }

    private FinalPatternCheck.Result run(String text, Set<Integer> idPages, Barcodes barcodes) {
        return run(check(text, barcodes).withIdPages((t, d) -> idPages));
    }

    private FinalPatternCheck.Result run(FinalPatternCheck check) {
        List<Finding> none = new ArrayList<>();
        return check.run(tenant, document, policy(), InputStream::nullInputStream, List.of(), none, List.of(), Set.of(),
                List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null);
    }

    private FinalPatternCheck check(String text, Barcodes barcodes) {
        TextExtractionPort reading = (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(
                new TextExtractionPort.PageText(1, 612, 792, text, List.of(),
                        TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0)), text.length(), true);
        SensitiveDataDetectionPort rules = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        PageImagePort images = new PageImagePort() {
            @Override
            public PageImage render(InputStream pdf, int page, int longSidePixels) {
                throw new AssertionError("not drawn for the vision model here");
            }

            @Override
            public List<String> decodingBarcodes(InputStream pdf, int page) throws IOException {
                return barcodes.decode(pdf, page);
            }
        };
        PageRouteRepository routes = new PageRouteRepository() {
            @Override
            public void save(TenantId t, DocumentId d, List<com.securedoc.platform.domain.vision.PageRoute> r) {
            }

            @Override
            public List<com.securedoc.platform.domain.vision.PageRoute> findByDocument(TenantId t, DocumentId d) {
                return List.of();
            }
        };
        return new FinalPatternCheck(reading, rules).withVision(routes, images, (image, page) -> {
            throw new AssertionError("the vision model is not asked here");
        });
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }
}
