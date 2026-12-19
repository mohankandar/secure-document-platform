package com.securedoc.platform.ai.analysis;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.vision.VisionPageReader;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.infrastructure.extraction.PdfPageImageAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Task 0164: a measurement, not a test. With {@code -Dsurvey.set=<folder of drops>}, {@code -Dsurvey.expected=<set
 * expected json>}, {@code -Dsurvey.ai=<lexavault-ai.properties>} and {@code -Dsurvey.out=<csv>}, every page of the
 * photo, skew and image documents is read by the vision model three ways: the image as before 0164 (no turn, 1400 px),
 * as the product shows it now (upright, 1400 px) and upright at 2000 px. Per page: how many expected values have a box
 * on them (the value's place on the page, from OCR, inside a box put back on the page), items, seconds. Counts only.
 * With {@code -Dsurvey.items=<csv>} also each item's kind and box (on the page, and on the image as the model gave it)
 * and each expected value's place by kind; boxes only, never a value.
 */
class VisionBoxSurvey {

    @Test
    void survey() throws Exception {
        String set = System.getProperty("survey.set"), expected = System.getProperty("survey.expected");
        String ai = System.getProperty("survey.ai"), out = System.getProperty("survey.out");
        Assumptions.assumeTrue(set != null && expected != null && ai != null && out != null, "survey only");
        Properties p = new Properties();
        try (var in = Files.newInputStream(Path.of(ai))) {
            p.load(in);
        }
        String link = p.getProperty("securedoc.ai.vision.base-url", p.getProperty("securedoc.ai.base-url"));
        VisionModelAdapter model = new VisionModelAdapter(link, p.getProperty("securedoc.ai.vision.model"), "",
                Duration.ofSeconds(300), false);
        String effort = p.getProperty("securedoc.ai.reasoning-effort", "");
        if (!effort.isBlank()) model.withReasoningEffort(effort);
        TesseractOcrAdapter tesseract = new TesseractOcrAdapter(new TesseractOcrProperties());
        PdfPageImageAdapter product = new PdfPageImageAdapter(tesseract);
        JsonNode docs = JsonMapper.builder().build().readTree(new File(expected)).path("documents");
        String itemsOut = System.getProperty("survey.items");
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(Path.of(out), StandardCharsets.UTF_8));
             PrintWriter iw = itemsOut == null ? null
                     : new PrintWriter(Files.newBufferedWriter(Path.of(itemsOut), StandardCharsets.UTF_8))) {
            if (iw != null) iw.println("file,page,variant,what,kind,left,top,width,height,imageLeft,imageTop,imageWidth,imageHeight");
            w.println("file,page,rendering,variant,expected,located,boxed,items,incomplete,read,seconds,turn");
            for (JsonNode d : docs) {
                String rendering = d.path("rendering").asString();
                if (!(rendering.contains("photo") || rendering.contains("skew") || rendering.startsWith("image"))) continue;
                if (!d.path("file").asString().contains(System.getProperty("survey.only", ""))) continue;
                Path pdf = Path.of(set, d.path("folder").asString(), d.path("file").asString());
                byte[] bytes = Files.readAllBytes(pdf);
                for (int page = 1; page <= d.path("pages").asInt(1); page++) {
                    List<String> values = new ArrayList<>(), kinds = new ArrayList<>();
                    for (JsonNode e : d.path("expected")) {
                        if (e.get(2).asInt() != page) continue;
                        values.add(e.get(1).asString());
                        kinds.add(e.get(0).asString().replaceAll("[^A-Za-z ]", "").trim());
                    }
                    List<BoundingBox> places = places(tesseract, bytes, page, values);
                    if (iw != null) {
                        for (int i = 0; i < places.size(); i++) {
                            BoundingBox b = places.get(i);
                            if (b != null) iw.printf(Locale.ROOT, "%s,%d,ocr,place,\"%s\",%.4f,%.4f,%.4f,%.4f,,,,%n",
                                    d.path("file").asString(), page, kinds.get(i), b.left(), b.top(), b.width(), b.height());
                        }
                    }
                    for (String variant : List.of("before-1400", "upright-1400", "upright-2000")) {
                        PageImagePort.PageImage image = switch (variant) {
                            case "before-1400" -> plain(bytes, page, 1400);
                            case "upright-1400" -> product.render(new ByteArrayInputStream(bytes), page, 1400);
                            default -> product.render(new ByteArrayInputStream(bytes), page, 2000);
                        };
                        long started = System.nanoTime();
                        VisionPageResult raw = model.read(image, page, java.util.EnumSet.allOf(VisionPageResult.Kind.class));
                        VisionPageResult result = VisionPageReader.onPage(raw, image);
                        if (iw != null && result.read()) {
                            for (int i = 0; i < result.items().size(); i++) {
                                BoundingBox b = result.items().get(i).box(), r = raw.items().get(i).box();
                                iw.printf(Locale.ROOT, "%s,%d,%s,item,%s,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f%n",
                                        d.path("file").asString(), page, variant, result.items().get(i).kind(), b.left(),
                                        b.top(), b.width(), b.height(), r.left(), r.top(), r.width(), r.height());
                            }
                            iw.flush();
                        }
                        double seconds = (System.nanoTime() - started) / 1e9;
                        int boxed = 0, located = 0;
                        for (BoundingBox place : places) {
                            if (place == null) continue;
                            located++;
                            double cx = place.left() + place.width() / 2, cy = place.top() + place.height() / 2;
                            for (VisionPageResult.Item item : result.items()) {
                                BoundingBox b = item.box();
                                if (cx >= b.left() && cx <= b.left() + b.width() && cy >= b.top() && cy <= b.top() + b.height()) {
                                    boxed++;
                                    break;
                                }
                            }
                        }
                        w.printf(Locale.ROOT, "%s,%d,\"%s\",%s,%d,%d,%d,%d,%s,%s,%.1f,%.1f%n", d.path("file").asString(), page,
                                rendering, variant, values.size(), located, boxed, result.items().size(), result.incomplete(),
                                result.read(), seconds, image.turn() == null ? 0.0 : image.turn().degrees());
                        w.flush();
                    }
                }
            }
        }
    }

    /** The page image as the product rendered it before task 0164: no turn. */
    private static PageImagePort.PageImage plain(byte[] pdf, int page, int longSide) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDRectangle box = document.getPage(page - 1).getCropBox();
            float longPoints = Math.max(1f, Math.max(box.getWidth(), box.getHeight()));
            BufferedImage image = new PDFRenderer(document).renderImageWithDPI(page - 1, longSide * 72f / longPoints,
                    ImageType.RGB);
            return new PageImagePort.PageImage(png(image), image.getWidth(), image.getHeight());
        }
    }

    /** Each expected value's place on the page: the OCR words that make it up, on one row; null when not found. */
    private static List<BoundingBox> places(TesseractOcrAdapter tesseract, byte[] pdf, int page, List<String> values)
            throws Exception {
        BufferedImage image;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            image = new PDFRenderer(document).renderImageWithDPI(page - 1, 220, ImageType.RGB);
        }
        OcrPort.OcrPageOutput read = tesseract.recognize(new OcrPort.OcrPageInput(page, png(image), "image/png",
                image.getWidth(), image.getHeight()));
        List<BoundingBox> places = new ArrayList<>();
        for (String value : values) {
            String v = alnum(value);
            BoundingBox found = null;
            for (OcrPort.OcrTextSpan s : read.spans()) {
                String t = alnum(read.text().substring(s.startOffset(), s.endOffset()));
                if (t.length() >= Math.min(4, v.length()) && v.contains(t)) {
                    BoundingBox b = BoundingBox.of(s.left(), s.top(), s.width(), s.height());
                    if (found == null) found = b;
                    else if (Math.abs((b.top() + b.height() / 2) - (found.top() + found.height() / 2)) < 0.01) {
                        double l = Math.min(found.left(), b.left()), t2 = Math.min(found.top(), b.top());
                        double r = Math.max(found.left() + found.width(), b.left() + b.width());
                        double bo = Math.max(found.top() + found.height(), b.top() + b.height());
                        found = BoundingBox.of(l, t2, r - l, bo - t2);
                    }
                }
            }
            places.add(found);
        }
        return places;
    }

    private static String alnum(String s) {
        return s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    private static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
