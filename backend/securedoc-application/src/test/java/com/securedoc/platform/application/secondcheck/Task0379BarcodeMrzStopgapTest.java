package com.securedoc.platform.application.secondcheck;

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
 * The final check's barcode and machine-readable-zone step. Every page's barcodes are decoded; a barcode whose text holds
 * a value of an on kind holds its page, one with nothing sensitive or the entity's own routing marker stays; a page that
 * can't be decoded is held where it has an ID finding and counted elsewhere. A machine-readable zone's second row whose
 * date of birth still parses is held on any page. Made-up values only.
 */
class Task0379BarcodeMrzStopgapTest {
    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    /** TD3 row 2, ICAO's made-up specimen: birth 740812, expiry 120415. */
    private static final String PASSPORT_ROW_2 = "L898902C36UTO7408122F1204159ZE184226B<<<<<10";
    /** TD1 row 2: birth 740812 first. */
    private static final String CARD_ROW_2 = "7408122F1204159UTO<<<<<<<<<<<6";

    /** A made-up licence barcode: a licence number and a birth date (19700101), both on kinds here. */
    private static final String LICENCE = "@\nANSI 636000090002DL00410278ZV03190008DLDAQT64235789\nDCSSAMPLE\nDBB19700101\n";

    @Test
    void aBarcodeHoldingAValueOfAnOnKindHoldsItsPage() {
        FinalPatternCheck.Result result = run("Driver licence", (pdf, page) -> List.of(code("PDF_417", LICENCE)));
        assertEquals(1, result.pagesToCheck().size());
        Finding held = result.pagesToCheck().get(0);
        assertEquals(EntityType.UNREAD_PAGE, held.entityType());
        assertEquals(List.of("ID"), FinalPatternCheck.kindsOf(held));
        assertEquals(FinalPatternCheck.BARCODE_DECODES, held.placement().reason());
    }

    @Test
    void anIdPageWithNothingDecodingIsNotHeld() {
        assertTrue(run("Driver licence", (pdf, page) -> List.of()).pagesToCheck().isEmpty());
    }

    /** Every page is decoded, an ID page or not; only the page whose code holds an on kind's value is held. */
    @Test
    void everyPageIsDecodedAndOnlyABarcodeWithAnOnKindsValueHoldsItsPage() {
        List<Integer> asked = new ArrayList<>();
        FinalPatternCheck.Result result = run(check(List.of("Invoice", "Letter", "Statement"), (pdf, page) -> {
            asked.add(page);
            return switch (page) {
                case 1 -> List.of(code("QR_CODE", "https://pay.example.com/invoice/pay-now"));
                case 3 -> List.of(code("QR_CODE", "MADE-UP|taxpayer=123-45-6789"));
                default -> List.of();
            };
        }).withBarcodeCheck());
        assertEquals(List.of(1, 2, 3), asked);
        assertEquals(1, result.pagesToCheck().size());
        assertEquals(3, result.pagesToCheck().get(0).location().pageNumber());
        assertEquals(FinalPatternCheck.BARCODE_DECODES, result.pagesToCheck().get(0).placement().reason());
    }

    /** Nothing sensitive (a link, a postal code), or a value of a kind that is off (a credit score here), stays. */
    @Test
    void aBarcodeWithNothingOfAnOnKindStays() {
        for (String text : List.of("https://example.com/track/ABCDEF", "MADE UP POST", "SCORE 720", "")) {
            assertTrue(run("Letter", (pdf, page) -> List.of(code("QR_CODE", text))).pagesToCheck().isEmpty(), text);
        }
    }

    /** A routing marker that is exactly one of the entity's routing rules is never held; another one is weighed. */
    @Test
    void theEntitysOwnRoutingMarkerIsNeverHeld() {
        Barcodes marker = (pdf, page) -> List.of(code("CODE_128", page == 1 ? "CASE-48213907" : "CASE-48213908"));
        FinalPatternCheck.Result result = run(check(List.of("Cover", "Cover"), marker)
                .withBarcodeCheck((t, d) -> Set.of(), t -> Set.of(" CASE-48213907 ")));
        assertEquals(List.of(2), result.pagesToCheck().stream().map(f -> f.location().pageNumber()).toList(),
                "page 1's marker is the rule's; page 2's has a licence number's shape and is no rule");
    }

    @Test
    void withoutTheBarcodeCheckNoPageIsDecoded() {
        List<Integer> asked = new ArrayList<>();
        run(check(List.of("Invoice"), (pdf, page) -> {
            asked.add(page);
            return List.of(code("QR_CODE", LICENCE));
        }));
        assertTrue(asked.isEmpty());
    }

