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
 *   <li>its angle is between {@value #MIN_DEGREES} and {@value #MAX_DEGREES} degrees either way.</li>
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
        StringBuilder digits = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>(page.spans());
        spans.sort(Comparator.comparingDouble(TextSpan::left));
        String text = page.text();
        for (TextSpan s : spans) {
            if (s.endOffset() <= s.startOffset() || s.endOffset() > text.length()) continue;
            if (s.width() <= 0 || s.height() <= 0 || s.confidence() < MIN_CONFIDENCE) continue;
            if (!(s.left() < cover.left() + cover.width() && cover.left() < s.left() + s.width()
                    && s.top() < cover.top() + cover.height() && cover.top() < s.top() + s.height())) continue;
            String word = text.substring(s.startOffset(), s.endOffset()).strip();
            if (!word.matches("[0-9-]+") || word.chars().noneMatch(Character::isDigit)) continue;
            digits.append(word.replace("-", ""));
            groups.add(new double[] {s.left() * pw, s.top() * ph, s.width() * pw, s.height() * ph});
        }
        if (groups.size() < MIN_GROUPS || digits.length() < MIN_DIGITS || digits.length() > MAX_DIGITS
                || !luhn(digits)) {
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
