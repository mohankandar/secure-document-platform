package com.securedoc.platform.api.find;

import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.ai.analysis.SensitiveContentPromptBuilder;
import com.securedoc.platform.ai.analysis.VisionModelAdapter;
import com.securedoc.platform.api.observability.OperationsLogLines;
import com.securedoc.platform.application.find.SearchRecord;
import com.securedoc.platform.application.find.SearchRecordSource;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.kinds.KindsList;
import org.springframework.core.env.Environment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What would search one of the entity's documents now. Engines: the kinds list, the AI prompts, the reader, and each AI
 * model as a SHA-256 of its name (the product names no model), and the app's build. Settings: the entity's policy, and the install's switches
 * as {@code STARTUP_SETTINGS} lists them, less what names a machine, a place or a model.
 */
public final class SearchRecordFromSettings implements SearchRecordSource {

    /** {@code STARTUP_SETTINGS} entries left out: hosts, models (recorded as a hash), paths, this server's name. */
    static final Set<String> NOT_RECORDED = Set.of("aiHost", "visionHost", "textModel", "visionModel", "workFolder",
            "logFile", "nodeId");

    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9._:+,\\-]{1,200}");

    private final Environment environment;
    private final TenantRedactionPolicyRepository policies;
    private final String build;

    /** {@code build}: the app's build (version and build time), or null when the jar carries none. */
    public SearchRecordFromSettings(Environment environment, TenantRedactionPolicyRepository policies, String build) {
        this.environment = Objects.requireNonNull(environment);
        this.policies = Objects.requireNonNull(policies);
        this.build = build;
    }

    /** The build as the record names it: version and build time, until the decision table has a version of its own. */
    public static String build(org.springframework.boot.info.BuildProperties properties) {
        if (properties == null || properties.getVersion() == null) return null;
        return properties.getVersion() + (properties.getTime() == null ? "" : "+" + properties.getTime());
    }

    @Override
    public SearchRecord now(TenantId tenant) {
        var stored = policies.findByTenantId(tenant);
        Map<String, String> settings = settings(stored.orElse(TenantRedactionPolicy.defaults(tenant)),
                OperationsLogLines.startupSettingsLine(environment));
        if (stored.isEmpty()) settings.put("policy.changedAt", "default");
        return SearchRecord.of(engines(), settings);
    }

    Map<String, String> engines() {
        Map<String, String> engines = new TreeMap<>();
        engines.put("kindsList", KindsList.builtIn().version());
        engines.put("textPrompt", OpenAiCompatibleSensitiveContentAnalysisAdapter.VERSION);
        engines.put("textPrompt.names", SensitiveContentPromptBuilder.NAMES_VERSION);
        engines.put("textPrompt.secondCheck", SensitiveContentPromptBuilder.SECOND_CHECK_VERSION);
        engines.put("textPrompt.namedKind", SensitiveContentPromptBuilder.NAMED_KIND_VERSION);
        engines.put("visionPrompt", VisionModelAdapter.PROMPT_VERSION);
        engines.put("textModel", modelHash(environment.getProperty("securedoc.ai.model", "")));
        engines.put("visionModel", modelHash(environment.getProperty("securedoc.ai.vision.model", "")));
        engines.put("app", build == null || build.isBlank() ? "unknown" : word(build));
        return engines;
    }

    static Map<String, String> settings(TenantRedactionPolicy policy, String startupSettingsLine) {
        Map<String, String> settings = new TreeMap<>();
        settings.put("policy.kindsOn", names(policy.enabledEntityTypes()));
        settings.put("policy.keepLastFour", names(policy.keepLastFour()));
        settings.put("policy.packs", names(policy.packs()));
        settings.put("policy.reviewMode", policy.reviewMode().name());
        settings.put("policy.autoRedactThreshold", Double.toString(policy.autoRedactThreshold()));
        settings.put("policy.maskSsnLastFour", Boolean.toString(policy.maskSsnLastFour()));
        settings.put("policy.lockedItems", Boolean.toString(policy.lockedItemsOn()));
        settings.put("policy.vision", Boolean.toString(policy.vision().enabled()));
        settings.put("policy.visionOcrThreshold", Double.toString(policy.vision().ocrThreshold()));
        settings.put("policy.secondCheck", Boolean.toString(policy.secondCheck()));
        settings.put("policy.caseInstructions", Boolean.toString(policy.caseInstructions()));
        settings.put("policy.finalCheckReread", Boolean.toString(policy.finalCheckReread()));
        settings.put("policy.searchableRedactedPages", Boolean.toString(policy.searchableRedactedPages()));
        settings.put("policy.changedAt", policy.updatedAt() == null ? "never" : policy.updatedAt().toString());
        String line = startupSettingsLine.strip();
        if (line.startsWith("STARTUP_SETTINGS")) line = line.substring("STARTUP_SETTINGS".length()).strip();
        for (String entry : line.split("\\s+")) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String name = entry.substring(0, eq);
            if (NOT_RECORDED.contains(name)) continue;
            settings.put("install." + name, word(entry.substring(eq + 1)));
        }
        return settings;
    }

    /** A setting's word as the record keeps it: '/' becomes ':'; anything else not plain is "unreadable". */
    static String word(String value) {
        String v = value == null ? "" : value.strip().replace('/', ':');
        return WORD.matcher(v).matches() ? v : "unreadable";
    }

    static String modelHash(String model) {
        if (model == null || model.isBlank()) return "none";
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(model.strip().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String names(Collection<? extends Enum<?>> values) {
        if (values == null || values.isEmpty()) return "none";
        return values.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }
}
