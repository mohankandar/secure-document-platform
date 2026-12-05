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
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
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
        assertMrzKeepsItsOtherFields(run);
    }

    /**
     * Design chat 12:06: only the values' characters are covered; the MRZ's nationality (characters 11-13), sex (21) and
     * expiry (22-27) stay readable: no box lies over more than a fifth of any of their character cells. A cell is the
     * character's own place on a typed page, else its 1/44 share of the line (OCR gives one place per word).
     */
    private static void assertMrzKeepsItsOtherFields(Run run) {
        assertMrzKeepsItsOtherFields(run, 44);
    }

    /**
     * As above, for a line printed with {@code printed} characters. A cell is the line's width over the characters
     * printed, never over the number OCR read (PR #79 CI, design chat 5 Dec 03:50: Linux Tesseract read the 46-character
     * line as 47, which shrank the grid and put character 21 under the date of birth's box; on the 46 printed it is 0.03
     * of the cell, on Windows and Linux alike).
     */
    private static void assertMrzKeepsItsOtherFields(Run run, int printed) {
        PageText page = run.page();
        String text = page.text();
        int lineStart = -1;
        for (int from = 0; from < text.length(); ) {
            int end = text.indexOf('\n', from);
            if (end < 0) end = text.length();
            if (text.substring(from, end).replaceAll("\\s", "").contains("F3101012")) {
                lineStart = from;
                break;
            }
            from = end + 1;
        }
        assertTrue(lineStart >= 0, run::read);
        int lineEnd = text.indexOf('\n', lineStart) < 0 ? text.length() : text.indexOf('\n', lineStart);
        List<Integer> at = new ArrayList<>();
        for (int i = lineStart; i < lineEnd; i++) if (!Character.isWhitespace(text.charAt(i))) at.add(i);
        double lineLeft = Double.MAX_VALUE, lineRight = -Double.MAX_VALUE;
        for (TextSpan span : page.spans()) {
            if (span.startOffset() >= lineEnd || span.endOffset() <= lineStart) continue;
            lineLeft = Math.min(lineLeft, span.left());
            lineRight = Math.max(lineRight, span.left() + span.width());
        }
        double pitch = (lineRight - lineLeft) / printed;
        for (int index : List.of(10, 11, 12, 20, 21, 22, 23, 24, 25, 26)) {
            int offset = at.get(index);
            TextSpan own = page.spans().stream().filter(sp -> sp.startOffset() <= offset && offset < sp.endOffset())
                    .findFirst().orElseThrow();
            double left = own.endOffset() - own.startOffset() == 1 ? own.left() : lineLeft + index * pitch;
            double width = own.endOffset() - own.startOffset() == 1 ? own.width() : pitch;
            for (RedactionTarget t : run.targets()) {
                boolean sameRow = t.top() < own.top() + own.height() && own.top() < t.top() + t.height();
                double overlap = Math.min(left + width, t.left() + t.width()) - Math.max(left, t.left());
                assertTrue(!sameRow || overlap <= width / 5,
                        "MRZ character " + (index + 1) + " is covered by a box (" + overlap / width + " of its cell)");
            }
        }
    }

    @Test
    @DisplayName("DET-10: a passport scan, passport off: both dates of birth covered; the number is not a value to cover")
    void aPassportScanWithPassportOff() throws Exception {
        Run run = run(scanned(PASSPORT), Set.of("SSN", "DATE_OF_BIRTH", "BANK_ACCOUNT_NUMBER"));
        assertEquals(List.of("DATE_OF_BIRTH:07/02/1969", "DATE_OF_BIRTH:690702"), run.sortedCovered(), run::read);
        assertTrue(run.result().safe(), () -> "LV-RED-005: " + run.result().failureCode() + " " + run.result().found());
        assertTrue(run.outputText().contains("A72556121"), "the visual zone's number stays readable with passport off");
        assertFalse(run.covered().stream().anyMatch(c -> c.startsWith("PASSPORT")), "passport off: no number box");
        assertMrzKeepsItsOtherFields(run);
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
        assertMrzKeepsItsOtherFields(run);
    }

    @Test
    @DisplayName("DET-10: an MRZ line OCR read with the wrong number of characters: its number goes to a person, not covered whole")
    void anMrzLineOfTheWrongLengthGoesToAPerson() throws Exception {
        String[] lines = PASSPORT.clone();
        lines[6] = "A725561213USA6907020F3101012<<<<<cc<cc<c<c<<02";
        Run run = run(typed(lines), ALL_ON);
        // Task 0179 (design chat M1): the printed date of birth (07/02/1969) confirms the MRZ date, which lies in one
        // word: covered on its own characters. The MRZ number is not settled by it and still goes to a person.
        assertEquals(List.of("DATE_OF_BIRTH:07/02/1969", "DATE_OF_BIRTH:690702", "PASSPORT_NUMBER:A72556121"),
                run.sortedCovered(), run::read);
        assertEquals(List.of("PASSPORT_NUMBER:A72556121/CHARACTERS_UNSURE"), run.held().stream().sorted().toList());
        assertMrzKeepsItsOtherFields(run, lines[6].length());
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

    private record Run(List<String> covered, List<String> held, VerificationResult result, String outputText,
                       String read, PageText page, List<RedactionTarget> targets) {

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
        List<String> held = new ArrayList<>();
        List<RedactionTarget> targets = new ArrayList<>();
        Map<String, String> values = new LinkedHashMap<>();
        for (DetectedEntity e : found) {
            if (!kindsOn.contains(e.entityType())) continue;
            PageText page = pages.get(e.pageNumber() - 1);
            String value = page.text().substring(e.startOffset(), e.endOffset());
            if (e.reasonCode() != null) {
                held.add(e.entityType() + ":" + value.replaceAll("\\s", "") + "/" + e.reasonCode());
                continue;
            }
            // As the detection service does: an MRZ value gets its share of the line, anything else its words' place.
            FindingLocation.BoundingBox box = FindingLocationMapper.resolveBoundingBox(page, e.startOffset(),
                    e.endOffset(), e.detectorName()).orElseThrow(() -> new AssertionError("no box for " + e.entityType()));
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
        return new Run(covered, held, result, text, pages.get(0).text(), pages.get(0), targets);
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
        int dpi = 300;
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
