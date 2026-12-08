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

    /**
     * Task 0184: v3 also asks each item's characters and label words (v2: kinds and boxes only). Task 0190: v4 = v3 plus
     * "List each item once": on a card page (v6d-09) v3 repeated its first item until the answer limit, twice. Task 0195:
     * v5 = v4 plus the CVV type (v6-09, v6d-09: the card's security code, which OCR missed, had no vision kind).
     */
    public static final String PROMPT_VERSION = "vision-prompt-v5";
    /** Task 0083: the second check's own prompt, asked of the same model. */
    // v2: task 0196, characters and label. Task 0217: v3 = v2 plus the CVV type, as v5 words it (A's 0216: a CVV left
    // uncovered was held by no net; OCR misses the boxed cell).
    public static final String SECOND_CHECK_VERSION = "second-check-vision-v3";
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
    /**
     * Task 0190: an answer cut short at the limit, or one that lists an item twice (the model looping), is asked once
     * more with this {@code frequency_penalty}, the setting the benchmark's scorer uses against the same loop.
     */
    static final double LOOP_PENALTY = 0.3;

    private final String promptVersion;
    private final String prompt;
    private final String model;
    private final String apiKey;
    /** Task 0149: the standard {@code reasoning_effort} sent on every request when set; empty: nothing is sent. */
    private volatile String reasoningEffort = "";
    /** Task 0153: {@code securedoc.ai.vision.max-output-tokens}. */
    private volatile int answerTokens = DEFAULT_ANSWER_TOKENS;
    /** Task 0283: the profile's image side (0: the page as rendered) and whether the first asking sends the shape. */
    private volatile int maxImageSide = 0;
    private volatile boolean shapedFirst = false;
    /** Task 0283b (P1): the profile's {@code placement=characters}. */
    private volatile boolean placesByCharacters = false;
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
            Answer first = askReadable(image, page, 0);
            VisionPageResult result = first.result();
            if (first.cutShort() || first.repeats()) result = again(image, page, first);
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

    /**
     * One answer: the page as read, and (task 0190) for an answer cut short the complete items it held before the limit
     * ({@code kept}, exact repeats dropped), and whether the model listed an item more than once ({@code repeats}).
     */
    private record Answer(VisionPageResult result, List<VisionPageResult.Item> kept, boolean repeats, boolean marched,
                          List<VisionPageResult.Item> repeated) {
        Answer(VisionPageResult result, List<VisionPageResult.Item> kept, boolean repeats, boolean marched) {
            this(result, kept, repeats, marched, List.of());
        }

        boolean cutShort() {
            return !result.read() && "ANSWER_CUT_SHORT".equals(result.reason());
        }
    }

    private Answer askReadable(PageImage image, int page, double penalty) throws IOException, InterruptedException {
        return askReadable(image, page, penalty, prompt);
    }

    private Answer askReadable(PageImage image, int page, double penalty, String text)
            throws IOException, InterruptedException {
        Answer answer = ask(image, page, shapedFirst, penalty, text);
        if (!shapedFirst && !answer.result().read() && "ANSWER_NOT_READABLE".equals(answer.result().reason())) {
            // Task 0119: on a page with nothing to find the model can answer in words ("There are none.") instead
            // of JSON. Asked once more with the answer's JSON shape enforced; only an unreadable answer is asked
            // again, so a readable answer is never changed (the shape alone was seen to find less).
            answer = ask(image, page, true, penalty, text);
        }
        return answer;
    }

    /**
     * Task 0190: the page asked once more with {@link #LOOP_PENALTY} after an answer cut short or listing an item twice,
     * telling the model which items it has already listed ({@link #notAgain}): on v6d-09 the penalty alone still gave the
     * same item 65 times. The items of both answers are joined (one item seen twice is one item). A page still cut short
     * is read in two halves (task 0153). Nothing a cut-short answer listed is lost. A page whose answer looped until it was
     * cut short is never "read in full", whatever the next askings give (on v6d-09 the next asking found nothing more,
     * and the handwritten security code stayed readable): it is read in part and goes to a person.
     */
    private VisionPageResult again(PageImage image, int page, Answer first) throws IOException, InterruptedException {
        log.info("VISION_ASKED_AGAIN page={} cause={} frequencyPenalty={}", page,
                first.cutShort() ? "CUT_SHORT" : "REPEATED_ITEM", LOOP_PENALTY);
        List<VisionPageResult.Item> items = new ArrayList<>();
        for (VisionPageResult.Item item : first.result().read() ? first.result().items() : first.kept()) join(items, item);
        // Task 0195 (v6d-18): a run of one item listed again and again, one row lower each time, is a loop too.
        boolean looped = first.cutShort() && first.repeats() || first.marched();
        Answer second = askReadable(image, page, LOOP_PENALTY, notAgain(items));
        if (second.result().read()) {
            for (VisionPageResult.Item item : second.result().items()) join(items, item);
            if (looped && onlyPlaceholdersLooped(first, second)) {
                // Task 0249 (v6-18): the loop was one placeholder item again and again; the next asking was complete.
                // Still read in part; the final check may clear it where each looped item lies on its own cover.
                log.info("VISION_LOOPED_ON_PLACEHOLDER page={} items={}", page, first.repeated().size());
                return VisionPageResult.readInPart(page, second.result().model(), items, first.repeated());
            }
            if (looped || second.marched()) return VisionPageResult.readInPart(page, second.result().model(), items);
            boolean incomplete = second.result().incomplete() || first.result().read() && first.result().incomplete();
            return VisionPageResult.read(page, second.result().model(), items, incomplete);
        }
        if (first.result().read()) {
            // The first answer was complete; the second could not be used. One that marched is still read in part.
            return looped ? VisionPageResult.readInPart(page, first.result().model(), first.result().items())
                    : first.result();
        }
        for (VisionPageResult.Item item : second.kept()) join(items, item);
        // Task 0153: a page whose answer does not fit the limit is read in two halves, top and bottom, which share 10 %
        // of the page's height; the items are joined and their boxes put back on the whole page.
        return inHalves(image, page, items, looped || second.cutShort() && second.repeats() || second.marched());
    }

    /**
     * Task 0249 (design chat P-C1; v6-18): the first answer looped until it was cut short only by listing again items
     * whose characters are a placeholder (given, without a digit: "XXXX", the model reading a cover), none marching; and
     * the next asking was read in full (not cut short, no repeat, no march, nothing it could not place).
     */
    static boolean onlyPlaceholdersLooped(Answer first, Answer second) {
        if (!first.cutShort() || first.marched() || first.repeated().isEmpty()) return false;
        for (VisionPageResult.Item item : first.repeated()) {
            if (item.text() == null || item.text().chars().anyMatch(Character::isDigit)) return false;
        }
        return second.result().read() && !second.cutShort() && !second.repeats() && !second.marched()
                && !second.result().incomplete();
    }

    /**
     * Task 0153: the page in two halves. Task 0190: {@code items} already kept from the whole page's cut-short answers
     * stay; a half cut short keeps its complete items and the other half is still asked; the page is then read in part
     * (a person looks it over), as it is after an answer that {@code looped}. Nothing kept at all: not read, as before.
     */
    private VisionPageResult inHalves(PageImage image, int page, List<VisionPageResult.Item> items, boolean looped)
            throws IOException, InterruptedException {
        List<Half> halves = Half.of(image);
        boolean inPart = halves.isEmpty() || looped;
        boolean incomplete = false;
        for (Half half : halves) {
            List<VisionPageResult.Item> listed = new ArrayList<>();
            for (VisionPageResult.Item item : items) {
                BoundingBox onHalf = half.onHalf(item.box());
                if (onHalf != null) listed.add(item.withBox(onHalf));
            }
            Answer part = askReadable(half.image(), page, LOOP_PENALTY, notAgain(listed));
            if (!part.result().read() && !part.cutShort()) return part.result();
            inPart |= part.cutShort() || part.marched();
            if (part.result().read()) incomplete |= part.result().incomplete();
            for (VisionPageResult.Item item : part.result().read() ? part.result().items() : part.kept()) {
                join(items, item.withBox(half.onPage(item.box())));
            }
        }
        log.info("VISION_PAGE_READ_IN_HALVES page={} items={} inPart={} maxOutputTokens={}", page, items.size(), inPart,
                answerTokens);
        if (!inPart) return VisionPageResult.read(page, used(), items, incomplete);
        return items.isEmpty() ? notRead(page, LvErrorCode.AI_005, "ANSWER_CUT_SHORT")
                : VisionPageResult.readInPart(page, used(), items);
    }

    /**
     * Task 0190: the prompt, and the items already listed (kind, label words and box; never the characters), with "do not
     * list these again". The prompt alone when there are none.
     */
    String notAgain(List<VisionPageResult.Item> listed) {
        if (listed.isEmpty()) return prompt;
        List<Map<String, Object>> shown = new ArrayList<>();
        for (VisionPageResult.Item item : listed) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("type", item.kind().name());
            if (item.labelWords() != null) one.put("label", item.labelWords());
            BoundingBox b = item.box();
            one.put("box", List.of(Math.round(b.left() * SCALE), Math.round(b.top() * SCALE),
                    Math.round((b.left() + b.width()) * SCALE), Math.round((b.top() + b.height()) * SCALE)));
            shown.add(one);
        }
        try {
            return prompt + "\n\nYou have already listed these items: " + json.writeValueAsString(shown)
                    + "\nDo not list them again. List only the other items on the page, each once; if there are none,"
                    + " return {\"items\": []}.";
        } catch (JacksonException notWritten) {
            return prompt;
        }
    }

    private AiModel used() {
        return AiModel.of(model, promptVersion, null);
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

        /** Task 0190: a box on the whole page as a box on this half; null when its middle is not on this half. */
        BoundingBox onHalf(BoundingBox onPage) {
            double rows = image.height();
            double middle = (onPage.top() + onPage.height() / 2) * pageHeight;
            if (middle < offset || middle > offset + rows) return null;
            double top = Math.max(0, (onPage.top() * pageHeight - offset) / rows);
            double bottom = Math.min(1, ((onPage.top() + onPage.height()) * pageHeight - offset) / rows);
            return box(onPage.left(), top, onPage.width(), bottom - top);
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

    /**
     * Task 0283: the profile's way of asking, besides its prompt (given to the constructor): the image's longest side,
     * the answer's JSON shape on the first asking, and its reasoning effort unless {@code as-set} (then the install's
     * setting stays). The first profile: 0, false and as-set, as before. Call after {@link #withReasoningEffort}.
     */
    public VisionModelAdapter withProfile(VisionProfile profile) {
        this.maxImageSide = profile.maxImageSide();
        this.shapedFirst = profile.shapedFirst();
        this.placesByCharacters = profile.placesByCharacters();
        if (!VisionProfile.AS_SET.equals(profile.reasoningEffort())) withReasoningEffort(profile.reasoningEffort());
        return this;
    }

    /** Task 0283b (P1): the profile's placement. */
    @Override
    public boolean placesByCharacters() {
        return placesByCharacters;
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

    private Answer ask(PageImage image, int page, boolean shaped, double penalty, String text)
            throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", false);
        body.put("temperature", 0);
        body.put("max_tokens", answerTokens);
        if (!reasoningEffort.isEmpty()) body.put("reasoning_effort", reasoningEffort);
        if (penalty > 0) body.put("frequency_penalty", penalty); // task 0190: only when asked again
        // Task 0153: the image first, then the text, as the server read it before 0139 (the image on the message ahead
        // of its words). With the text first the vision model returned items on pages with none (names and signing
        // dates as dates of birth and ID numbers, a card on a page with no number): the round-6 rise in Review.
        body.put("messages", List.of(Map.of("role", "user", "content", List.of(
                Map.of("type", "image_url", "image_url", Map.of("url",
                        "data:image/png;base64," + Base64.getEncoder().encodeToString(scaled(image.png(), maxImageSide)))),
                Map.of("type", "text", "text", text)))));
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
                        DebugTrace.data("model", model, "prompt", text,
                                "shaped", shaped, "frequencyPenalty", penalty, "image", name, "attempt", attempt,
                                "status", status,
                                "millis", requestMillis,
                                "rawAnswer", new String(response.body(), java.nio.charset.StandardCharsets.UTF_8)));
            }
            if (status == 200) return answer(response.body(), page, requestMillis);
            AiRequestLog.done(AiRequestLog.Kind.VISION, requestMillis, 0, 0, "HTTP_" + status, false);
            boolean passing = status == 429 || status >= 500;
            if (passing && attempt < ATTEMPTS) continue;
            return failed(notRead(page, status == 429 ? LvErrorCode.AI_003 : status >= 500 ? LvErrorCode.AI_001
                    : LvErrorCode.AI_004, "HTTP_" + status));
        }
    }

    private static Answer failed(VisionPageResult notRead) {
        return new Answer(notRead, List.of(), false, false);
    }

    private Answer answer(byte[] body, int page, long requestMillis) {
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
                // Task 0190: the complete items it gave before the limit are kept (exact repeats dropped).
                Answer partial = reading(complete(choice.path("message").path("content").asString("")), page);
                return new Answer(notRead(page, LvErrorCode.AI_005, "ANSWER_CUT_SHORT"),
                        partial.result().read() ? partial.result().items() : List.of(), partial.repeats(),
                        partial.marched(), partial.repeated());
            }
            return reading(choice.path("message").path("content").asString(""), page);
        } catch (JacksonException | IllegalArgumentException notAnAnswer) {
            return failed(notRead(page, LvErrorCode.AI_005, "ANSWER_NOT_READABLE"));
        }
    }

    /**
     * Task 0190: the items of an answer cut short that are complete (each a closed {...} in the "items" list), as a whole
     * answer; anything after the last complete item is dropped. Strings are skipped, so a brace inside one is not counted.
     */
    static String complete(String content) {
        int at = content.indexOf("\"items\"");
        int open = at < 0 ? -1 : content.indexOf('[', at);
        StringBuilder kept = new StringBuilder("{\"items\": [");
        if (open >= 0) {
            int depth = 0;
            int start = -1;
            boolean inString = false;
            boolean escaped = false;
            int count = 0;
            for (int i = open + 1; i < content.length(); i++) {
                char c = content.charAt(i);
                if (inString) {
                    if (escaped) escaped = false;
                    else if (c == '\\') escaped = true;
                    else if (c == '"') inString = false;
                } else if (c == '"') {
                    inString = true;
                } else if (c == '{') {
                    if (depth++ == 0) start = i;
                } else if (c == '}') {
                    if (--depth == 0 && start >= 0) {
                        kept.append(count++ == 0 ? "" : ", ").append(content, start, i + 1);
                        start = -1;
                    }
                    if (depth < 0) break;
                } else if (c == ']' && depth == 0) {
                    break;
                }
            }
        }
        return kept.append("]}").toString();
    }

    /**
     * Kinds and boxes, and (task 0184) each item's characters and label words when given; anything else the model wrote
     * is dropped. An item that cannot be placed is not lost.
     */
    VisionPageResult parse(String content, int page) {
        return reading(content, page).result();
    }

    /** {@link #parse}, and (task 0190) whether the model listed one item more than once. */
    private Answer reading(String content, int page) {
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
        if (items == null || !items.isArray()) return failed(notRead(page, LvErrorCode.AI_005, "ANSWER_NOT_READABLE"));
        List<VisionPageResult.Item> found = new ArrayList<>();
        List<VisionPageResult.Item> repeated = new ArrayList<>();
        boolean repeats = false;
        boolean incomplete = false;
        int outOfScale = 0;
        int skipped = 0;
        int notFound = 0;
        List<String> notUsed = new ArrayList<>();
        for (JsonNode node : items) {
            if (namesNothingSensitive(node)) {
                // Task 0195 (real-10): an ID card's other fields named as types of their own (NAME, ADDR, EXP, CLASS)
                // are no item the prompt asks for and nothing to place.
                skipped++;
                continue;
            }
            if (nothingFound(node)) {
                // Task 0197 (LV-280 (1), design chat 4 Dec 04:24; v6d-06, real-24): the model lists each type it did not
                // find with an empty box and no characters. Nothing was seen: no item, and the page is not "incomplete".
                notFound++;
                continue;
            }
            if (outOfScale(node)) {
                // Task 0164 (owner D8, audit M8): a box outside the 0..1000 scale is refused, never clamped to the
                // page's edge: the item can't be placed, so the page goes to a person.
                outOfScale++;
                incomplete = true;
                continue;
            }
            VisionPageResult.Item item = item(node);
            if (item == null) {
                incomplete = true;
                notUsed.add(unusedType(node));
            } else if (!found.contains(item)) found.add(item);
            else {
                repeats = true;
                if (!repeated.contains(item)) repeated.add(item); // task 0249: which items the model listed again
            }
        }
        if (outOfScale > 0) {
            log.warn("VISION_BOX_OUT_OF_SCALE page={} items={} scale={}", page, outOfScale, (int) SCALE);
        }
        if (skipped > 0) log.info("VISION_TYPES_NOT_ASKED page={} items={}", page, skipped);
        if (notFound > 0) log.info("VISION_TYPES_NOT_FOUND page={} items={}", page, notFound);
        // Task 0197 (v6d-06): a page check with no other line in the log; the type alone says why, never a value.
        if (!notUsed.isEmpty()) log.warn("VISION_ITEMS_NOT_USED page={} types={}", page, notUsed);
        List<VisionPageResult.Item> kept = oneOfEachRun(found);
        boolean marched = kept.size() < found.size();
        if (marched) log.warn("VISION_ITEMS_MARCHED page={} items={} kept={}", page, found.size(), kept.size());
        return new Answer(VisionPageResult.read(page, used(), kept, incomplete), List.of(), repeats || marched,
                marched, repeated);
    }

    /** Task 0195: this many items of one kind with the same characters and label words are the model looping. */
    static final int MARCH = 3;

    /**
     * Task 0195 (v6d-18: one credit score listed 46 times, its box one row lower each time, the answer ending normally):
     * {@link #MARCH} or more items of one kind with the same characters and the same label words are one item, the
     * first; the page is then read in part and goes to a person. Two alike (an SSN in a header and in the body) stay two.
     * Task 0196: items without characters are joined only as {@link #MARCH_WITHOUT_CHARACTERS} says; never a signature or
     * a face (a column of initials is real).
     */
    static List<VisionPageResult.Item> oneOfEachRun(List<VisionPageResult.Item> found) {
        Map<String, Integer> count = new java.util.HashMap<>();
        for (VisionPageResult.Item item : found) count.merge(runKey(item), 1, Integer::sum);
        List<VisionPageResult.Item> kept = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (VisionPageResult.Item item : found) {
            boolean picture = item.kind() == VisionPageResult.Kind.SIGNATURE
                    || item.kind() == VisionPageResult.Kind.FACE_PHOTO;
            int least = item.text() != null ? MARCH : picture ? Integer.MAX_VALUE : MARCH_WITHOUT_CHARACTERS;
            if (count.get(runKey(item)) >= least && !seen.add(runKey(item))) continue;
            kept.add(item);
        }
        return kept;
    }

    /**
     * Task 0196 (v6d-18, the final check's reading: 93 credit-score boxes without characters, two columns marching down
     * blank space): this many items of one kind <b>without characters</b>, with the same left edge and the same size, are
     * the model looping too. More than {@link #MARCH}: three bureau scores in one column are real.
     */
    static final int MARCH_WITHOUT_CHARACTERS = 6;

    private static String runKey(VisionPageResult.Item item) {
        if (item.text() == null) {
            // Task 0196: without characters, the box's left edge and size (to 0.005 of the page) stand in for them.
            BoundingBox b = item.box();
            return item.kind() + "|box|" + Math.round(b.left() * 200) + "|" + Math.round(b.width() * 200) + "|"
                    + Math.round(b.height() * 200);
        }
        return item.kind() + "|" + item.text().replaceAll("\\s+", "") + "|"
                + (item.labelWords() == null ? "" : item.labelWords().replaceAll("\\s+", " "));
    }

    /**
     * Task 0195 (real-10, design chat 3 Dec 23:48): the types an ID card's other fields are named by. An item of one of
     * these is skipped, not counted as unplaced. Any other unknown type may name a sensitive kind: it stays unplaced, and
     * the page goes to a person.
     */
    static final java.util.Set<String> NOT_SENSITIVE_TYPES = java.util.Set.of("NAME", "FULL_NAME", "ADDR", "ADDRESS",
            "EXP", "EXPIRY", "EXPIRES", "EXPIRATION", "EXPIRATION_DATE", "EXP_DATE", "ISS", "ISSUED", "ISSUE_DATE",
            "CLASS", "SEX", "GENDER", "HGT", "HEIGHT", "WGT", "WEIGHT", "EYES", "HAIR");

    static boolean namesNothingSensitive(JsonNode node) {
        String type = node.path("type").asString("").trim().toUpperCase(Locale.ROOT)
                .replaceAll("[\\s.\\-]+", "_").replaceAll("^_+|_+$", "");
        return NOT_SENSITIVE_TYPES.contains(type);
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

    /**
     * Task 0197 (LV-280 (1)): an item whose box is an empty list and that has no characters says "none of this type".
     * Task 0197 follow-up (design chat 4 Dec 05:10; real-24): so does a box of four zeros, which covers nothing. Any
     * other unusable box, or such a box with characters, still makes the answer incomplete (fail closed).
     */
    static boolean nothingFound(JsonNode node) {
        if (words(node.path("text")) != null) return false;
        JsonNode box = node.path("box");
        if (!box.isArray()) return false;
        if (box.isEmpty()) return true;
        if (box.size() != 4) return false;
        for (JsonNode n : box) {
            if (!n.isNumber() || n.doubleValue() != 0) return false;
        }
        return true;
    }

    /**
     * Task 0197: why an item could not be used, for the log: a known kind whose box is unusable ("SSN(box)"), or
     * "OTHER" for a type the prompt does not ask for. Never the model's own words: they may be a value.
     */
    static String unusedType(JsonNode node) {
        try {
            return VisionPageResult.Kind.valueOf(node.path("type").asString("").trim().toUpperCase(Locale.ROOT)).name()
                    + "(" + boxShape(node.path("box")) + ")";
        } catch (IllegalArgumentException unknown) {
            return "OTHER";
        }
    }

    /** Task 0197: what was wrong with an item's box, without its numbers. */
    private static String boxShape(JsonNode box) {
        if (box.isMissingNode() || box.isNull()) return "no box";
        if (!box.isArray()) return "not a list";
        if (box.isEmpty()) return "empty";
        if (box.size() != 4) return "size " + Math.min(box.size(), 99);
        boolean zeros = true;
        for (JsonNode n : box) {
            if (!n.isNumber()) return "not numbers";
            zeros &= n.doubleValue() == 0;
        }
        return zeros ? "zeros" : "no area";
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

    /**
     * Task 0283: the page scaled down so its longest side is {@code side} pixels, keeping its shape; the boxes are on a 0
     * to 1000 scale of the image, so they mean the same place. {@code side} 0, a smaller page or an unreadable image:
     * the bytes as they are.
     */
    static byte[] scaled(byte[] png, int side) {
        if (side <= 0) return png;
        try {
            BufferedImage pixels = ImageIO.read(new ByteArrayInputStream(png));
            if (pixels == null) return png;
            int longest = Math.max(pixels.getWidth(), pixels.getHeight());
            if (longest <= side) return png;
            double factor = (double) side / longest;
            int width = Math.max(1, (int) Math.round(pixels.getWidth() * factor));
            int height = Math.max(1, (int) Math.round(pixels.getHeight() * factor));
            BufferedImage smaller = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = smaller.createGraphics();
            try {
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                        java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(pixels, 0, 0, width, height, null);
            } finally {
                g.dispose();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            return ImageIO.write(smaller, "png", out) ? out.toByteArray() : png;
        } catch (IOException | RuntimeException unreadable) {
            return png;
        }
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
            return version.startsWith("second-check-vision-") ? text.trim() : text;
        } catch (IOException e) {
            throw new IllegalStateException(version + " could not be read");
        }
    }
}
