package com.securedoc.platform.api.platform.engine;

import com.securedoc.platform.application.settings.engine.EngineChoice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Task 0351 (design note section 5): "date last proven", a release fact shipped with the build in
 * {@code engine-choices.json}: per choice and value, the date and round of the last merge proof that ran with it. B adds
 * a line in each round's merge report. A value with no line, a line that does not read, or a file that does not read:
 * "not proven" (never a date made up); a file that does not read is logged once.
 */
public final class EngineProofs {

    public static final String RESOURCE = "engine-choices.json";
    private static final Logger log = LoggerFactory.getLogger(EngineProofs.class);

    /** The last proof of one value: its date and the round id. */
    public record Proof(LocalDate date, String round) {
    }

    private final Map<String, Proof> proofs;

    private EngineProofs(Map<String, Proof> proofs) {
        this.proofs = proofs;
    }

    /** The file shipped in the jar. */
    public static EngineProofs shipped() {
        try (InputStream in = EngineProofs.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("missing");
            return of(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.warn("ENGINE_PROOFS_NOT_READ type={}", e.getClass().getSimpleName());
            return new EngineProofs(Map.of());
        }
    }

    /** From the file's text; a line that does not read is left out (that value: not proven). */
    static EngineProofs of(String json) {
        JsonNode root = JsonMapper.builder().build().readTree(json);
        if (root.path("format").asInt(0) != 1) throw new IllegalStateException("format");
        Map<String, Proof> out = new HashMap<>();
        for (JsonNode line : root.path("proven")) {
            Optional<EngineChoice> choice = EngineChoice.ofKey(line.path("choice").asText(""));
            String value = line.path("value").asText("");
            String round = line.path("round").asText("");
            LocalDate date;
            try {
                date = LocalDate.parse(line.path("date").asText(""));
            } catch (RuntimeException notADate) {
                continue;
            }
            if (choice.isEmpty() || value.isBlank() || round.isBlank()) continue;
            Proof proof = new Proof(date, round.strip());
            out.merge(choice.get().key() + "=" + value.strip(), proof, (a, b) -> a.date().isAfter(b.date()) ? a : b);
        }
        return new EngineProofs(Map.copyOf(out));
    }

    /** The last proof of {@code value} for {@code choice}, if any. */
    public Optional<Proof> last(EngineChoice choice, String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        return Optional.ofNullable(proofs.get(choice.key() + "=" + value.strip()));
    }
}
