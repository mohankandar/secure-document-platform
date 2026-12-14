import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Task 0156 test tool (v7, the case-field check). Writes one document of the v7 set from a text file: its lines, pages
 * apart at a line "---". "typed" pages carry PDF text (read from the PDF itself); "scan" pages are a picture of the text
 * only (LexaVault reads them with OCR, so the check treats them as scans). Made-up values only.
 *
 * Run with PDFBox on the class path:  java -cp <pdfbox jars> MakeFieldCheckPdf.java out.pdf typed|scan lines.txt
 */
public class MakeFieldCheckPdf {
    private static final float MARGIN = 72;
    private static final float LEADING = 20;
    private static final int DPI = 200;

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !(args[1].equals("typed") || args[1].equals("scan"))) {
            System.err.println("usage: MakeFieldCheckPdf out.pdf typed|scan lines.txt");
            System.exit(2);
        }
        List<List<String>> pages = new ArrayList<>();
        List<String> page = new ArrayList<>();
        for (String line : Files.readAllLines(new File(args[2]).toPath(), StandardCharsets.UTF_8)) {
            if (line.equals("---")) {
                pages.add(page);
                page = new ArrayList<>();
            } else {
                page.add(line);
            }
        }
        pages.add(page);
        try (PDDocument document = new PDDocument()) {
            for (List<String> lines : pages) {
                PDPage pdfPage = new PDPage(PDRectangle.LETTER);
                document.addPage(pdfPage);
                try (PDPageContentStream content = new PDPageContentStream(document, pdfPage)) {
                    if (args[1].equals("typed")) typed(content, lines);
                    else scan(document, content, lines);
                }
            }
            document.save(new File(args[0]));
        }
    }

    private static void typed(PDPageContentStream content, List<String> lines) throws Exception {
        content.beginText();
        content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
        content.newLineAtOffset(MARGIN, PDRectangle.LETTER.getHeight() - MARGIN);
        for (String line : lines) {
            content.showText(line);
            content.newLineAtOffset(0, -LEADING);
        }
        content.endText();
    }

    /** A picture of the page at 200 dpi, a little grey and a little turned, as a flatbed scan; no text layer. */
    private static void scan(PDDocument document, PDPageContentStream content, List<String> lines) throws Exception {
        float scale = DPI / 72f;
        int width = Math.round(PDRectangle.LETTER.getWidth() * scale);
        int height = Math.round(PDRectangle.LETTER.getHeight() * scale);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(246, 245, 240));
        g.fillRect(0, 0, width, height);
        g.rotate(Math.toRadians(0.4), width / 2.0, height / 2.0);
        g.setColor(new Color(30, 30, 30));
        g.setFont(new Font(Font.SERIF, Font.PLAIN, Math.round(12 * scale)));
        float y = MARGIN * scale;
        for (String line : lines) {
            g.drawString(line, MARGIN * scale, y);
            y += LEADING * scale;
        }
        g.dispose();
        PDImageXObject picture = LosslessFactory.createFromImage(document, image);
        content.drawImage(picture, 0, 0, PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight());
    }
}
