package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.OcrPort.OcrTextSpan;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A page scanned sideways: read as it lies it gives single letters in tall boxes, confidently. With the switch on the
 * orientation is asked on that sign, and the page turned upright is what is read. Off, the page as given is read.
 */
class PageTurnTest {

    private static final int WIDE = 300;
    private static final int TALL = 200;

    /** The sizes of the images the reading service was sent, in order ("300x200"). */
    private final List<String> sent = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @Test
    void mostWordsTallerThanWideIsTheSidewaysSign() {
        assertTrue(TesseractOcrAdapter.mostlyTall(spans(12, 0.01, 0.06), WIDE, TALL));
        assertFalse(TesseractOcrAdapter.mostlyTall(spans(12, 0.08, 0.04), WIDE, TALL), "upright words");
        assertFalse(TesseractOcrAdapter.mostlyTall(spans(11, 0.01, 0.06), WIDE, TALL), "too few words to tell");
        // Boxes are fractions of the page: 0.04 of 300 px is wider than 0.05 of 200 px.
        assertFalse(TesseractOcrAdapter.mostlyTall(spans(12, 0.04, 0.05), WIDE, TALL));
        List<OcrTextSpan> mixed = new ArrayList<>(spans(8, 0.01, 0.06));
        mixed.addAll(spans(4, 0.08, 0.04));
        assertFalse(TesseractOcrAdapter.mostlyTall(mixed, WIDE, TALL), "two thirds is not more than two thirds");
    }

    @Test
    void aSidewaysPageReadConfidentlyIsTurnedAndTheTurnedPageIsRead() throws Exception {
        OcrPort.OcrPageOutput out = read(true, 90);
        assertEquals(List.of(WIDE + "x" + TALL, TALL + "x" + WIDE), sent, "the page, then the page turned");
        assertTrue(out.text().contains("123-45-6789"), out.text());
    }

    @Test
    void withTheSwitchOffASidewaysPageReadConfidentlyIsReadAsGiven() throws Exception {
        OcrPort.OcrPageOutput out = read(false, 90);
        assertEquals(List.of(WIDE + "x" + TALL), sent);
        assertFalse(out.text().contains("123-45-6789"), out.text());
    }

    @Test
    void aPageReadUnderTheMinimumIsTurnedAndTheTurnedPageIsReadNotThePageAsGiven() throws Exception {
        OcrPort.OcrPageOutput out = read(true, 20);
        assertEquals(List.of(WIDE + "x" + TALL, TALL + "x" + WIDE), sent);
        assertTrue(out.text().contains("123-45-6789"), out.text());
    }

    @Test
    void anUprightPageIsNotTurned() throws Exception {
        String url = service(UPRIGHT, UPRIGHT);
        OcrPort.OcrPageInput page = page();
        OcrPort.OcrPageOutput out = ReadingScope.using(ReadingEngine.PYTHON,
                () -> adapterAt(url, true, 90).recognize(page));
        assertEquals(List.of(WIDE + "x" + TALL), sent);
        assertTrue(out.text().contains("123-45-6789"), out.text());
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private static final String UPRIGHT = words(List.of("SSN", "123-45-6789", "Name", "Jane", "Sample", "Date", "of",
            "birth", "03/14/1962", "Address", "12", "Sample", "Lane"), 95, false);

    private OcrPort.OcrPageOutput read(boolean switchOn, int sidewaysConfidence) throws Exception {
        List<String> letters = List.of("I", "E", "a", "I", "E", "I", "d", "I", "8", "I", "6", "&", "I", "E");
        String url = service(words(letters, sidewaysConfidence, true), UPRIGHT);
        OcrPort.OcrPageInput page = page();
        return ReadingScope.using(ReadingEngine.PYTHON, () -> adapterAt(url, switchOn, 90).recognize(page));
    }

    /** A reading service that answers the first image with the first answer and every later one with the second. */
    private String service(String first, String later) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/read", exchange -> {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(exchange.getRequestBody().readAllBytes()));
            sent.add(image.getWidth() + "x" + image.getHeight());
            byte[] body = (sent.size() == 1 ? first : later).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The orientation is the given quarter turn, as Tesseract would answer it. */
    private static TesseractOcrAdapter adapterAt(String url, boolean switchOn, int turn) {
        TesseractOcrProperties properties = new TesseractOcrProperties();
        properties.setExecutable("definitely-not-installed-ocr-" + System.nanoTime());
        properties.setPageTurn(switchOn);
        ReadingServiceProperties reading = new ReadingServiceProperties();
        reading.setUrl(url);
        return new TesseractOcrAdapter(properties, reading) {
            @Override
            public int quarterTurn(BufferedImage page) {
                return turn;
            }
        };
    }

    private static OcrPort.OcrPageInput page() throws IOException {
        BufferedImage blank = new BufferedImage(WIDE, TALL, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = blank.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, WIDE, TALL);
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(blank, "png", png);
        return new OcrPort.OcrPageInput(1, png.toByteArray(), "image/png", WIDE, TALL);
    }

    /** Words in one line each (tall: 4 px wide, 16 px high; else 40 px wide, 12 px high). */
    private static String words(List<String> texts, int confidence, boolean tall) {
        StringBuilder b = new StringBuilder("{\"contract\":\"1\",\"engine\":\"doctr\",\"engineVersion\":\"stub 1\",\"mode\":\"page\",\"words\":[");
        for (int i = 0; i < texts.size(); i++) {
            if (i > 0) b.append(',');
            int w = tall ? 4 : 40;
            int h = tall ? 16 : 12;
            int left = tall ? 10 + (i % 7) * 20 : 5 + (i % 6) * 48;
            int top = tall ? 10 + (i / 7) * 40 : 10 + (i / 6) * 20;
            b.append("{\"block\":1,\"paragraph\":1,\"line\":").append(1 + (tall ? i : i / 6)).append(",\"word\":")
                    .append(1 + (tall ? 0 : i % 6)).append(",\"left\":").append(left).append(",\"top\":").append(top)
                    .append(",\"width\":").append(w).append(",\"height\":").append(h).append(",\"confidence\":")
                    .append(confidence).append(",\"text\":\"").append(texts.get(i)).append("\"}");
        }
        return b.append("]}").toString();
    }

    private static List<OcrTextSpan> spans(int n, double width, double height) {
        List<OcrTextSpan> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new OcrTextSpan(i * 2, i * 2 + 1, 0.1, 0.1, width, height, 0.9));
        return out;
    }
}
