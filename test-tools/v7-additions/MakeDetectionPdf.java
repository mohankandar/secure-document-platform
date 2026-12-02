import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0166 test tool (v7 additions, detection). Writes one document from a text file and records where each marked
 * value stands on its page, so the expected file can carry a box per value (box accuracy).
 *
 * Input lines: "---" starts a new page; "{{id:value}}" marks a value (the marker is not printed); "@@marks" draws marks
 * no one can read (a scribble) where it stands; a line "@sign" or "@initials" draws a signature or initials; a line
 * "@image a|b|c" draws a picture holding those lines of text; a line starting "@mono " is printed in a fixed-width font
 * (an MRZ line). Modes: typed (PDF text), scan (a picture, 0.4 degrees turned), skew (3 degrees), photo (smaller, 5
 * degrees, darker, soft). Made-up values only.
 *
 *   java -cp <pdfbox jars> MakeDetectionPdf.java out.pdf typed|scan|skew|photo lines.txt marks.json seed
 *
 * marks.json: [{"id": "...", "page": 1, "box": [left, top, width, height]}], page shares from the top left.
 */
public class MakeDetectionPdf {
    private static final float W = PDRectangle.LETTER.getWidth();
    private static final float H = PDRectangle.LETTER.getHeight();
    private static final float MARGIN = 72;
    private static final float LEADING = 20;
    private static final float SIZE = 12;
    private static final int DPI = 200;
    private static final Pattern MARK = Pattern.compile("\\{\\{([A-Za-z0-9_-]+):(.*?)}}");

    private record Mark(String id, int start, int end) {
    }

    private record Line(String text, List<Mark> marks, boolean mono, String directive) {
    }

    private static final List<String> OUT = new ArrayList<>();
    private static Random random;

    public static void main(String[] args) throws Exception {
        if (args.length != 5) {
            System.err.println("usage: MakeDetectionPdf out.pdf typed|scan|skew|photo lines.txt marks.json seed");
            System.exit(2);
        }
        String mode = args[1];
        random = new Random(Long.parseLong(args[4]));
        List<List<Line>> pages = new ArrayList<>();
        List<Line> page = new ArrayList<>();
        for (String raw : Files.readAllLines(new File(args[2]).toPath(), StandardCharsets.UTF_8)) {
            if (raw.equals("---")) {
                pages.add(page);
                page = new ArrayList<>();
            } else {
                page.add(parse(raw));
            }
        }
        pages.add(page);
        try (PDDocument document = new PDDocument()) {
            for (int p = 0; p < pages.size(); p++) {
                PDPage pdfPage = new PDPage(PDRectangle.LETTER);
                document.addPage(pdfPage);
                try (PDPageContentStream content = new PDPageContentStream(document, pdfPage)) {
                    if (mode.equals("typed")) typed(document, content, pages.get(p), p + 1);
                    else picture(document, content, pages.get(p), p + 1, mode);
                }
            }
            document.save(new File(args[0]));
        }
        Files.writeString(new File(args[3]).toPath(), "[" + String.join(",\n", OUT) + "]\n", StandardCharsets.UTF_8);
    }

    private static Line parse(String raw) {
        if (raw.equals("@sign") || raw.equals("@initials") || raw.startsWith("@image ")) {
            return new Line(raw, List.of(), false, raw.startsWith("@image ") ? "image" : raw.substring(1));
        }
        boolean mono = raw.startsWith("@mono ");
        String text = mono ? raw.substring(6) : raw;
        StringBuilder plain = new StringBuilder();
        List<Mark> marks = new ArrayList<>();
        Matcher m = MARK.matcher(text);
        int at = 0;
        while (m.find()) {
            plain.append(text, at, m.start());
            int start = plain.length();
            plain.append(m.group(2));
            marks.add(new Mark(m.group(1), start, plain.length()));
            at = m.end();
        }
        plain.append(text.substring(at));
        return new Line(plain.toString(), marks, mono, null);
    }

    private static void record(String id, int page, double l, double t, double w, double h) {
        OUT.add(String.format(Locale.ROOT, "{\"id\": \"%s\", \"page\": %d, \"box\": [%.4f, %.4f, %.4f, %.4f]}",
                id, page, l, t, w, h));
    }

