package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;

/**
 * Task 0164 (owner D8): how a page image was turned before OCR or the vision model read it (deskew, and a quarter turn
 * when the page lay on its side or upside down). The image was turned by {@code degrees} (clockwise on screen) about
 * its centre, onto a canvas large enough to hold all of it. Places read on the turned image are put back on the page
 * with {@link #toPage}: the four corners are turned back and the upright box that holds them is the place on the page,
 * so a box never shrinks away from what it covered.
 *
 * @param degrees      the turn, clockwise on screen; 0 for none
 * @param width        the page image's width before the turn (pixels)
 * @param height       its height before the turn
 * @param turnedWidth  the turned image's width
 * @param turnedHeight the turned image's height
 */
public record PageTurn(double degrees, int width, int height, int turnedWidth, int turnedHeight) {

    public PageTurn {
        if (width <= 0 || height <= 0 || turnedWidth <= 0 || turnedHeight <= 0) {
            throw new IllegalArgumentException("A page turn needs sizes");
        }
    }

    /** No turn: the image is the page. */
    public static PageTurn none(int width, int height) {
        return new PageTurn(0, width, height, width, height);
    }

    public boolean turned() {
        return degrees != 0;
    }

    /** A box on the turned image (shares 0..1, top-left) as a box on the page (shares, kept inside the page). */
    public BoundingBox toPage(BoundingBox onImage) {
        if (!turned()) return onImage;
        double[] b = toPage(onImage.left(), onImage.top(), onImage.width(), onImage.height());
        return BoundingBox.of(b[0], b[1], b[2], b[3]);
    }

    /** As {@link #toPage(BoundingBox)}, for {left, top, width, height} in shares. */
    public double[] toPage(double left, double top, double boxWidth, double boxHeight) {
        if (!turned()) return clamp(left, top, boxWidth, boxHeight);
        double rad = Math.toRadians(degrees);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double tcx = turnedWidth / 2.0, tcy = turnedHeight / 2.0, cx = width / 2.0, cy = height / 2.0;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        double[][] corners = {{left, top}, {left + boxWidth, top}, {left, top + boxHeight},
                {left + boxWidth, top + boxHeight}};
        for (double[] c : corners) {
            double dx = c[0] * turnedWidth - tcx, dy = c[1] * turnedHeight - tcy;
            // The image was turned by +degrees (screen coordinates, y down): turn back by -degrees.
            double x = cx + dx * cos + dy * sin;
            double y = cy - dx * sin + dy * cos;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        return clamp(minX / width, minY / height, (maxX - minX) / width, (maxY - minY) / height);
    }

    /** A point on the page (shares) as a point on the turned image (shares); for tests and checks. */
    public double[] toImage(double x, double y) {
        double rad = Math.toRadians(degrees);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double dx = x * width - width / 2.0, dy = y * height - height / 2.0;
        double tx = turnedWidth / 2.0 + dx * cos - dy * sin;
        double ty = turnedHeight / 2.0 + dx * sin + dy * cos;
        return new double[]{tx / turnedWidth, ty / turnedHeight};
    }

    private static double[] clamp(double left, double top, double width, double height) {
        double l = Math.max(0, Math.min(1, left));
        double t = Math.max(0, Math.min(1, top));
        double r = Math.max(l, Math.min(1, left + width));
        double b = Math.max(t, Math.min(1, top + height));
        double w = r - l, h = b - t;
        while (l + w > 1.0) w = Math.nextDown(w);
        while (t + h > 1.0) h = Math.nextDown(h);
        return new double[]{l, t, w, h};
    }
}
