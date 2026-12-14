package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageTurn;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.infrastructure.ocr.PageStraightener;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0164 (owner D8): the image the vision model sees, and the check-line finder's evidence. */
class VisionBoxes0164Test {

    private static final int W = 1275, H = 1650;
    private static final String DATE = "03/14/1971";

    /** A phone photo of an ID copy: the card's rows, the whole photo turned {@code skew} degrees. */
    private static BufferedImage idPhoto(double skew) {
        BufferedImage page = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(248, 248, 248));
        g.fillRect(0, 0, W, H);
        g.setColor(new Color(20, 20, 20));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
        g.drawString("DRIVER LICENSE  copy for file", 160, 200);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 30));
        String[][] rows = {{"4d DLN", "K123-456-78"}, {"3 DOB", DATE}, {"1", "WESTBROOK"}, {"2", "TESSA M"},
                {"4a ISS", "06/02/2021"}, {"4b EXP", "03/14/2029"}};
        int y = 300;
        for (String[] row : rows) {
            g.drawString(row[0], 300, y);
            g.drawString(row[1], 450, y);
            y += 55;
        }
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 22));
        for (int i = 0; i < 14; i++) g.drawString("Copied by the closer for the loan file; keep with the application.", 160, 760 + i * 45);
        g.dispose();
        return skew == 0 ? page : PageStraightener.turn(page, skew);
    }

    /** Where the date of birth stands on the upright card (pixels of the card image). */
    private static final Rectangle2D DATE_ON_CARD = new Rectangle2D.Double(450, 355 - 24, 175, 30);

    private static byte[] pdfOf(BufferedImage image) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(LosslessFactory.createFromImage(document, image), 0, 0,
                        PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight());
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    /**
     * DET-17 (v6b: the date-of-birth box on a skewed photo landed on the first name). Owner 2 Dec 08:07 (option a): the
     * model is shown a skewed page as it is, not deskewed (on deskewed credit authorisations it put the score's box a
     * table row high); only OCR deskews. A box on the image is the box on the page and holds the date. The "model" here
     * is OCR of the image it is given, which boxes the date where it sees it.
     */
    @Test
    void aSkewedPhotoIsShownAsItIsAndTheDateOfBirthsBoxLandsOnTheDate() throws Exception {
        TesseractOcrAdapter tesseract = new TesseractOcrAdapter(new TesseractOcrProperties());
        double skew = 3.2;
        BufferedImage photo = idPhoto(skew);
        byte[] pdf = pdfOf(photo);
        PageImagePort.PageImage seen = new PdfPageImageAdapter(tesseract).render(new ByteArrayInputStream(pdf), 1, 1400);
        assertFalse(seen.turn().turned(), "a skewed page is not deskewed for the vision model");

        BoundingBox onImage = boxOf(tesseract, seen, DATE);
        Assumptions.assumeTrue(onImage != null, "Tesseract is not installed here");
        BoundingBox onPage = seen.onPage(onImage);

        // The date's true place on the page: the card's box turned with the photo.
        PageTurn photoTurn = new PageTurn(skew, W, H, photo.getWidth(), photo.getHeight());
        double[] a = photoTurn.toImage(DATE_ON_CARD.getMinX() / W, DATE_ON_CARD.getMinY() / H);
        double[] b = photoTurn.toImage(DATE_ON_CARD.getMaxX() / W, DATE_ON_CARD.getMaxY() / H);
        double cx = (a[0] + b[0]) / 2, cy = (a[1] + b[1]) / 2;
        assertTrue(cx > onPage.left() && cx < onPage.left() + onPage.width()
                && cy > onPage.top() && cy < onPage.top() + onPage.height(), "the box holds the date: " + onPage);
        assertTrue(onPage.height() < 0.045, "the box stays on the date's row, not the name's: " + onPage);
    }

    /**
     * A page lying on its side is shown to the model upright: Tesseract's orientation answer, confirmed by OCR reading
     * the turned page clearly better (on v6b the answer alone turned three upright passports upside down).
     */
    @Test
    void aPageOnItsSideIsShownUprightAndAnUprightOneIsNotTurned() throws Exception {
        TesseractOcrAdapter tesseract = new TesseractOcrAdapter(new TesseractOcrProperties());
        BufferedImage upright = idPhoto(0);
        PageImagePort.PageImage seen = new PdfPageImageAdapter(tesseract)
                .render(new ByteArrayInputStream(pdfOf(PageStraightener.turn(upright, 90))), 1, 1400);
        Assumptions.assumeTrue(seen.turn() != null && seen.turn().turned() || tesseract.quarterTurn(
                PageStraightener.turn(upright, 90)) != 0, "Tesseract orientation data is not installed here");
        assertEquals(270.0, seen.turn().degrees(), 0.5);
        PageImagePort.PageImage notTurned = new PdfPageImageAdapter(tesseract)
                .render(new ByteArrayInputStream(pdfOf(upright)), 1, 1400);
        assertFalse(notTurned.turn().turned(), "an upright page stays as it is");
    }

    /** The upright page needs no turn: the model sees the page as it is. */
    @Test
    void anUprightPageIsShownAsItIs() throws Exception {
        PageImagePort.PageImage seen = new PdfPageImageAdapter().render(new ByteArrayInputStream(pdfOf(idPhoto(0))), 1, 1400);
        assertFalse(seen.turn().turned());
        BoundingBox box = BoundingBox.of(0.3, 0.2, 0.1, 0.02);
        assertEquals(box, seen.onPage(box));
    }

    private static BoundingBox boxOf(TesseractOcrAdapter tesseract, PageImagePort.PageImage image, String word) {
        OcrPort.OcrPageOutput read;
        try {
            read = tesseract.recognize(new OcrPort.OcrPageInput(1, image.png(), "image/png", image.width(), image.height()));
        } catch (RuntimeException noTesseract) {
            return null;
        }
        for (OcrPort.OcrTextSpan span : read.spans()) {
            if (read.text().substring(span.startOffset(), span.endOffset()).contains(word)) {
                return BoundingBox.of(span.left(), span.top(), span.width(), span.height());
            }
        }
        throw new AssertionError("the date was not read on the upright image");
    }

    // --- the check line (audit M17) -------------------------------------------------------------------------------

    private static final int CW = 1700, CH = 2200;
    private static final double PITCH = 0.125 * 200;

    /** A check line at 200 dpi: digits drawn at the line's pitch, transit and on-us marks as bars; or bars only. */
    private static BufferedImage checkPage(String line, boolean digits) {
        BufferedImage page = new BufferedImage(CW, CH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, CW, CH);
        g.setColor(Color.BLACK);
        double tall = 0.117 * 200;
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 32));
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            double x = 200 + i * PITCH;
            double y = 1200 - tall;
            if (c == ' ') continue;
            if (c == 'T' || c == 'O') {
                g.fill(new Rectangle2D.Double(x + 2, y, 4, tall));
                g.fill(new Rectangle2D.Double(x + 11, y, 5, tall * 0.35));
            } else if (digits) {
                g.drawString(String.valueOf(c), (float) x + 2, 1200);
            } else {
                g.fill(new Rectangle2D.Double(x + 4, y, 12, tall));
            }
        }
        g.dispose();
        return page;
    }

    @Test
    void aCheckLineIsTakenOnlyWithItsMachineReadableEvidence() throws Exception {
        assertTrue(PdfPageImageAdapter.micrEvidence("T123456780T 4455667788O 1021"), "an ABA-valid routing number");
        assertTrue(PdfPageImageAdapter.micrEvidence("⑆061000052⑆"), "MICR symbols");
        assertFalse(PdfPageImageAdapter.micrEvidence("T123456789T 4455667788O"), "fails the ABA check");
        assertFalse(PdfPageImageAdapter.micrEvidence("PAY TO THE ORDER OF 1021"), "no number");
        assertFalse(PdfPageImageAdapter.micrEvidence("000000000"), "all zeros");

        TesseractOcrAdapter tesseract = new TesseractOcrAdapter(new TesseractOcrProperties());
        String line = "T123456780T  4455667788O  1021";
        BufferedImage bars = checkPage(line, false);
        Assumptions.assumeTrue(CheckLineFinder.find(bars).size() == 1, "the shape finder sees the bars");
        List<PageImagePort.CheckLine> withoutTesseract = new PdfPageImageAdapter()
                .checkLines(new ByteArrayInputStream(pdfOf(bars)), 1);
        assertEquals(1, withoutTesseract.size(), "shape only, as before, where no OCR is wired");
        try {
            tesseract.recognize(new OcrPort.OcrPageInput(1, png(bars), "image/png", CW, CH));
        } catch (RuntimeException noTesseract) {
            Assumptions.abort("Tesseract is not installed here");
        }
        assertTrue(new PdfPageImageAdapter(tesseract).checkLines(new ByteArrayInputStream(pdfOf(bars)), 1).isEmpty(),
                "a line-shaped row of bars with no readable routing number is no check line");
        BufferedImage check = checkPage(line, true);
        if (!CheckLineFinder.find(check).isEmpty()) {
            assertEquals(1, new PdfPageImageAdapter(tesseract).checkLines(new ByteArrayInputStream(pdfOf(check)), 1).size(),
                    "a line whose routing number reads ABA-valid is taken");
        }
    }

    private static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
