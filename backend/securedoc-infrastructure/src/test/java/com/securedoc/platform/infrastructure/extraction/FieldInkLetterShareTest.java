package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import org.junit.jupiter.api.Test;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The share of a page's letter ink that no read word explains. */
class FieldInkLetterShareTest {

    private static final int W = 850, H = 1100;
    private static final Font FONT = new Font("Arial", Font.PLAIN, 16);

    @Test
    void aPageWhoseWordsWereAllReadHasNoUnreadLetterInk() {
        Page page = new Page();
        page.line("Account holder Jordan Example", 100, 200, true);
        page.line("Account number 4402 1187 3301", 100, 260, true);
        assertEquals(0.0, page.share(), 1e-9);
    }

    @Test
    void slantedRulesOnAReadPageAreNotUnreadLetterInk() {
        Page page = new Page();
        page.line("Employee name Jordan Example", 100, 200, true);
        page.line("Employer number 58 0000000", 100, 300, true);
        page.g.setStroke(new BasicStroke(2));
        for (int y = 160; y <= 420; y += 50) page.g.drawLine(60, y, 790, y + 25); // table rules on a 2 degree skew
        page.g.drawLine(60, 160, 66, 445);
        page.g.drawLine(790, 185, 784, 470);
        List<PageRouter.Ink> inks = page.inks();
        assertTrue(!inks.isEmpty(), "the slanted rules are unexplained ink, as today");
        assertTrue(page.share() < 0.05, "but they hold no letters: " + page.share());
    }

    @Test
    void lettersTheReaderMissedUnderScannerStreaksAreUnreadLetterInk() {
        Page page = new Page();
        page.line("Applicant Jordan Example", 100, 200, true);
        page.line("Card 4111 2222 3333 4444", 100, 300, false); // the reader lost these lines under the streaks
        page.line("Account 9988 7766 5544", 100, 360, false);
        page.g.setColor(Color.DARK_GRAY);
        for (int x = 95; x < 500; x += 9) page.g.fillRect(x, 0, 1, H); // streaks down the whole page, as a dirty scanner leaves
        assertTrue(page.share() > 0.5, "most of the letter ink is the unread lines: " + page.share());
    }

    @Test
    void oneLineRemovalServesTheRegionsAndTheShareAlike() {
        Page page = new Page();
        page.line("Applicant Jordan Example", 100, 200, true);
        page.line("Card 4111 2222 3333 4444", 100, 300, false);
        boolean[][] lineFree = PageRouter.inkWithoutLines(page.image);
        boolean[][] before = new boolean[lineFree.length][];
        for (int y = 0; y < lineFree.length; y++) before[y] = lineFree[y].clone();

        List<PageRouter.Ink> shared = PageRouter.inkRegions(lineFree, page.read, List.of());

        assertTrue(java.util.Arrays.deepEquals(before, lineFree), "the regions leave the shared ink as it was");
        assertEquals(page.inks().size(), shared.size());
        assertEquals(page.share(), FieldInk.letterInk(lineFree, page.read, shared).unreadShare(), 1e-12);
    }

    @Test
    void aPageWithNoLetterInkHasNoShare() {
        assertTrue(Double.isNaN(new Page().share()));
    }

    @Test
    void aFaintPageWithTooLittleLetterInkToWeighHasNoShare() {
        Page page = new Page();
        page.g.setFont(FONT.deriveFont(9f));
        page.line("Date 1999", 100, 200, true);            // the only words the check can see
        page.g.setStroke(new BasicStroke(2));
        page.g.drawPolyline(new int[]{400, 410, 420, 430}, new int[]{700, 688, 702, 690}, 4); // a few specks of grain
        FieldInk.LetterInk ink = FieldInk.letterInk(page.image, page.read, page.inks());
        assertTrue(ink.all() > 0 && ink.all() < FieldInk.MIN_LETTER_INK, "too little letter ink: " + ink.all());
        assertTrue(Double.isNaN(ink.unreadShare()), "a few specks must not decide the page's reading");
    }

    @Test
    void theInkCheckGivesItsRegionsAsBeforeAndTheShareBesideThem() {
        Page page = new Page();
        page.line("Applicant Jordan Example", 100, 200, true);
        page.g.setStroke(new BasicStroke(2));
        page.g.drawPolyline(new int[]{400, 420, 440, 460, 480, 500}, new int[]{700, 680, 710, 675, 705, 690}, 6);
        StringBuilder text = new StringBuilder();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        for (PageRouter.Word w : page.read) {
            if (!text.isEmpty()) text.append(' ');
            spans.add(new OcrPort.OcrTextSpan(text.length(), text.length() + w.text().length(), w.left(), w.top(),
                    w.width(), w.height(), w.confidence()));
            text.append(w.text());
        }

        FieldInk.Check check = FieldInk.check(page.image, new OcrPort.OcrPageOutput(text.toString(), spans, 0.95));

        assertEquals(List.of(VisualRegionType.UNEXPLAINED_INK, VisualRegionType.INK_CHECKED),
                check.regions().stream().map(VisualRegion::type).toList(), "the field guard's regions, as before");
        assertTrue(check.unreadLetterShare() > 0 && check.unreadLetterShare() < 0.5,
                "the scribble is a little unread letter ink beside a read line: " + check.unreadLetterShare());
    }

    @Test
    void noCheckMeansNoShare() {
        assertEquals(FieldInk.Check.NOT_MADE, FieldInk.check(null, new OcrPort.OcrPageOutput("", List.of(), 0)));
        assertNull(FieldInk.Check.NOT_MADE.unreadLetterShare());
    }

    /** A made-up page at the ink check's resolution, with the words the reader read. */
    private static final class Page {
        final BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_BYTE_GRAY);
        final Graphics2D g = image.createGraphics();
        final List<PageRouter.Word> read = new ArrayList<>();

        Page() {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, W, H);
            g.setColor(Color.BLACK);
            g.setFont(FONT);
        }

        void line(String text, int x, int baseline, boolean readByTheReader) {
            g.setColor(Color.BLACK);
            g.drawString(text, x, baseline);
            if (!readByTheReader) return;
            FontRenderContext frc = g.getFontRenderContext();
            int cursor = x;
            for (String word : text.split(" ")) {
                Rectangle2D b = FONT.getStringBounds(word, frc);
                read.add(new PageRouter.Word(word, (cursor - 1) / (double) W, (baseline + b.getY() - 1) / H,
                        (b.getWidth() + 2) / W, (b.getHeight() + 2) / H, 0.95));
                cursor += (int) Math.round(FONT.getStringBounds(word + " ", frc).getWidth());
            }
        }

        List<PageRouter.Ink> inks() {
            return PageRouter.inkRegions(image, read, List.of());
        }

        double share() {
            return FieldInk.letterInk(image, read, inks()).unreadShare();
        }
    }
}
