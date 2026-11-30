package com.securedoc.benchmark.vision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.securedoc.benchmark.score.Prediction;
import com.securedoc.benchmark.truth.Truth;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends one page image to a local vision model with the versioned prompt and keeps only item types and
 * boxes from the answer. The model's raw answer is never written anywhere: it is parsed in memory and
 * dropped.
 *
 * <p>Task 0139: the request uses the OpenAI-compatible chat format the product uses ({@code POST /v1/chat/completions},
 * the page as an {@code image_url} data URI). How long a model stays loaded and its context length are the AI server's
 * own settings, and no "think" switch is sent. The box scale is an option ({@code --box-scale}), not a rule per model.
 */
public final class VisionClient {

    /** The prompt of round 1 (task 0033); still the default. */
    public static final String DEFAULT_PROMPT = "v1";
    /** Pages are sent with their longer side at this many pixels (about 127 dpi for a Letter page). */
    public static final int MAX_SIDE = 1400;

    /** How a model writes boxes. The rest of the prompt is the same for every convention. */
    public enum BoxConvention {
        PIXELS("Give each box as [x1, y1, x2, y2] in pixels of this image, which is {W} pixels wide and {H} pixels high, with the origin at the top left.", 0),
        PER_MILLE("Give each box as [x1, y1, x2, y2] on a 0 to 1000 scale of the image width and height, with the origin at the top left.", 1000),
        UNIT("Give each box as [x1, y1, x2, y2] as fractions from 0 to 1 of the image width and height, with the origin at the top left.", 1);

        final String sentence;
        /** The scale of one box value; 0 means pixels of the image. */
        final double scale;

        BoxConvention(String sentence, double scale) {
            this.sentence = sentence;
            this.scale = scale;
        }

        /**
         * Task 0139: the {@code --box-scale} option: {@code 1000} (the default, as the product asks), {@code pixels}
         * or {@code 1} (fractions). It replaces the earlier choice by model name.
         */
        public static BoxConvention forScale(String scale) {
            if (scale == null || scale.isBlank()) return PER_MILLE;
            return switch (scale.trim().toLowerCase(Locale.ROOT)) {
                case "1000" -> PER_MILLE;
                case "pixels" -> PIXELS;
                case "1" -> UNIT;
                default -> throw new IllegalArgumentException("--box-scale must be 1000, pixels or 1, got " + scale);
            };
        }
    }

    public record Answer(List<Prediction> items, double seconds, boolean parseFailed, int promptTokens, int outputTokens) {
    }

    private static final Map<String, String> TEMPLATES = new ConcurrentHashMap<>();

    private final Ollama ollama;
    private final String promptVersion;
    private final BoxConvention defaultConvention;
    private final Map<String, BoxConvention> boxOverrides;

    public VisionClient(Ollama ollama) {
        this(ollama, DEFAULT_PROMPT, BoxConvention.PER_MILLE, Map.of());
    }

    /**
     * @param promptVersion     {@code v1}, {@code v2}, ... ({@code src/main/resources/vision-prompt-<version>.txt})
     * @param defaultConvention the box convention asked of every model ({@code --box-scale}, default 0 to 1000)
     * @param boxOverrides      a box convention per model name given with {@code --boxes}, where one model differs
     */
    public VisionClient(Ollama ollama, String promptVersion, BoxConvention defaultConvention, Map<String, BoxConvention> boxOverrides) {
        this.ollama = ollama;
        this.promptVersion = promptVersion;
        this.defaultConvention = defaultConvention;
        this.boxOverrides = Map.copyOf(boxOverrides);
        template(promptVersion); // refuse an unknown version now, not at the first page
    }

    public BoxConvention convention(String model) {
        return boxOverrides.getOrDefault(model, defaultConvention);
    }

    /** The name recorded with results, for example {@code vision-prompt-v2}. */
    public static String promptName(String version) {
        return "vision-prompt-" + version;
    }

    public static String promptTemplate() {
        return template(DEFAULT_PROMPT);
    }

    /** One version's prompt template, line ends normalised to \n. An unknown version is refused. */
    public static String template(String version) {
        if (version == null || !version.matches("v[0-9]{1,3}")) {
            throw new IllegalArgumentException("prompt version must look like v1, v2, ...");
        }
        return TEMPLATES.computeIfAbsent(version, VisionClient::loadTemplate);
    }

    /** sha256 of the v1 prompt template. */
    public static String promptSha256() {
        return promptSha256(DEFAULT_PROMPT);
    }

