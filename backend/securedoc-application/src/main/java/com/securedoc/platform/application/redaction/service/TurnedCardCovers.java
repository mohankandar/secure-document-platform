package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.port.out.PdfRedactionPort.Quad;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * T37, turned covers (design chat 14 Dec 19:27; design {@code queue/docs/tilted-card-poc/design-c-turned-covers.md}, PoC
 * {@code result-c.md}): the cover of a card number printed along a slope (a tilted card's picture) as a rectangle along
 * that slope, so the line under it (the card's expiry, the name) is not covered by the upright box's corners.
 *
 * <p>Only a cover that removes a card number in full, on the page's own reading, and only when all hold, otherwise the
 * cover stays as it is:
 * <ul>
 *   <li>inside the cover, the digit-only words read at {@value #MIN_CONFIDENCE} or better form at least
 *       {@value #MIN_GROUPS} groups with {@value #MIN_DIGITS}-{@value #MAX_DIGITS} digits in all that pass the card
 *       check (Luhn): the words are the card's own groups, read in full;</li>
 *   <li>a straight line through the groups' centres (least squares, in page points) leaves every centre within
 *       {@value #FIT} of the tallest group's text height;</li>
 *   <li>its angle is between {@value #MIN_DEGREES} and {@value #MAX_DEGREES} degrees either way;</li>
 *   <li>the groups are the whole value: where the cover carries its value (covered characters), its digits are the
 *       groups'; always, no other word with a digit inside the cover lies on the card's line (one read low or with a
 *       letter), and the groups run along at least {@value #ALONG} of the cover's own length on that line;</li>
 *   <li>the text height is at least {@value #FLOOR} of the tallest group's box height times the cosine of the angle
 *       (for a tight box of a four-digit group this holds up to about 13 degrees; steeper, the cover stays upright).</li>
 * </ul>
 * The shape runs from the first group's outer edge to the last's, as thick as the tallest group's text height (its box
 * height less the slope's rise across it), and is padded by {@value #PAD} of that height on every side.
 */
public final class TurnedCardCovers {

    static final double MIN_CONFIDENCE = 0.90;
    static final int MIN_GROUPS = 3;
    static final int MIN_DIGITS = 13;
    static final int MAX_DIGITS = 19;
    static final double FIT = 0.15;
    static final double MIN_DEGREES = 2.0;
    static final double MAX_DEGREES = 20.0;
    static final double PAD = 0.25;
    static final double FLOOR = 0.6;
    /** The groups' share of the cover's length along the line, at least (ts1w-25: 0.92; an end group of 4 missing: 0.69). */
    static final double ALONG = 0.8;

    private TurnedCardCovers() {
    }

    /** The turned shape for the cover on its page, or empty: the cover stays upright. */
    public static Optional<Turned> shape(PageText page, RedactionTarget cover) {
        if (page == null || cover == null || cover.kept() != null || cover.isTurned() || page.width() <= 0
                || page.height() <= 0) {
            return Optional.empty();
        }
        double pw = page.width(), ph = page.height();
        List<double[]> groups = new ArrayList<>(); // left, top, width, height in points
        List<double[]> others = new ArrayList<>(); // other words with a digit inside the cover: centre x, y in points
        StringBuilder digits = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>(page.spans());
        spans.sort(Comparator.comparingDouble(TextSpan::left));
        String text = page.text();
        for (TextSpan s : spans) {
            if (s.endOffset() <= s.startOffset() || s.endOffset() > text.length()) continue;
            if (s.width() <= 0 || s.height() <= 0) continue;
            if (!(s.left() < cover.left() + cover.width() && cover.left() < s.left() + s.width()
                    && s.top() < cover.top() + cover.height() && cover.top() < s.top() + s.height())) continue;
            if (s.confidence() < MIN_CONFIDENCE) {
                String low = text.substring(s.startOffset(), s.endOffset());
                if (low.chars().anyMatch(Character::isDigit)) {
                    others.add(new double[] {(s.left() + s.width() / 2) * pw, (s.top() + s.height() / 2) * ph});
                }
                continue;
            }
            String word = text.substring(s.startOffset(), s.endOffset()).strip();
            if (!word.matches("[0-9-]+") || word.chars().noneMatch(Character::isDigit)) {
                if (word.chars().anyMatch(Character::isDigit)) {
                    others.add(new double[] {(s.left() + s.width() / 2) * pw, (s.top() + s.height() / 2) * ph});
                }
                continue;
            }
            digits.append(word.replace("-", ""));
            groups.add(new double[] {s.left() * pw, s.top() * ph, s.width() * pw, s.height() * ph});
        }
        if (groups.size() < MIN_GROUPS || digits.length() < MIN_DIGITS || digits.length() > MAX_DIGITS
                || !luhn(digits)) {
            return Optional.empty();
        }
        // C's look (14 Dec 19:55, must): the groups are the whole value the cover removes, never part of it. Where the
        // cover carries its value (a rule's finding), its digits must be the groups'. A vision cover carries none
        // (VisionFindings places it by its box, without offsets), so the two checks below stand for it.
        if (cover.covered() != null && !digitsOf(cover.covered().toCompare()).isEmpty()
                && !digitsOf(cover.covered().toCompare()).equals(digits.toString())) {
            return Optional.empty();
        }
        int n = groups.size();
        double[] cx = new double[n], cy = new double[n];
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) {
            double[] g = groups.get(i);
            cx[i] = g[0] + g[2] / 2;
            cy[i] = g[1] + g[3] / 2;
            mx += cx[i];
            my += cy[i];
        }
        mx /= n;
        my /= n;
        double sxx = 0, sxy = 0;
        for (int i = 0; i < n; i++) {
            sxx += (cx[i] - mx) * (cx[i] - mx);
            sxy += (cx[i] - mx) * (cy[i] - my);
        }
        if (sxx <= 0) return Optional.empty();
        double slope = sxy / sxx;
        double a = Math.atan(slope);
        double degrees = Math.toDegrees(a);
        if (Math.abs(degrees) < MIN_DEGREES || Math.abs(degrees) > MAX_DEGREES) return Optional.empty();
        double thick = 0;
        for (double[] g : groups) {
            thick = Math.max(thick, (g[3] - g[2] * Math.abs(Math.sin(a))) / Math.cos(a));
        }
        if (thick <= 0) return Optional.empty();
        // C's look (should): a loose box (wide in x) makes the computed thickness too small for the digits' tops and
        // bottoms. Below FLOOR of the tallest box's height along the slope, the cover stays upright.
        double tallest = 0;
        for (double[] g : groups) tallest = Math.max(tallest, g[3]);
        if (thick < FLOOR * tallest * Math.cos(a)) return Optional.empty();
        for (int i = 0; i < n; i++) {
            double onLine = my + slope * (cx[i] - mx);
            if (Math.abs(cy[i] - onLine) > FIT * thick) return Optional.empty();
        }
        double ux = Math.cos(a), uy = Math.sin(a), nx = -Math.sin(a), ny = Math.cos(a);
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (double[] g : groups) {
            for (double x : new double[] {g[0], g[0] + g[2]}) {
                double along = (x - mx) * ux + (g[1] + g[3] / 2 - my) * uy;
                lo = Math.min(lo, along);
                hi = Math.max(hi, along);
            }
        }
        double pad = PAD * thick;
        // C's look (must), for a cover without its value: (1) no other word with a digit inside the cover lies on the
        // card's line (a group read low, or with a letter, would be left out of the shape); (2) the groups run along
        // most of the cover's own length on that line (an end group not read at all would be left out).
        for (double[] o : others) {
            double across = -(o[0] - mx) * Math.sin(a) + (o[1] - my) * Math.cos(a);
            if (Math.abs(across) <= thick / 2 + pad) return Optional.empty();
        }
        double coverAlong = cover.width() * pw * Math.cos(Math.abs(a)) + cover.height() * ph * Math.sin(Math.abs(a));
        if (hi - lo < ALONG * coverAlong) return Optional.empty();
        lo -= pad;
        hi += pad;
        double half = thick / 2 + pad;
        double[][] corners = {
                {mx + ux * lo - nx * half, my + uy * lo - ny * half},
                {mx + ux * hi - nx * half, my + uy * hi - ny * half},
                {mx + ux * hi + nx * half, my + uy * hi + ny * half},
                {mx + ux * lo + nx * half, my + uy * lo + ny * half}};
        Quad quad = new Quad(corners[0][0] / pw, corners[0][1] / ph, corners[1][0] / pw, corners[1][1] / ph,
                corners[2][0] / pw, corners[2][1] / ph, corners[3][0] / pw, corners[3][1] / ph);
        return Optional.of(new Turned(quad, degrees, n));
    }

    /** A turned shape, its angle in degrees (as on the page: positive goes down to the right) and its group count. */
    public record Turned(Quad quad, double degrees, int groups) {
    }

    private static String digitsOf(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) if (Character.isDigit(text.charAt(i))) out.append(text.charAt(i));
        return out.toString();
    }

    static boolean luhn(CharSequence digits) {
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (d < 0 || d > 9) return false;
            if (twice) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }
}
