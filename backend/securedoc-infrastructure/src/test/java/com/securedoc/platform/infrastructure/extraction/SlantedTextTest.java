package com.securedoc.platform.infrastructure.extraction;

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Slanted text is a line of letters in a row at a slant that a straight reading did not read: one turned group of a
 * few letters, level text, a big level heading, upright text and a slanted line the reading reads anyway are not.
 * Drawn pages at 150 pixels per inch (or 300, scaled), made-up numbers; the straight reading is stood in for.
 */
class SlantedTextTest {

    private static final SlantedText.StraightReading READS_NOTHING = area -> 0;
    private static final SlantedText.StraightReading READS_ALL = area -> 1000;

    /** A page of level body lines, plus {@code line} drawn at {@code degrees} in a {@code size} font; {@code scale} 2 is 300 dpi. */
    private static BufferedImage page(String line, double degrees, int size, int scale) {
        return page(line, degrees, size, scale, 0);
    }

    /** As above, the whole page turned {@code skew} degrees, as a page scanned askew. */
    private static BufferedImage page(String line, double degrees, int size, int scale, double skew) {
        int w = 1275 * scale, h = 1650 * scale;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.BLACK);
        g.scale(scale, scale);
        g.rotate(-Math.toRadians(skew), 640, 825);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
        for (int row = 0; row < 14; row++) {
            g.drawString("Payment schedule for the account holder, row " + row + " of the agreement", 90, 120 + row * 34);
        }
        if (line != null) {
            Font font = new Font(Font.SANS_SERIF, Font.BOLD, size);
            TextLayout layout = new TextLayout(line, font, g.getFontRenderContext());
            Rectangle2D b = layout.getBounds();
            g.translate(640, 1150);
            g.rotate(-Math.toRadians(degrees));
            layout.draw(g, (float) (-b.getWidth() / 2), (float) (b.getHeight() / 2));
        }
        g.dispose();
        return image;
    }

    private static List<VisualRegion> slanted(String line, double degrees, SlantedText.StraightReading reading) {
        return SlantedText.regions(page(line, degrees, 34, 1), 150, reading);
    }

    @Test
    void aLineOfDigitsAtThirtyDegreesTheReadingMissedIsSlanted() {
        List<VisualRegion> regions = slanted("4402 9177 3015 8821", 30, READS_NOTHING);
        assertEquals(1, regions.size());
        assertEquals(VisualRegionType.SLANTED_TEXT, regions.get(0).type());
        // the region is where the line was drawn: across the page's middle, in its lower half
        VisualRegion r = regions.get(0);
        assertTrue(r.left() < 0.5 && r.left() + r.width() > 0.5 && r.top() > 0.5, r.toString());
    }

    @Test
    void aLineAtTwelveDegreesTheReadingMissedIsSlanted() {
        assertEquals(1, slanted("4402 9177 3015 8821", 12, READS_NOTHING).size());
    }

    @Test
    void aLineTurnedUnderTenDegreesIsNotSlanted() {
        assertTrue(slanted("4402 9177 3015 8821", 6, READS_NOTHING).isEmpty());
    }

    @Test
    void aSlantedLineTheStraightReadingReadsIsNotSlantedText() {
        assertTrue(slanted("4402 9177 3015 8821", 30, READS_ALL).isEmpty());
    }

    @Test
    void aStraightReadingThatFailsCountsAsUnread() {
        SlantedText.StraightReading fails = area -> {
            throw new IllegalStateException("no reading");
        };
        assertEquals(1, slanted("4402 9177 3015 8821", 30, fails).size());
    }

    @Test
    void aFewSlantedLettersAreNoLine() {
        assertTrue(slanted("4402", 30, READS_NOTHING).isEmpty());
    }

    @Test
    void levelBodyTextAloneIsNotSlanted() {
        assertTrue(slanted(null, 0, READS_NOTHING).isEmpty());
    }

    @Test
    void aBigLevelHeadingIsNotSlanted() {
        assertTrue(SlantedText.regions(page("STATEMENT OF ACCOUNT", 0, 64, 1), 150, READS_NOTHING).isEmpty());
    }

    @Test
    void uprightTextIsLeftToThePageTurn() {
        assertTrue(slanted("4402 9177 3015 8821", 90, READS_NOTHING).isEmpty());
    }

    @Test
    void aPageRenderedAtThreeHundredDpiIsLookedAtTheSameWay() {
        assertEquals(1, SlantedText.regions(page("4402 9177 3015 8821", 30, 34, 2), 300, READS_NOTHING).size());
        assertTrue(SlantedText.regions(page(null, 0, 34, 2), 300, READS_NOTHING).isEmpty());
    }

    @Test
    void aLineAtTheSameAngleAsItsAskewPageIsNotSlanted() {
        // a page scanned 4 degrees askew, its lines and a number among them all at 4 degrees, plus 8 more for the number:
        // 12 from the image's level, 8 from the page's own lines
        assertTrue(SlantedText.regions(page("4402 9177 3015 8821", 8, 34, 1, 4), 150, READS_NOTHING).isEmpty());
        assertEquals(1, SlantedText.regions(page("4402 9177 3015 8821", 30, 34, 1, 4), 150, READS_NOTHING).size());
    }

    @Test
    void aLevelWordWhoseTallLettersComeLastIsNotSlanted() {
        // three short letters, then three tall ones, all standing on one base line: the centres rise about 18 degrees
        List<SlantedText.Letter> word = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            boolean tall = i >= 3;
            word.add(new SlantedText.Letter(i * 8, tall ? 88 : 98, tall ? 20 : 6, 100, tall ? 78 : 95));
        }
        assertNull(SlantedText.chain(word, List.of(0, 1, 2, 3, 4, 5), 18, 0));
    }

    @Test
    void aLevelWordEndingInDescendersIsNotSlanted() {
        // three letters, then three that reach below the base line, all with their tops on one line: the centres fall
        // about 12 degrees and the feet about 17, the tops not at all
        List<SlantedText.Letter> word = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            boolean descends = i >= 3;
            word.add(new SlantedText.Letter(i * 10, descends ? 103 : 95, descends ? 22 : 10, descends ? 112 : 100, 90));
        }
        assertNull(SlantedText.chain(word, List.of(0, 1, 2, 3, 4, 5), 168, 0));
    }

    @Test
    void aLineWhoseFeetLeanWithItsCentresIsSlanted() {
        // six letters of one height on a line rising about 18 degrees
        List<SlantedText.Letter> line = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            line.add(new SlantedText.Letter(i * 8, 95 - i * 2.6, 10, 100 - i * 2.6, 90 - i * 2.6));
        }
        assertNotNull(SlantedText.chain(line, List.of(0, 1, 2, 3, 4, 5), 18, 0));
    }

    @Test
    void aSlantedLineTheReadingMissesBesideLevelTextItReadsIsSlanted() {
        // the slanted line in black, and level body text in grey in its area's corner, well off the line; the reading
        // reads every grey (level) word it is shown in full, and nothing of the slanted line
        BufferedImage image = new BufferedImage(1275, 1650, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 1275, 1650);
        g.setColor(new Color(100, 100, 100));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
        g.drawString("Payment schedule", 425, 1035);
        g.drawString("for the holder", 425, 1060);
        g.setColor(Color.BLACK);
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, 34);
        TextLayout layout = new TextLayout("4402 9177 3015 8821", font, g.getFontRenderContext());
        Rectangle2D b = layout.getBounds();
        g.translate(640, 1150);
        g.rotate(-Math.toRadians(30));
        layout.draw(g, (float) (-b.getWidth() / 2), (float) (b.getHeight() / 2));
        g.dispose();
        SlantedText.StraightReading readsLevelText = area -> {
            for (int y = 0; y < area.getHeight(); y++) {
                for (int x = 0; x < area.getWidth(); x++) {
                    if (area.getRaster().getSample(x, y, 0) == 100) return 1000;
                }
            }
            return 0;
        };
        BufferedImage grey = SlantedText.grey(image, 1.0);
        List<SlantedText.Chain> chains = SlantedText.chains(grey);
        assertEquals(1, chains.size());
        // the level text lies inside the chain's area, where a whole-area reading would read it
        SlantedText.Chain chain = chains.get(0);
        double pad = 2.0 * chain.size();
        assertEquals(1000, readsLevelText.lettersRead(grey.getSubimage((int) (chain.minX() - pad), (int) (chain.minY() - pad),
                (int) (chain.maxX() - chain.minX() + 2 * pad), (int) (chain.maxY() - chain.minY() + 2 * pad))));
        assertEquals(1, SlantedText.regions(image, 150, readsLevelText).size());
    }

    @Test
    void aLineWhoseFeetLeanALittleLessThanItsCentresIsSlanted() {
        // centres rising 11 degrees, feet 9: a line near the bar is not dropped by its feet
        List<SlantedText.Letter> line = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            line.add(new SlantedText.Letter(i * 10, 95 - i * 10 * Math.tan(Math.toRadians(11)), 10,
                    100 - i * 10 * Math.tan(Math.toRadians(9)), 90 - i * 10 * Math.tan(Math.toRadians(11))));
        }
        assertNotNull(SlantedText.chain(line, List.of(0, 1, 2, 3, 4, 5), 12, 0));
    }
}
