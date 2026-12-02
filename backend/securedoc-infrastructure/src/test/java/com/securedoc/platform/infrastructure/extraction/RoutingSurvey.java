package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Task 0164: a measurement, not a test. With {@code -Dsurvey.dir=<folder of PDFs>} and {@code -Dsurvey.out=<csv>} it
 * routes every page with the product's router and writes one row per page: route, reasons, OCR mean and, for each
 * unexplained-ink region (as the router finds them on a scan), its size and how the OCR words over it scored. Without
 * the two settings it is skipped. Page numbers, counts and shapes only: no text.
 */
class RoutingSurvey {

    @Test
    void survey() throws Exception {
        String dir = System.getProperty("survey.dir");
        String out = System.getProperty("survey.out");
        Assumptions.assumeTrue(dir != null && out != null, "survey only");
        TesseractOcrProperties properties = new TesseractOcrProperties();
        TesseractOcrAdapter ocr = new TesseractOcrAdapter(properties);
        PageRouter router = new PageRouter(ocr, properties);
        List<Path> pdfs;
        try (Stream<Path> files = Files.walk(Path.of(dir))) {
            pdfs = files.filter(p -> p.toString().toLowerCase(Locale.ROOT).endsWith(".pdf")).sorted().toList();
        }
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(Path.of(out), StandardCharsets.UTF_8))) {
            w.println("file,page,path,reasons,ocr,words,lowWords,regions,writing0,writing20,writing30,writing50,unsure,detail");
            for (Path pdf : pdfs) {
                try (PDDocument doc = Loader.loadPDF(new File(pdf.toString()))) {
                    PDFRenderer renderer = new PDFRenderer(doc);
                    for (int i = 0; i < doc.getNumberOfPages(); i++) {
                        BufferedImage image = renderer.renderImageWithDPI(i, properties.getRenderDpi(), ImageType.RGB);
                        OcrPort.OcrPageOutput read = ocr.recognize(new OcrPort.OcrPageInput(i + 1, png(image),
                                "image/png", image.getWidth(), image.getHeight()));
                        PageRoute route = router.route(doc, renderer, i, read, true, 0.85);
                        List<PageRouter.Word> words = new ArrayList<>();
                        for (OcrPort.OcrTextSpan s : read.spans()) {
                            words.add(new PageRouter.Word(read.text().substring(s.startOffset(), s.endOffset()),
                                    s.left(), s.top(), s.width(), s.height(), s.confidence()));
                        }
                        List<PageRouter.Word> explaining = words.stream()
                                .filter(PageRouter::explains).toList();
                        List<double[]> pictures = PageRouter.pictureRegions(
                                renderer.renderImageWithDPI(i, PageRouter.PICTURE_DPI, ImageType.RGB));
                        BufferedImage gray = renderer.renderImageWithDPI(i, PageRouter.INK_DPI, ImageType.GRAY);
                        List<String> detail = new ArrayList<>();
                        for (PageRouter.Ink ink : PageRouter.inkRegions(gray, explaining, pictures)) {
                            double[] r = ink.box();
                            int over = 0;
                            double conf = 0;
                            for (PageRouter.Word x : words) {
                                double cx = x.left() + x.width() / 2, cy = x.top() + x.height() / 2;
                                if (cx >= r[0] && cx <= r[0] + r[2] && cy >= r[1] && cy <= r[1] + r[3]) {
                                    over++;
                                    conf += x.confidence();
                                }
                            }
                            detail.add(String.format(Locale.ROOT, "%.0fx%.0f@%.2f,%.2f w%d c%.2f %s L%d %d/%d", r[2] * gray.getWidth(),
                                    r[3] * gray.getHeight(), r[0], r[1], over, over == 0 ? -1 : conf / over,
                                    ink.writing() ? "WRITING" : "-", ink.letters(), ink.letterPixels(), ink.inkPixels()));
                        }
                        long low = words.stream().filter(x -> x.confidence() < 0.6).count();
                        // How many writing-shaped regions remain when a word must score above a floor to explain its ink.
                        List<String> floors = new ArrayList<>();
                        for (double floor : new double[]{0.01, 0.2, 0.3, 0.5}) {
                            List<PageRouter.Word> sure = explaining.stream().filter(x -> x.confidence() >= floor).toList();
                            floors.add(String.valueOf(PageRouter.inkRegions(gray, sure, pictures).stream()
                                    .filter(PageRouter.Ink::writing).count()));
                        }
                        // Words OCR could hardly read (letter or digit, confidence under 0.5): text and confidence.
                        List<String> unsure = new ArrayList<>();
                        for (PageRouter.Word x : explaining) {
                            if (x.confidence() < 0.5) unsure.add(String.format(Locale.ROOT, "%s:%.2f:h%.3f",
                                    x.text().replace(',', ' ').replace('"', ' '), x.confidence(), x.height()));
                        }
                        floors.add("\"" + String.join(" ", unsure) + "\"");
                        w.printf(Locale.ROOT, "%s,%d,%s,%s,%s,%d,%d,%d,%s,\"%s\"%n", pdf.getFileName(), i + 1, route.path(),
                                String.join("+", route.reasons().stream().map(Enum::name).toList()),
                                route.ocrConfidence() == null ? "" : String.format(Locale.ROOT, "%.3f", route.ocrConfidence()),
                                words.size(), low, detail.size(), String.join(",", floors), String.join(" | ", detail));
                        w.flush();
                    }
                }
            }
        }
    }

    static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        return png.toByteArray();
    }
}
