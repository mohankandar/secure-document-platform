package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Slanted text is told from level text by where its ink runs, not by its box alone: a big level heading and a text
 * stamp turned a little have tall boxes too. Drawn pages, made-up words.
 */
class SlantedTextTest {

    private static final int W = 1200;
    private static final int H = 1600;

    /** A page of level body lines, plus one extra word drawn at the given angle and size; its box is the reading's. */
    private static List<VisualRegion> read(double degrees, int fontSize) {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, W, H);
        g.setColor(Color.BLACK);
        Font body = new Font(Font.SANS_SERIF, Font.PLAIN, 22);
        g.setFont(body);
        StringBuilder text = new StringBuilder();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        for (int row = 0; row < 12; row++) {
            int y = 120 + row * 40;
            for (int col = 0; col < 4; col++) {
                String word = "Account" + row + col;
                int x = 80 + col * 260;
                g.drawString(word, x, y);
                Rectangle2D b = new TextLayout(word, body, g.getFontRenderContext()).getBounds();
                int start = text.length();
                text.append(word).append(' ');
                spans.add(span(start, start + word.length(), x, y + b.getY(), b.getWidth(), b.getHeight()));
            }
        }
        Font big = new Font(Font.SANS_SERIF, Font.BOLD, fontSize);
        String word = "4402 9177 3015";
        TextLayout layout = new TextLayout(word, big, g.getFontRenderContext());
        Rectangle2D b = layout.getBounds();
        double cx = 600, cy = 1100;
        g.translate(cx, cy);
        g.rotate(-Math.toRadians(degrees));
        layout.draw(g, (float) (-b.getWidth() / 2), (float) (b.getHeight() / 2));
        g.dispose();
        // The reading boxes the word level: the box around the turned ink.
        double r = Math.toRadians(degrees);
        double bw = Math.abs(b.getWidth() * Math.cos(r)) + Math.abs(b.getHeight() * Math.sin(r));
        double bh = Math.abs(b.getWidth() * Math.sin(r)) + Math.abs(b.getHeight() * Math.cos(r));
        int start = text.length();
        text.append(word);
        spans.add(span(start, start + word.length(), cx - bw / 2, cy - bh / 2, bw, bh));
        return SlantedText.regions(image, new OcrPort.OcrPageOutput(text.toString(), spans, 0.9));
    }

    private static OcrPort.OcrTextSpan span(int start, int end, double x, double y, double w, double h) {
        return new OcrPort.OcrTextSpan(start, end, x / W, y / H, w / W, h / H, 0.9);
    }

    @Test
    void aNumberWrittenAcrossThePageAtThirtyDegreesIsSlanted() {
        List<VisualRegion> regions = read(30, 40);
        assertEquals(1, regions.size());
        assertEquals(VisualRegionType.SLANTED_TEXT, regions.get(0).type());
    }

    @Test
    void aNumberAtTheFifteenDegreeBarIsSlanted() {
        assertEquals(1, read(16, 40).size());
    }

    @Test
    void aBigLevelHeadingIsNotSlanted() {
        assertTrue(read(0, 64).isEmpty());
    }

    @Test
    void aStampTurnedUnderTheBarIsNotSlanted() {
        assertTrue(read(8, 40).isEmpty());
    }

    @Test
    void levelBodyTextAloneIsNotSlanted() {
        assertTrue(read(0, 22).isEmpty());
    }
}
