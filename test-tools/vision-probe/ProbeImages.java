import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Task 0153 test tool (not product code). Images for the vision probe:
 * <pre>
 *   render  in.pdf page longSide out.png      the page as the product renders it for vision (RGB, longer side in pixels)
 *   crop    page.png boxes.txt out-folder     each box (one "left top width height" line, 0-1) as crop-N.png, 3x larger
 *   mask    page.png boxes.txt out.png        the page with every box filled black (what a redaction would leave)
 *   overlay page.png boxes.txt out.png        the page with every box drawn in red (to look at)
 *   band    page.png from to out.png          rows from..to (0-1 of the height), full width, unscaled (task 0213: the
 *                                             product's halves, VisionModelAdapter.Half, are such sub-images)
 *   covers  original.png finished.png         task 0215: the finished page's covers (black where the original is
 *                                             not), one "left top width height" line each (0-1), top to bottom
 *   trap    original.png finished.png k out.png  task 0215: the finished page with cover k put back from the original
 *                                             (a value left uncovered on purpose); prints the cover's box
 * </pre>
 * Run with PDFBox on the class path: java -cp &lt;pdfbox jars&gt; ProbeImages.java render ...
 */
public class ProbeImages {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "render" -> render(new File(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]), new File(args[4]));
            case "crop" -> crop(ImageIO.read(new File(args[1])), boxes(new File(args[2])), new File(args[3]));
            case "mask" -> draw(ImageIO.read(new File(args[1])), boxes(new File(args[2])), new File(args[3]), true);
            case "overlay" -> draw(ImageIO.read(new File(args[1])), boxes(new File(args[2])), new File(args[3]), false);
            case "band" -> band(ImageIO.read(new File(args[1])), Double.parseDouble(args[2]), Double.parseDouble(args[3]),
                    new File(args[4]));
            case "covers" -> {
                for (int[] c : covers(ImageIO.read(new File(args[1])), ImageIO.read(new File(args[2])))) {
                    System.out.println(line(c, ImageIO.read(new File(args[2]))));
                }
            }
            case "trap" -> trap(ImageIO.read(new File(args[1])), ImageIO.read(new File(args[2])), Integer.parseInt(args[3]),
                    new File(args[4]));
            default -> throw new IllegalArgumentException("unknown mode " + args[0]);
        }
    }

    /** The same call as PdfPageImageAdapter.render: DPI from the crop box's longer side. */
    static void render(File pdf, int page, int longSide, File out) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDRectangle box = document.getPage(page - 1).getCropBox();
            float longPoints = Math.max(1f, Math.max(box.getWidth(), box.getHeight()));
            BufferedImage image = new PDFRenderer(document)
                    .renderImageWithDPI(page - 1, longSide * 72f / longPoints, ImageType.RGB);
            ImageIO.write(image, "png", out);
            System.out.println(image.getWidth() + " " + image.getHeight());
        }
    }

    /** Task 0213: a band of the page's rows, full width, as the product's halves (no margin, no scaling). */
    static void band(BufferedImage image, double from, double to, File out) throws Exception {
        int top = (int) Math.floor(from * image.getHeight());
        int rows = Math.min(image.getHeight(), (int) Math.ceil(to * image.getHeight())) - top;
        BufferedImage part = image.getSubimage(0, top, image.getWidth(), rows);
        BufferedImage copy = new BufferedImage(part.getWidth(), part.getHeight(), BufferedImage.TYPE_INT_RGB);
        copy.getGraphics().drawImage(part, 0, 0, null);
        ImageIO.write(copy, "png", out);
        System.out.println(copy.getWidth() + " " + copy.getHeight());
    }

    private static final int CELL = 4;

    private static boolean dark(int rgb) {
        return ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255) < 120;
    }

    /**
     * Task 0215: the covers a finished page has and its original has not: cells of CELL px mostly black on the finished
     * page and mostly not on the original, joined when they touch; boxes of at least 3 x 2 cells, top to bottom.
     */
    static List<int[]> covers(BufferedImage original, BufferedImage finished) {
        // The two renders may differ by a pixel (rounding of the page size): the area both have is compared.
        if (Math.abs(original.getWidth() - finished.getWidth()) > 2 || Math.abs(original.getHeight() - finished.getHeight()) > 2) {
            throw new IllegalArgumentException("sizes differ");
        }
        int cw = Math.min(original.getWidth(), finished.getWidth()) / CELL;
        int ch = Math.min(original.getHeight(), finished.getHeight()) / CELL;
        boolean[][] on = new boolean[ch][cw];
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                int f = 0, o = 0;
                for (int dy = 0; dy < CELL; dy++) {
                    for (int dx = 0; dx < CELL; dx++) {
                        if (dark(finished.getRGB(x * CELL + dx, y * CELL + dy))) f++;
                        if (dark(original.getRGB(x * CELL + dx, y * CELL + dy))) o++;
                    }
                }
                on[y][x] = f >= CELL * CELL * 0.9 && o <= CELL * CELL * 0.6;
            }
        }
        boolean[][] seen = new boolean[ch][cw];
        List<int[]> found = new ArrayList<>();
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                if (!on[y][x] || seen[y][x]) continue;
                int x0 = x, x1 = x, y0 = y, y1 = y;
                java.util.ArrayDeque<int[]> todo = new java.util.ArrayDeque<>();
                todo.add(new int[]{x, y});
                seen[y][x] = true;
                while (!todo.isEmpty()) {
                    int[] c = todo.poll();
                    x0 = Math.min(x0, c[0]); x1 = Math.max(x1, c[0]); y0 = Math.min(y0, c[1]); y1 = Math.max(y1, c[1]);
                    for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int nx = c[0] + d[0], ny = c[1] + d[1];
                        if (nx < 0 || ny < 0 || nx >= cw || ny >= ch || seen[ny][nx] || !on[ny][nx]) continue;
                        seen[ny][nx] = true;
                        todo.add(new int[]{nx, ny});
                    }
                }
                if (x1 - x0 + 1 >= 3 && y1 - y0 + 1 >= 2) {
                    found.add(new int[]{x0 * CELL, y0 * CELL, (x1 - x0 + 1) * CELL, (y1 - y0 + 1) * CELL});
                }
            }
        }
        found.sort(java.util.Comparator.comparingInt((int[] c) -> c[1]).thenComparingInt(c -> c[0]));
        return found;
    }

    private static String line(int[] c, BufferedImage image) {
        return String.format(java.util.Locale.ROOT, "%.4f %.4f %.4f %.4f", c[0] / (double) image.getWidth(),
                c[1] / (double) image.getHeight(), c[2] / (double) image.getWidth(), c[3] / (double) image.getHeight());
    }

    /** Task 0215: cover k put back from the original (with a 3 px margin): one value left uncovered on purpose. */
    static void trap(BufferedImage original, BufferedImage finished, int k, File out) throws Exception {
        List<int[]> all = covers(original, finished);
        int[] c = all.get(k);
        BufferedImage copy = new BufferedImage(finished.getWidth(), finished.getHeight(), BufferedImage.TYPE_INT_RGB);
        copy.getGraphics().drawImage(finished, 0, 0, null);
        int x0 = Math.max(0, c[0] - 3), y0 = Math.max(0, c[1] - 3);
        int x1 = Math.min(Math.min(finished.getWidth(), original.getWidth()), c[0] + c[2] + 3);
        int y1 = Math.min(Math.min(finished.getHeight(), original.getHeight()), c[1] + c[3] + 3);
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) copy.setRGB(x, y, original.getRGB(x, y));
        }
        ImageIO.write(copy, "png", out);
        System.out.println(line(c, finished));
    }

    static List<double[]> boxes(File file) throws Exception {
        List<double[]> list = new ArrayList<>();
        for (String line : Files.readAllLines(file.toPath())) {
            if (line.isBlank()) continue;
            String[] p = line.trim().split("\\s+");
            list.add(new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                    Double.parseDouble(p[3])});
        }
        return list;
    }

    static int[] pixels(BufferedImage image, double[] b) {
        int x = (int) Math.floor(b[0] * image.getWidth());
        int y = (int) Math.floor(b[1] * image.getHeight());
        int w = Math.max(1, (int) Math.ceil(b[2] * image.getWidth()));
        int h = Math.max(1, (int) Math.ceil(b[3] * image.getHeight()));
        w = Math.min(w, image.getWidth() - x);
        h = Math.min(h, image.getHeight() - y);
        return new int[]{x, y, Math.max(1, w), Math.max(1, h)};
    }

    static void crop(BufferedImage image, List<double[]> boxes, File folder) throws Exception {
        folder.mkdirs();
        for (int i = 0; i < boxes.size(); i++) {
            int[] p = pixels(image, boxes.get(i));
            BufferedImage part = image.getSubimage(p[0], p[1], p[2], p[3]);
            // A white margin and 3x size, so OCR reads a tight box as well as it can.
            BufferedImage big = new BufferedImage(p[2] * 3 + 40, p[3] * 3 + 40, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = big.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, big.getWidth(), big.getHeight());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(part, 20, 20, p[2] * 3, p[3] * 3, null);
            g.dispose();
            ImageIO.write(big, "png", new File(folder, "crop-" + i + ".png"));
        }
    }

    static void draw(BufferedImage image, List<double[]> boxes, File out, boolean fill) throws Exception {
        Graphics2D g = image.createGraphics();
        g.setStroke(new BasicStroke(3));
        for (double[] b : boxes) {
            int[] p = pixels(image, b);
            if (fill) {
                g.setColor(Color.BLACK);
                g.fillRect(p[0], p[1], p[2], p[3]);
            } else {
                g.setColor(Color.RED);
                g.drawRect(p[0], p[1], p[2], p[3]);
            }
        }
        g.dispose();
        ImageIO.write(image, "png", out);
    }
}