    // ---------------------------------------------------------------------------------------------------- typed

    private static void typed(PDDocument document, PDPageContentStream content, List<Line> lines, int page)
            throws Exception {
        PDType1Font sans = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDType1Font mono = new PDType1Font(Standard14Fonts.FontName.COURIER);
        float y = H - MARGIN;
        for (Line line : lines) {
            if (line.directive() != null) {
                y = typedDirective(document, content, line, y);
                continue;
            }
            PDType1Font font = line.mono() ? mono : sans;
            String[] parts = line.text().split("@@marks", -1);
            float x = MARGIN;
            for (int i = 0; i < parts.length; i++) {
                if (!parts[i].isEmpty()) {
                    content.beginText();
                    content.setFont(font, SIZE);
                    content.newLineAtOffset(x, y);
                    content.showText(parts[i]);
                    content.endText();
                }
                x += font.getStringWidth(parts[i]) / 1000 * SIZE;
                if (i < parts.length - 1) {
                    scribbleTyped(content, x + 4, y + 4, 80);
                    x += 90;
                }
            }
            for (Mark m : line.marks()) {
                String before = line.text().substring(0, m.start()).replace("@@marks", "");
                float left = MARGIN + font.getStringWidth(before) / 1000 * SIZE;
                float width = font.getStringWidth(line.text().substring(m.start(), m.end())) / 1000 * SIZE;
                record(m.id(), page, left / W, (H - y - SIZE * 0.8) / H, width / W, SIZE * 1.05 / H);
            }
            y -= LEADING;
        }
    }

    private static float typedDirective(PDDocument document, PDPageContentStream content, Line line, float y)
            throws Exception {
        switch (line.directive()) {
            case "sign" -> {
                scribbleTyped(content, MARGIN, y, 160);
                return y - LEADING * 2;
            }
            case "initials" -> {
                scribbleTyped(content, MARGIN, y, 40);
                return y - LEADING * 1.5f;
            }
            default -> {
                String[] texts = line.text().substring(7).split("\\|");
                BufferedImage image = textImage(texts);
                PDImageXObject picture = LosslessFactory.createFromImage(document, image);
                float h = texts.length * LEADING + 10;
                float w = W - 2 * MARGIN;
                content.drawImage(picture, MARGIN, y - h + SIZE, w, h);
                return y - h - LEADING / 2;
            }
        }
    }

    /** Handwriting-like strokes: a signature, initials, or marks over a field that no one can read. */
    private static void scribbleTyped(PDPageContentStream content, float x, float y, float width) throws Exception {
        content.setStrokingColor(0.1f, 0.1f, 0.35f);
        content.setLineWidth(1.2f);
        content.moveTo(x, y);
        for (float dx = 6; dx <= width; dx += 6) {
            content.lineTo(x + dx, y + (random.nextFloat() - 0.5f) * 12);
        }
        content.stroke();
    }

