package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.PageTurn;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Task 0164 (owner D8): a scanned or photographed page lies a few degrees askew; OCR then splits its rows and the
 * vision model's boxes land beside their values (v6b: a date of birth's box on the first name). This finds the skew
 * from the page's own rows of print and turns the image upright before OCR or the model reads it; the
 * {@link PageTurn} puts what they read back on the page.
 *
 * <p>How the skew is found: the points where ink starts below light paper (the tops of letters and rules) are
 * projected onto the vertical axis at each angle from -8 to +8 degrees in 0.1 degree steps; rows of print line up into
 * sharp peaks at the right angle (the sum of squared row counts is largest). Edges rather than dark pixels, so a grey
 * background or shading does not weigh. A turn below 0.3 degrees, or one barely sharper than none, is not made.</p>
 */
public final class PageStraightener {

    /** The largest skew looked for, either way. */
    static final double MAX_DEGREES = 8.0;
    static final double STEP_DEGREES = 0.1;
    /** Below this the page is upright enough: it is left as it is. */
    static final double MIN_DEGREES = 0.3;
    /** The best angle's rows must be at least this much sharper than the page as it is. */
    static final double MIN_GAIN = 1.05;
    /** The skew is measured on a copy with this long side (pixels). */
    static final int MEASURE_LONG_SIDE = 1000;
    static final int MAX_POINTS = 80_000;
    static final int DARK = 140;
    /** Too few edge points to measure (a nearly blank page): no turn. */
    static final int MIN_POINTS = 200;

    private PageStraightener() {
    }

    /** The turn that makes the page's rows level, in degrees (clockwise on screen); 0 when none is needed. */
    public static double skewDegrees(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        double scale = Math.min(1.0, MEASURE_LONG_SIDE / (double) Math.max(w, h));
        int sw = Math.max(1, (int) Math.round(w * scale)), sh = Math.max(1, (int) Math.round(h * scale));
        int[] gray = new int[sw * sh];
        for (int y = 0; y < sh; y++) {
            int oy = Math.min(h - 1, (int) (y / scale));
            for (int x = 0; x < sw; x++) {
                int rgb = image.getRGB(Math.min(w - 1, (int) (x / scale)), oy);
                gray[y * sw + x] = ((rgb >> 16 & 0xff) * 2126 + (rgb >> 8 & 0xff) * 7152 + (rgb & 0xff) * 722) / 10000;
            }
        }
        int count = 0;
        for (int y = 1; y < sh; y++) {
            for (int x = 0; x < sw; x++) if (edge(gray, sw, x, y)) count++;
        }
        if (count < MIN_POINTS) return 0;
        int stride = Math.max(1, count / MAX_POINTS);
        int n = (count + stride - 1) / stride;
        double[] px = new double[n], py = new double[n];
        int seen = 0, k = 0;
        for (int y = 1; y < sh && k < n; y++) {
            for (int x = 0; x < sw && k < n; x++) {
                if (!edge(gray, sw, x, y)) continue;
                if (seen++ % stride == 0) {
                    px[k] = x - sw / 2.0;
                    py[k] = y - sh / 2.0;
                    k++;
                }
            }
        }
        int span = (int) Math.ceil(Math.hypot(sw, sh)) + 2;
        int[] bins = new int[span];
        double atZero = sharpness(px, py, k, 0, bins);
        double best = 0, bestScore = atZero;
        int steps = (int) Math.round(MAX_DEGREES / STEP_DEGREES);
        for (int i = -steps; i <= steps; i++) {
            if (i == 0) continue;
            double degrees = i * STEP_DEGREES;
            double score = sharpness(px, py, k, degrees, bins);
            if (score > bestScore) {
                bestScore = score;
                best = degrees;
            }
        }
        if (Math.abs(best) < MIN_DEGREES || bestScore < MIN_GAIN * atZero) return 0;
        // The rows lie level after turning the page back by the skew they show.
        return -best;
    }

    /** Ink starting below light paper. */
    private static boolean edge(int[] gray, int sw, int x, int y) {
        return gray[y * sw + x] < DARK && gray[(y - 1) * sw + x] >= DARK;
    }

    /** How sharply the points fall into rows when the page is read at {@code degrees} of skew. */
    private static double sharpness(double[] px, double[] py, int n, double degrees, int[] bins) {
        java.util.Arrays.fill(bins, 0);
        double rad = Math.toRadians(degrees);
        double sin = Math.sin(rad), cos = Math.cos(rad);
        int half = bins.length / 2;
        for (int i = 0; i < n; i++) {
            int row = (int) Math.round(py[i] * cos - px[i] * sin) + half;
            if (row >= 0 && row < bins.length) bins[row]++;
        }
        double sum = 0;
        for (int b : bins) sum += (double) b * b;
        return sum;
    }

    /** The image turned by {@code degrees} (clockwise on screen) about its centre, on a white canvas that holds it all. */
    public static BufferedImage turn(BufferedImage image, double degrees) {
        double rad = Math.toRadians(degrees);
        double sin = Math.abs(Math.sin(rad)), cos = Math.abs(Math.cos(rad));
        int w = image.getWidth(), h = image.getHeight();
        int tw = (int) Math.ceil(w * cos + h * sin), th = (int) Math.ceil(h * cos + w * sin);
        if (Math.abs(degrees % 90) < 1e-9) {
            boolean quarter = Math.abs(degrees % 180) > 1e-9;
            tw = quarter ? h : w;
            th = quarter ? w : h;
        }
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, tw, th);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.translate(tw / 2.0, th / 2.0);
            g.rotate(rad);
            g.drawImage(image, (int) Math.round(-w / 2.0), (int) Math.round(-h / 2.0), null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** The upright image and how it was turned; the image itself when it needs no turn. */
    public record Straightened(BufferedImage image, PageTurn turn) {
    }

    public static Straightened straighten(BufferedImage image) {
        double degrees = skewDegrees(image);
        if (degrees == 0) return new Straightened(image, PageTurn.none(image.getWidth(), image.getHeight()));
        BufferedImage upright = turn(image, degrees);
        return new Straightened(upright, new PageTurn(degrees, image.getWidth(), image.getHeight(), upright.getWidth(),
                upright.getHeight()));
    }
}
