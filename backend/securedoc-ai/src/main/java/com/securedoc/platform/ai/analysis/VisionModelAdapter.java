package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.port.out.PageImagePort.PageImage;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Task 0064: the vision model, asked exactly as in the benchmark (reports 0033 and 0040): one page image, prompt v2,
 * temperature 0, boxes on a 0 to 1000 scale. Task 0139: through the one connector's format, the OpenAI-compatible chat
 * format ({@code /v1/chat/completions}, the image as an {@code image_url} data link); the product names no model.
 *
 * <ul>
 *   <li><b>Local only, when the install says so</b> (task 0139: the pin option, off by default). Then a server whose
 *       address is not on this machine or a private network is never asked (LV-AI-006).</li>
 *   <li><b>Not set up.</b> No link or no vision model: every page is a page that was not read (it goes to a person).</li>
 *   <li><b>No value in logs.</b> The answer is parsed in memory to kinds, boxes and (task 0184, prompt v3) each item's
 *       characters and label words; it is never logged (the local debug trace only).</li>
 *   <li><b>Fail closed.</b> Anything unclear is a page that was not read (it goes to a person).</li>
 * </ul>
 */
public final class VisionModelAdapter implements VisionModelPort {
    private static final Logger log = LoggerFactory.getLogger(VisionModelAdapter.class);

    /** Task 0184: v3 also asks each item's characters and label words (v2: kinds and boxes only). */
    public static final String PROMPT_VERSION = "vision-prompt-v3";
    /** Task 0083: the second check's own prompt, asked of the same model. */
    public static final String SECOND_CHECK_VERSION = "second-check-vision-v1";
    private static final String COORDINATES = "Give each box as [x1, y1, x2, y2] on a 0 to 1000 scale of the image "
            + "width and height, with the origin at the top left.";
    private static final double SCALE = 1000;
    /**
     * Task 0153: the answer limit when {@code securedoc.ai.vision.max-output-tokens} is not set. Before, a fixed 2048, which
     * a page with many items reached (v6, 1 Dec: AI_ANSWER_CUT_SHORT, then the page went to a person).
     */
    public static final int DEFAULT_ANSWER_TOKENS = 4096;
    /** Task 0153: a page still cut short is read in two halves that share this share of the page's height. */
    static final double HALF_OVERLAP = 0.10;
    /** Task 0153: two items of one kind in the halves' shared band that overlap this much are one item. */
    private static final double SAME_ITEM = 0.5;
    private static final int ATTEMPTS = 2;

    private final String promptVersion;
    private final String prompt;
    private final String model;
    private final String apiKey;
    /** Task 0149: the standard {@code reasoning_effort} sent on every request when set; empty: nothing is sent. */
    private volatile String reasoningEffort = "";
    /** Task 0153: {@code securedoc.ai.vision.max-output-tokens}. */
    private volatile int answerTokens = DEFAULT_ANSWER_TOKENS;
    private final Duration timeout;
    private final boolean localOnly;
    private final String host;
    private final URI chat;
    private final HttpClient http;
    private final ObjectMapper json;

    public VisionModelAdapter(String baseUrl, String model, String apiKey, Duration timeout, boolean localOnly) {
        this(baseUrl, model, apiKey, timeout, localOnly, PROMPT_VERSION);
    }

    /** A blank link or model is allowed: the vision model is then not set up and every page goes to a person. */
    public VisionModelAdapter(String baseUrl, String model, String apiKey, Duration timeout, boolean localOnly,
                              String promptVersion) {
        this.promptVersion = promptVersion;
        this.prompt = prompt(promptVersion);
        boolean configured = baseUrl != null && !baseUrl.isBlank() && model != null && !model.isBlank();
        this.model = model == null ? "" : model.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.localOnly = localOnly;
        this.chat = configured ? OpenAiCompatibleSensitiveContentAnalysisAdapter.resolveChatEndpoint(baseUrl) : null;
        this.host = chat == null ? null : chat.getHost();
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        this.json = JsonMapper.builderWithJackson2Defaults().build();
    }

    /** Whether a link and a vision model are set. */
    public boolean configured() {
        return chat != null;
    }

