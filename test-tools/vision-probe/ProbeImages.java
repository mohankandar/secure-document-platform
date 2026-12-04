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
