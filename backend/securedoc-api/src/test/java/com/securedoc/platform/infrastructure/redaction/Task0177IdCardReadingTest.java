package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import com.securedoc.platform.infrastructure.extraction.HybridPdfTextExtractionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0177: a scanned driver licence copy as v6d's (a photo, a column of small bold field codes, the values beside
 * them), read by the product's reader. On v6d's cards Tesseract's page-layout reading left the code column out; the
 * page has a picture, so it is also read as sparse text and the codes stand before their values. Then the date of
 * birth and the licence number are covered by their own labels, and the issue date, expiry date and document
 * discriminator stay visible. Made-up values. Needs Tesseract on PATH (as the product does; CI installs it).
 */
class Task0177IdCardReadingTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final String DOB = "06/04/1974", DL = "DJ6634960", ISS = "06/06/2022", EXP = "06/04/2030",
            DD = "1909905782";

    private final TextExtractionPort reading = new HybridPdfTextExtractionAdapter(new PdfBoxTextExtractionAdapter(),
            new TesseractOcrAdapter(new TesseractOcrProperties()), new TesseractOcrProperties());

    @Test
    void theCardsFieldCodesLabelItsValues() throws Exception {
        PageText page = reading.extract(new ByteArrayInputStream(card()), "application/pdf").pages().get(0);
        PageWords words = PageWords.fromPageText(page);
        String text = page.text();
        assertTrue(text.contains("DOB"), () -> "the code column is read: " + text.replace('\n', '|'));

        Outcome dob = proposal(page, words, EntityType.DATE_OF_BIRTH, DOB);
        assertEquals(Outcome.Decision.COVER, dob.decision(), () -> "date of birth: " + dob);
        Outcome dl = proposal(page, words, EntityType.DRIVERS_LICENSE_NUMBER, DL);
        assertEquals(Outcome.Decision.COVER, dl.decision(), () -> "licence: " + dl);

        assertTrue(proposal(page, words, EntityType.DATE_OF_BIRTH, ISS).dropped(), "the issue date stays visible");
        assertTrue(proposal(page, words, EntityType.DATE_OF_BIRTH, EXP).dropped(), "the expiry date stays visible");
        assertTrue(proposal(page, words, EntityType.DRIVERS_LICENSE_NUMBER, DD).dropped(),
                "the document discriminator stays visible");

        // The rule readers find both on their own.
        List<DetectedEntity> found = new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(1, text, page.spans()))).entities();
        assertTrue(found.stream().anyMatch(e -> e.entityType().equals("DATE_OF_BIRTH")
                && text.substring(e.startOffset(), e.endOffset()).equals(DOB)), () -> "rules: " + found);
        assertTrue(found.stream().anyMatch(e -> e.entityType().equals("DRIVERS_LICENSE_NUMBER")
                && text.substring(e.startOffset(), e.endOffset()).equals(DL)), () -> "rules: " + found);
    }

    private static Outcome proposal(PageText page, PageWords words, EntityType kind, String value) {
        int start = page.text().indexOf(value);
        assertTrue(start >= 0, () -> value + " is read: " + page.text().replace('\n', '|'));
        return OwnLabelRule.evaluateProposal(kind, words, ValuePlace.ofText(start, start + value.length()), TODAY);
    }

    /** The page as v6d's generator draws a licence copy (150 dpi, 1275 x 1650), placed as a scanned picture. */
    private static byte[] card() throws Exception {
        BufferedImage image = new BufferedImage(1275, 1650, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(grey(248));
        g.fillRect(0, 0, 1275, 1650);
        g.setColor(grey(20));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 26));
        g.drawString("Copy of government ID - Example Holdings LLC", 90, 60 + 26);
        int x0 = 160, y0 = 170;
        g.setColor(grey(232));
        g.fillRoundRect(x0, y0, 860, 540, 28, 28);
        g.setColor(grey(70));
        g.fillRect(x0, y0, 860, 80);
        g.setColor(grey(245));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 38));
        g.drawString("ID DRIVER LICENSE", x0 + 30, y0 + 20 + 38);
        g.setColor(grey(160));
        g.fillRect(x0 + 30, y0 + 120, 220, 300);
        String[][] rows = {{"4d DLN", DL}, {"3 DOB", DOB}, {"1", "BARROW"}, {"2", "GWEN C"},
                {"8", "2475 PRAIRIE VIEW LN"}, {"", "BOISE, ID 83794"}, {"4a ISS", ISS}, {"4b EXP", EXP},
                {"15 SEX", "F"}, {"16 HGT", "5'-07\""}, {"5 DD", DD}};
        Font code = new Font(Font.SANS_SERIF, Font.BOLD, 18);
        Font value = new Font(Font.SANS_SERIF, Font.PLAIN, 27);
        int y = y0 + 105;
        for (String[] row : rows) {
            g.setColor(grey(60));
            g.setFont(code);
            g.drawString(row[0], x0 + 290, y + 6 + 18);
            g.setColor(grey(20));
            g.setFont(value);
            g.drawString(row[1], x0 + 400, y + 27);
            y += 38;
        }
        g.dispose();
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(LosslessFactory.createFromImage(doc, image), 0, 0, PDRectangle.LETTER.getWidth(),
                        PDRectangle.LETTER.getHeight());
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static Color grey(int v) {
        return new Color(v, v, v);
    }
}