    /** sha256 of a prompt template file (after line-end normalisation), recorded with every result. */
    public static String promptSha256(String version) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(template(version).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String prompt(BoxConvention convention, int width, int height) {
        return prompt(DEFAULT_PROMPT, convention, width, height);
    }

    static String prompt(String version, BoxConvention convention, int width, int height) {
        String coords = convention.sentence.replace("{W}", Integer.toString(width)).replace("{H}", Integer.toString(height));
        return template(version).replace("{COORDINATES}", coords);
    }

    public Answer ask(String model, BufferedImage page, int pageNumber) throws IOException, InterruptedException {
        BufferedImage image = fit(page);
        BoxConvention convention = convention(model);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        return parseResponse(ollama.post(CHAT_PATH, request(model, promptVersion, convention, image, png.toByteArray()),
                Duration.ofMinutes(5)), convention, image, pageNumber, model);
    }

    /** Task 0139: the chat path of the OpenAI-compatible format, as the product calls it. */
    static final String CHAT_PATH = "/v1/chat/completions";

    /** The request body: one user message with the prompt text and the page as a PNG data URI. */
    static ObjectNode request(String model, String promptVersion, BoxConvention convention, BufferedImage image, byte[] png) {
        ObjectNode body = Ollama.JSON.createObjectNode();
        body.put("model", model);
        body.put("stream", false);
        body.put("temperature", 0);
        body.put("max_tokens", 1024);
        // No answer schema (response_format): in a trial with a local server it made a model answer {"items": []} on
        // pages with items. The answer is parsed leniently instead (the JSON object inside the reply).
        ArrayNode messages = body.putArray("messages");
        ObjectNode message = messages.addObject();
        message.put("role", "user");
        ArrayNode content = message.putArray("content");
        content.addObject().put("type", "text").put("text", prompt(promptVersion, convention, image.getWidth(), image.getHeight()));
        content.addObject().put("type", "image_url").putObject("image_url")
                .put("url", "data:image/png;base64," + Base64.getEncoder().encodeToString(png));
        return body;
    }

    private Answer parseResponse(TimedResponse timed, BoxConvention convention, BufferedImage image, int pageNumber, String model) {
        JsonNode response = timed.body();
        String content = response.path("choices").path(0).path("message").path("content").asText("");
        Parsed parsed = parse(content, convention, image.getWidth(), image.getHeight(), pageNumber, model);
        return new Answer(parsed.items(), timed.seconds(), parsed.failed(), response.path("usage").path("prompt_tokens").asInt(),
                response.path("usage").path("completion_tokens").asInt());
    }

    record TimedResponse(JsonNode body, double seconds) {
    }

    static BufferedImage fit(BufferedImage page) {
        int longest = Math.max(page.getWidth(), page.getHeight());
        if (longest <= MAX_SIDE) return page;
        double s = (double) MAX_SIDE / longest;
        int w = (int) Math.round(page.getWidth() * s), h = (int) Math.round(page.getHeight() * s);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(page, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    record Parsed(List<Prediction> items, boolean failed) {
    }

    /** Keeps type and box only; anything else the model wrote is ignored. */
    static Parsed parse(String content, BoxConvention convention, int width, int height, int page, String model) {
        List<Prediction> items = new ArrayList<>();
        JsonNode root;
        try {
            String json = content.strip();
            int start = json.indexOf('{');
            int end = json.lastIndexOf('}');
            if (start < 0 || end < start) return new Parsed(items, true);
            root = Ollama.JSON.readTree(json.substring(start, end + 1));
        } catch (IOException | RuntimeException e) {
            return new Parsed(items, true);
        }
        JsonNode list = root.path("items");
        if (!list.isArray()) return new Parsed(items, true);
        for (JsonNode node : list) {
            String type = node.path("type").asText("").trim().toUpperCase(Locale.ROOT);
            JsonNode box = node.path("box");
            if (!Truth.ITEM_TYPES.contains(type) || !box.isArray() || box.size() != 4) continue;
            double x1 = box.get(0).asDouble(), y1 = box.get(1).asDouble(), x2 = box.get(2).asDouble(), y2 = box.get(3).asDouble();
            double sx = convention.scale == 0 ? width : convention.scale;
            double sy = convention.scale == 0 ? height : convention.scale;
            double l = clamp(Math.min(x1, x2) / sx), r = clamp(Math.max(x1, x2) / sx);
            double t = clamp(Math.min(y1, y2) / sy), b = clamp(Math.max(y1, y2) / sy);
            if (r - l <= 0 || b - t <= 0) continue;
            items.add(new Prediction(page, type, new double[]{l, t, r - l, b - t}, "vision:" + model));
        }
        return new Parsed(items, false);
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static String loadTemplate(String version) {
        String file = promptName(version) + ".txt";
        try (InputStream in = VisionClient.class.getResourceAsStream("/" + file)) {
            if (in == null) throw new IllegalArgumentException(file + " missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
