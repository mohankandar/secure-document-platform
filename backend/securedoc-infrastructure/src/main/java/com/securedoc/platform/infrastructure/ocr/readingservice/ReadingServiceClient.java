package com.securedoc.platform.infrastructure.ocr.readingservice;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Task 0218: asks the reading service (docs/architecture/READING-SERVICE-CONTRACT.md, contract 1) for one page's words
 * and gives them as Tesseract's TSV word rows, so {@link TesseractOcrAdapter} builds the page from them exactly as from
 * its own reading. Any answer that is not a whole, well-formed reading is {@link Unavailable} with a reason code; the
 * caller then reads the page the standard way. Nothing about the page is logged here.
 *
 * <p>Task 0263 (owner 6 Dec 18:13, 18:14: his whole test ran with the service not running): a refused connection whose
 * health check right after is refused too means the service is down; a connect that times out does not (a busy service
 * is slow to take a connection: only that page falls back). Down, it is not asked again for each page: every page is read the
 * standard way at once ({@code SERVICE_DOWN}, no connect and no wait), and its health ({@code GET /v1/health}) is asked at
 * most once per {@code recheck}, from the next page read; when it answers, the service is used again by itself
 * ({@code READING_SERVICE_DOWN} once, {@code READING_SERVICE_BACK} once). A refused connection is not retried (0245's
 * retry is for an answer cut short).
 */
public class ReadingServiceClient {

    public static final String CONTRACT = "1";
    public static final String TSV_HEADER = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext";
    private static final Pattern ERROR_CODE = Pattern.compile("[A-Z_]{1,40}");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger log = LoggerFactory.getLogger(ReadingServiceClient.class);

    /** The page was not read by the service; {@code reason} is a code, never page text. */
    public static final class Unavailable extends Exception {
        private final String reason;
        private final String cause;

        public Unavailable(String reason) {
            this(reason, null);
        }

        /** Task 0235 (5): {@code cause}, the class of the exception behind it (0236: and its safe message), or null. */
        public Unavailable(String reason, String cause) {
            super(reason, null, false, false);
            this.reason = reason;
            this.cause = cause;
        }

        public String reason() {
            return reason;
        }

        /** The simple class name of the exception behind it (0236: with its safe message), or "-" when there was none. */
        public String causeName() {
            return cause == null ? "-" : cause;
        }
    }

    /** Task 0236: the longest message kept in the log line. */
    static final int MESSAGE_CHARACTERS = 80;

    /**
     * Task 0236: an exception's message as the log may hold it: every digit as "#" (no number of a page, a port or a
     * value), anything but letters, "#" and ". / : -" as "_", at most {@link #MESSAGE_CHARACTERS} characters; empty when
     * there is none. "HTTP/1.1 header parser received no bytes" → "HTTP/#.#_header_parser_received_no_bytes".
     */
    static String safeMessage(Throwable t) {
        String m = t == null ? null : t.getMessage();
        if (m == null || m.isBlank()) return "";
        String safe = m.strip().replaceAll("[0-9]", "#").replaceAll("[^A-Za-z#./:-]", "_");
        return safe.length() > MESSAGE_CHARACTERS ? safe.substring(0, MESSAGE_CHARACTERS) : safe;
    }

    /** One reading: the TSV word rows and the engine that read them. */
    public record Reading(List<String> tsv, String engine, String engineVersion, int words) {
    }

    /** Task 0263: how often a service found down is asked for its health, at most. */
    public static final Duration RECHECK = Duration.ofSeconds(30);

    private final URI base;
    private final HttpClient http;
    private final Duration answerTimeout;
    private final Duration connectTimeout;
    private final Clock clock;
    private final Duration recheck;
    /** Task 0266: whether each page is sent with cleanup=on (securedoc.reading.python.clean-up; off by default). */
    private final boolean cleanUp;
    /** Whether each page is sent with turned=on: text printed sideways is read again turned. Off by default. */
    private volatile boolean turnedText;
    /** Task 0263: since when the service is down (null while it is used), and when its health was last asked. */
    private Instant downSince;
    private Instant lastHealth;
    /** Task C1: the engine a page's answer must name ({@link #sameEngine}); null only where a test sets none. */
    private String expectedEngine;

    public ReadingServiceClient(String url, Duration connectTimeout, Duration answerTimeout) {
        this(url, connectTimeout, answerTimeout, false);
    }

    /** Task 0266: {@code cleanUp} asks the service to clean each page before reading it. */
    public ReadingServiceClient(String url, Duration connectTimeout, Duration answerTimeout, boolean cleanUp) {
        this(url, connectTimeout, answerTimeout, Clock.systemUTC(), RECHECK, cleanUp);
    }

    ReadingServiceClient(String url, Duration connectTimeout, Duration answerTimeout, Clock clock, Duration recheck) {
        this(url, connectTimeout, answerTimeout, clock, recheck, false);
    }