    @Override
    public VisionPageResult read(PageImage image, int page) {
        try {
            if (chat == null) return notRead(page, LvErrorCode.AI_006, "AI_NOT_CONFIGURED");
            if (localOnly && !local()) return notRead(page, LvErrorCode.AI_006, "SERVER_NOT_LOCAL");
            VisionPageResult result = askReadable(image, page);
            if (cutShort(result)) {
                // Task 0153: a page whose answer does not fit the limit is read in two halves, top and bottom, which
                // share 10 % of the page's height; the items are joined and their boxes put back on the whole page.
                // A half that is still cut short leaves the page not read (it goes to a person).
                result = inHalves(image, page, result);
            }
            if (!result.read()) {
                // Codes only: no value and no answer text.
                log.warn("VISION_PAGE_NOT_READ page={} code={} reasonCode={} prompt={}", page, result.code(),
                        result.reason(), promptVersion);
            }
            return result;
        } catch (HttpTimeoutException e) {
            return notRead(page, LvErrorCode.AI_002, "TIMEOUT");
        } catch (IOException e) {
            return notRead(page, LvErrorCode.AI_001, "NOT_AVAILABLE");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Vision page reading was interrupted");
        }
    }

    private VisionPageResult askReadable(PageImage image, int page) throws IOException, InterruptedException {
        VisionPageResult result = ask(image, page, false);
        if (!result.read() && "ANSWER_NOT_READABLE".equals(result.reason())) {
            // Task 0119: on a page with nothing to find the model can answer in words ("There are none.") instead
            // of JSON. Asked once more with the answer's JSON shape enforced; only an unreadable answer is asked
            // again, so a readable answer is never changed (the shape alone was seen to find less).
            result = ask(image, page, true);
        }
        return result;
    }

    private static boolean cutShort(VisionPageResult result) {
        return !result.read() && "ANSWER_CUT_SHORT".equals(result.reason());
    }

    /** Task 0153: the page in two halves; {@code whole} (the cut-short answer) when the image can't be split. */
    private VisionPageResult inHalves(PageImage image, int page, VisionPageResult whole)
            throws IOException, InterruptedException {
        List<Half> halves = Half.of(image);
        if (halves.isEmpty()) return whole;
        List<VisionPageResult.Item> items = new ArrayList<>();
        boolean incomplete = false;
        AiModel used = null;
        for (Half half : halves) {
            VisionPageResult part = askReadable(half.image(), page);
            if (!part.read()) return part;
            used = part.model();
            incomplete |= part.incomplete();
            for (VisionPageResult.Item item : part.items()) {
                join(items, item.withBox(half.onPage(item.box())));
            }
        }
        log.info("VISION_PAGE_READ_IN_HALVES page={} items={} maxOutputTokens={}", page, items.size(), answerTokens);
        return VisionPageResult.read(page, used, items, incomplete);
    }

    /** An item of the same kind already found in the shared band is one item: the box that holds both is kept. */
    static void join(List<VisionPageResult.Item> items, VisionPageResult.Item item) {
        for (int i = 0; i < items.size(); i++) {
            VisionPageResult.Item seen = items.get(i);
            if (seen.kind() == item.kind() && overlap(seen.box(), item.box()) >= SAME_ITEM) {
                items.set(i, new VisionPageResult.Item(item.kind(), union(seen.box(), item.box()), false,
                        same(seen.text(), item.text()), same(seen.labelWords(), item.labelWords())));
                return;
            }
        }
        items.add(item);
    }

    /** The shared area as a share of the smaller box. */
    private static double overlap(BoundingBox a, BoundingBox b) {
        double w = Math.min(a.left() + a.width(), b.left() + b.width()) - Math.max(a.left(), b.left());
        double h = Math.min(a.top() + a.height(), b.top() + b.height()) - Math.max(a.top(), b.top());
        if (w <= 0 || h <= 0) return 0;
        return w * h / Math.min(a.width() * a.height(), b.width() * b.height());
    }

    private static BoundingBox union(BoundingBox a, BoundingBox b) {
        double left = Math.min(a.left(), b.left());
        double top = Math.min(a.top(), b.top());
        double right = Math.max(a.left() + a.width(), b.left() + b.width());
        double bottom = Math.max(a.top() + a.height(), b.top() + b.height());
        return box(left, top, right - left, bottom - top);
    }

