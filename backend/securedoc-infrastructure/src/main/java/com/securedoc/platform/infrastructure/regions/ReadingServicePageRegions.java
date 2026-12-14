package com.securedoc.platform.infrastructure.regions;

import com.securedoc.platform.application.port.out.PageRegionsPort;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Task 0295 (Source A; owner 9 Dec 08:50): the table cells of a document's pages from the reading service's
 * {@code POST /v1/regions} (Docling's layout model and TableFormer, its OCR off; the service is started with
 * {@code --regions docling}). Each asked page goes as a one-page PDF; the answer is boxes only, never text.
 *
 * <p>Only context: a page whose answer is missing, refused or malformed is left out (its failure's code and the page
 * count are logged, nothing about the page), and the context layer reads that page's lines instead.
 */
public class ReadingServicePageRegions implements PageRegionsPort {

    private static final Logger log = LoggerFactory.getLogger(ReadingServicePageRegions.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    static final String CONTRACT = "1";

    private final URI base;
    private final HttpClient http;
    private final Duration answerTimeout;

    public ReadingServicePageRegions(String url, Duration connectTimeout, Duration answerTimeout) {
        if (url == null || url.isBlank()) throw new IllegalArgumentException("The reading service's address is required");
        this.base = URI.create(url.strip().replaceAll("/+$", "") + "/");
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).version(HttpClient.Version.HTTP_1_1).build();
        this.answerTimeout = answerTimeout;
    }

    @Override
    public Map<Integer, List<TableCell>> tableCells(InputStream pdf, Set<Integer> pages) {
        Map<Integer, List<TableCell>> out = new LinkedHashMap<>();
        if (pages == null || pages.isEmpty()) return out;
        Map<String, Integer> failures = new LinkedHashMap<>();
        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(pdf, "lexavault-regions-source-")) {
            PDDocument source = staged.document();
            for (int page : new TreeSet<>(pages)) {
                if (page < 1 || page > source.getNumberOfPages()) continue;
                String failure;
                try {
                    List<TableCell> cells = cells(onePage(source, page));
                    if (!cells.isEmpty()) out.put(page, cells);
                    failure = null;
                } catch (Failure e) {
                    failure = e.code;
                } catch (java.net.http.HttpTimeoutException e) {
                    failure = "TIMEOUT";
                } catch (java.io.IOException e) {
                    failure = "IO_" + e.getClass().getSimpleName();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    failure = "INTERRUPTED";
                }
                if (failure != null) failures.merge(failure, 1, Integer::sum);
                if (Thread.currentThread().isInterrupted()) break;
            }
        } catch (Exception e) {
            failures.merge("SOURCE_" + e.getClass().getSimpleName(), 1, Integer::sum);
        }
        if (!failures.isEmpty()) log.warn("PAGE_REGIONS_FAILED pages={} failures={}", pages.size(), failures);
        return out;
    }

    private static byte[] onePage(PDDocument source, int page) throws java.io.IOException {
        try (PDDocument one = PdfBoxTempFileSupport.newDiskBackedDocument()) {
            one.importPage(source.getPage(page - 1));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            one.save(bytes);
            return bytes.toByteArray();
        }
    }

    private List<TableCell> cells(byte[] onePagePdf) throws Failure, java.io.IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(base.resolve("v1/regions")).timeout(answerTimeout)
                .header("Content-Type", "application/pdf")
                .POST(HttpRequest.BodyPublishers.ofByteArray(onePagePdf)).build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        JsonNode body;
        try {
            body = JSON.readTree(response.body());
        } catch (RuntimeException e) {
            body = null;
        }
        if (response.statusCode() != 200) {
            String code = body == null ? "" : body.path("error").asString("");
            throw new Failure("HTTP_" + response.statusCode() + (code.matches("[A-Z_]{1,40}") ? "_" + code : ""));
        }
        if (body == null || !CONTRACT.equals(body.path("contract").asString(""))) throw new Failure("BAD_ANSWER");
        return parse(body.path("cells"));
    }

    /** The answer's cells; any malformed cell makes the whole page's answer unusable. */
    static List<TableCell> parse(JsonNode cells) throws Failure {
        if (!cells.isArray()) throw new Failure("BAD_ANSWER");
        List<TableCell> out = new ArrayList<>(cells.size());
        for (JsonNode c : cells) {
            double left = c.path("left").asDouble(-1);
            double top = c.path("top").asDouble(-1);
            double width = c.path("width").asDouble(-1);
            double height = c.path("height").asDouble(-1);
            if (!(left >= 0 && top >= 0 && width > 0 && height > 0 && left + width <= 1.000001
                    && top + height <= 1.000001)) {
                throw new Failure("BAD_CELL");
            }
            try {
                out.add(new TableCell(c.path("table").asInt(-1), c.path("row").asInt(-1), c.path("col").asInt(-1),
                        c.path("rowSpan").asInt(1), c.path("colSpan").asInt(1), c.path("columnHeader").asBoolean(false),
                        c.path("rowHeader").asBoolean(false), left, top, width, height));
            } catch (IllegalArgumentException e) {
                throw new Failure("BAD_CELL");
            }
            if (out.get(out.size() - 1).table() < 0) throw new Failure("BAD_CELL");
        }
        return out;
    }

    static final class Failure extends Exception {
        final String code;

        Failure(String code) {
            super(code, null, false, false);
            this.code = code;
        }
    }
}
