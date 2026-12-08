package com.securedoc.platform.ai.analysis;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Task 0283 (owner 7 Dec 21:54 and 22:06, design chat 22:01 and 22:08): one profile per vision model. Everything tuned
 * for a model lives in its own profile, kept apart and versioned: a data file {@code vision-profiles/<name>.properties}
 * listed in {@code vision-profiles/profiles.txt}. A profile holds only how its model is asked:
 * <ul>
 *   <li>its own Find and second-check prompts (resource files; no shared prompt is edited for one model);</li>
 *   <li>the image's longest side in pixels, the page scaled down to it when larger (0: the page as rendered);</li>
 *   <li>whether the first asking already sends the answer's JSON shape;</li>
 *   <li>its reasoning effort ({@code as-set}: the install's {@code securedoc.ai.reasoning-effort}; e.g. {@code none} for a
 *       model that otherwise thinks aloud before every answer);</li>
 *   <li>its chat template (recorded: the AI server applies the model's own) and, when fine-tuned, its weights file
 *       (name, version, SHA-256);</li>
 *   <li>its placement (task 0283b, P1): {@code box}, the model's box picks the row of its characters as for every
 *       model before; {@code characters}, an item with characters is placed on every place they stand and its box is
 *       never used (see {@code VisionModelPort.placesByCharacters});</li>
 *   <li>its qualification (traps and sets) and whether it passed.</li>
 * </ul>
 * Never the safety rules: an item is still placed by its own characters on the page's words; the final check, the
 * burn check and the traps are the same for every profile.
 * <p>
 * {@code securedoc.ai.vision.model} selects the profile: the one whose model names start the model's name (longest
 * wins). A model with no profile of its own is asked as the first profile listed (today's, unchanged) and the startup
 * line says so. A profile file that is incomplete, or two profiles claiming the same model name, stop the start.
 */
public record VisionProfile(String name, int version, List<String> models, String findPrompt, String secondCheckPrompt,
                            int maxImageSide, boolean shapedFirst, String reasoningEffort, String chatTemplate,
                            String weights, String placement, boolean qualified, String qualification) {

    static final String FOLDER = "vision-profiles/";

    /** {@code reasoning-effort=as-set}: the install's setting is kept. */
    public static final String AS_SET = "as-set";

    /** Task 0283b (P1): {@code placement=box}, the model's box picks the row (every model before). */
    public static final String BOX = "box";

    /** Task 0283b (P1): {@code placement=characters}, an item with characters is placed by them only. */
    public static final String CHARACTERS = "characters";

    /** The profiles as listed, the first being the one for a model with no profile of its own. */
    private static final Map<String, VisionProfile> PROFILES = load();

    public VisionProfile {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name");
        if (version < 1) throw new IllegalArgumentException("version");
        if (maxImageSide < 0) throw new IllegalArgumentException("maxImageSide");
        models = List.copyOf(models);
        if (!BOX.equals(placement) && !CHARACTERS.equals(placement)) throw new IllegalArgumentException("placement");
    }

    /** Task 0283b (P1): {@code placement=characters}. */
    public boolean placesByCharacters() {
        return CHARACTERS.equals(placement);
    }

    /** What a model name selects: the profile, and whether it is that model's own. */
    public record Selected(VisionProfile profile, boolean own) {

        /** For the startup line: {@code name/vN/qualified|not-qualified|not-own}. */
        public String word() {
            return profile.name() + "/v" + profile.version() + "/"
                    + (!own ? "not-own" : profile.qualified() ? "qualified" : "not-qualified");
        }
    }

    /** The profile for this vision model name (as the AI server names it). */
    public static Selected forModel(String model) {
        String key = model == null ? "" : model.strip().toLowerCase(Locale.ROOT);
        VisionProfile best = null;
        int bestLength = -1;
        for (VisionProfile profile : PROFILES.values()) {
            for (String prefix : profile.models()) {
                if (!key.isEmpty() && key.startsWith(prefix) && prefix.length() > bestLength) {
                    best = profile;
                    bestLength = prefix.length();
                }
            }
        }
        return best == null ? new Selected(first(), false) : new Selected(best, true);
    }

    /** The profile of that name; unknown: refused, naming the known ones. */
    public static VisionProfile named(String name) {
        VisionProfile profile = PROFILES.get(name);
        if (profile == null) {
            throw new IllegalStateException("vision profile " + name + " is not known; known: " + String.join(", ", names()));
        }
        return profile;
    }

    /** The profile names, in the order listed (the first: a model with no profile of its own). */
    public static List<String> names() {
        return List.copyOf(PROFILES.keySet());
    }

    static VisionProfile first() {
        return PROFILES.values().iterator().next();
    }

    private static Map<String, VisionProfile> load() {
        List<String> listed = text(FOLDER + "profiles.txt").lines().map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
        if (listed.isEmpty()) throw new IllegalStateException(FOLDER + "profiles.txt lists no profile");
        Map<String, VisionProfile> profiles = new LinkedHashMap<>();
        Map<String, String> claimed = new HashMap<>();
        for (String name : listed) {
            VisionProfile profile = parse(name, properties(FOLDER + name + ".properties"));
            if (profiles.put(name, profile) != null) throw new IllegalStateException("vision profile " + name + " twice");
            for (String prefix : profile.models()) {
                String other = claimed.put(prefix, name);
                if (other != null) {
                    throw new IllegalStateException("vision profiles " + other + " and " + name + " both claim " + prefix);
                }
            }
        }
        return profiles;
    }

    static VisionProfile parse(String name, Properties p) {
        String declared = required(name, p, "name");
        if (!declared.equals(name)) throw new IllegalStateException("vision profile " + name + " names itself " + declared);
        List<String> models = new ArrayList<>();
        for (String model : required(name, p, "models").split(",")) {
            if (!model.isBlank()) models.add(model.strip().toLowerCase(Locale.ROOT));
        }
        if (models.isEmpty()) throw new IllegalStateException("vision profile " + name + ": models is empty");
        String qualified = required(name, p, "qualified");
        if (!qualified.equals("yes") && !qualified.equals("no")) {
            throw new IllegalStateException("vision profile " + name + ": qualified must be yes or no");
        }
        String shaped = required(name, p, "shaped-first");
        if (!shaped.equals("true") && !shaped.equals("false")) {
            throw new IllegalStateException("vision profile " + name + ": shaped-first must be true or false");
        }
        try {
            return new VisionProfile(name, Integer.parseInt(required(name, p, "version")), models,
                    required(name, p, "find-prompt"), required(name, p, "second-check-prompt"),
                    Integer.parseInt(required(name, p, "max-image-side")), Boolean.parseBoolean(shaped),
                    required(name, p, "reasoning-effort"), required(name, p, "chat-template"), required(name, p, "weights"),
                    required(name, p, "placement"), qualified.equals("yes"),
                    required(name, p, "qualification"));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("vision profile " + name + ": " + e.getMessage(), e);
        }
    }

    private static String required(String name, Properties p, String key) {
        String value = p.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("vision profile " + name + " lacks " + key);
        return value.strip();
    }

    private static Properties properties(String resource) {
        Properties p = new Properties();
        try (InputStream in = open(resource)) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("vision profile " + resource + " not readable", e);
        }
        return p;
    }

    private static String text(String resource) {
        try (InputStream in = open(resource)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(resource + " not readable", e);
        }
    }

    private static InputStream open(String resource) {
        InputStream in = VisionProfile.class.getClassLoader().getResourceAsStream(resource);
        if (in == null) throw new IllegalStateException(resource + " is missing");
        return in;
    }
}