    private static BoundingBox box(double left, double top, double width, double height) {
        double l = Math.max(0, Math.min(1, left));
        double t = Math.max(0, Math.min(1, top));
        double w = Math.max(0, Math.min(width, 1 - l));
        double h = Math.max(0, Math.min(height, 1 - t));
        while (l + w > 1.0) w = Math.nextDown(w);
        while (t + h > 1.0) h = Math.nextDown(h);
        return BoundingBox.of(l, t, w, h);
    }

    /** Task 0153: one half of a page image, with the row it starts at on the page. */
    record Half(PageImage image, int offset, int pageHeight) {
        /** Top: 0 to 55 % of the height; bottom: 45 to 100 %. Empty when the image can't be read. */
        static List<Half> of(PageImage page) {
            BufferedImage pixels;
            try {
                pixels = ImageIO.read(new ByteArrayInputStream(page.png()));
            } catch (IOException | RuntimeException unreadable) {
                return List.of();
            }
            if (pixels == null || pixels.getHeight() < 4) return List.of();
            int height = pixels.getHeight();
            int rows = (int) Math.min(height, Math.round(height * (0.5 + HALF_OVERLAP / 2)));
            try {
                return List.of(cut(pixels, 0, rows, height), cut(pixels, height - rows, rows, height));
            } catch (IOException notWritten) {
                return List.of();
            }
        }

        private static Half cut(BufferedImage pixels, int from, int rows, int pageHeight) throws IOException {
            BufferedImage part = pixels.getSubimage(0, from, pixels.getWidth(), rows);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            if (!ImageIO.write(part, "png", png)) throw new IOException("The half could not be written");
            return new Half(new PageImage(png.toByteArray(), part.getWidth(), rows), from, pageHeight);
        }

        /** A box on this half (0 to 1 of the half) as a box on the whole page. */
        BoundingBox onPage(BoundingBox onHalf) {
            double rows = image.height();
            return box(onHalf.left(), (offset + onHalf.top() * rows) / pageHeight, onHalf.width(),
                    onHalf.height() * rows / pageHeight);
        }
    }

    private static VisionPageResult notRead(int page, LvErrorCode code, String reason) {
        return VisionPageResult.notRead(page, code.code(), reason);
    }

    /** Task 0153: the answer limit; zero or less: {@link #DEFAULT_ANSWER_TOKENS}. */
    public VisionModelAdapter withMaxOutputTokens(int tokens) {
        this.answerTokens = tokens > 0 ? tokens : DEFAULT_ANSWER_TOKENS;
        return this;
    }

    /** Task 0149: see {@link #reasoningEffort}; blank means nothing is sent. */
    public VisionModelAdapter withReasoningEffort(String effort) {
        this.reasoningEffort = effort == null ? "" : effort.strip();
        return this;
    }

    /** Task 0119: the answer's shape, for the second asking of a page whose answer could not be read. */
    static final Map<String, Object> ANSWER_SHAPE = Map.of("type", "object", "required", List.of("items"),
            "properties", Map.of("items", Map.of("type", "array", "items", Map.of("type", "object",
                    "required", List.of("type", "box"), "properties", Map.of(
                            "type", Map.of("type", "string"),
                            "box", Map.of("type", "array", "items", Map.of("type", "number")),
                            // Task 0184: optional, so an older model's or a cut-short answer still fits.
                            "text", Map.of("type", "string"),
                            "label", Map.of("type", "string"))))));

