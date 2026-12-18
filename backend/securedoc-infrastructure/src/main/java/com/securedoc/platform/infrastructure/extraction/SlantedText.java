package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Where a page holds text set at a slant. The reading boxes such text level, so a slanted word or stamp gets a box
 * much taller than the page's usual line, and the ink inside it runs along a slanted axis. A large heading also has a
 * tall box, but its ink runs level. Geometry only (page shares): no pixels and no text are kept or logged.
 */
final class SlantedText {

    /** A box at least this many usual word heights tall is looked at. */
    static final double TALL = 1.6;
    /** The ink's long axis this many degrees or more from level, and as many from upright, is a slant. */
    static final double MIN_DEGREES = 15;
    /** The ink at least this much longer along its axis than across it is a line of text, not a blot or a mark. */
    static final double MIN_ELONGATION = 2.0;
    /** A grey level under this is ink. */
    static final int INK = 140;
    /** Fewer ink pixels than this in a box tell nothing. */
    static final int MIN_INK = 50;

    private SlantedText() {
    }

    static List<VisualRegion> regions(BufferedImage page, OcrPort.OcrPageOutput ocr) {
        if (page == null || ocr == null || page.getWidth() <= 0 || page.getHeight() <= 0) return List.of();
        int w = page.getWidth();
        int h = page.getHeight();
        double usual = usualHeight(ocr, w, h);
        if (usual <= 0) return List.of();
        List<VisualRegion> regions = new ArrayList<>();
        for (OcrPort.OcrTextSpan span : ocr.spans()) {
            double boxHeight = span.height() * h;
            if (boxHeight < TALL * usual) continue;
            if (slanted(page, (int) (span.left() * w), (int) (span.top() * h), (int) Math.ceil(span.width() * w),
                    (int) Math.ceil(boxHeight))) {
                regions.add(new VisualRegion(VisualRegionType.SLANTED_TEXT, span.left(), span.top(), span.width(),
                        span.height(), 1.0));
            }
        }
        return regions;
    }

    /** The median height, in pixels, of the words of three or more characters that are wider than tall. */
    static double usualHeight(OcrPort.OcrPageOutput ocr, int w, int h) {
        List<Double> heights = new ArrayList<>();
        for (OcrPort.OcrTextSpan span : ocr.spans()) {
            if (span.endOffset() - span.startOffset() < 3) continue;
            if (span.width() * w <= span.height() * h) continue;
            heights.add(span.height() * h);
        }
        if (heights.isEmpty()) return 0;
        heights.sort(Double::compare);
        return heights.get(heights.size() / 2);
    }

    /** The ink in the box runs along an axis between level and upright, well away from both. */
    static boolean slanted(BufferedImage page, int left, int top, int width, int height) {
        int x0 = Math.max(0, left);
        int y0 = Math.max(0, top);
        int x1 = Math.min(page.getWidth(), left + width);
        int y1 = Math.min(page.getHeight(), top + height);
        long n = 0;
        double sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = page.getRGB(x, y);
                int grey = (((rgb >> 16) & 0xff) * 299 + ((rgb >> 8) & 0xff) * 587 + (rgb & 0xff) * 114) / 1000;
                if (grey >= INK) continue;
                double py = -y; // up is positive, as an angle is read
                n++;
                sx += x;
                sy += py;
                sxx += (double) x * x;
                syy += py * py;
                sxy += x * py;
            }
        }
        if (n < MIN_INK) return false;
        double mx = sx / n, my = sy / n;
        double cxx = sxx / n - mx * mx, cyy = syy / n - my * my, cxy = sxy / n - mx * my;
        double mean = (cxx + cyy) / 2;
        double spread = Math.sqrt(Math.max(0, (cxx - cyy) * (cxx - cyy) / 4 + cxy * cxy));
        double major = mean + spread;
        double minor = Math.max(mean - spread, 1e-6);
        if (Math.sqrt(major / minor) < MIN_ELONGATION) return false;
        double degrees = Math.abs(Math.toDegrees(0.5 * Math.atan2(2 * cxy, cxx - cyy))) % 180;
        degrees = Math.min(degrees, 180 - degrees);
        return degrees >= MIN_DEGREES && degrees <= 90 - MIN_DEGREES;
    }
}
