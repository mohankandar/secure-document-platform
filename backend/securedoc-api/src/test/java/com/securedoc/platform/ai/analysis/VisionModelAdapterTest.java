package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.port.out.PageImagePort.PageImage;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0064, task 0139: the vision model is asked through the one connector's format (OpenAI-compatible chat, the page
 * image as an {@code image_url} data link), local only when the pin option is on, and anything unclear is a page that
 * was not read.
 */
class VisionModelAdapterTest {
    private static final String MODEL = "vision-model";
    private static final PageImage IMAGE = new PageImage(new byte[]{1, 2, 3}, 10, 14);

    private HttpServer server;
    private final java.util.concurrent.ExecutorService threads = java.util.concurrent.Executors.newCachedThreadPool();
    /** The answer is late (2 s, the limit is 1 s) this many times. */
    private final AtomicInteger lateAnswers = new AtomicInteger();
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final List<Integer> statuses = new ArrayList<>();
    private String answer = "{\"items\": []}";
    /** Task 0119: answers given in turn before {@link #answer}. */
    private final List<String> answers = new CopyOnWriteArrayList<>();
    private String finishReason = "stop";
    /** Task 0153: a stub that cuts the answer short when the page image is taller than this (0: never). */
    private volatile int cutAboveHeight = 0;
    /** Task 0153: the height of each image asked about (-1: not a PNG). */
    private final List<Integer> heights = new CopyOnWriteArrayList<>();

    /**
     * A limit no test reaches on a busy machine (a full build with three sessions): only the timeout test uses a short
     * one. Before, 5 s; a page "not read" under load failed a test that is not about time (B, 30 Nov).
     */
    private static final Duration ENOUGH = Duration.ofSeconds(30);

