package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TurnedLinesPort;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import com.securedoc.platform.infrastructure.redaction.TesseractTurnedLines;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the check of the redacted copy can read in turned text, detection has read: on a scanned page with a line printed
 * sideways in the margin, detection's reading (the reading service, with turned text on) holds the margin's number,
 * whether or not the check's turned reading ({@link TesseractTurnedLines}) reads it. The check misreads a line running
 * down the page (upside down to it), so only the page's own numbers are compared, never the check's misreadings. Opt-in: it needs
 * Tesseract and the reading service running with the docTR engine.
 * <pre>
 *   python reading-service\reading_service.py --engine doctr --models ...   (in another window)
 *   set RUN_READING_SERVICE_TESTS=true
 *   rem optional: LEXAVAULT_READING_URL (default http://127.0.0.1:8765)
 *   mvn -o -Pdev-build test -pl securedoc-api -am -Dtest=TurnedTextVerifyFindTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * Made-up pages; the card and SSN numbers are standard test numbers.
 */
@EnabledIfEnvironmentVariable(named = "RUN_READING_SERVICE_TESTS", matches = "true")
class TurnedTextVerifyFindTest {

    private static final Pattern NUMBER = Pattern.compile("\\d{4,}");

    @ParameterizedTest(name = "{0}, turned {1} degrees")
    @CsvSource({
            "'Dep card 4111 1111 1111 1111 exp 09/29', 90",
            "'Dep card 4111 1111 1111 1111 exp 09/29', -90",
            "'SSN 219-09-9999 verified', 90",
            "'SSN 219-09-9999 verified', -90",
    })
    void whatTheCheckReadsInTurnedTextDetectionHasRead(String margin, int turn) throws IOException {
        byte[] pdf = page(margin, turn);
        TesseractOcrProperties properties = new TesseractOcrProperties();

        StringBuilder checkText = new StringBuilder();
        Map<Integer, List<List<TurnedLinesPort.Word>>> turned =
                new TesseractTurnedLines(properties).turnedLines(new ByteArrayInputStream(pdf), Set.of(1));
        for (List<TurnedLinesPort.Word> line : turned.getOrDefault(1, List.of())) {
            for (TurnedLinesPort.Word w : line) checkText.append(w.text()).append(' ');
            checkText.append('\n');
        }

        ReadingServiceProperties reading = new ReadingServiceProperties();
        String url = System.getenv("LEXAVAULT_READING_URL");
        reading.setUrl(url == null || url.isBlank() ? "http://127.0.0.1:8765" : url);
        reading.setTurnedText(true);
        TesseractOcrAdapter adapter = new TesseractOcrAdapter(properties, reading);
        OcrPort.OcrPageInput input = render(pdf, properties.getRenderDpi());
        String found = ReadingScope.using(ReadingEngine.PYTHON, () -> adapter.recognize(input)).text();
        String foundDigits = found.replaceAll("\\D", "");

        // The numbers printed in the margin, joined across their separators ("4111 1111 ...", "219-09-9999").
        String checkDigits = checkText.toString().replaceAll("\\D", "");
        List<String> missed = new ArrayList<>();
        Matcher number = NUMBER.matcher(margin.replaceAll("(?<=\\d)[ -](?=\\d)", ""));
        boolean checkReadOne = false;
        while (number.find()) {
            if (checkDigits.contains(number.group())) checkReadOne = true;
            if (!foundDigits.contains(number.group())) missed.add(number.group().length() + " digits");
        }
        assertTrue(missed.isEmpty(), "detection has not read the margin's number" + (checkReadOne
                ? ", which the check reads: " : ": ") + missed + "\ncheck:\n" + checkText + "detection:\n" + found);
    }

    /** A 300 dpi scanned page: an upright body line and {@code margin} turned up (90) or down (-90) the left margin. */
    private static byte[] page(String margin, int turn) throws IOException {
        BufferedImage image = new BufferedImage(2550, 3300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 2550, 3300);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 42));
        g.drawString("The Purchaser has received a copy of this disclosure statement.", 300, 500);
        g.translate(120, turn > 0 ? 2000 : 900);
        g.rotate(Math.toRadians(-turn));
        g.drawString(margin, 0, 0);
        g.dispose();
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage p = new PDPage(PDRectangle.LETTER);
            doc.addPage(p);
            PDImageXObject picture = LosslessFactory.createFromImage(doc, image);
            try (PDPageContentStream content = new PDPageContentStream(doc, p)) {
                content.drawImage(picture, 0, 0, PDRectangle.LETTER.getWidth(), PDRectangle.LETTER.getHeight());
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static OcrPort.OcrPageInput render(byte[] pdf, int dpi) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, dpi, ImageType.RGB);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            return new OcrPort.OcrPageInput(1, png.toByteArray(), "image/png", image.getWidth(), image.getHeight());
        }
    }
}