    /** Task C2: public since the OCR adapter, in the package above, builds the client with its recheck and clean-up. */
    public ReadingServiceClient(String url, Duration connectTimeout, Duration answerTimeout, Clock clock, Duration recheck,
                                boolean cleanUp) {
        this.base = url == null || url.isBlank() ? null : URI.create(url.strip().replaceAll("/+$", "") + "/");
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).version(HttpClient.Version.HTTP_1_1).build();
        this.answerTimeout = answerTimeout;
        this.connectTimeout = connectTimeout;
        this.clock = clock;
        this.recheck = recheck;
        this.cleanUp = cleanUp;
    }

    /**
     * Task C1 (design chat 11 Dec 19:48): every page's answer must name this engine, else the page is not read
     * ({@code OTHER_ENGINE}). Blank is refused: the setting {@code securedoc.reading.python.engine} must say which.
     */
    /** {@code on} asks the service to read again, turned, any text printed sideways on a page. */
    public ReadingServiceClient withTurnedText(boolean on) {
        this.turnedText = on;
        return this;
    }

    /** Whether page readings ask for turned text to be read again. */
    public boolean turnedText() {
        return turnedText;
    }

    public ReadingServiceClient expectEngine(String engine) {
        if (engine == null || engine.isBlank()) {
            throw new IllegalStateException("securedoc.reading.python.engine is empty: say which reading engine the "
                    + "reading service must run (doctr)");
        }
        this.expectedEngine = engine.strip();
        return this;
    }

    /**
     * Task C1: whether the engine a service names in its answer is the {@code expected} one, as its {@code --engine}
     * option names it: the same name, or that name followed by "+" and its helpers ({@code doctr+tesseract-sparse} is
     * {@code doctr}). Case counts; blank never matches.
     */
    public static boolean sameEngine(String expected, String answered) {
        if (expected == null || answered == null || expected.isBlank() || answered.isBlank()) return false;
        String e = expected.strip();
        String a = answered.strip();
        return a.equals(e) || a.startsWith(e + "+");
    }

    /** Task 0263: whether the service is taken as down now (its pages are read the standard way at once). */
    public synchronized boolean down() {
        return downSince != null;
    }

    /**
     * Task 0263: false while the service is down and its health was asked less than {@code recheck} ago, or is asked now
     * and it still does not answer; true when it is up, or answers again (then it is used again from this page on).
     */
    private synchronized boolean usable() {
        if (downSince == null) return true;
        Instant now = clock.instant();
        if (lastHealth != null && now.isBefore(lastHealth.plus(recheck))) return false;
        lastHealth = now;
        if (!healthy()) return false;
        log.info("READING_SERVICE_BACK durationSeconds={}", Duration.between(downSince, now).toSeconds());
        downSince = null;
        return true;
    }

    /** Task 0263: the service refused the connection and its health: it is down from now (logged once). */
    private synchronized void markDown(String reason) {
        if (downSince != null) return;
        downSince = clock.instant();
        lastHealth = downSince;
        log.warn("READING_SERVICE_DOWN reason={} recheckSeconds={}: no page is read by it until it answers",
                reason, recheck.toSeconds());
    }

    /** Task 0263: the service's health answers 200 with this contract. */
    private boolean healthy() {
        try {
            HttpResponse<byte[]> answer = http.send(HttpRequest.newBuilder(base.resolve("v1/health"))
                    .timeout(connectTimeout.plusSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            if (answer.statusCode() != 200) return false;
            return CONTRACT.equals(JSON.readTree(answer.body()).path("contract").asString());
        } catch (IOException | RuntimeException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Task 0263: the service's health is refused: nothing takes connections at its address. A timeout is not. */
    private boolean healthRefused() {
        try {
            http.send(HttpRequest.newBuilder(base.resolve("v1/health")).timeout(connectTimeout.plusSeconds(2)).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            return false;
        } catch (IOException e) {
            return refused(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** A refused connection, here or as the cause. */
    private static boolean refused(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) if (t instanceof ConnectException) return true;
        return false;
    }

    public boolean configured() {
        return base != null;
    }

    /**
     * Reads one page image. {@code sparse}: Tesseract's sparse-text reading (task 0177's second reading); else the page
     * reading at {@code psm}. {@code width} and {@code height} are the image's, checked against the answer's when given.
     */
    public Reading read(byte[] image, String mimeType, int width, int height, String language, int psm, boolean sparse)
            throws Unavailable {
        if (base == null) throw new Unavailable("NOT_CONFIGURED");
        if (!usable()) throw new Unavailable("SERVICE_DOWN");
        String query = "v1/read?mode=" + (sparse ? "sparse" : "page") + "&language="
                + URLEncoder.encode(language, StandardCharsets.UTF_8) + "&psm=" + psm + (cleanUp ? "&cleanup=on" : "")
                + (turnedText && !sparse ? "&turned=on" : "");
        HttpRequest request = HttpRequest.newBuilder(base.resolve(query))
                .timeout(answerTimeout)
                .header("Content-Type", mimeType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(image))
                .build();
        HttpResponse<byte[]> response;
        try {
            response = sendWithOneRetry(request);
        } catch (HttpConnectTimeoutException e) {
            // A busy service can be slow to take a connection: this page is not read, the next asks again (B's 0263
            // proof 19:15: two connect timeouts under load had marked a running service down for 30 s each).
            throw new Unavailable("CONNECT_TIMEOUT");
        } catch (HttpTimeoutException e) {
            throw new Unavailable("TIMEOUT");
        } catch (IOException e) {
            // Task 0235 (5) (B 5 Dec 23:11: 3 pages CONNECT_FAILED with the service up): the exception's class, and that
            // of its cause, show why (a refused connect, a reset). Task 0236 (B 6 Dec 01:04: a plain IOException in both
            // places tells nothing): its message too, made safe ({@link #safeMessage}).
            Throwable inner = e.getCause();
            String message = safeMessage(inner != null && inner.getMessage() != null ? inner : e);
            // A refused page connection marks the service down only when its health is refused too: a busy service's
            // full queue of connections can refuse one connection while it runs (0263 proof, 19:15).
            if (refused(e) && healthRefused()) markDown("CONNECT_REFUSED");
            throw new Unavailable("CONNECT_FAILED", e.getClass().getSimpleName()
                    + (inner == null ? "" : "/" + inner.getClass().getSimpleName())
                    + (message.isEmpty() ? "" : ":" + message));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable("INTERRUPTED");
        }
        JsonNode body;
        try {
            body = JSON.readTree(response.body());
        } catch (RuntimeException e) {
            body = null;
        }
        if (response.statusCode() != 200) {
            String code = body == null ? "" : body.path("error").asString("");
            throw new Unavailable("HTTP_" + response.statusCode() + (ERROR_CODE.matcher(code).matches() ? "_" + code : ""));
        }
        if (body == null || !body.isObject()) throw new Unavailable("BAD_ANSWER");
        if (!CONTRACT.equals(body.path("contract").asString())) throw new Unavailable("OTHER_CONTRACT");
        if (expectedEngine != null && !sameEngine(expectedEngine, body.path("engine").asString(""))) {
            throw new Unavailable("OTHER_ENGINE");
        }
        if ((body.has("width") && body.path("width").asInt(-1) != width)
                || (body.has("height") && body.path("height").asInt(-1) != height)) {
            throw new Unavailable("OTHER_IMAGE_SIZE");
        }
        JsonNode words = body.path("words");
        if (!words.isArray()) throw new Unavailable("BAD_ANSWER");
        List<String> tsv = new ArrayList<>(words.size() + 1);
        tsv.add(TSV_HEADER);
        for (JsonNode word : words) {
            tsv.add(row(word));
        }
        return new Reading(List.copyOf(tsv), safe(body.path("engine").asString("")),
                safe(body.path("engineVersion").asString("")), words.size());
    }

    /**
     * Task 0245 (design chat 6 Dec 03:38; B 03:16: the fallbacks are answers that end early, "fixed content-length: N,
     * bytes received: M"): a read that fails with an IOException (an answer cut short, a reset) is sent once more before
     * the page falls back; a read is idempotent. The retry is logged with the safe cause. A timeout is not retried: the
     * page already waited its time. Task 0263: nor is a refused connection: the service is not running.
     */
    private HttpResponse<byte[]> sendWithOneRetry(HttpRequest request) throws IOException, InterruptedException {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (HttpTimeoutException e) {
            throw e;
        } catch (IOException e) {
            if (refused(e)) throw e;
            Throwable inner = e.getCause();
            String message = safeMessage(inner != null && inner.getMessage() != null ? inner : e);
            log.info("READING_SERVICE_RETRY cause={}{}{}", e.getClass().getSimpleName(),
                    inner == null ? "" : "/" + inner.getClass().getSimpleName(), message.isEmpty() ? "" : ":" + message);
            return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    /** One word as a Tesseract TSV word row (level 5). */
    private static String row(JsonNode word) throws Unavailable {
        if (!word.isObject() || !word.path("text").isString()) throw new Unavailable("BAD_ANSWER");
        StringBuilder row = new StringBuilder("5\t1");
        for (String key : List.of("block", "paragraph", "line", "word", "left", "top", "width", "height")) {
            JsonNode n = word.path(key);
            if (!n.canConvertToInt() || !n.isIntegralNumber() || n.asInt() < 0) throw new Unavailable("BAD_ANSWER");
            row.append('\t').append(n.asInt());
        }
        JsonNode confidence = word.path("confidence");
        if (!confidence.isNumber() || Double.isNaN(confidence.asDouble()) || confidence.asDouble() > 100.0) {
            throw new Unavailable("BAD_ANSWER");
        }
        // The text is the last column: a tab or line break in it would break the row.
        String text = word.path("text").asString().replaceAll("[\\t\\r\\n]", " ");
        return row.append('\t').append(Double.toString(confidence.asDouble())).append('\t').append(text).toString();
    }

    /** An engine name or version for a log line: short, plain characters only. */
    private static String safe(String value) {
        String plain = value.replaceAll("[^A-Za-z0-9 ._+\\-]", "");
        return plain.length() > 60 ? plain.substring(0, 60) : plain;
    }
}