    private VisionPageResult ask(PageImage image, int page, boolean shaped) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", false);
        body.put("temperature", 0);
        body.put("max_tokens", answerTokens);
        if (!reasoningEffort.isEmpty()) body.put("reasoning_effort", reasoningEffort);
        // Task 0153: the image first, then the text, as the server read it before 0139 (the image on the message ahead
        // of its words). With the text first the vision model returned items on pages with none (names and signing
        // dates as dates of birth and ID numbers, a card on a page with no number): the round-6 rise in Review.
        body.put("messages", List.of(Map.of("role", "user", "content", List.of(
                Map.of("type", "image_url", "image_url", Map.of("url",
                        "data:image/png;base64," + Base64.getEncoder().encodeToString(image.png()))),
                Map.of("type", "text", "text", prompt)))));
        if (shaped) body.put("response_format", Map.of("type", "json_schema", "json_schema",
                Map.of("name", "answer", "schema", ANSWER_SHAPE)));
        HttpRequest.Builder builder = HttpRequest.newBuilder(chat).timeout(timeout)
                .header("Content-Type", "application/json");
        if (!apiKey.isBlank()) builder.header("Authorization", "Bearer " + apiKey);
        HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
        for (int attempt = 1; ; attempt++) {
            HttpResponse<byte[]> response;
            // Task 0152: AI_REQUEST (DEBUG) per request, AI_REQUEST_SLOW (WARN), and the counts for PIPELINE_STATUS.
            long requestStarted = System.nanoTime();
            AiRequestLog.started();
            try {
                response = AiServerRequestLimit.send(chat,
                        () -> http.send(request, HttpResponse.BodyHandlers.ofByteArray()));
            } catch (HttpTimeoutException timedOut) {
                AiRequestLog.done(AiRequestLog.Kind.VISION,
                        AiRequestLog.millisSince(requestStarted), 0, 0, "TIMEOUT", false);
                throw timedOut;
            } catch (IOException failed) {
                AiRequestLog.done(AiRequestLog.Kind.VISION,
                        AiRequestLog.millisSince(requestStarted), 0, 0, "IO_FAILED", false);
                if (attempt < ATTEMPTS) continue;
                throw failed;
            } finally {
                AiRequestLog.ended();
            }
            long requestMillis = AiRequestLog.millisSince(requestStarted);
            int status = response.statusCode();
            if (DebugTrace.on()) {
                // Task 0181: the picture sent, the request and the raw answer, with timing, in the development debug
                // trace (values included). A page asked in halves keeps each half's picture.
                String name = "vision-sent-" + image.width() + "x" + image.height() + "-" + attempt;
                DebugTrace.image(page, name, image.png());
                DebugTrace.record(page, "vision.request",
                        DebugTrace.data("model", model, "prompt", prompt,
                                "shaped", shaped, "image", name, "attempt", attempt, "status", status,
                                "millis", requestMillis,
                                "rawAnswer", new String(response.body(), java.nio.charset.StandardCharsets.UTF_8)));
            }
            if (status == 200) return answer(response.body(), page, requestMillis);
            AiRequestLog.done(AiRequestLog.Kind.VISION, requestMillis, 0, 0, "HTTP_" + status, false);
            boolean passing = status == 429 || status >= 500;
            if (passing && attempt < ATTEMPTS) continue;
            return notRead(page, status == 429 ? LvErrorCode.AI_003 : status >= 500 ? LvErrorCode.AI_001
                    : LvErrorCode.AI_004, "HTTP_" + status);
        }
    }

    private VisionPageResult answer(byte[] body, int page, long requestMillis) {
        try {
            JsonNode envelope = json.readTree(body);
            JsonNode choice = envelope.path("choices").path(0);
            AiRequestLog.done(AiRequestLog.Kind.VISION, requestMillis,
                    envelope.path("usage").path("prompt_tokens").asLong(0),
                    envelope.path("usage").path("completion_tokens").asLong(0),
                    choice.path("finish_reason").asString("none"), true);
            if (choice.isMissingNode() || "length".equals(choice.path("finish_reason").asString(""))) {
                if (!choice.isMissingNode()) {
                    // Task 0149: one clear line; counts and settings only.
                    log.warn("AI_ANSWER_CUT_SHORT provider=vision model={} page={} maxOutputTokens={} reasoningEffort={}"
                                    + " hint=\"the AI server may be thinking before it answers, or the answer cap is too small: set securedoc.ai.reasoning-effort (for example none) or raise securedoc.ai.vision.max-output-tokens; the page is read in two halves next\"", model, page, answerTokens,
                            reasoningEffort.isEmpty() ? "not set" : reasoningEffort);
                }
                return notRead(page, LvErrorCode.AI_005, "ANSWER_CUT_SHORT");
            }
            return parse(choice.path("message").path("content").asString(""), page);
        } catch (JacksonException | IllegalArgumentException notAnAnswer) {
            return notRead(page, LvErrorCode.AI_005, "ANSWER_NOT_READABLE");
        }
    }

    /**
     * Kinds and boxes, and (task 0184) each item's characters and label words when given; anything else the model wrote
     * is dropped. An item that cannot be placed is not lost.
     */
    VisionPageResult parse(String content, int page) {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        JsonNode items = null;
        if (start >= 0 && end > start) {
            try {
                items = json.readTree(content.substring(start, end + 1)).path("items");
            } catch (JacksonException notJson) {
                items = null;
            }
        }
        if (items == null || !items.isArray()) return notRead(page, LvErrorCode.AI_005, "ANSWER_NOT_READABLE");
        List<VisionPageResult.Item> found = new ArrayList<>();
        boolean incomplete = false;
        int outOfScale = 0;
        for (JsonNode node : items) {
            if (outOfScale(node)) {
                // Task 0164 (owner D8, audit M8): a box outside the 0..1000 scale is refused, never clamped to the
                // page's edge: the item can't be placed, so the page goes to a person.
                outOfScale++;
                incomplete = true;
                continue;
            }
            VisionPageResult.Item item = item(node);
            if (item == null) incomplete = true;
            else if (!found.contains(item)) found.add(item);
        }
        if (outOfScale > 0) {
            log.warn("VISION_BOX_OUT_OF_SCALE page={} items={} scale={}", page, outOfScale, (int) SCALE);
        }
        return VisionPageResult.read(page, AiModel.of(model, promptVersion, null), found, incomplete);
    }

    /** Task 0164: four numbers of which one lies outside 0..{@link #SCALE}. */
    static boolean outOfScale(JsonNode node) {
        JsonNode box = node.path("box");
        if (!box.isArray() || box.size() != 4) return false;
        for (int i = 0; i < 4; i++) {
            if (!box.get(i).isNumber()) return false;
            double v = box.get(i).doubleValue();
            if (!(v >= 0 && v <= SCALE)) return true;
        }
        return false;
    }

    private static VisionPageResult.Item item(JsonNode node) {
        VisionPageResult.Kind kind;
        try {
            kind = VisionPageResult.Kind.valueOf(node.path("type").asString("").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknownKind) {
            return null;
        }
        JsonNode box = node.path("box");
        if (!box.isArray() || box.size() != 4) return null;
        double[] n = new double[4];
        for (int i = 0; i < 4; i++) {
            if (!box.get(i).isNumber()) return null;
            n[i] = box.get(i).doubleValue() / SCALE;
        }
        double left = Math.min(n[0], n[2]);
        double top = Math.min(n[1], n[3]);
        double width = Math.max(n[0], n[2]) - left;
        double height = Math.max(n[1], n[3]) - top;
        while (left + width > 1.0) width = Math.nextDown(width);
        while (top + height > 1.0) height = Math.nextDown(height);
        return width <= 0 || height <= 0 ? null : new VisionPageResult.Item(kind,
                BoundingBox.of(left, top, width, height), false, words(node.path("text")), words(node.path("label")));
    }

    /** Task 0184: the longest text or label kept from one item; a longer one is not a value or a label. */
    static final int MAX_WORDS = 60;

    /** A text field of an item: its string, or null when absent, not a string, blank or too long. */
    private static String words(JsonNode node) {
        if (!node.isString()) return null;
        String s = node.asString("").strip();
        return s.isEmpty() || s.length() > MAX_WORDS ? null : s;
    }

    /** Task 0184: two halves' readings of one item: kept when they agree or only one has it; else unknown. */
    private static String same(String a, String b) {
        if (a == null) return b;
        if (b == null || a.equals(b)) return a;
        return null;
    }

    /** This machine or a private network: never an address on the internet. Asked each time (an address can change). */
    private boolean local() throws IOException {
        return LocalModelServer.isLocal(host);
    }

    static String prompt() {
        return prompt(PROMPT_VERSION);
    }

    static String prompt(String version) {
        try (InputStream in = VisionModelAdapter.class.getResourceAsStream("/" + version + ".txt")) {
            if (in == null) throw new IllegalStateException(version + " is missing");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n")
                    .replace("{COORDINATES}", COORDINATES);
            return SECOND_CHECK_VERSION.equals(version) ? text.trim() : text;
        } catch (IOException e) {
            throw new IllegalStateException(version + " could not be read");
        }
    }
}
