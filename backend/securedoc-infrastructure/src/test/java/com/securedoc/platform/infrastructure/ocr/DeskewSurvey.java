package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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

/**
 * Task 0164: a measurement, not a test. With {@code -Dsurvey.set=<folder of drops>}, {@code -Dsurvey.expected=<set
 * expected json>} and {@code -Dsurvey.out=<csv>}, every page of the set's scanned and image documents is read by
 * Tesseract as it is and turned upright by {@link PageStraightener}. Per page: the skew found, and for each reading the
 * expected values found in the text, the words, the characters read with confidence 0.6 or more and the mean. Counts
 * only; no text is written.
 */
class DeskewSurvey {

    @Test
    void survey() throws Exception {
        String set = System.getProperty("survey.set"), expected = System.getProperty("survey.expected");
        String out = System.getProperty("survey.out");
        Assumptions.assumeTrue(set != null && expected != null && out != null, "survey only");
        TesseractOcrProperties properties = new TesseractOcrProperties();
        TesseractOcrAdapter ocr = new TesseractOcrAdapter(properties);
        JsonNode docs = JsonMapper.builder().build().readTree(new File(expected)).path("documents");
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(Path.of(out), StandardCharsets.UTF_8))) {
            w.println("file,page,rendering,skew,values,foundAsIs,foundUpright,wordsAsIs,wordsUpright,sureCharsAsIs,"
                    + "sureCharsUpright,meanAsIs,meanUpright");
            for (JsonNode d : docs) {
                String rendering = d.path("rendering").asString();
                if (rendering.equals("typed")) continue;
                Path pdf = Path.of(set, d.path("folder").asString(), d.path("file").asString());
                try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
                    PDFRenderer renderer = new PDFRenderer(doc);
                    for (int i = 0; i < doc.getNumberOfPages(); i++) {
                        List<String> values = new ArrayList<>();
                        for (JsonNode e : d.path("expected")) if (e.get(2).asInt() == i + 1) values.add(alnum(e.get(1).asString()));
                        BufferedImage image = renderer.renderImageWithDPI(i, properties.getRenderDpi(), ImageType.RGB);
                        PageStraightener.Straightened upright = PageStraightener.straighten(image);
                        OcrPort.OcrPageOutput asIs = ocr.read(input(i + 1, image));
                        OcrPort.OcrPageOutput up = upright.turn().turned() ? ocr.read(input(i + 1, upright.image())) : asIs;
                        w.printf(Locale.ROOT, "%s,%d,\"%s\",%.1f,%d,%d,%d,%d,%d,%d,%d,%.3f,%.3f%n", d.path("file").asString(),
                                i + 1, rendering, upright.turn().degrees(), values.size(), found(asIs, values),
                                found(up, values), asIs.spans().size(), up.spans().size(), sure(asIs), sure(up),
                                asIs.confidence(), up.confidence());
                        w.flush();
                    }
                }
            }
        }
    }

    private static OcrPort.OcrPageInput input(int page, BufferedImage image) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        return new OcrPort.OcrPageInput(page, png.toByteArray(), "image/png", image.getWidth(), image.getHeight());
    }

    private static int found(OcrPort.OcrPageOutput read, List<String> values) {
        String text = alnum(read.text());
        int n = 0;
        for (String v : values) if (!v.isEmpty() && text.contains(v)) n++;
        return n;
    }

    private static int sure(OcrPort.OcrPageOutput read) {
        int n = 0;
        for (OcrPort.OcrTextSpan s : read.spans()) {
            if (s.confidence() >= 0.6) n += alnum(read.text().substring(s.startOffset(), s.endOffset())).length();
        }
        return n;
    }

    private static String alnum(String s) {
        return s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }
}