    @Test
    void aBarcodeThatCannotBeDecodedHoldsThePageWhereTheIdPagesAreNotKnown() {
        FinalPatternCheck.Result result = run("Driver licence", (pdf, page) -> {
            throw new IOException("not drawn");
        });
        assertEquals(1, result.pagesToCheck().size());
        assertEquals(FinalPatternCheck.BARCODE_NOT_CHECKED, result.pagesToCheck().get(0).placement().reason());
        FinalPatternCheck.Result lookupFailed = run(check(List.of("Letter"), (pdf, page) -> {
            throw new IOException("not drawn");
        }).withBarcodeCheck((t, d) -> {
            throw new IllegalStateException("findings not read");
        }, t -> Set.of()));
        assertEquals(1, lookupFailed.pagesToCheck().size(), "the ID pages can't be read: every page counts as one");
    }

    /** An undecodable page is held where it has an ID finding; elsewhere it is counted, to be measured. */
    @Test
    void anUndecodablePageIsHeldOnlyWhereItHasAnIdFindingAndCountedElsewhere() {
        FinalPatternCheck.Result result = run(check(List.of("Letter", "Driver licence", "Letter"), (pdf, page) -> {
            throw new IOException("not drawn");
        }).withBarcodeCheck((t, d) -> Set.of(2), t -> Set.of()));
        assertEquals(List.of(2), result.pagesToCheck().stream().map(f -> f.location().pageNumber()).toList());
        assertEquals(FinalPatternCheck.BARCODE_NOT_CHECKED, result.pagesToCheck().get(0).placement().reason());
        assertEquals(2, result.barcodesUnreadable());
        assertTrue(result.auditDetail().contains("barcodesUnreadable=2"), result.auditDetail());
    }

    /**
     * C's look: a person who cleared a barcode page check is not asked again when the page is read again before
     * keeping (the hold's code is let stand from the dismissed page check), or every barcode page would loop.
     */
    @Test
    void aClearedBarcodePageIsNotAskedAgainBeforeKeeping() {
        FinalPatternCheck check = check(List.of("Driver licence"), (pdf, page) -> List.of(code("PDF_417", LICENCE)))
                .withBarcodeCheck();
        Finding pageCheck = run(check).pagesToCheck().get(0);
        FinalPatternCheck.Result again = check.run(tenant, document, policy(), InputStream::nullInputStream, List.of(),
                List.of(pageCheck), List.of(), Set.of(1), List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null);
        assertTrue(again.pagesToCheck().isEmpty(), "asked again: " + again.pagesToCheck());
        assertTrue(again.leftOnCheckedPages().isEmpty());
    }

    @Test
    void aMachineReadableZoneWhoseBirthDateParsesIsHeld() {
        for (String row : List.of(PASSPORT_ROW_2, CARD_ROW_2, "L898902C3 6UTO 7408122F 1204159ZE184226B<<<<<10")) {
            FinalPatternCheck.Result result = run("P<UTOERIKSSON<<ANNA<MARIA\n" + row, (pdf, page) -> List.of());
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

    // ------------------------------------------------------------------------------------------------- helpers

    private interface Barcodes {
        List<PageImagePort.Barcode> decode(InputStream pdf, int page) throws IOException;
    }

    private static PageImagePort.Barcode code(String format, String text) {
        return new PageImagePort.Barcode(format, text);
    }

    private FinalPatternCheck.Result run(String text, Barcodes barcodes) {
        return run(check(List.of(text), barcodes).withBarcodeCheck());
    }

    private FinalPatternCheck.Result run(FinalPatternCheck check) {
        List<Finding> none = new ArrayList<>();
        return check.run(tenant, document, policy(), InputStream::nullInputStream, List.of(), none, List.of(), Set.of(),
                List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null);
    }

    private FinalPatternCheck check(List<String> texts, Barcodes barcodes) {
        List<TextExtractionPort.PageText> read = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            read.add(new TextExtractionPort.PageText(i + 1, 612, 792, texts.get(i), List.of(),
                    TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0));
        }
        TextExtractionPort reading = (content, mime) -> new TextExtractionPort.TextExtractionOutput(read,
                String.join("", texts).length(), true);
        SensitiveDataDetectionPort rules = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        PageImagePort images = new PageImagePort() {
            @Override
            public PageImage render(InputStream pdf, int page, int longSidePixels) {
                throw new AssertionError("not drawn for the vision model here");
            }

            @Override
            public List<PageImagePort.Barcode> decodingBarcodes(InputStream pdf, int page) throws IOException {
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
        return new FinalPatternCheck(reading, rules).withVision(routes, images, (image, page, asked) -> {
            throw new AssertionError("the vision model is not asked here");
        });
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }
}
