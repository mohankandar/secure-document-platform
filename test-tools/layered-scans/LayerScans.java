import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.LayerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.util.Matrix;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;

/**
 * Task 0209 (design chat 4 Dec 13:24): builds a test set of scans that carry their own searchable text layer, as a
 * scanner's or ocrmypdf's output does. Every page of a set's PDFs that has no text of its own keeps its image unchanged
 * and gets Tesseract's invisible text (a text-only PDF of the page rendered at 300 dpi, drawn over the page). Pages with
 * text of their own, other files (manifests) and the folder layout are copied as they are, so the set's expected file
 * still fits.
 *
 * <p>Run (PDFBox 3.0.8 from the local Maven repository; the Tesseract command line on the path):
 * {@code java -cp <pdfbox;fontbox;pdfbox-io;commons-logging jars> LayerScans.java <set folder> <new set folder>}.
 * Prints one line per PDF: pages layered, pages left (text of their own, or turned). Synthetic test files only.
 */
public class LayerScans {

    private static final int DPI = 300;
    /** A page with fewer letters and digits of its own than this is a scan. */
    private static final int OWN_TEXT = 20;

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("STOPPED: give the set folder and the new set folder");
            System.exit(2);
        }
        Path from = Path.of(args[0]);
        Path to = Path.of(args[1]);
        if (Files.exists(to)) {
            System.err.println("STOPPED: " + to + " exists; name a new folder");
            System.exit(2);
        }
        Path work = Files.createTempDirectory("layer-scans");
        try {
            copy(from, to, work);
        } finally {
            try (var files = Files.walk(work)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void copy(Path from, Path to, Path work) throws Exception {
        Files.createDirectories(to);
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(from)) {
            for (Path entry : entries) {
                Path target = to.resolve(entry.getFileName().toString());
                if (Files.isDirectory(entry)) {
                    copy(entry, target, work);
                } else if (entry.getFileName().toString().toLowerCase().endsWith(".pdf")) {
                    layer(entry, target, work);
                } else {
                    Files.copy(entry, target, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }

    private static void layer(Path pdf, Path target, Path work) throws Exception {
        int layered = 0;
        int left = 0;
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            PDFRenderer renderer = new PDFRenderer(doc);
            PDFTextStripper stripper = new PDFTextStripper();
            LayerUtility layers = new LayerUtility(doc);
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                PDPage page = doc.getPage(i);
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                String own = stripper.getText(doc).replaceAll("[^\\p{L}\\p{N}]", "");
                if (own.length() >= OWN_TEXT || page.getRotation() % 360 != 0) {
                    left++;
                    continue;
                }
                BufferedImage image = renderer.renderImageWithDPI(i, DPI, ImageType.RGB);
                Path png = work.resolve("page.png");
                ImageIO.write(image, "png", png.toFile());
                Path base = work.resolve("page");
                Files.deleteIfExists(work.resolve("page.pdf"));
                tesseract(png, base);
                try (PDDocument text = Loader.loadPDF(work.resolve("page.pdf").toFile())) {
                    PDFormXObject form = layers.importPageAsForm(text, 0);
                    PDRectangle box = page.getCropBox();
                    PDRectangle formBox = form.getBBox();
                    try (PDPageContentStream content = new PDPageContentStream(doc, page,
                            PDPageContentStream.AppendMode.APPEND, true, true)) {
                        content.saveGraphicsState();
                        content.transform(new Matrix((float) (box.getWidth() / formBox.getWidth()), 0, 0,
                                (float) (box.getHeight() / formBox.getHeight()), box.getLowerLeftX(),
                                box.getLowerLeftY()));
                        content.drawForm(form);
                        content.restoreGraphicsState();
                    }
                }
                layered++;
            }
            doc.save(target.toFile());
        }
        System.out.println(pdf.getParent().getFileName() + "/" + pdf.getFileName() + ": layered " + layered
                + ", left " + left);
    }

    private static void tesseract(Path png, Path base) throws IOException, InterruptedException {
        Process p = new ProcessBuilder("tesseract", png.toString(), base.toString(), "--dpi", String.valueOf(DPI),
                "-c", "textonly_pdf=1", "pdf").redirectErrorStream(true).redirectOutput(
                ProcessBuilder.Redirect.DISCARD).start();
        if (!p.waitFor(120, TimeUnit.SECONDS) || p.exitValue() != 0) {
            p.destroyForcibly();
            throw new IOException("tesseract failed on " + png);
        }
        if (!new File(base + ".pdf").isFile()) throw new IOException("tesseract wrote no PDF for " + png);
    }
}
