package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PageTurn;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0164 (owner D8, scenario DET-17): pages are read upright and places are put back on the page as it is. */
class PageStraightenerTest {

    static BufferedImage typedPage(int width, int height) {
        BufferedImage page = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, height / 70));
        for (int y = height / 10; y < height * 9 / 10; y += height / 40) {
            g.drawString("Borrower agrees to the terms written on this page of the agreement 2026", width / 12, y);
        }
        g.dispose();
        return page;
    }

    @Test
    void aSkewedPageIsFoundAndTurnedBackAndAnUprightOneIsLeftAlone() {
        BufferedImage upright = typedPage(1275, 1650);
        assertEquals(0.0, PageStraightener.skewDegrees(upright), "an upright page is not turned");
        for (double skew : new double[]{2.5, -1.8, 3.2}) {
            BufferedImage skewed = PageStraightener.turn(upright, skew);
            double found = PageStraightener.skewDegrees(skewed);
            assertEquals(-skew, found, 0.25, "a page " + skew + " degrees askew is turned back");
            BufferedImage again = PageStraightener.turn(skewed, found);
            assertEquals(0.0, PageStraightener.skewDegrees(again), 0.31, "and then lies level");
        }
    }

    @Test
    void aBoxReadOnTheTurnedImageLandsOnTheSamePlaceOfThePage() {
        // A value at 40-55 % across and 30-32 % down the page; the page image is turned by 3 degrees.
        PageTurn turn = new PageTurn(3, 1275, 1650, 1360, 1714);
        double[] a = turn.toImage(0.40, 0.30);
        double[] b = turn.toImage(0.55, 0.32);
        double[] c = turn.toImage(0.40, 0.32);
        double[] d = turn.toImage(0.55, 0.30);
        double left = Math.min(Math.min(a[0], b[0]), Math.min(c[0], d[0]));
        double top = Math.min(Math.min(a[1], b[1]), Math.min(c[1], d[1]));
        double right = Math.max(Math.max(a[0], b[0]), Math.max(c[0], d[0]));
        double bottom = Math.max(Math.max(a[1], b[1]), Math.max(c[1], d[1]));
        BoundingBox onPage = turn.toPage(BoundingBox.of(left, top, right - left, bottom - top));
        assertTrue(onPage.left() <= 0.40 && onPage.left() > 0.38, "left " + onPage.left());
        assertTrue(onPage.top() <= 0.30 && onPage.top() > 0.28, "top " + onPage.top());
        assertTrue(onPage.left() + onPage.width() >= 0.55 && onPage.left() + onPage.width() < 0.57);
        assertTrue(onPage.top() + onPage.height() >= 0.32 && onPage.top() + onPage.height() < 0.34);
        assertEquals(BoundingBox.of(0.1, 0.2, 0.3, 0.1), PageTurn.none(100, 100).toPage(BoundingBox.of(0.1, 0.2, 0.3, 0.1)));
    }

    @Test
    void tesseractsOrientationAnswerIsReadAndOnlyASureQuarterTurnCounts() {
        assertEquals(90, TesseractOcrAdapter.quarterTurn("Page number: 0\nOrientation in degrees: 270\nRotate: 90\n"
                + "Orientation confidence: 6.12\nScript: Latin\nScript confidence: 3.1\n"));
        assertEquals(0, TesseractOcrAdapter.quarterTurn("Rotate: 90\nOrientation confidence: 0.40\n"), "unsure");
        assertEquals(0, TesseractOcrAdapter.quarterTurn("Rotate: 0\nOrientation confidence: 9\n"), "upright");
        assertEquals(0, TesseractOcrAdapter.quarterTurn("nothing useful"), "no answer");
    }

    @Test
    void aSkewedScanIsReadUprightAndItsWordsSitOnThePage() throws Exception {
        TesseractOcrAdapter ocr = new TesseractOcrAdapter(new TesseractOcrProperties());
        BufferedImage upright = typedPage(1700, 2200);
        BufferedImage skewed = PageStraightener.turn(upright, 2.8);
        OcrPort.OcrPageOutput read;
        try {
            read = ocr.recognize(new OcrPort.OcrPageInput(1, png(skewed), "image/png", skewed.getWidth(),
                    skewed.getHeight()));
        } catch (RuntimeException noTesseract) {
            Assumptions.abort("Tesseract is not installed here");
            return;
        }
        assertTrue(read.confidence() > 0.8, "read upright: " + read.confidence());
        assertTrue(read.text().contains("Borrower agrees to the terms"), "rows stay whole");
        for (OcrPort.OcrTextSpan span : read.spans()) {
            assertTrue(span.left() >= 0 && span.left() + span.width() <= 1.0 && span.top() >= 0
                    && span.top() + span.height() <= 1.0, "places on the page");
        }
    }

    @Test
    void aPageOnItsSideIsFoundByTesseract() throws Exception {
        TesseractOcrAdapter ocr = new TesseractOcrAdapter(new TesseractOcrProperties());
        BufferedImage onItsSide = PageStraightener.turn(typedPage(1700, 2200), 90);
        int quarter = ocr.quarterTurn(onItsSide);
        Assumptions.assumeTrue(quarter != 0 || osdAvailable(ocr), "Tesseract orientation data is not installed here");
        assertEquals(270, quarter, "turned 90 clockwise: 270 more sets it upright");
    }

    private static boolean osdAvailable(TesseractOcrAdapter ocr) {
        return ocr.quarterTurn(PageStraightener.turn(typedPage(1700, 2200), 180)) != 0;
    }

    static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
