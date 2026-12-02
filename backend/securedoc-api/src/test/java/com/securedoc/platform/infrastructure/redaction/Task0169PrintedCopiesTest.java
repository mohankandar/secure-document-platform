package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.detection.service.FindingLocationMapper;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOptions;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.VerificationResult;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import com.securedoc.platform.infrastructure.extraction.HybridPdfTextExtractionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0169 (DET-09, DET-10, DET-27): the v7x paystub and passports stopped with REDACTION_VALUE_IN_OUTPUT_TEXT because
 * a second printed copy of a covered value was never found, so never boxed; a redacted page's text layer is OCR of the
 * already-blacked-out picture, so it held only what was still visible. Here each page goes the product's way: text
 * reading (native text, or OCR for a scan), the rule reader, a box per value to cover from its text places, burn-in with
 * the OCR text layer, and LV-RED-005 (the covered values against every page's text and the whole file). Synthetic values.
 * Needs Tesseract on PATH (as the product does; CI installs it).
 */
class Task0169PrintedCopiesTest {

    private static final Set<String> ALL_ON = Set.of("SSN", "DATE_OF_BIRTH", "PASSPORT_NUMBER", "BANK_ACCOUNT_NUMBER");

    private final TextExtractionPort reading = new HybridPdfTextExtractionAdapter(new PdfBoxTextExtractionAdapter(),
            new TesseractOcrAdapter(new TesseractOcrProperties()), new TesseractOcrProperties());
    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
    private final PdfBoxBurnFlatRedactionAdapter engine =
            new PdfBoxBurnFlatRedactionAdapter(new TesseractOcrAdapter(new TesseractOcrProperties()));
    private final PdfBoxRedactionVerificationAdapter verification = new PdfBoxRedactionVerificationAdapter();

    // ------------------------------------------------------------------------------------------------------ DET-09

    @Test
    @DisplayName("DET-09: each of the paystub's three labelled last fours is boxed, so the redacted copy holds none")
    void thePaystubsThreeLastFoursAreAllCovered() throws Exception {
        Run run = run(typed("EARNINGS STATEMENT", "Coastal Ridge Hospitality LLC",
                "Employee R. Sample SSN XXX-XX-2022 Pay Date 11/06/2026", "SSN (last four only): 2022",
                "Verified by phone: 2022 (last four of SSN)"), ALL_ON);
        // Only the four digits are the value: "XXX-XX-" is a mask and stays readable.
        assertEquals(List.of("SSN:2022", "SSN:2022", "SSN:2022"), run.covered());
        assertTrue(run.result().safe(), () -> "LV-RED-005: " + run.result().failureCode() + " " + run.result().found());
        assertFalse(run.outputText().contains("2022"), "no last four in the redacted copy's text");
        assertTrue(run.outputText().contains("11/06/2026"), "the pay date is not covered");
    }

    // ------------------------------------------------------------------------------------------------------ DET-10

    private static final String[] PASSPORT = {"PASSPORT", "United States of America",
            "Surname: SAMPLE Given names: DANA", "Passport No. A72556121", "Date of birth 07/02/1969",
            "P<USASAMPLE<<DANA<<<<<<<<<<<<<<<<<<<<<<<<<<<",
            "A725561213USA6907020F3101012<<<<<<<<<<<<<<02"};

    @Test
    @DisplayName("DET-10: a passport scan, passport on: the number and date of birth are covered in the visual zone and the MRZ")
    void aPassportScanWithPassportOn() throws Exception {
        Run run = run(scanned(PASSPORT), ALL_ON);
        assertEquals(List.of("DATE_OF_BIRTH:07/02/1969", "DATE_OF_BIRTH:690702", "PASSPORT_NUMBER:A72556121",
                "PASSPORT_NUMBER:A72556121"), run.sortedCovered(), run::read);
        assertTrue(run.result().safe(), () -> "LV-RED-005: " + run.result().failureCode() + " " + run.result().found());
        assertFalse(run.outputText().contains("A72556121"), "no passport number in the text layer");
        assertFalse(run.outputText().contains("690702"), "no MRZ date of birth in the text layer");
    }

    @Test
    @DisplayName("DET-10: a passport scan, passport off: both dates of birth covered; the number is not a value to cover")
    void aPassportScanWithPassportOff() throws Exception {
        Run run = run(scanned(PASSPORT), Set.of("SSN", "DATE_OF_BIRTH", "BANK_ACCOUNT_NUMBER"));
        assertEquals(List.of("DATE_OF_BIRTH:07/02/1969", "DATE_OF_BIRTH:690702"), run.sortedCovered(), run::read);
        assertTrue(run.result().safe(), () -> "LV-RED-005: " + run.result().failureCode() + " " + run.result().found());
        assertTrue(run.outputText().contains("A72556121"), "the visual zone's number stays readable with passport off");
    }

    @Test
    @DisplayName("DET-10: the MRZ as OCR read v7x-06 (filler damaged) on a typed page: both copies of both values covered")
    void theMrzAsOcrReadIt() throws Exception {
        String[] lines = PASSPORT.clone();
        lines[5] = "P<USASAMPLE<<DANA< <<< cK SK KEK";
        lines[6] = "A725561213USA6907020F3101012<<<<<<ese<<<<<02";
        Run run = run(typed(lines), ALL_ON);
        assertEquals(List.of("DATE_OF_BIRTH:07/02/1969", "DATE_OF_BIRTH:690702", "PASSPORT_NUMBER:A72556121",
                "PASSPORT_NUMBER:A72556121"), run.sortedCovered(), run::read);
        assertTrue(run.result().safe(), () -> "LV-RED-005: " + run.result().failureCode() + " " + run.result().found());
    }

    // ------------------------------------------------------------------------------------------------------ DET-27

    @Test
    @DisplayName("DET-27: a value inside a longer number (\"Acct 000123456789\") is covered whole and is not in the text")
    void anAccountNumberIsCoveredWhole() throws Exception {
        Run run = run(typed("Bank statement for checking", "Acct 000123456789",
                "Deposits and withdrawals this month"), ALL_ON);
        assertEquals(List.of("BANK_ACCOUNT_NUMBER:000123456789"), run.covered());
        assertTrue(run.result().safe(), () -> "LV-RED-005: " + run.result().failureCode() + " " + run.result().found());
        assertFalse(run.outputText().replaceAll("\\s", "").contains("123456789"), "no part of the number is left");
        assertTrue(run.outputText().contains("Deposits"), "the page stays searchable");
    }

    // ------------------------------------------------------------------------------------------------- the pipeline

    private record Run(List<String> covered, VerificationResult result, String outputText, String read) {
        List<String> sortedCovered() {
            return covered.stream().sorted().toList();
        }
    }

    /** Read, detect, box what the rules cover (kinds on), burn with the OCR text layer, then LV-RED-005. */
    private Run run(byte[] pdf, Set<String> kindsOn) throws Exception {
        List<PageText> pages = reading.extract(new ByteArrayInputStream(pdf), "application/pdf").pages();
        List<PageInput> inputs = pages.stream().map(p -> new PageInput(p.pageNumber(), p.text(), p.spans())).toList();
        List<DetectedEntity> found = rules.detect(inputs).entities();
        List<String> covered = new ArrayList<>();
        List<RedactionTarget> targets = new ArrayList<>();
        Map<String, String> values = new LinkedHashMap<>();
        for (DetectedEntity e : found) {
            if (!kindsOn.contains(e.entityType()) || e.reasonCode() != null) continue;
            PageText page = pages.get(e.pageNumber() - 1);
            String value = page.text().substring(e.startOffset(), e.endOffset());
            FindingLocation.BoundingBox box = FindingLocationMapper.resolveBoundingBox(page, e.startOffset(),
                    e.endOffset()).orElseThrow(() -> new AssertionError("no box for " + e.entityType()));
            targets.add(RedactionTarget.of(e.pageNumber(), box.left(), box.top(), box.width(), box.height()));
            values.put(value, e.entityType() + "@p" + e.pageNumber());
            covered.add(e.entityType() + ":" + value.replaceAll("\\s", "")); // OCR may put spaces into a value
        }
        RedactionOutput output = engine.redact(new ByteArrayInputStream(pdf), targets, RedactionOptions.SEARCHABLE);
        byte[] redacted;
        try (var content = output.redactedPdfContent(); InputStream in = content.openStream()) {
            redacted = in.readAllBytes();
        }
        VerificationResult result = verification.verify(new ByteArrayInputStream(redacted), pages.size(), targets, true,
                RedactedValues.labelled(values));
        String text;
        try (PDDocument doc = Loader.loadPDF(redacted)) {
            text = new PDFTextStripper().getText(doc);
        }
        return new Run(covered, result, text, pages.get(0).text());
    }

    // ---------------------------------------------------------------------------------------------------- the pages

    private static final float W = 612, H = 792;

    private static byte[] typed(String... lines) throws Exception {
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDType1Font mono = new PDType1Font(Standard14Fonts.FontName.COURIER);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(W, H));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = 720;
                for (String line : lines) {
                    cs.beginText();
                    cs.setFont(line.contains("<") ? mono : font, 12);
                    cs.newLineAtOffset(72, y);
                    cs.showText(line);
                    cs.endText();
                    y -= 26;
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** A page that is only a picture (200 DPI), as a scanner gives it: the product reads it with OCR. */
    private static byte[] scanned(String... lines) throws Exception {
        int dpi = 200;
        BufferedImage image = new BufferedImage((int) (W / 72 * dpi), (int) (H / 72 * dpi), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        g.setColor(Color.BLACK);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int size = 12 * dpi / 72;
        int y = (int) ((H - 720) / 72 * dpi);
        for (String line : lines) {
            g.setFont(new Font(line.contains("<") ? Font.MONOSPACED : Font.SANS_SERIF, Font.PLAIN, size));
            g.drawString(line, 72 * dpi / 72, y);
            y += 26 * dpi / 72;
        }
        g.dispose();
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(W, H));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(LosslessFactory.createFromImage(doc, image), 0, 0, W, H);
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
