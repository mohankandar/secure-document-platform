package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.port.out.PdfRedactionPort.KeptDigits;
import com.securedoc.platform.application.port.out.PdfRedactionPort.Quad;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T37, turned covers: a card number printed along a slope gets a cover along that slope, and only then; the turned cover
 * is asked by its own shape everywhere. Made-up values only (a test card number).
 */
class TurnedCardCoversTest {

    private static final int PW = 612, PH = 792;
    private static final String[] CARD = {"4111", "1111", "1111", "1111"};
    private static final double W = 36, T = 10, GAP = 8, X0 = 100, Y0 = 300;

    /** A page with {@code groups} read along a line at {@code degrees}; group {@code moved} is moved down {@code by} points. */
    private static PageText page(String[] groups, double degrees, double confidence, int moved, double by) {
        double a = Math.toRadians(degrees);
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int i = 0; i < groups.length; i++) {
            double s = i * (W + GAP) + W / 2;
            double cx = X0 + s * Math.cos(a), cy = Y0 + s * Math.sin(a) + (i == moved ? by : 0);
            double bw = W * Math.cos(a) + T * Math.abs(Math.sin(a)), bh = W * Math.abs(Math.sin(a)) + T * Math.cos(a);
            int start = text.length();
            text.append(groups[i]);
            spans.add(new TextSpan(start, text.length(), (cx - bw / 2) / PW, (cy - bh / 2) / PH, bw / PW, bh / PH,
                    confidence));
            text.append(' ');
        }
        return new PageText(1, PW, PH, text.toString().strip(), spans);
    }

    private static PageText page(double degrees) {
        return page(CARD, degrees, 0.96, -1, 0);
    }

    /** The upright box around every span on the page, padded a little, as the vision cover is. */
    private static RedactionTarget coverOver(PageText page) {
        double l = 1, t = 1, r = 0, b = 0;
        for (TextSpan s : page.spans()) {
            l = Math.min(l, s.left());
            t = Math.min(t, s.top());
            r = Math.max(r, s.left() + s.width());
            b = Math.max(b, s.top() + s.height());
        }
        return new RedactionTarget(1, l - 0.004, t - 0.004, r - l + 0.008, b - t + 0.008);
    }

    @Test
    void aCardAlongASlopeGetsACoverAlongIt() {
        PageText page = page(10);
        RedactionTarget cover = coverOver(page);
        Optional<TurnedCardCovers.Turned> turned = TurnedCardCovers.shape(page, cover);

        assertTrue(turned.isPresent());
        assertEquals(10.0, turned.get().degrees(), 0.5);
        assertEquals(4, turned.get().groups());
        Quad q = turned.get().quad();
        for (TextSpan s : page.spans()) {
            assertTrue(q.contains(s.left() + s.width() / 2, s.top() + s.height() / 2), "every group's centre is under it");
        }
        // The upright box's lower-left corner (where a tilted card's expiry is read) is not under the turned cover.
        assertFalse(q.contains(cover.left() + 0.002, cover.top() + cover.height() - 0.002));
        assertTrue(q.area() < 0.75 * cover.width() * cover.height(), "the turned cover is smaller than the upright box");
    }

    @Test
    void anUprightOrNearlyUprightCardStaysAsItIs() {
        PageText page = page(1);
        assertTrue(TurnedCardCovers.shape(page, coverOver(page)).isEmpty(), "under 2 degrees: the upright box");
    }

    @Test
    void aSteepLineIsNotACardLine() {
        PageText page = page(25);
        assertTrue(TurnedCardCovers.shape(page, coverOver(page)).isEmpty(), "over 20 degrees: the upright box");
    }

    @Test
    void digitsThatFailTheCardCheckAreNotTurned() {
        PageText page = page(new String[] {"4111", "1111", "1111", "1112"}, 10, 0.96, -1, 0);
        assertTrue(TurnedCardCovers.shape(page, coverOver(page)).isEmpty(), "Luhn fails: not the card's own groups");
    }

    @Test
    void fewerThanThreeGroupsAreNotTurned() {
        PageText page = page(new String[] {"41111111", "11111111"}, 10, 0.96, -1, 0);
        assertTrue(TurnedCardCovers.shape(page, coverOver(page)).isEmpty());
    }

    @Test
    void groupsReadBelowTheConfidenceAreNotUsed() {
        PageText page = page(CARD, 10, 0.80, -1, 0);
        assertTrue(TurnedCardCovers.shape(page, coverOver(page)).isEmpty());
    }

    @Test
    void groupsOffOneLineAreNotTurned() {
        PageText page = page(CARD, 10, 0.96, 2, 10);
        assertTrue(TurnedCardCovers.shape(page, coverOver(page)).isEmpty(), "one group a line lower: no fit");
    }

    @Test
    void aCoverThatKeepsDigitsIsNeverTurned() {
        PageText page = page(10);
        RedactionTarget kept = coverOver(page).keeping(new KeptDigits("1111", 0.25));
        assertTrue(TurnedCardCovers.shape(page, kept).isEmpty());
        Quad q = TurnedCardCovers.shape(page, coverOver(page)).orElseThrow().quad();
        assertThrows(IllegalStateException.class, () -> kept.turnedTo(q));
        assertThrows(IllegalStateException.class,
                () -> coverOver(page).turnedTo(q).keeping(new KeptDigits("1111", 0.25)));
    }

    @Test
    void theLuhnCheck() {
        assertTrue(TurnedCardCovers.luhn("4111111111111111"));
        assertFalse(TurnedCardCovers.luhn("4111111111111112"));
        assertFalse(TurnedCardCovers.luhn("41111a1111111111"));
    }

    @Test
    void anUprightCoverIsAskedAsBefore() {
        RedactionTarget t = new RedactionTarget(1, 0.2, 0.3, 0.2, 0.1);
        assertEquals(0.02, t.area(), 1e-12);
        assertEquals(0.1 * 0.05, t.areaWithin(0.3, 0.35, 0.3, 0.3), 1e-12);
        assertEquals(0.0, t.areaWithin(0.5, 0.3, 0.1, 0.1), 1e-12);
        assertEquals(0.25, t.shareOf(0.35, 0.3, 0.1, 0.2), 1e-12);
    }

    @Test
    void aTurnedCoverIsAskedByItsOwnShape() {
        PageText page = page(10);
        RedactionTarget cover = coverOver(page).covering(null);
        Quad q = TurnedCardCovers.shape(page, cover).orElseThrow().quad();
        RedactionTarget turned = cover.turnedTo(q);

        assertTrue(turned.isTurned());
        assertEquals(q.minX(), turned.left(), 1e-12);
        assertEquals(q.minY(), turned.top(), 1e-12);
        assertEquals(q.maxY() - q.minY(), turned.height(), 1e-12);
        assertEquals(q.area(), turned.area(), 1e-12);
        // A word in the upright box's lower-left corner: inside the box, outside the shape.
        double cl = turned.left(), cb = turned.top() + turned.height();
        assertEquals(0.0, turned.areaWithin(cl, cb - 0.006, 0.02, 0.006), 1e-12);
        assertEquals(0.0, turned.shareOf(cl, cb - 0.006, 0.02, 0.006), 1e-12);
        // A word on the line itself is under it in full.
        TextSpan g = page.spans().get(1);
        double gx = g.left() + g.width() / 2, gy = g.top() + g.height() / 2;
        assertEquals(1.0, turned.shareOf(gx - 0.005, gy - 0.003, 0.01, 0.006), 1e-9);
        // Its whole shape lies within its upright box.
        assertEquals(q.area(), turned.areaWithin(turned.left(), turned.top(), turned.width(), turned.height()), 1e-12);
    }

    @Test
    void aTurnedLineCopyInATurnedCoversCornerIsNotUnderIt() {
        PageText page = page(10);
        RedactionTarget turned = coverOver(page).turnedTo(TurnedCardCovers.shape(page, coverOver(page)).orElseThrow()
                .quad());
        RedactionTarget corner = new RedactionTarget(1, turned.left(), turned.top() + turned.height() - 0.006, 0.02,
                0.006);
        assertEquals(0.0, TurnedLineCopies.shareUnder(corner, turned), 1e-12);
        assertEquals(1.0, TurnedLineCopies.shareUnder(corner, new RedactionTarget(1, turned.left(), turned.top(),
                turned.width(), turned.height())), 1e-9, "the upright box would have counted it");
    }
}