    @BeforeEach
    void start() throws Exception {
        // The AI request limit is static and shared by every test in this JVM: an application-context test turns
        // learning on (with its database store) and leaves it on, and a test server may get an earlier test's port and
        // so its learned state. These tests are about the adapter, not the limit: none, fresh (B, 30 Nov).
        AiServerRequestLimit.set(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(threads);
        server.createContext("/v1/chat/completions", exchange -> {
            if (lateAnswers.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                try {
                    Thread.sleep(8_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            paths.add(exchange.getRequestURI().getPath());
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            authorizations.add(authorization == null ? "" : authorization);
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            asked.add(request);
            int height = height(request);
            heights.add(height);
            int status = statuses.isEmpty() ? 200 : statuses.remove(0);
            boolean cut = cutAboveHeight > 0 && height > cutAboveHeight;
            send(exchange, status, "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":"
                    + quoted(cut ? "{\"items\": [{\"type\": \"SSN\", \"box\": [1" : answers.isEmpty() ? answer : answers.remove(0))
                    + "},\"finish_reason\":\"" + (cut ? "length" : finishReason)
                    + "\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5}}");
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        threads.shutdownNow();
    }

    /**
     * Task 0080, task 0139: an answer later than the limit is a page that was not read (LV-AI-002). (Before task 0139 a
     * late model list was asked once more; the connector asks for no model list.)
     */
    @Test
    void anAnswerLaterThanTheLimitIsNotRead() {
        lateAnswers.set(1);
        VisionModelAdapter quick = new VisionModelAdapter(link(), MODEL, "", Duration.ofSeconds(3), false);
        assertNotRead(quick.read(IMAGE, 1), "LV-AI-002", "TIMEOUT");
        assertTrue(quick.read(IMAGE, 1).read(), "the next page is asked as usual");
    }

    @Test
    void thePromptIsTheBenchmarkedPromptV2() throws Exception {
        try (InputStream in = VisionModelAdapter.class.getResourceAsStream("/vision-prompt-v2.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            assertEquals("dffdfc6fff2ecc967bcc08011aa5ddd7db3ac99fc9fbbc8e25f2bb5a77021337", HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))));
        }
        assertFalse(VisionModelAdapter.prompt().contains("{COORDINATES}"));
    }

    /** Task 0184: v3 asks each item's characters and label words; measured in task 0184's page replay. */
    @Test
    void thePromptIsV3() throws Exception {
        try (InputStream in = VisionModelAdapter.class.getResourceAsStream("/vision-prompt-v3.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            assertEquals("017334285aa842325ff17e7ada1c73c8fa559f488cc930110c99c368f62f1dc6", HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))));
        }
        assertEquals("vision-prompt-v3", VisionModelAdapter.PROMPT_VERSION);
        assertTrue(VisionModelAdapter.prompt().contains("\"label\""));
    }

    /** Task 0184: each item's characters and label words are kept when given; an answer without them reads as before. */
    @Test
    void itemsKeepTheCharactersAndLabelWordsTheModelRead() {
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [100, 200, 300, 220], \"text\": \" 412-55-7531 \","
                + " \"label\": \"Soc. Sec. #\"}, {\"type\": \"DATE_OF_BIRTH\", \"box\": [100, 300, 300, 320]},"
                + " {\"type\": \"BANK_ACCOUNT\", \"box\": [100, 400, 300, 420], \"text\": \"\", \"label\": 7},"
                + " {\"type\": \"CREDIT_SCORE\", \"box\": [100, 500, 300, 520], \"text\": \"" + "9".repeat(61)
                + "\"}]}";
        List<VisionPageResult.Item> items = adapter().read(IMAGE, 1).items();
        assertEquals(4, items.size());
        assertEquals("412-55-7531", items.get(0).text());
        assertEquals("Soc. Sec. #", items.get(0).labelWords());
        assertNull(items.get(1).text(), "none given");
        assertNull(items.get(1).labelWords());
        assertNull(items.get(2).text(), "blank");
        assertNull(items.get(2).labelWords(), "not a string");
        assertNull(items.get(3).text(), "longer than any value");
        assertFalse(items.get(0).toString().contains("7531"), "the text form holds no value");
        assertTrue(asked.get(0).contains("the words printed right next to the item"), "the prompt asks for it");
    }

    /** Task 0083 (BL7): any change of a prompt is a new version, with a new measurement. */
    @Test
    void theSecondChecksPromptsAreTheMeasuredOnes() throws Exception {
        assertEquals("7a454303cc58", sha(SensitiveContentPromptBuilder.secondCheck())); // task 0140: v2 (untrusted page)
        assertEquals("4d5391968aba", sha(VisionModelAdapter.prompt(VisionModelAdapter.SECOND_CHECK_VERSION)));
        VisionModelAdapter check = new VisionModelAdapter(link(), MODEL, "", ENOUGH, false,
                VisionModelAdapter.SECOND_CHECK_VERSION);
        assertEquals(new AiModel(MODEL, "second-check-vision-v1", AiModel.NO_DIGEST), check.read(IMAGE, 1).model());
        assertTrue(asked.get(0).contains("Locate personal and financial identifiers"));
    }

    /** Task 0065 (BL7): likewise. */
    @Test
    void theDocumentContextPromptsAreTheMeasuredOnes() throws Exception {
        assertEquals("6818f741a32d", sha(SensitiveContentPromptBuilder.text(SensitiveContentPromptBuilder.SUMMARY_VERSION))); // task 0140: v2
        assertEquals("7f9d211292b3", sha(SensitiveContentPromptBuilder.text(SensitiveContentPromptBuilder.KNOWN_NAMES_VERSION)));
    }

    private static String sha(String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8))).substring(0, 12);
    }

    /** Task 0139: the chat format, the image as a data link, 0 to 1000 boxes, the model recorded with no digest. */
    @Test
    void kindsAndBoxesAreKeptAndTheModelIsRecorded() {
        answer = "Here: {\"items\": [{\"type\": \"ssn\", \"box\": [100, 200, 300, 220], \"value\": \"123-45-6789\"}]} done";
        VisionPageResult result = adapter().read(IMAGE, 4);
        assertTrue(result.read());
        assertEquals(4, result.page());
        assertFalse(result.incomplete());
        assertEquals(1, result.items().size());
        assertEquals(VisionPageResult.Kind.SSN, result.items().get(0).kind());
        assertEquals(0.1, result.items().get(0).box().left(), 1e-9);
        assertEquals(0.2, result.items().get(0).box().top(), 1e-9);
        assertEquals(0.2, result.items().get(0).box().width(), 1e-9);
        assertEquals(0.02, result.items().get(0).box().height(), 1e-9);
        // Task 0184: the prompt is v3 (v2 asked kinds and boxes only).
        assertEquals(new AiModel(MODEL, "vision-prompt-v3", AiModel.NO_DIGEST), result.model(),
                "the chat format states no digest");
        assertFalse(result.toString().contains("6789"), "a value the model wrote is dropped");

        assertEquals(List.of("/v1/chat/completions"), paths);
        String request = asked.get(0);
        assertTrue(request.contains("\"temperature\":0"));
        assertTrue(request.contains("\"model\":\"" + MODEL + "\""));
        assertTrue(request.contains("\"type\":\"image_url\""));
        assertTrue(request.contains("\"url\":\"data:image/png;base64,"
                + Base64.getEncoder().encodeToString(IMAGE.png()) + "\""), "the page image as a data link");
        assertFalse(request.contains("\"images\""), "no server-specific image field");
        assertFalse(request.contains("keep_alive"), "no server tuning in the request");
        assertEquals(List.of(""), authorizations, "no key set, none sent");
    }

    /** Task 0139: a key, when set, is sent as a bearer token. */
    @Test
    void aKeyIsSentAsABearerToken() {
        assertTrue(new VisionModelAdapter(link(), MODEL, "test-key", ENOUGH, false).read(IMAGE, 1).read());
        assertEquals(List.of("Bearer test-key"), authorizations);
    }

    /** Task 0139: no link or no vision model set: every page goes to a person, and nothing is sent. */
    @Test
    void withoutALinkOrAModelEveryPageGoesToAPerson() {
        for (String[] setting : new String[][]{{null, MODEL}, {"", MODEL}, {" ", MODEL}, {link(), null}, {link(), ""}}) {
            VisionModelAdapter none = new VisionModelAdapter(setting[0], setting[1], "", Duration.ofSeconds(1), true);
            assertFalse(none.configured());
            assertNotRead(none.read(IMAGE, 3), "LV-AI-006", "AI_NOT_CONFIGURED");
        }
        assertTrue(asked.isEmpty());
        assertTrue(adapter().configured());
    }

    @Test
    void aRefusalNoServerAndABadAnswerAreNotRead() {
        statuses.add(404);
        assertNotRead(adapter().read(IMAGE, 1), "LV-AI-004", "HTTP_404");
        for (String bad : List.of("", "no json", "[1]", "{\"items\": {}}", "{\"items\": [")) {
            answer = bad;
            assertNotRead(adapter().read(IMAGE, 1), "LV-AI-005", "ANSWER_NOT_READABLE");
        }
        answer = "{\"items\": []}";
        finishReason = "length";
        assertNotRead(adapter().read(IMAGE, 1), "LV-AI-005", "ANSWER_CUT_SHORT");
        finishReason = "stop";
        statuses.addAll(List.of(500, 500));
        assertNotRead(adapter().read(IMAGE, 1), "LV-AI-001", "HTTP_500");
        statuses.add(503);
        assertTrue(adapter().read(IMAGE, 1).read(), "one passing failure is tried again");
        statuses.addAll(List.of(429, 429));
        assertNotRead(adapter().read(IMAGE, 1), "LV-AI-003", "HTTP_429");
        int port = server.getAddress().getPort();
        server.stop(0);
        assertNotRead(adapter("http://127.0.0.1:" + port).read(IMAGE, 1), "LV-AI-001", "NOT_AVAILABLE");
    }

    /** Task 0119: the owner's handwritten page 5, nothing left on it: the model answered in words, twice. */
    @Test
    void anAnswerInWordsIsAskedOnceMoreWithItsShapeAndOnlyThen() {
        answers.add("There are none.");
        answers.add("{\"items\": []}");
        VisionPageResult result = adapter().read(IMAGE, 5);
        assertTrue(result.read() && result.items().isEmpty() && !result.incomplete());
        assertEquals(2, asked.size());
        assertFalse(asked.get(0).contains("\"response_format\""), "the first asking is the benchmarked one");
        assertTrue(asked.get(1).contains("\"response_format\"") && asked.get(1).contains("\"json_schema\"")
                && asked.get(1).contains("\"items\""));

        asked.clear();
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [100, 200, 300, 220]}]}";
        assertEquals(1, adapter().read(IMAGE, 5).items().size());
        assertEquals(1, asked.size(), "a readable answer is never asked again");

        asked.clear();
        answer = "There are none.";
        assertNotRead(adapter().read(IMAGE, 5), "LV-AI-005", "ANSWER_NOT_READABLE");
        assertEquals(2, asked.size(), "asked once more only");
    }

    @Test
    void anItemThatCannotBePlacedMakesThePageIncomplete() {
        for (String item : List.of("{\"type\": \"SSN\"}", "{\"type\": \"SSN\", \"box\": [1, 2, 3]}",
                "{\"type\": \"SSN\", \"box\": [5, 5, 5, 9]}", "{\"type\": \"SECRET\", \"box\": [1, 2, 3, 4]}",
                "{\"type\": \"SSN\", \"box\": [\"a\", 2, 3, 4]}", "7")) {
            answer = "{\"items\": [" + item + "]}";
            VisionPageResult result = adapter().read(IMAGE, 1);
            assertTrue(result.read() && result.incomplete() && result.items().isEmpty(), item + " -> read=" + result.read()
                    + " code=" + result.code() + " reason=" + result.reason() + " incomplete=" + result.incomplete()
                    + " items=" + result.items().size());
        }
    }

    /**
     * Task 0164 (owner D8, audit M8): a box outside the 0..1000 scale (a model answering in pixels, or past the edge) is
     * refused, never clamped onto the page's edge: the page is incomplete and goes to a person; the other items stay.
     */
    @Test
    void aBoxOutsideTheScaleIsRefusedNeverClampedAndThePageGoesToAPerson() {
        for (String box : List.of("[100, 200, 1300, 220]", "[-5, 200, 300, 220]", "[100, 200, 300, 1000.5]")) {
            answer = "{\"items\": [{\"type\": \"SSN\", \"box\": " + box + "}, {\"type\": \"DATE_OF_BIRTH\", "
                    + "\"box\": [0, 0, 1000, 50]}]}";
            VisionPageResult result = adapter().read(IMAGE, 2);
            assertTrue(result.read() && result.incomplete(), box + ": the page needs a person");
            assertEquals(1, result.items().size(), box + ": only the item inside the scale is kept");
            assertEquals(VisionPageResult.Kind.DATE_OF_BIRTH, result.items().get(0).kind());
            assertEquals(1.0, result.items().get(0).box().width(), 1e-9, "the scale's own edge is inside it");
        }
    }

    /** Task 0139: with the pin option on (local only), a server on the internet is never asked. */
    @Test
    void localOnlyNeverAsksAServerOnTheInternet() {
        // A documentation address (RFC 5737): never local, and nothing answers there.
        assertNotRead(new VisionModelAdapter("http://203.0.113.7:8000", MODEL, "", Duration.ofSeconds(5), true)
                .read(IMAGE, 1), "LV-AI-006", "SERVER_NOT_LOCAL");
        assertTrue(new VisionModelAdapter(link(), MODEL, "", ENOUGH, true).read(IMAGE, 1).read(),
                "a local server is asked with the option on");
    }

    private static void assertNotRead(VisionPageResult result, String code, String reason) {
        assertFalse(result.read());
        assertEquals(code, result.code());
        assertEquals(reason, result.reason());
        assertTrue(result.items().isEmpty());
    }

    /** Task 0149: the vision request sends {@code reasoning_effort} when set, and nothing when empty. */
    @Test
    void reasoningEffortIsSentWhenSetAndNotWhenEmpty() {
        new VisionModelAdapter(link(), MODEL, "", Duration.ofSeconds(30), false).withReasoningEffort("none").read(IMAGE, 1);
        new VisionModelAdapter(link(), MODEL, "", Duration.ofSeconds(30), false).read(IMAGE, 1);
        assertEquals(2, asked.size());
        assertTrue(asked.get(0).contains("\"reasoning_effort\":\"none\""), asked.get(0));
        assertFalse(asked.get(1).contains("reasoning_effort"), "empty: nothing sent");
    }

    /** Task 0149: a vision answer cut short gives the same clear line, with the settings and no image. */
    @Test
    void aCutShortVisionAnswerGivesOneClearLine() {
        finishReason = "length";
        answer = "";
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(VisionModelAdapter.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> lines = new ch.qos.logback.core.read.ListAppender<>();
        lines.start();
        logger.addAppender(lines);
        try {
            assertNotRead(new VisionModelAdapter(link(), MODEL, "", Duration.ofSeconds(30), false).read(IMAGE, 3), "LV-AI-005",
                    "ANSWER_CUT_SHORT");
        } finally {
            logger.detachAppender(lines);
        }
        assertTrue(lines.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .anyMatch(m -> m.startsWith("AI_ANSWER_CUT_SHORT provider=vision") && m.contains("page=3")
                        && m.contains("securedoc.ai.reasoning-effort")), "the clear line");
    }

    /** Task 0153: the image part comes first, then the text (the round-5 order; see the 0153 report). */
    @Test
    void theImageComesBeforeTheText() {
        assertTrue(adapter().read(IMAGE, 1).read());
        String request = asked.get(0);
        int image = request.indexOf("\"type\":\"image_url\"");
        int text = request.indexOf("\"type\":\"text\"");
        assertTrue(image >= 0 && text > image, request);
    }

    /** Task 0153: securedoc.ai.vision.max-output-tokens, 4096 when not set. */
    @Test
    void theAnswerLimitIsTheSettingAnd4096WhenNotSet() {
        adapter().read(IMAGE, 1);
        adapter().withMaxOutputTokens(1500).read(IMAGE, 1);
        adapter().withMaxOutputTokens(0).read(IMAGE, 1);
        assertTrue(asked.get(0).contains("\"max_tokens\":4096"), asked.get(0));
        assertTrue(asked.get(1).contains("\"max_tokens\":1500"), asked.get(1));
        assertTrue(asked.get(2).contains("\"max_tokens\":4096"), "zero: the default");
    }

    /**
     * Scenario DET-26 (vision answer cut short on a dense page: read in parts, never silently passed).
     * Task 0153: a stub server that cuts the answer short at the limit for the whole page. The page is read again in two
     * halves (top 0-55 %, bottom 45-100 % of its height); an item seen in both halves' shared band is one item, and every
     * box is put back on the whole page.
     */
    @Test
    void aPageStillCutShortIsReadInTwoHalvesAndTheBoxesArePutBackOnThePage() throws Exception {
        PageImage page = png(100, 200);
        cutAboveHeight = 150;
        answers.add("{\"items\": [{\"type\": \"SSN\", \"box\": [100, 900, 300, 950]}]}");
        answers.add("{\"items\": [{\"type\": \"SSN\", \"box\": [100, 82, 300, 107]},"
                + " {\"type\": \"DATE_OF_BIRTH\", \"box\": [100, 800, 300, 850]}]}");
        VisionPageResult result = adapter().read(page, 2);

        assertTrue(result.read(), result.toString());
        assertEquals(List.of(200, 110, 110), heights, "the whole page, then its two halves of 55 % each");
        assertEquals(2, result.items().size(), "the SSN in the shared band is one item: " + result.items());
        VisionPageResult.Item ssn = result.items().get(0);
        assertEquals(VisionPageResult.Kind.SSN, ssn.kind());
        assertEquals(0.495, ssn.box().top(), 1e-6, "top half: 0.9 of 110 rows");
        assertEquals(0.5225 - 0.495, ssn.box().height(), 1e-6, "the box that holds both readings");
        assertEquals(0.1, ssn.box().left(), 1e-9);
        assertEquals(0.2, ssn.box().width(), 1e-9);
        VisionPageResult.Item born = result.items().get(1);
        assertEquals(VisionPageResult.Kind.DATE_OF_BIRTH, born.kind());
        assertEquals((90 + 0.8 * 110) / 200, born.box().top(), 1e-6, "bottom half starts at row 90");
        assertEquals(0.05 * 110 / 200, born.box().height(), 1e-6);
        assertFalse(result.incomplete());
    }

    /** Task 0153: a half that is still cut short leaves the page not read (it goes to a person). */
    /** Scenario DET-26: a half still cut short leaves the page not read (a person), never passed. */
    @Test
    void aHalfStillCutShortLeavesThePageNotRead() throws Exception {
        cutAboveHeight = 50;
        assertNotRead(adapter().read(png(100, 200), 1), "LV-AI-005", "ANSWER_CUT_SHORT");
        assertEquals(List.of(200, 110), heights, "the second half is not asked once the first is cut short");
    }

    private static PageImage png(int width, int height) throws java.io.IOException {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(width, height,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return new PageImage(out.toByteArray(), width, height);
    }

    /** The height of the PNG in a request, or -1. */
    private static int height(String request) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("data:image/png;base64,([A-Za-z0-9+/=]+)").matcher(request);
        if (!m.find()) return -1;
        try {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(
                    new java.io.ByteArrayInputStream(Base64.getDecoder().decode(m.group(1))));
            return image == null ? -1 : image.getHeight();
        } catch (java.io.IOException | RuntimeException notAPicture) {
            return -1;
        }
    }

    private String link() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private VisionModelAdapter adapter() {
        return adapter(link() + "/");
    }

    private static VisionModelAdapter adapter(String url) {
        return new VisionModelAdapter(url, MODEL, "", ENOUGH, false);
    }

    private static void send(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String quoted(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
