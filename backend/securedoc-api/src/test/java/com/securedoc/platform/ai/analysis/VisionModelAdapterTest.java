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
    private static final java.util.Set<VisionPageResult.Kind> ALL = java.util.EnumSet.allOf(VisionPageResult.Kind.class);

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
    /** Task 0190: finish reasons given in turn before {@link #finishReason} (for a page cut short once, then not). */
    private final List<String> finishReasons = new CopyOnWriteArrayList<>();
    /** Task 0190: what a stub cut short by {@link #cutAboveHeight} answers. */
    private volatile String cutAnswer = "{\"items\": [{\"type\": \"SSN\", \"box\": [1";
    /** Task 0190: per height, a cut-short answer for the image of that height. */
    private final java.util.Map<Integer, String> cutAnswers = new java.util.concurrent.ConcurrentHashMap<>();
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
            String finish = cut ? "length" : finishReasons.isEmpty() ? finishReason : finishReasons.remove(0);
            send(exchange, status, "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":"
                    + quoted(cut ? cutAnswers.getOrDefault(height, cutAnswer) : answers.isEmpty() ? answer : answers.remove(0))
                    + "},\"finish_reason\":\"" + finish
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
        assertNotRead(quick.read(IMAGE, 1, ALL), "LV-AI-002", "TIMEOUT");
        assertTrue(quick.read(IMAGE, 1, ALL).read(), "the next page is asked as usual");
    }

    @Test
    void task0197AnUnusableItemIsLoggedByItsKindOrOtherNeverByTheModelsWords() {
        tools.jackson.databind.json.JsonMapper json = tools.jackson.databind.json.JsonMapper.builder().build();
        assertEquals("SSN(size 2)", VisionModelAdapter.unusedType(json.readTree("{\"type\":\"ssn\",\"box\":[1,2]}")));
        assertEquals("CVV(zeros)", VisionModelAdapter.unusedType(json.readTree("{\"type\":\"CVV\",\"box\":[0,0,0,0]}")));
        assertEquals("SSN(empty)", VisionModelAdapter.unusedType(json.readTree("{\"type\":\"SSN\",\"box\":[]}")));
        assertEquals("SSN(no box)", VisionModelAdapter.unusedType(json.readTree("{\"type\":\"SSN\"}")));
        assertEquals("SSN(no area)", VisionModelAdapter.unusedType(json.readTree("{\"type\":\"SSN\",\"box\":[5,5,5,9]}")));
        assertEquals("OTHER", VisionModelAdapter.unusedType(json.readTree("{\"type\":\"WHITAKER\"}")));
        assertEquals("OTHER", VisionModelAdapter.unusedType(json.readTree("{\"type\":\"412-56-7890\"}")));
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
            assertEquals("4be03135a7d096c1aef92e86a55338a50036c111e9ff5e9a5f3b44a4fecf9b94", HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))));
        }
        assertTrue(VisionModelAdapter.prompt("vision-prompt-v3").contains("\"label\""));
    }

    /** Task 0190: v4 = v3 plus "List each item once" (v3 repeated one item until the answer limit on v6d-09). */
    @Test
    void thePromptIsV4() throws Exception {
        try (InputStream in = VisionModelAdapter.class.getResourceAsStream("/vision-prompt-v4.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            assertEquals("e3ded1c068a26d5c7a3d6ebae963c9f6d733d9b52a7eada98592d8c86228b727", HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))));
        }
        assertTrue(VisionModelAdapter.prompt("vision-prompt-v4").contains("List each item once"));
        assertTrue(VisionModelAdapter.prompt("vision-prompt-v4").contains("\"label\""));
    }

    /** Task 0195: v5 = v4 plus the CVV type (a card's security code had no vision kind: v6-09, v6d-09). */
    @Test
    void thePromptIsV5() throws Exception {
        try (InputStream in = VisionModelAdapter.class.getResourceAsStream("/vision-prompt-v5.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            assertEquals("7c6843b35dd4d0c47bd5873f38312ced86f8eec4a1f57a00bed85b00156ad6ab", HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))));
        }
        assertTrue(VisionModelAdapter.prompt("vision-prompt-v5").contains("- CVV: a card's security code, 3 or 4 digits"));
    }

    @Test
    void askedEveryKindThePromptIsV5WordForWord() {
        assertEquals("vision-prompt-v6", VisionModelAdapter.PROMPT_VERSION);
        assertEquals(VisionModelAdapter.prompt("vision-prompt-v5"),
                VisionModelAdapter.promptFor(VisionModelAdapter.prompt(), ALL));
        assertEquals(VisionModelAdapter.prompt("second-check-vision-v3"), VisionModelAdapter.promptFor(
                VisionModelAdapter.prompt(VisionModelAdapter.SECOND_CHECK_VERSION), ALL));
    }

    @Test
    void thePromptNamesOnlyTheAskedKinds() {
        var asked = java.util.EnumSet.of(VisionPageResult.Kind.SSN, VisionPageResult.Kind.DATE_OF_BIRTH);
        for (String version : List.of(VisionModelAdapter.PROMPT_VERSION, VisionModelAdapter.SECOND_CHECK_VERSION)) {
            String prompt = VisionModelAdapter.promptFor(VisionModelAdapter.prompt(version), asked);
            assertTrue(prompt.contains("- SSN:") && prompt.contains("- DATE_OF_BIRTH:"), version);
            for (VisionPageResult.Kind off : java.util.EnumSet.complementOf(asked)) {
                assertFalse(prompt.contains("- " + off.name() + ":"), version + " names " + off);
            }
            assertFalse(prompt.contains("Look carefully"), version + ": no hint about a kind that is off");
            assertFalse(prompt.contains("[SSN]") || prompt.contains("[DATE_OF_BIRTH]"), version + ": no tag left");
        }
    }

    @Test
    void theModelIsAskedOnlyTheEntitysKinds() {
        adapter().read(IMAGE, 1, java.util.EnumSet.of(VisionPageResult.Kind.SSN));
        assertTrue(asked.get(0).contains("- SSN:"), "the asked kind is named");
        assertFalse(asked.get(0).contains("CREDIT_CARD_NUMBER"), "a kind that is off is never named");
    }

    @Test
    void anItemOfAKindNotAskedIsNeverReturned() {
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [100, 200, 300, 220], \"text\": \"\"},"
                + " {\"type\": \"ROUTING_NUMBER\", \"box\": [100, 300, 300, 320], \"text\": \"\"}]}";
        VisionPageResult result = adapter().read(IMAGE, 1, java.util.EnumSet.of(VisionPageResult.Kind.SSN));
        assertTrue(result.read() && !result.incomplete(), result.toString());
        assertEquals(List.of(VisionPageResult.Kind.SSN), result.items().stream().map(VisionPageResult.Item::kind).toList());
    }

    /** Task 0195: a CVV item is read as its own kind. */
    @Test
    void aCvvItemIsItsOwnKind() {
        answer = "{\"items\": [{\"type\": \"CVV\", \"box\": [100, 200, 140, 220], \"text\": \"784\","
                + " \"label\": \"Security Code\"}]}";
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        assertTrue(result.read() && !result.incomplete(), result.toString());
        assertEquals(VisionPageResult.Kind.CVV, result.items().get(0).kind());
        assertEquals("Security Code", result.items().get(0).labelWords());
    }

    /**
     * Task 0195 (v6d-18): one item listed again and again, its box one row lower each time, the answer ending normally,
     * is one item; the page is asked once more and is read in part (a person looks it over). Two alike stay two.
     */
    @Test
    void anItemThatMarchesDownThePageIsOneItemAndThePageIsReadInPart() {
        StringBuilder marching = new StringBuilder("{\"items\": [");
        for (int i = 0; i < 6; i++) {
            if (i > 0) marching.append(", ");
            marching.append("{\"type\": \"CREDIT_SCORE\", \"box\": [227, ").append(300 + 15 * i).append(", 277, ")
                    .append(315 + 15 * i).append("], \"text\": \"655\", \"label\": \"Credit Score\"}");
        }
        answers.add(marching.append("]}").toString());
        answers.add("{\"items\": []}");
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        assertEquals(2, asked.size(), "asked once more");
        assertEquals("READ_IN_PART", result.reason(), result.toString());
        assertEquals(1, result.items().size(), "one item");
        assertEquals(0.300, result.items().get(0).box().top(), 1e-9, "the first");

        asked.clear();
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [100, 100, 300, 120], \"text\": \"412-55-7531\"},"
                + " {\"type\": \"SSN\", \"box\": [100, 800, 300, 820], \"text\": \"412-55-7531\"}]}";
        VisionPageResult twice = adapter().read(IMAGE, 1, ALL);
        assertEquals(1, asked.size(), "two alike are no loop");
        assertTrue(twice.read() && twice.reason() == null, twice.toString());
        assertEquals(2, twice.items().size(), "both kept: both are covered");
    }

    /**
     * Task 0196 (v6d-18, the final check's reading): boxes of one kind <b>without characters</b>, same left edge and size,
     * marching down the page, six or more, are one item and the page is read in part. Five stay five; signatures never
     * join (a column of initials is real).
     */
    @Test
    void boxesWithoutCharactersThatMarchAreOneItemButFewerOrSignaturesStay() {
        answers.add(column("CREDIT_SCORE", 6));
        answers.add("{\"items\": []}");
        VisionPageResult marched = adapter().read(IMAGE, 1, ALL);
        assertEquals("READ_IN_PART", marched.reason(), marched.toString());
        assertEquals(1, marched.items().size());

        asked.clear();
        answer = column("CREDIT_SCORE", 5);
        VisionPageResult five = adapter().read(IMAGE, 1, ALL);
        assertEquals(1, asked.size());
        assertTrue(five.read() && five.reason() == null && five.items().size() == 5, five.toString());

        asked.clear();
        answer = column("SIGNATURE", 8);
        VisionPageResult initials = adapter().read(IMAGE, 1, ALL);
        assertEquals(8, initials.items().size(), "initials in a column stay");
        assertTrue(initials.reason() == null, initials.toString());
    }

    private static String column(String type, int n) {
        StringBuilder out = new StringBuilder("{\"items\": [");
        for (int i = 0; i < n; i++) {
            if (i > 0) out.append(", ");
            out.append("{\"type\": \"").append(type).append("\", \"box\": [588, ").append(300 + 15 * i)
                    .append(", 638, ").append(315 + 15 * i).append("]}");
        }
        return out.append("]}").toString();
    }

    /**
     * Task 0195 (real-10): an ID card's other fields named as their own types (NAME, ADDR, EXP, CLASS) are skipped, and
     * the page is not "incomplete" for them; any other unknown type still is (it may name a sensitive kind).
     */
    @Test
    void anIdCardsOtherFieldsAreSkippedButAnUnknownTypeStaysUnplaced() {
        answer = "{\"items\": [{\"type\": \"GOVERNMENT_ID\", \"box\": [380, 160, 560, 180], \"text\": \"3113-06-3178\"},"
                + " {\"type\": \"NAME\", \"box\": [380, 210, 560, 230]}, {\"type\": \"addr\", \"box\": [380, 240, 650, 290]},"
                + " {\"type\": \"Exp.\", \"box\": [380, 300, 540, 320]}, {\"type\": \"CLASS\", \"box\": [380, 330, 520, 350]}]}";
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        assertTrue(result.read() && !result.incomplete(), result.toString());
        assertEquals(1, result.items().size());

        answer = "{\"items\": [{\"type\": \"TAX_ID\", \"box\": [380, 160, 560, 180]}]}";
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "a type that may name a sensitive kind stays unplaced");
        answer = "{\"items\": [{\"type\": \"DD\", \"box\": [380, 160, 560, 180]}]}";
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "not on the list: unplaced");
    }

    /**
     * T41 (design chat 14 Dec 20:03): with the switch on, "CVC" (and the other names for a card's security code) is read
     * as CVV, and AMOUNT and REWARDS_MEMBER_NO name nothing sensitive, so none of them leaves the page "incomplete". Off,
     * as before: each one does. Any other unknown type still does, switch or not. Made-up values only.
     */
    @Test
    void t41OtherNamesForAnAskedKindAndTwoNotSensitiveTypes() {
        String cvc = "{\"items\": [{\"type\": \"CREDIT_CARD_NUMBER\", \"box\": [100, 100, 400, 120], \"text\": \"4111 1111 1111 1111\"},"
                + " {\"type\": \"CVC\", \"box\": [420, 100, 460, 120], \"text\": \"123\", \"label\": \"CVC\"}]}";
        answer = cvc;
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "off: CVC is no asked type, the page is read in part");
        answer = cvc;
        VisionPageResult on = adapter().withOtherNames(true).read(IMAGE, 1, ALL);
        assertTrue(on.read() && !on.incomplete(), on.toString());
        assertEquals(2, on.items().size());
        assertEquals(VisionPageResult.Kind.CVV, on.items().get(1).kind());
        assertEquals("CVC", on.items().get(1).labelWords());
        for (String name : new String[] {"cvv2", "CID", "Security Code", "card-security-code", "CSC", "CVC2"}) {
            answer = "{\"items\": [{\"type\": \"" + name + "\", \"box\": [420, 100, 460, 120], \"text\": \"123\"}]}";
            VisionPageResult r = adapter().withOtherNames(true).read(IMAGE, 1, ALL);
            assertTrue(!r.incomplete() && r.items().get(0).kind() == VisionPageResult.Kind.CVV, name);
        }

        String slip = "{\"items\": [{\"type\": \"AMOUNT\", \"box\": [100, 300, 200, 320], \"text\": \"$125.00\"},"
                + " {\"type\": \"Rewards Member No\", \"box\": [100, 340, 300, 360], \"text\": \"RM 5521\"}]}";
        answer = slip;
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "off: as before");
        answer = slip;
        VisionPageResult skipped = adapter().withOtherNames(true).read(IMAGE, 1, ALL);
        assertTrue(skipped.read() && !skipped.incomplete() && skipped.items().isEmpty(), skipped.toString());

        // C's look 20:14: a card or account number the model names one of these two types keeps today's path.
        answer = "{\"items\": [{\"type\": \"REWARDS_MEMBER_NO\", \"box\": [100, 340, 300, 360],"
                + " \"text\": \"4111 1111 1111 1111\"}]}";
        assertTrue(adapter().withOtherNames(true).read(IMAGE, 1, ALL).incomplete(), "Luhn-valid 16 digits: still read in part");
        answer = "{\"items\": [{\"type\": \"AMOUNT\", \"box\": [100, 300, 200, 320], \"text\": \"123456789\"}]}";
        assertTrue(adapter().withOtherNames(true).read(IMAGE, 1, ALL).incomplete(), "9 digits: still read in part");
        answer = "{\"items\": [{\"type\": \"AMOUNT\", \"box\": [100, 300, 200, 320], \"text\": \"$123,456.78\"}]}";
        assertTrue(!adapter().withOtherNames(true).read(IMAGE, 1, ALL).incomplete(), "8 digits: skipped");
        // C's look 20:34: box only, no characters: nothing shows what it holds, so still read in part.
        answer = "{\"items\": [{\"type\": \"REWARDS_MEMBER_NO\", \"box\": [100, 340, 300, 360]}]}";
        assertTrue(adapter().withOtherNames(true).read(IMAGE, 1, ALL).incomplete(), "no text: still read in part");

        answer = "{\"items\": [{\"type\": \"TAX_ID\", \"box\": [380, 160, 560, 180]}]}";
        assertTrue(adapter().withOtherNames(true).read(IMAGE, 1, ALL).incomplete(), "any other unknown type: still read in part");
    }

    /** Task 0197 (LV-280 (1), v6d-06): types listed with an empty box and no characters are "none found". */
    @Test
    void task0197ATypeListedWithAnEmptyBoxAndNoCharactersIsNoItem() {
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [100, 200, 300, 220], \"text\": \"412-55-7531\"},"
                + " {\"type\": \"CREDIT_CARD_NUMBER\", \"box\": []}, {\"type\": \"CREDIT_SCORE\", \"box\": [],"
                + " \"text\": \"\", \"label\": \"Credit Score\"}, {\"type\": \"FACE_PHOTO\", \"box\": []}]}";
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        assertTrue(result.read() && !result.incomplete(), result.toString());
        assertEquals(1, result.items().size());

        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [], \"text\": \"412-55-7531\"}]}";
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "characters seen but not placed: still incomplete");
        // Follow-up (design chat 05:10, real-24): four zeros cover nothing, like an empty box.
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [0, 0, 0, 0]}, {\"type\": \"FACE_PHOTO\","
                + " \"box\": [0.0, 0, 0, 0]}]}";
        VisionPageResult zeros = adapter().read(IMAGE, 1, ALL);
        assertTrue(zeros.read() && !zeros.incomplete() && zeros.items().isEmpty(), zeros.toString());
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [0, 0, 0, 0], \"text\": \"412-55-7531\"}]}";
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "four zeros with characters: still incomplete");
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [0, 0, 0]}]}";
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "three zeros: still incomplete");
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [500, 500, 500, 520]}]}";
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "any other unusable box: still incomplete");
        answer = "{\"items\": [{\"type\": \"SSN\"}]}";
        assertTrue(adapter().read(IMAGE, 1, ALL).incomplete(), "no box at all: still incomplete");
    }

    /** Task 0184: each item's characters and label words are kept when given; an answer without them reads as before. */
    @Test
    void itemsKeepTheCharactersAndLabelWordsTheModelRead() {
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [100, 200, 300, 220], \"text\": \" 412-55-7531 \","
                + " \"label\": \"Soc. Sec. #\"}, {\"type\": \"DATE_OF_BIRTH\", \"box\": [100, 300, 300, 320]},"
                + " {\"type\": \"BANK_ACCOUNT\", \"box\": [100, 400, 300, 420], \"text\": \"\", \"label\": 7},"
                + " {\"type\": \"CREDIT_SCORE\", \"box\": [100, 500, 300, 520], \"text\": \"" + "9".repeat(61)
                + "\"}]}";
        List<VisionPageResult.Item> items = adapter().read(IMAGE, 1, ALL).items();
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
        assertEquals("4d5391968aba", sha(VisionModelAdapter.prompt("second-check-vision-v1")));
        // Task 0196: v2 asks each item's characters and label words, and lists each item once.
        assertEquals("6c89a5162613", sha(VisionModelAdapter.prompt("second-check-vision-v2")));
        // Task 0217: v3 = v2 plus the CVV type, as detection's v5 words it; nothing else changes.
        assertEquals("e1c41504766a", sha(VisionModelAdapter.prompt("second-check-vision-v3")));
        String cvv = "- CVV: a card's security code, 3 or 4 digits, printed or written after CVV, CVC or Security Code";
        String face = "- FACE_PHOTO: photo of a face, on a card or elsewhere";
        assertEquals(VisionModelAdapter.prompt("second-check-vision-v2").replace(face + "\n", face + "\n" + cvv + "\n"),
                VisionModelAdapter.prompt("second-check-vision-v3"));
        // v4 = v3 with each kind's line tagged, so only the entity's kinds are named (asked every kind: v3).
        assertEquals("e48b5d554b3f", sha(VisionModelAdapter.prompt(VisionModelAdapter.SECOND_CHECK_VERSION)));
        assertTrue(VisionModelAdapter.prompt(VisionModelAdapter.SECOND_CHECK_VERSION).contains("\"text\": \"<characters>\""));
        assertTrue(VisionModelAdapter.prompt(VisionModelAdapter.SECOND_CHECK_VERSION).contains("List each item once"));
        VisionModelAdapter check = new VisionModelAdapter(link(), MODEL, "", ENOUGH, false,
                VisionModelAdapter.SECOND_CHECK_VERSION);
        assertEquals(new AiModel(MODEL, "second-check-vision-v4", AiModel.NO_DIGEST), check.read(IMAGE, 1, ALL).model());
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
        VisionPageResult result = adapter().read(IMAGE, 4, ALL);
        assertTrue(result.read());
        assertEquals(4, result.page());
        assertFalse(result.incomplete());
        assertEquals(1, result.items().size());
        assertEquals(VisionPageResult.Kind.SSN, result.items().get(0).kind());
        assertEquals(0.1, result.items().get(0).box().left(), 1e-9);
        assertEquals(0.2, result.items().get(0).box().top(), 1e-9);
        assertEquals(0.2, result.items().get(0).box().width(), 1e-9);
        assertEquals(0.02, result.items().get(0).box().height(), 1e-9);
        assertEquals(new AiModel(MODEL, VisionModelAdapter.PROMPT_VERSION, AiModel.NO_DIGEST), result.model(),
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
        assertTrue(new VisionModelAdapter(link(), MODEL, "test-key", ENOUGH, false).read(IMAGE, 1, ALL).read());
        assertEquals(List.of("Bearer test-key"), authorizations);
    }

    /** Task 0139: no link or no vision model set: every page goes to a person, and nothing is sent. */
    @Test
    void withoutALinkOrAModelEveryPageGoesToAPerson() {
        for (String[] setting : new String[][]{{null, MODEL}, {"", MODEL}, {" ", MODEL}, {link(), null}, {link(), ""}}) {
            VisionModelAdapter none = new VisionModelAdapter(setting[0], setting[1], "", Duration.ofSeconds(1), true);
            assertFalse(none.configured());
            assertNotRead(none.read(IMAGE, 3, ALL), "LV-AI-006", "AI_NOT_CONFIGURED");
        }
        assertTrue(asked.isEmpty());
        assertTrue(adapter().configured());
    }

    @Test
    void aRefusalNoServerAndABadAnswerAreNotRead() {
        statuses.add(404);
        assertNotRead(adapter().read(IMAGE, 1, ALL), "LV-AI-004", "HTTP_404");
        for (String bad : List.of("", "no json", "[1]", "{\"items\": {}}", "{\"items\": [")) {
            answer = bad;
            assertNotRead(adapter().read(IMAGE, 1, ALL), "LV-AI-005", "ANSWER_NOT_READABLE");
        }
        answer = "{\"items\": []}";
        finishReason = "length";
        assertNotRead(adapter().read(IMAGE, 1, ALL), "LV-AI-005", "ANSWER_CUT_SHORT");
        finishReason = "stop";
        statuses.addAll(List.of(500, 500));
        assertNotRead(adapter().read(IMAGE, 1, ALL), "LV-AI-001", "HTTP_500");
        statuses.add(503);
        assertTrue(adapter().read(IMAGE, 1, ALL).read(), "one passing failure is tried again");
        statuses.addAll(List.of(429, 429));
        assertNotRead(adapter().read(IMAGE, 1, ALL), "LV-AI-003", "HTTP_429");
        int port = server.getAddress().getPort();
        server.stop(0);
        assertNotRead(adapter("http://127.0.0.1:" + port).read(IMAGE, 1, ALL), "LV-AI-001", "NOT_AVAILABLE");
    }

    /** Task 0119: the owner's handwritten page 5, nothing left on it: the model answered in words, twice. */
    @Test
    void anAnswerInWordsIsAskedOnceMoreWithItsShapeAndOnlyThen() {
        answers.add("There are none.");
        answers.add("{\"items\": []}");
        VisionPageResult result = adapter().read(IMAGE, 5, ALL);
        assertTrue(result.read() && result.items().isEmpty() && !result.incomplete());
        assertEquals(2, asked.size());
        assertFalse(asked.get(0).contains("\"response_format\""), "the first asking is the benchmarked one");
        assertTrue(asked.get(1).contains("\"response_format\"") && asked.get(1).contains("\"json_schema\"")
                && asked.get(1).contains("\"items\""));

        asked.clear();
        answer = "{\"items\": [{\"type\": \"SSN\", \"box\": [100, 200, 300, 220]}]}";
        assertEquals(1, adapter().read(IMAGE, 5, ALL).items().size());
        assertEquals(1, asked.size(), "a readable answer is never asked again");

        asked.clear();
        answer = "There are none.";
        assertNotRead(adapter().read(IMAGE, 5, ALL), "LV-AI-005", "ANSWER_NOT_READABLE");
        assertEquals(2, asked.size(), "asked once more only");
    }

    @Test
    void anItemThatCannotBePlacedMakesThePageIncomplete() {
        for (String item : List.of("{\"type\": \"SSN\"}", "{\"type\": \"SSN\", \"box\": [1, 2, 3]}",
                "{\"type\": \"SSN\", \"box\": [5, 5, 5, 9]}", "{\"type\": \"SECRET\", \"box\": [1, 2, 3, 4]}",
                "{\"type\": \"SSN\", \"box\": [\"a\", 2, 3, 4]}", "7")) {
            answer = "{\"items\": [" + item + "]}";
            VisionPageResult result = adapter().read(IMAGE, 1, ALL);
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
            VisionPageResult result = adapter().read(IMAGE, 2, ALL);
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
                .read(IMAGE, 1, ALL), "LV-AI-006", "SERVER_NOT_LOCAL");
        assertTrue(new VisionModelAdapter(link(), MODEL, "", ENOUGH, true).read(IMAGE, 1, ALL).read(),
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
        new VisionModelAdapter(link(), MODEL, "", Duration.ofSeconds(30), false).withReasoningEffort("none").read(IMAGE, 1, ALL);
        new VisionModelAdapter(link(), MODEL, "", Duration.ofSeconds(30), false).read(IMAGE, 1, ALL);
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
            assertNotRead(new VisionModelAdapter(link(), MODEL, "", Duration.ofSeconds(30), false).read(IMAGE, 3, ALL), "LV-AI-005",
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
        assertTrue(adapter().read(IMAGE, 1, ALL).read());
        String request = asked.get(0);
        int image = request.indexOf("\"type\":\"image_url\"");
        int text = request.indexOf("\"type\":\"text\"");
        assertTrue(image >= 0 && text > image, request);
    }

    /** Task 0153: securedoc.ai.vision.max-output-tokens, 4096 when not set. */
    @Test
    void theAnswerLimitIsTheSettingAnd4096WhenNotSet() {
        adapter().read(IMAGE, 1, ALL);
        adapter().withMaxOutputTokens(1500).read(IMAGE, 1, ALL);
        adapter().withMaxOutputTokens(0).read(IMAGE, 1, ALL);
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
        VisionPageResult result = adapter().read(page, 2, ALL);

        assertTrue(result.read(), result.toString());
        assertEquals(List.of(200, 200, 110, 110), heights,
                "the whole page, once more with the penalty (task 0190), then its two halves of 55 % each");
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

    /**
     * Scenario DET-26: every answer cut short with no complete item leaves the page not read (a person), never passed.
     * Task 0190: the other half is still asked after a half cut short (before: the page stopped at the first half).
     */
    @Test
    void cutShortEverywhereWithNothingCompleteLeavesThePageNotRead() throws Exception {
        cutAboveHeight = 50;
        assertNotRead(adapter().read(png(100, 200), 1, ALL), "LV-AI-005", "ANSWER_CUT_SHORT");
        assertEquals(List.of(200, 200, 110, 110), heights, "the page, once more, then both halves");
        assertTrue(asked.get(1).contains("\"frequency_penalty\":0.3") && !asked.get(0).contains("frequency_penalty"));
    }

    /** One card item near the top of the page, as v3 repeated it on v6d-09 (a test value, not a real number). */
    private static final String LOOPED = "{\"type\": \"CREDIT_CARD_NUMBER\", \"label\": \"Card Number\", "
            + "\"text\": \"0000 1111 2222 3333\", \"box\": [300, 150, 500, 170]}";

    /**
     * Task 0190 (v6d-09): the model repeats one item until the answer limit. The page is asked once more with a
     * frequency penalty and the items already listed, and the second answer (the card and the security code) counts; the
     * looped item is one item. The page is read in part (a person), never read in full after a loop.
     */
    @Test
    void anAnswerThatLoopsIsAskedOnceMoreWithAPenaltyAndBothAnswersCount() {
        answers.add("{\"items\": [" + (LOOPED + ", ").repeat(40) + LOOPED.substring(0, 30));
        finishReasons.add("length");
        answers.add("{\"items\": [" + LOOPED + ", {\"type\": \"CREDIT_CARD_NUMBER\", \"label\": \"Security Code\","
                + " \"text\": \"000\", \"box\": [300, 200, 340, 220]}]}");
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        // The second answer finished, but the first looped: the page is read in part and a person looks it over.
        assertTrue(result.read() && result.incomplete(), result.toString());
        assertEquals(VisionPageResult.READ_IN_PART, result.reason());
        assertEquals(2, result.items().size(), "the looped card is one item, and the code: " + result.items());
        assertEquals(2, asked.size());
        assertFalse(asked.get(0).contains("frequency_penalty"), "the first asking is as before");
        assertTrue(asked.get(1).contains("\"frequency_penalty\":0.3"), asked.get(1));
        // The second asking names what is already listed (kind, label, box), never its characters.
        assertTrue(asked.get(1).contains("You have already listed these items") && asked.get(1).contains("Card Number")
                && asked.get(1).contains("[300,150,500,170]"), asked.get(1));
        assertFalse(asked.get(1).contains("0000 1111"), "never the characters");
        assertFalse(asked.get(0).contains("You have already listed these items"));
    }

    /** Task 0249 (v6-18): the model reading a cover as "XXXX", again and again in one box. */
    private static final String PLACEHOLDER = "{\"type\": \"CREDIT_SCORE\", \"label\": \"Credit Score\", "
            + "\"text\": \"XXXX\", \"box\": [230, 317, 270, 337]}";

    /**
     * Task 0249 (design chat P-C1; v6-18): a loop of one placeholder item to the limit, the second asking complete: still
     * read in part, and the looped item is named for the final check (which may clear it on its own cover).
     */
    @Test
    void aLoopOfAPlaceholderNamesTheLoopedItem() {
        answers.add("{\"items\": [" + (PLACEHOLDER + ", ").repeat(40) + PLACEHOLDER.substring(0, 30));
        finishReasons.add("length");
        answers.add("{\"items\": []}");
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        assertEquals(VisionPageResult.READ_IN_PART, result.reason(), result.toString());
        assertTrue(result.incomplete());
        assertEquals(1, result.looped().size(), result.looped().toString());
        assertEquals("XXXX", result.looped().get(0).text());
        assertEquals(VisionPageResult.Kind.CREDIT_SCORE, result.looped().get(0).kind());
    }

    /** Task 0249: any other loop names no looped item (the page stays one page check, as before). */
    @Test
    void aLoopOfAValueOrWithAnIncompleteSecondAskingNamesNoLoopedItem() {
        // The value loop of 0190 (v6d-09): digits.
        answers.add("{\"items\": [" + (LOOPED + ", ").repeat(40) + LOOPED.substring(0, 30));
        finishReasons.add("length");
        answers.add("{\"items\": []}");
        VisionPageResult value = adapter().read(IMAGE, 1, ALL);
        assertEquals(VisionPageResult.READ_IN_PART, value.reason());
        assertTrue(value.looped().isEmpty(), "a value looped");

        // A placeholder and a value both repeated.
        answers.add("{\"items\": [" + (PLACEHOLDER + ", " + LOOPED + ", ").repeat(20) + PLACEHOLDER.substring(0, 30));
        finishReasons.add("length");
        answers.add("{\"items\": []}");
        assertTrue(adapter().read(IMAGE, 1, ALL).looped().isEmpty(), "a value among the repeats");

        // The second asking repeats an item.
        answers.add("{\"items\": [" + (PLACEHOLDER + ", ").repeat(40) + PLACEHOLDER.substring(0, 30));
        finishReasons.add("length");
        answers.add("{\"items\": [{\"type\": \"SSN\", \"box\": [100, 600, 300, 620]}, "
                + "{\"type\": \"SSN\", \"box\": [100, 600, 300, 620]}]}");
        VisionPageResult repeated = adapter().read(IMAGE, 1, ALL);
        assertEquals(VisionPageResult.READ_IN_PART, repeated.reason());
        assertTrue(repeated.looped().isEmpty(), "the second asking repeated");

        // The second asking names an item it can't place.
        answers.add("{\"items\": [" + (PLACEHOLDER + ", ").repeat(40) + PLACEHOLDER.substring(0, 30));
        finishReasons.add("length");
        answers.add("{\"items\": [{\"type\": \"SSN\", \"box\": [100, 600, 300]}]}");
        VisionPageResult unplaced = adapter().read(IMAGE, 1, ALL);
        assertEquals(VisionPageResult.READ_IN_PART, unplaced.reason());
        assertTrue(unplaced.looped().isEmpty(), "the second asking incomplete");

        // The second asking cut short too.
        answers.add("{\"items\": [" + (PLACEHOLDER + ", ").repeat(40) + PLACEHOLDER.substring(0, 30));
        finishReasons.add("length");
        answers.add("{\"items\": [" + PLACEHOLDER.substring(0, 30));
        finishReasons.add("length");
        assertTrue(adapter().read(IMAGE, 1, ALL).looped().isEmpty(), "the second asking cut short");
    }

    /** Task 0249: a placeholder repeated in a complete answer is no loop (as 0190): read in full, nothing named. */
    @Test
    void aPlaceholderRepeatedInACompleteAnswerIsReadAsBefore() {
        answers.add("{\"items\": [" + PLACEHOLDER + ", " + PLACEHOLDER + "]}");
        answers.add("{\"items\": []}");
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        assertTrue(result.read() && !result.incomplete() && result.reason() == null, result.toString());
        assertTrue(result.looped().isEmpty());
    }

    /**
     * Task 0190: a complete answer listing one item twice is the model looping too: asked once more, items joined. It
     * finished, so the page is read as usual. A dense page cut short without a loop and then read in full stays read in
     * full (task 0153; {@link #aPageStillCutShortIsReadInTwoHalvesAndTheBoxesArePutBackOnThePage}).
     */
    @Test
    void aCompleteAnswerThatRepeatsAnItemIsAskedOnceMore() {
        answers.add("{\"items\": [" + LOOPED + ", " + LOOPED + "]}");
        answers.add("{\"items\": [{\"type\": \"SSN\", \"box\": [100, 600, 300, 620]}]}");
        VisionPageResult result = adapter().read(IMAGE, 1, ALL);
        assertEquals(2, asked.size());
        assertTrue(result.read() && !result.incomplete() && result.reason() == null, result.toString());
        assertEquals(List.of(VisionPageResult.Kind.CREDIT_CARD_NUMBER, VisionPageResult.Kind.SSN),
                result.items().stream().map(VisionPageResult.Item::kind).toList());

        asked.clear();
        answer = "{\"items\": [" + LOOPED + "]}";
        adapter().read(IMAGE, 1, ALL);
        assertEquals(1, asked.size(), "an answer without a repeat is never asked again");
    }

    /**
     * Task 0190: when the whole page and one half are still cut short, the complete items they gave are kept, the other
     * half is read, and the page is read in part (READ_IN_PART): its items count and a person looks the page over. It is
     * never "read in full".
     */
    @Test
    void aPageReadInPartKeepsItsCompleteItemsAndGoesToAPerson() throws Exception {
        cutAboveHeight = 150;
        cutAnswers.put(200, "{\"items\": [" + LOOPED + ", " + LOOPED + ", {\"type\": \"SS");
        // The two halves are 110 rows: not cut by height; the top half is cut by its finish reason.
        finishReasons.add("length");
        answers.add("{\"items\": [{\"type\": \"DATE_OF_BIRTH\", \"box\": [100, 500, 300, 520]}, {\"ty");
        answers.add("{\"items\": [{\"type\": \"SSN\", \"box\": [100, 800, 300, 850]}]}");
        VisionPageResult result = adapter().read(png(100, 200), 3, ALL);

        assertEquals(List.of(200, 200, 110, 110), heights, "the bottom half is asked after the top half is cut short");
        assertTrue(asked.get(2).contains("You have already listed these items") && asked.get(2).contains("[300,273,500,309]"),
                "the top half is told of the card, its box on the half: " + asked.get(2));
        assertFalse(asked.get(3).contains("You have already listed these items"), "nothing listed lies on the bottom half");
        assertTrue(result.read() && result.incomplete(), result.toString());
        assertEquals(VisionPageResult.READ_IN_PART, result.reason());
        assertEquals(List.of(VisionPageResult.Kind.CREDIT_CARD_NUMBER, VisionPageResult.Kind.DATE_OF_BIRTH,
                        VisionPageResult.Kind.SSN), result.items().stream().map(VisionPageResult.Item::kind).toList(),
                "the whole page's card (once), the top half's date of birth, the bottom half's SSN");
    }

    /** Task 0190: after a loop the halves may both finish, and the page is still read in part (a person). */
    @Test
    void aPageThatLoopedIsReadInPartEvenWhenBothHalvesFinish() throws Exception {
        cutAboveHeight = 150;
        cutAnswers.put(200, "{\"items\": [" + LOOPED + ", " + LOOPED + ", " + LOOPED + ", {\"ty");
        answers.add("{\"items\": []}");
        answers.add("{\"items\": [{\"type\": \"SSN\", \"box\": [100, 800, 300, 850]}]}");
        VisionPageResult result = adapter().read(png(100, 200), 3, ALL);
        assertEquals(List.of(200, 200, 110, 110), heights);
        assertEquals(VisionPageResult.READ_IN_PART, result.reason(), result.toString());
        assertEquals(2, result.items().size(), "the card once, and the bottom half's SSN");
    }

    /** Task 0190: only closed items count; a brace inside a string is not one. */
    @Test
    void theCompleteItemsOfACutShortAnswer() {
        assertEquals("{\"items\": []}", VisionModelAdapter.complete(""));
        assertEquals("{\"items\": []}", VisionModelAdapter.complete("{\"items\": [{\"type\": \"SSN\", \"box\": [1"));
        assertEquals("{\"items\": [{\"type\": \"SSN\", \"label\": \"a } {\\\" b\", \"box\": [1, 2, 3, 4]}]}",
                VisionModelAdapter.complete("Here: {\"items\": [{\"type\": \"SSN\", \"label\": \"a } {\\\" b\", "
                        + "\"box\": [1, 2, 3, 4]}, {\"type\": \"SS"));
        assertEquals("{\"items\": [{\"a\": {\"b\": 1}}, {\"c\": 2}]}",
                VisionModelAdapter.complete("{\"items\": [{\"a\": {\"b\": 1}}, {\"c\": 2}], \"more\": {\"x\": 1}}"));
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
