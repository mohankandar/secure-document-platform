package com.securedoc.platform.infrastructure.regions;

import com.securedoc.platform.application.port.out.PageRegionsPort.TableCell;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0295 (Source A): the client of the reading service's {@code /v1/regions} against a stub server: each asked page
 * goes as a one-page PDF; cells come back as page-fraction boxes; a refused, malformed or missing answer leaves the page
 * out (never an error).
 */
class ReadingServicePageRegionsTest {

    private static final String CELL = "{\"table\":0,\"row\":1,\"col\":0,\"rowSpan\":1,\"colSpan\":2,"
            + "\"columnHeader\":false,\"rowHeader\":false,\"left\":0.1,\"top\":0.2,\"width\":0.3,\"height\":0.05}";

    private HttpServer server;
    private final List<Integer> pagesSent = new ArrayList<>();

    private String start(int status, String answer) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/regions", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            try (PDDocument one = Loader.loadPDF(body)) {
                synchronized (pagesSent) { pagesSent.add(one.getNumberOfPages()); }
            }
            byte[] out = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private static byte[] pdf(int pages) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < pages; i++) doc.addPage(new PDPage());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    private Map<Integer, List<TableCell>> ask(String url, Set<Integer> pages) throws Exception {
        return new ReadingServicePageRegions(url, Duration.ofSeconds(2), Duration.ofSeconds(5))
                .tableCells(new ByteArrayInputStream(pdf(3)), pages);
    }

    @Test
    @DisplayName("each asked page goes as a one-page PDF; its cells come back with their boxes, rows, columns and spans")
    void cellsOfTheAskedPages() throws Exception {
        String url = start(200, "{\"contract\":\"1\",\"regions\":\"docling\",\"cells\":[" + CELL + "]}");
        Map<Integer, List<TableCell>> cells = ask(url, Set.of(3, 1, 9));
        assertEquals(Set.of(1, 3), cells.keySet());
        assertEquals(List.of(1, 1), pagesSent);
        TableCell c = cells.get(3).get(0);
        assertEquals(1, c.row());
        assertEquals(2, c.colSpan());
        assertEquals(0.1, c.left(), 1e-9);
        assertTrue(c.holds(0.2, 0.22));
    }

    @Test
    @DisplayName("refused (regions off), another contract, a malformed cell or no service: the pages are left out")
    void failuresLeaveThePageOut() throws Exception {
        assertEquals(Map.of(), ask(start(404, "{\"contract\":\"1\",\"error\":\"REGIONS_OFF\"}"), Set.of(1)));
        stop();
        assertEquals(Map.of(), ask(start(200, "{\"contract\":\"2\",\"cells\":[" + CELL + "]}"), Set.of(1)));
        stop();
        assertEquals(Map.of(), ask(start(200, "{\"contract\":\"1\",\"cells\":[" + CELL.replace("0.3", "1.3") + "]}"),
                Set.of(1)));
        stop();
        server = null;
        assertEquals(Map.of(), ask("http://127.0.0.1:1", Set.of(1)));
    }

    @Test
    @DisplayName("a page with no table gives no entry")
    void noTable() throws Exception {
        assertEquals(Map.of(), ask(start(200, "{\"contract\":\"1\",\"cells\":[]}"), Set.of(2)));
    }
}