    private static BufferedImage textImage(String[] texts) {
        float scale = DPI / 72f;
        int w = Math.round((W - 2 * MARGIN) * scale);
        int h = Math.round((texts.length * LEADING + 10) * scale);
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(236, 240, 246));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(20, 20, 60));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.round(11 * scale)));
        for (int i = 0; i < texts.length; i++) g.drawString(texts[i], 8 * scale, (i + 1) * LEADING * scale);
        g.dispose();
        return image;
    }

    // -------------------------------------------------------------------------------------------------- pictures

    private static void picture(PDDocument document, PDPageContentStream content, List<Line> lines, int page,
                                String mode) throws Exception {
        float scale = DPI / 72f;
        int width = Math.round(W * scale);
        int height = Math.round(H * scale);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        boolean photo = mode.equals("photo");
        g.setColor(photo ? new Color(120, 112, 100) : new Color(246, 245, 240));
        g.fillRect(0, 0, width, height);
        AffineTransform t = new AffineTransform();
        switch (mode) {
            case "scan" -> t.rotate(Math.toRadians(0.4), width / 2.0, height / 2.0);
            case "skew" -> t.rotate(Math.toRadians(3), width / 2.0, height / 2.0);
            case "photo" -> {
                t.translate(width * 0.12, height * 0.10);
                t.rotate(Math.toRadians(-5), width * 0.38, height * 0.40);
                t.scale(0.78, 0.78);
            }
            default -> throw new IllegalArgumentException("mode " + mode);
        }
        g.transform(t);
        if (photo) {
            g.setColor(new Color(232, 228, 214));
            g.fillRect(0, 0, width, height);
        }
        Font sans = new Font(Font.SERIF, Font.PLAIN, Math.round(SIZE * scale));
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, Math.round(SIZE * scale));
        float y = MARGIN * scale;
        for (Line line : lines) {
            if (line.directive() != null) {
                y = pictureDirective(g, line, y, scale);
                continue;
            }
            g.setFont(line.mono() ? mono : sans);
            g.setColor(new Color(30, 30, 30));
            FontMetrics fm = g.getFontMetrics();
            String[] parts = line.text().split("@@marks", -1);
            float x = MARGIN * scale;
            for (int i = 0; i < parts.length; i++) {
                g.drawString(parts[i], x, y);
                x += fm.stringWidth(parts[i]);
                if (i < parts.length - 1) {
                    scribblePicture(g, x + 4 * scale, y - 4 * scale, 80 * scale);
                    x += 90 * scale;
                }
            }
            for (Mark m : line.marks()) {
                String before = line.text().substring(0, m.start()).replace("@@marks", "");
                double left = MARGIN * scale + fm.stringWidth(before);
                double w = fm.stringWidth(line.text().substring(m.start(), m.end()));
                recordTransformed(m.id(), page, t, left, y - fm.getAscent(), w, fm.getAscent() + fm.getDescent(),
                        width, height);
            }
            y += LEADING * scale;
        }
        g.dispose();
        if (photo) image = new ConvolveOp(new Kernel(3, 3, new float[] {
                1 / 16f, 2 / 16f, 1 / 16f, 2 / 16f, 4 / 16f, 2 / 16f, 1 / 16f, 2 / 16f, 1 / 16f}), ConvolveOp.EDGE_NO_OP, null)
                .filter(image, null);
        PDImageXObject picture = LosslessFactory.createFromImage(document, image);
        content.drawImage(picture, 0, 0, W, H);
    }

    private static float pictureDirective(Graphics2D g, Line line, float y, float scale) {
        switch (line.directive()) {
            case "sign" -> {
                scribblePicture(g, MARGIN * scale, y, 160 * scale);
                return y + LEADING * 2 * scale;
            }
            case "initials" -> {
                scribblePicture(g, MARGIN * scale, y, 40 * scale);
                return y + LEADING * 1.5f * scale;
            }
            default -> {
                String[] texts = line.text().substring(7).split("\\|");
                BufferedImage image = textImage(texts);
                g.drawImage(image, Math.round(MARGIN * scale), Math.round(y - SIZE * scale), null);
                return y + image.getHeight() + LEADING * scale / 2;
            }
        }
    }

    private static void scribblePicture(Graphics2D g, float x, float y, float width) {
        g.setColor(new Color(25, 25, 90));
        g.setStroke(new BasicStroke(2.5f));
        float px = x;
        float py = y;
        for (float dx = 12; dx <= width; dx += 12) {
            float nx = x + dx;
            float ny = y + (random.nextFloat() - 0.5f) * 24;
            g.drawLine(Math.round(px), Math.round(py), Math.round(nx), Math.round(ny));
            px = nx;
            py = ny;
        }
    }

    /** The value's box after the picture's turn (and, for a photo, its shrink): the bounding box of its four corners. */
    private static void recordTransformed(String id, int page, AffineTransform t, double l, double top, double w,
                                          double h, int width, int height) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (double[] c : new double[][] {{l, top}, {l + w, top}, {l, top + h}, {l + w, top + h}}) {
            Point2D p = t.transform(new Point2D.Double(c[0], c[1]), null);
            minX = Math.min(minX, p.getX());
            minY = Math.min(minY, p.getY());
            maxX = Math.max(maxX, p.getX());
            maxY = Math.max(maxY, p.getY());
        }
        record(id, page, minX / width, minY / height, (maxX - minX) / width, (maxY - minY) / height);
    }
}
