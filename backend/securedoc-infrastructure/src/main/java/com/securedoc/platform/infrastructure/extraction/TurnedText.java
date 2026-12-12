package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Task 0300 (design chat 9 Dec 04:35; B's trap: an SSN in a margin note turned 90° on a typed page was kept). PDFBox's
 * text stripper writes turned text one or two characters per line, so a label and its number turned with the page's
 * margin are never words on a line: the rules, the AI and the verification of the redacted copy cannot see them.
 *
 * <p>This reads the page's turned glyphs again as words. A glyph is turned when the direction of its baseline on the
 * page is at least {@value #TURNED_DEGREES}° away from upright. The turned glyphs are grouped by their angle (to the
 * nearest degree); each group is set upright (its glyph origins turned back by the angle), sorted into lines and words in
 * that upright frame, and written as lines of text. Each character's box is the glyph's own box on the page (its four
 * corners turned with it), so a cover lands on the turned text where it is printed.</p>
 *
 * <p>Pages that are themselves turned (a /Rotate entry) are read as they are shown: the page's turn is taken away
 * from each glyph's angle first. The text is never logged.</p>
 */
public final class TurnedText {

    /** At least this far from upright, a glyph is read here (below it, the ordinary reading keeps words together). */
    static final double TURNED_DEGREES = 5.0;

    /** What was read: the lines (joined by '\n') and one span per visible character, offsets into {@code text}. */
    record Lines(String text, List<TextSpan> spans) {
        static final Lines NONE = new Lines("", List.of());

        boolean isEmpty() {
            return text.isEmpty();
        }
    }

    private TurnedText() {
    }

    /** The turned text of one page (1-based), or {@link Lines#NONE}. */
    static Lines read(PDDocument document, int pageNumber) throws IOException {
        PDPage page = document.getPage(pageNumber - 1);
        Collector collector = new Collector();
        collector.setStartPage(pageNumber);
        collector.setEndPage(pageNumber);
        collector.getText(document);
        if (collector.glyphs.isEmpty()) return Lines.NONE;
        return write(collector.glyphs, page);
    }

    /** Task 0300: the turned text of one page (1-based) as lines, for a check that needs the words only; never logged. */
    public static String textOf(PDDocument document, int pageNumber) throws IOException {
        return read(document, pageNumber).text();
    }

    /** One glyph: its origin and corners in the page's user space, its angle in degrees, its size and its text. */
    record Glyph(String text, double x, double y, double angle, double advance, double size) {
    }

    /** The glyphs of a page, as the stripper meets them; only turned ones are kept. */
    private static final class Collector extends PDFTextStripper {
        private final List<Glyph> glyphs = new ArrayList<>();
        private int pageTurn;

        Collector() {
            super();
        }

        @Override
        protected void startPage(PDPage page) throws IOException {
            pageTurn = page.getRotation();
            super.startPage(page);
        }

        @Override
        protected void processTextPosition(TextPosition text) {
            String unicode = text.getUnicode();
            if (unicode == null || unicode.isEmpty()) return;
            Matrix m = text.getTextMatrix();
            double angle = Math.toDegrees(Math.atan2(m.getShearY(), m.getScaleX()));
            if (!turned(text, pageTurn)) return;
            double size = Math.hypot(m.getScaleX(), m.getShearY());
            double advance = text.getWidthDirAdj();
            if (!(size > 0) || !(advance >= 0)) return;
            glyphs.add(new Glyph(unicode, m.getTranslateX(), m.getTranslateY(), angle, advance, size));
        }
    }

    /**
     * The glyph is turned: the direction of its baseline, as the page is shown (its /Rotate taken away), is at least
     * {@value #TURNED_DEGREES}° from upright. Task 0324 part 2: the ordinary reading leaves such glyphs to this one.
     */
    static boolean turned(TextPosition text, int pageTurn) {
        Matrix m = text.getTextMatrix();
        double shown = normalize(Math.toDegrees(Math.atan2(m.getShearY(), m.getScaleX())) - pageTurn);
        return !(shown < TURNED_DEGREES || shown > 360 - TURNED_DEGREES);
    }

    /** Degrees in [0, 360). */
    static double normalize(double degrees) {
        double d = degrees % 360.0;
        return d < 0 ? d + 360.0 : d;
    }

    /** The glyphs as lines of words, grouped by angle, each group read upright. */
    static Lines write(List<Glyph> glyphs, PDPage page) {
        PDRectangle box = page.getMediaBox();
        double width = box.getWidth();
        double height = box.getHeight();
        if (!(width > 0) || !(height > 0)) return Lines.NONE;
        Map<Long, List<Glyph>> byAngle = new LinkedHashMap<>();
        for (Glyph g : glyphs) byAngle.computeIfAbsent(Math.round(normalize(g.angle())), a -> new ArrayList<>()).add(g);

        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Map.Entry<Long, List<Glyph>> group : byAngle.entrySet()) {
            double radians = Math.toRadians(group.getKey());
            double cos = Math.cos(radians);
            double sin = Math.sin(radians);
            List<Placed> placed = new ArrayList<>();
            for (Glyph g : group.getValue()) {
                double along = g.x() * cos + g.y() * sin;
                double up = -g.x() * sin + g.y() * cos;
                placed.add(new Placed(g, along, up));
            }
            for (List<Placed> line : lines(placed)) {
                if (text.length() > 0) text.append('\n');
                Placed previous = null;
                for (Placed p : line) {
                    if (previous != null && p.along() - (previous.along() + previous.glyph().advance())
                            > 0.25 * Math.max(p.glyph().size(), previous.glyph().size())) {
                        text.append(' ');
                    }
                    int start = text.length();
                    text.append(p.glyph().text());
                    if (!p.glyph().text().isBlank()) {
                        TextSpan span = span(p.glyph(), cos, sin, box, start, text.length());
                        if (span != null) spans.add(span);
                    }
                    previous = p;
                }
            }
        }
        return text.length() == 0 ? Lines.NONE : new Lines(text.toString(), List.copyOf(spans));
    }

    private record Placed(Glyph glyph, double along, double up) {
    }

    /** Lines from the top of the upright frame down; a glyph joins a line whose baseline is within half its size. */
    private static List<List<Placed>> lines(List<Placed> placed) {
        List<Placed> sorted = new ArrayList<>(placed);
        sorted.sort(Comparator.comparingDouble(Placed::up).reversed().thenComparingDouble(Placed::along));
        List<List<Placed>> lines = new ArrayList<>();
        List<Placed> current = null;
        double baseline = 0;
        for (Placed p : sorted) {
            if (current == null || Math.abs(p.up() - baseline) > 0.5 * p.glyph().size()) {
                current = new ArrayList<>();
                lines.add(current);
                baseline = p.up();
            }
            current.add(p);
        }
        for (List<Placed> line : lines) line.sort(Comparator.comparingDouble(Placed::along));
        return lines;
    }

    /**
     * The glyph's box on the page, normalized with a top-left origin as the ordinary reading's spans: the four corners
     * of the glyph (baseline from its origin along its advance, up by its size, a fifth below the baseline) turned with
     * it, and the box around them.
     */
    private static TextSpan span(Glyph g, double cos, double sin, PDRectangle box, int start, int end) {
        double descent = 0.2 * g.size();
        double rise = 0.8 * g.size();
        double[][] corners = {
                {0, -descent}, {g.advance(), -descent}, {0, rise}, {g.advance(), rise}};
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (double[] c : corners) {
            double x = g.x() + c[0] * cos - c[1] * sin;
            double y = g.y() + c[0] * sin + c[1] * cos;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        double w = box.getWidth();
        double h = box.getHeight();
        // The stripper's glyph origins are already relative to the shown box's lower left (PDFBox moves them there).
        double left = clamp(minX / w);
        double right = clamp(maxX / w);
        double top = clamp((h - maxY) / h);
        double bottom = clamp((h - minY) / h);
        if (right <= left || bottom <= top) return null;
        return new TextSpan(start, end, left, top, right - left, bottom - top);
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : Math.min(1, v);
    }
}
