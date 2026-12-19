package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Where a page holds a line of text set at a slant that the straight reading did not read. Slanted text is a chain of
 * letter-sized ink pieces in a row along one angle, at least {@link #MIN_DEGREES} from level and from upright; one
 * slanted letter, a tick, a slash or a signature's joined stroke is no chain. A chain counts only when a straight
 * reading of its area reads too little of it as words: a stamp turned a little that the reading reads anyway is no
 * slanted text. Geometry only (page shares): no pixels and no text are kept or logged.
 */
final class SlantedText {

    /** The page is looked at with this many pixels per inch, so the sizes below hold for any render. */
    static final int LOOK_DPI = 150;
    /** A grey level under this is ink. */
    static final int INK = 140;
    /** Letters in a row, at least. */
    static final int MIN_CHAIN = 6;
    /** A letter's next one is within this many letter sizes. */
    static final double STEP = 1.8;
    /** Degrees a link may differ from its chain's angle. */
    static final double ANGLE_TOLERANCE = 6.0;
    /** A chain this many degrees or more from level, and as many from upright, is slanted. */
    static final double MIN_DEGREES = 10.0;
    /**
     * The lines through a chain's letters' feet and through their tops lean at least this much too. Lower than
     * {@link #MIN_DEGREES}: they are there to drop a level word whose centres lean, not to test the bar a second time on
     * a line near it.
     */
    static final double FEET_MIN_DEGREES = 8.0;
    /** The letters stand this close to the chain's line (median, in letter sizes). */
    static final double LINE_RESIDUAL = 0.35;
    /** The share of a chain's letters the straight reading must read as confident words for the chain to count as read. */
    static final double READ_SHARE = 0.6;

    /** A straight reading of part of the page. */
    @FunctionalInterface
    interface StraightReading {
        /** The letters and digits of the confident words read in {@code area}; it may throw. */
        int lettersRead(BufferedImage area);
    }

    /**
     * A chain of letters: its letter count, its letters' usual size, its angle from the page's lines, its extent in
     * pixels, and its line on the image (a point on it and its angle in radians from the image's level, up positive).
     */
    record Chain(int letters, double size, double degrees, double minX, double minY, double maxX, double maxY,
                 double lineX, double lineY, double lineRadians) {
    }

    /**
     * A letter-sized ink piece: its centre, its size (the larger of height and width, so a turned letter keeps it), its
     * foot (its lowest row) and its top (its highest row).
     */
    record Letter(double x, double y, double size, double foot, double top) {
    }

    /** A page's letters and their usual height. */
    private record Letters(List<Letter> list, double usual) {
    }

    private SlantedText() {
    }

    /** The page's slanted lines the straight reading did not read, as regions; a reading that fails counts as unread. */
    static List<VisualRegion> regions(BufferedImage page, int dpi, StraightReading reading) {
        if (page == null || page.getWidth() <= 0 || page.getHeight() <= 0 || dpi <= 0) return List.of();
        BufferedImage grey = grey(page, Math.min(1.0, LOOK_DPI / (double) dpi));
        List<VisualRegion> regions = new ArrayList<>();
        for (Chain chain : chains(grey)) {
            if (read(grey, chain, reading)) continue;
            double pad = chain.size();
            double x0 = Math.max(0, chain.minX() - pad), y0 = Math.max(0, chain.minY() - pad);
            double x1 = Math.min(grey.getWidth(), chain.maxX() + pad), y1 = Math.min(grey.getHeight(), chain.maxY() + pad);
            regions.add(new VisualRegion(VisualRegionType.SLANTED_TEXT, x0 / grey.getWidth(), y0 / grey.getHeight(),
                    (x1 - x0) / grey.getWidth(), (y1 - y0) / grey.getHeight(), 1.0));
        }
        return regions;
    }

    /**
     * Whether the straight reading reads enough of the chain as words; a failed reading reads nothing. Only the chain's
     * own band (one letter size each side of its line) is shown to the reading, the rest of its area white: level body
     * text the slanted line crosses or runs beside must never count as reading it.
     */
    static boolean read(BufferedImage grey, Chain chain, StraightReading reading) {
        double pad = 2.0 * chain.size();
        int x0 = (int) Math.max(0, chain.minX() - pad), y0 = (int) Math.max(0, chain.minY() - pad);
        int x1 = (int) Math.min(grey.getWidth(), chain.maxX() + pad);
        int y1 = (int) Math.min(grey.getHeight(), chain.maxY() + pad);
        if (x1 <= x0 || y1 <= y0) return false;
        int letters;
        try {
            letters = reading.lettersRead(band(grey, chain, x0, y0, x1, y1));
        } catch (RuntimeException failed) {
            return false;
        }
        return Math.min(1.0, letters / (double) chain.letters()) >= READ_SHARE;
    }

    /** A copy of the area {@code x0..x1, y0..y1} with every pixel farther than one letter size from the chain's line white. */
    private static BufferedImage band(BufferedImage grey, Chain chain, int x0, int y0, int x1, int y1) {
        BufferedImage out = new BufferedImage(x1 - x0, y1 - y0, BufferedImage.TYPE_BYTE_GRAY);
        var from = grey.getRaster();
        var to = out.getRaster();
        // the line's normal on the image (y down): distance = |dx sin a + dy cos a|
        double nx = Math.sin(chain.lineRadians()), ny = Math.cos(chain.lineRadians());
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                double off = Math.abs((x - chain.lineX()) * nx + (y - chain.lineY()) * ny);
                to.setSample(x - x0, y - y0, 0, off <= chain.size() ? from.getSample(x, y, 0) : 255);
            }
        }
        return out;
    }

    /** The page in grey at {@code scale}. */
    static BufferedImage grey(BufferedImage page, double scale) {
        int w = Math.max(1, (int) Math.round(page.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(page.getHeight() * scale));
        BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(page, 0, 0, w, h, null);
        g.dispose();
        BufferedImage grey = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        WritableRaster out = grey.getRaster();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = rgb.getRGB(x, y);
                out.setSample(x, y, 0, (((p >> 16) & 0xff) * 299 + ((p >> 8) & 0xff) * 587 + (p & 0xff) * 114) / 1000);
            }
        }
        return grey;
    }

    /** The slanted chains of letters on a grey page, longest first, none overlapping another. */
    static List<Chain> chains(BufferedImage grey) {
        Letters page = letters(grey);
        List<Letter> letters = page.list();
        if (letters.size() < MIN_CHAIN) return List.of();
        List<int[]> links = new ArrayList<>();
        List<Double> angles = new ArrayList<>();
        neighbours(letters, STEP * 4.0 * page.usual(), (a, b) -> {
            Letter p = letters.get(a), q = letters.get(b);
            double dx = q.x() - p.x(), dy = q.y() - p.y();
            double dist = Math.hypot(dx, dy);
            double big = Math.max(p.size(), q.size()), small = Math.min(p.size(), q.size());
            if (dist < 0.4 * big || dist > STEP * big || big > 1.6 * small) return;
            double angle = Math.toDegrees(Math.atan2(-dy, dx)) % 180.0;
            links.add(new int[] {a, b});
            angles.add(angle < 0 ? angle + 180.0 : angle);
        });
        double skew = skew(angles);
        List<Chain> found = new ArrayList<>();
        // Angle bins every 3 degrees, each taking links within the tolerance; the band around upright is left out
        // (a column of a table, a page turned a quarter, which the page turn reads).
        for (double centre = MIN_DEGREES - ANGLE_TOLERANCE; centre <= 180 - MIN_DEGREES + ANGLE_TOLERANCE + 1e-9; centre += 3.0) {
            if (centre > 90 - MIN_DEGREES + ANGLE_TOLERANCE && centre < 90 + MIN_DEGREES - ANGLE_TOLERANCE) continue;
            int[] parent = new int[letters.size()];
            Arrays.fill(parent, -1);
            int selected = 0;
            for (int i = 0; i < links.size(); i++) {
                double diff = Math.abs((((angles.get(i) - centre + 90) % 180) + 180) % 180 - 90);
                if (diff > ANGLE_TOLERANCE) continue;
                selected++;
                int a = links.get(i)[0], b = links.get(i)[1];
                if (parent[a] < 0) parent[a] = a;
                if (parent[b] < 0) parent[b] = b;
                int ra = root(parent, a), rb = root(parent, b);
                if (ra != rb) parent[ra] = rb;
            }
            if (selected < MIN_CHAIN - 1) continue;
            Map<Integer, List<Integer>> groups = new HashMap<>();
            for (int i = 0; i < parent.length; i++) {
                if (parent[i] >= 0) groups.computeIfAbsent(root(parent, i), k -> new ArrayList<>()).add(i);
            }
            for (List<Integer> group : groups.values()) {
                Chain chain = chain(letters, group, centre, skew);
                if (chain != null) found.add(chain);
            }
        }
        found.sort(Comparator.comparingInt(Chain::letters).reversed());
        List<Chain> kept = new ArrayList<>();
        for (Chain c : found) {
            boolean overlaps = kept.stream().anyMatch(k -> !(c.maxX() < k.minX() || k.maxX() < c.minX()
                    || c.maxY() < k.minY() || k.maxY() < c.minY()));
            if (!overlaps) kept.add(c);
        }
        return kept;
    }

    /**
     * The page's own text direction, in degrees from the image's level (up positive): the median of the links near it,
     * found from level and then centred on itself a few times (a window fixed on level would cut an askew page's links
     * on one side), when there are enough of them; else level. A page scanned a few degrees askew has its lines at that
     * angle, and a slant is measured from them.
     */
    static double skew(List<Double> angles) {
        double skew = 0;
        for (int round = 0; round < 4; round++) {
            List<Double> near = new ArrayList<>();
            for (double a : angles) {
                double signed = a > 90 ? a - 180 : a;
                if (Math.abs(signed - skew) <= ANGLE_TOLERANCE) near.add(signed);
            }
            if (near.size() < 20) return 0;
            skew = median(near.stream().mapToDouble(Double::doubleValue).toArray());
        }
        return skew;
    }

    /**
     * A group of linked letters as a chain: in a row on one line, long enough, and slanted by its own angle measured
     * from the page's own lines ({@code skew}), through the letters' centres, their feet and their tops.
     */
    static Chain chain(List<Letter> letters, List<Integer> group, double centre, double skew) {
        if (group.size() < MIN_CHAIN) return null;
        double mx = 0, my = 0, mf = 0, mt = 0;
        double[] sizes = new double[group.size()];
        for (int i = 0; i < group.size(); i++) {
            Letter l = letters.get(group.get(i));
            mx += l.x();
            my += l.y();
            mf += l.foot();
            mt += l.top();
            sizes[i] = l.size();
        }
        mx /= group.size();
        my /= group.size();
        mf /= group.size();
        mt /= group.size();
        double size = median(sizes);
        double th = Math.toRadians(centre);
        double ux = Math.cos(th), uy = -Math.sin(th); // along the bin's angle, on the image (y down)
        double[] across = new double[group.size()];
        double minAlong = Double.MAX_VALUE, maxAlong = -Double.MAX_VALUE;
        double cxx = 0, cyy = 0, cxy = 0, fyy = 0, fxy = 0, tyy = 0, txy = 0;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < group.size(); i++) {
            Letter l = letters.get(group.get(i));
            double dx = l.x() - mx, dy = l.y() - my;
            double along = dx * ux + dy * uy;
            across[i] = Math.abs(dx * uy - dy * ux);
            minAlong = Math.min(minAlong, along);
            maxAlong = Math.max(maxAlong, along);
            cxx += dx * dx;
            cyy += dy * dy;
            cxy -= dx * dy; // up is positive, as an angle is read
            double df = l.foot() - mf;
            fyy += df * df;
            fxy -= dx * df;
            double dt = l.top() - mt;
            tyy += dt * dt;
            txy -= dx * dt;
            minX = Math.min(minX, l.x());
            minY = Math.min(minY, l.y());
            maxX = Math.max(maxX, l.x());
            maxY = Math.max(maxY, l.y());
        }
        if (median(across) > LINE_RESIDUAL * size) return null;
        if (maxAlong - minAlong < (MIN_CHAIN - 1) * 0.6 * size) return null;
        double degrees = fromPageLines(cxx, cyy, cxy, skew);
        if (!slanted(degrees, MIN_DEGREES)) return null;
        // Tall, short and descending letters put their centres at different heights, so a few letters of one level word
        // can lean through their centres, and through their feet (descenders at one end) or their tops (tall letters at
        // one end); a level word stays level through one of the two. A slanted line leans through all three.
        if (!slanted(fromPageLines(cxx, fyy, fxy, skew), FEET_MIN_DEGREES)) return null;
        if (!slanted(fromPageLines(cxx, tyy, txy, skew), FEET_MIN_DEGREES)) return null;
        return new Chain(group.size(), size, degrees, minX, minY, maxX, maxY,
                mx, my, 0.5 * Math.atan2(2 * cxy, cxx - cyy));
    }

    /** The angle of a set of points' main line (from their spreads), in degrees from the page's own lines. */
    private static double fromPageLines(double xx, double yy, double xy, double skew) {
        double theta = Math.toDegrees(0.5 * Math.atan2(2 * xy, xx - yy)) - skew;
        return Math.abs(((theta + 90) % 180 + 180) % 180 - 90);
    }

    private static boolean slanted(double degrees, double bar) {
        return degrees >= bar && degrees <= 90 - bar;
    }

    private static int root(int[] parent, int a) {
        while (parent[a] != a) {
            parent[a] = parent[parent[a]];
            a = parent[a];
        }
        return a;
    }

    private static double median(double[] values) {
        double[] v = values.clone();
        Arrays.sort(v);
        int n = v.length;
        return n % 2 == 1 ? v[n / 2] : (v[n / 2 - 1] + v[n / 2]) / 2.0;
    }

    /** Every pair of letters within {@code radius} of each other, once. */
    private static void neighbours(List<Letter> letters, double radius, BiConsumer<Integer, Integer> pair) {
        Map<Long, List<Integer>> cells = new HashMap<>();
        for (int i = 0; i < letters.size(); i++) {
            Letter l = letters.get(i);
            cells.computeIfAbsent(key((long) Math.floor(l.x() / radius), (long) Math.floor(l.y() / radius)),
                    k -> new ArrayList<>()).add(i);
        }
        for (int i = 0; i < letters.size(); i++) {
            Letter l = letters.get(i);
            long cx = (long) Math.floor(l.x() / radius), cy = (long) Math.floor(l.y() / radius);
            for (long ox = -1; ox <= 1; ox++) {
                for (long oy = -1; oy <= 1; oy++) {
                    for (int j : cells.getOrDefault(key(cx + ox, cy + oy), List.of())) {
                        if (j <= i) continue;
                        Letter m = letters.get(j);
                        if (Math.hypot(m.x() - l.x(), m.y() - l.y()) <= radius) pair.accept(i, j);
                    }
                }
            }
        }
    }

    private static long key(long x, long y) {
        return (x << 32) ^ (y & 0xffffffffL);
    }

    /**
     * The page's letter-sized ink pieces: connected ink (grey under {@link #INK}, the 8 pixels around touching) of about
     * the page's usual letter height (the median height of plausible letters), not much wider than tall.
     */
    private static Letters letters(BufferedImage grey) {
        int w = grey.getWidth(), h = grey.getHeight();
        var raster = grey.getRaster();
        int[] label = new int[w * h];
        int[] stack = new int[w * h];
        List<int[]> pieces = new ArrayList<>(); // left, top, right, bottom, pixels
        List<double[]> centres = new ArrayList<>();
        int next = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int at = y * w + x;
                if (label[at] != 0 || raster.getSample(x, y, 0) >= INK) continue;
                next++;
                int top = 0;
                stack[top++] = at;
                label[at] = next;
                int minX = x, minY = y, maxX = x, maxY = y, count = 0;
                double sx = 0, sy = 0;
                while (top > 0) {
                    int p = stack[--top];
                    int px = p % w, py = p / w;
                    count++;
                    sx += px;
                    sy += py;
                    minX = Math.min(minX, px);
                    maxX = Math.max(maxX, px);
                    minY = Math.min(minY, py);
                    maxY = Math.max(maxY, py);
                    for (int oy = -1; oy <= 1; oy++) {
                        int ny = py + oy;
                        if (ny < 0 || ny >= h) continue;
                        for (int ox = -1; ox <= 1; ox++) {
                            int nx = px + ox;
                            if (nx < 0 || nx >= w) continue;
                            int q = ny * w + nx;
                            if (label[q] != 0 || raster.getSample(nx, ny, 0) >= INK) continue;
                            label[q] = next;
                            stack[top++] = q;
                        }
                    }
                }
                pieces.add(new int[] {minX, minY, maxX, maxY, count});
                centres.add(new double[] {sx / count, sy / count});
            }
        }
        List<Double> plausible = new ArrayList<>();
        for (int[] p : pieces) {
            int ph = p[3] - p[1] + 1, pw = p[2] - p[0] + 1;
            if (ph >= 6 && ph <= 80 && pw <= 3 * ph && p[4] >= 8) plausible.add((double) ph);
        }
        if (plausible.size() < 10) return new Letters(List.of(), 0);
        double usual = median(plausible.stream().mapToDouble(Double::doubleValue).toArray());
        List<Letter> letters = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            int[] p = pieces.get(i);
            int ph = p[3] - p[1] + 1, pw = p[2] - p[0] + 1;
            if (ph < 0.5 * usual || ph > 4.0 * usual || pw > 1.6 * ph || p[4] < 0.05 * ph * ph) continue;
            letters.add(new Letter(centres.get(i)[0], centres.get(i)[1], Math.max(ph, pw), p[3], p[1]));
        }
        return new Letters(letters, usual);
    }
}
