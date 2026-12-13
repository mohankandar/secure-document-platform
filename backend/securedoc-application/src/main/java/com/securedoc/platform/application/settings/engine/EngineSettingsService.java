package com.securedoc.platform.application.settings.engine;

import com.securedoc.platform.application.exception.PersonFacingStateException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.domain.error.LvErrorCode;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Task 0351: Platform Operations' "Engine settings": what the page shows, and the rules for a change. A change writes a
 * new engine profile, which reaches new cases only. Anything not clearly allowed is refused and nothing is written:
 * <ul>
 *   <li>a choice this release does not know, or a value not on offer;</li>
 *   <li>the two readers (one value each today; design note (c));</li>
 *   <li>the manager's "Flagged items" until it is built and proven (DECISIONS 12 Dec 15:38);</li>
 *   <li>the manager's re-read "off" without a licence for tests (DECISIONS 13 Dec 10:54);</li>
 *   <li>a model the AI server does not list, or any model while the server does not answer (design note (d));</li>
 *   <li>a change based on a profile that is no longer the current one (another change was saved meanwhile).</li>
 * </ul>
 */
public final class EngineSettingsService {

    /** Values a choice lists that cannot be chosen yet, with why (shown on the page). */
    static final Map<String, String> NOT_YET = Map.of(EngineChoice.FLAGGED_ITEMS,
            "Flagged items is not available yet: it is offered once it is built and proven.");

    /** One row of the page. {@code offered}: the values that may be chosen now (empty when none can be). */
    public record Row(EngineChoice choice, String value, String defaultValue, List<String> offered, boolean changeable,
                      String whyNot) {
    }

    /** The page: the current profile's id and when it was saved, and one row per choice. */
    public record View(UUID profileId, java.time.Instant savedAt, String savedBy, List<Row> rows) {
    }

    /** One choice that a change moved: from, to. */
    public record Moved(EngineChoice choice, String from, String to) {
    }

    /** A saved change: the new profile and what it moved. */
    public record Saved(EngineProfile profile, List<Moved> moved) {
    }

    private final EngineProfiles profiles;
    private final Function<EngineChoice, Optional<List<String>>> offeredModels;
    private final BooleanSupplier licenceForTests;

    /**
     * @param offeredModels   for a model choice, the models its AI server lists; empty when the server does not answer
     * @param licenceForTests whether this install runs under a licence for tests (asked at each change)
     */
    public EngineSettingsService(EngineProfiles profiles, Function<EngineChoice, Optional<List<String>>> offeredModels,
                                 BooleanSupplier licenceForTests) {
        this.profiles = Objects.requireNonNull(profiles);
        this.offeredModels = Objects.requireNonNull(offeredModels);
        this.licenceForTests = Objects.requireNonNull(licenceForTests);
    }

    public View view() {
        EngineProfile current = current();
        List<Row> rows = new ArrayList<>();
        for (EngineChoice choice : EngineChoice.values()) {
            String value = current.value(choice);
            List<String> offered = List.of();
            String whyNot = null;
            if (!choice.changeable()) {
                whyNot = "Only one is offered today; a second is offered once it is proven.";
            } else if (choice.isModel()) {
                Optional<List<String>> models = offeredModels.apply(choice);
                if (models.isEmpty()) whyNot = "The AI server did not answer, so its models cannot be listed now.";
                else offered = models.get();
            } else {
                offered = choice.fixedValues().stream().filter(v -> mayChoose(choice, v)).toList();
            }
            String defaultValue = choice.isModel() ? "" : choice.defaultValue();
            rows.add(new Row(choice, value, defaultValue, offered, whyNot == null, whyNot));
        }
        return new View(current.id(), current.createdAt(), current.createdBy(), List.copyOf(rows));
    }

    /**
     * Saves a change: {@code values} by choice name; {@code basedOn} the profile the page showed. Choices not named keep
     * their value.
     */
    public Saved change(Map<String, String> values, UUID basedOn, String actor) {
        if (values == null || values.isEmpty()) throw refused("values is required");
        if (basedOn == null) throw refused("profileId is required");
        Objects.requireNonNull(actor, "actor");
        EngineProfile current = current();
        if (!current.id().equals(basedOn)) throw savedMeanwhile();
        Map<EngineChoice, String> next = new EnumMap<>(EngineChoice.class);
        for (EngineChoice c : EngineChoice.values()) next.put(c, current.value(c));
        List<Moved> moved = new ArrayList<>();
        for (var entry : values.entrySet()) {
            EngineChoice choice = EngineChoice.ofKey(entry.getKey())
                    .orElseThrow(() -> refused("Not an engine setting: " + entry.getKey()));
            String value = entry.getValue() == null ? "" : entry.getValue().strip();
            String from = current.value(choice);
            if (value.equals(from)) continue;
            check(choice, value);
            next.put(choice, value);
            moved.add(new Moved(choice, from, value));
        }
        if (moved.isEmpty()) throw refused("Nothing was changed");
        try {
            return new Saved(profiles.add(next, actor, current.id()), List.copyOf(moved));
        } catch (EngineProfiles.StaleProfile meanwhile) {
            throw savedMeanwhile();
        }
    }

    private void check(EngineChoice choice, String value) {
        if (!choice.changeable()) {
            throw refused(choice.key() + " cannot be changed yet: only one is offered today");
        }
        if (choice.isModel()) {
            List<String> models = offeredModels.apply(choice).orElseThrow(() -> refused(
                    choice.key() + ": the AI server did not answer, so the model cannot be checked. Try again later"));
            if (!models.contains(value)) throw refused(choice.key() + ": the AI server does not offer this model");
            return;
        }
        if (!choice.fixedValues().contains(value)) {
            throw refused(choice.key() + " can be " + String.join(", ", choice.fixedValues()));
        }
        if (NOT_YET.containsKey(value)) throw refused(NOT_YET.get(value));
        if (choice == EngineChoice.MANAGER_REREAD && EngineChoice.OFF.equals(value) && !licenceForTests.getAsBoolean()) {
            throw refused("The manager's picture re-read can be off only under a licence for tests");
        }
    }

    private boolean mayChoose(EngineChoice choice, String value) {
        if (NOT_YET.containsKey(value)) return false;
        return !(choice == EngineChoice.MANAGER_REREAD && EngineChoice.OFF.equals(value)
                && !licenceForTests.getAsBoolean());
    }

    private EngineProfile current() {
        return profiles.current().orElseThrow(() -> new PersonFacingStateException(LvErrorCode.CFG_001,
                "The engine settings are not written yet: they are written when the app starts. Try again shortly."));
    }

    private static ValidationException refused(String message) {
        return new ValidationException(LvErrorCode.CFG_001, message);
    }

    private static PersonFacingStateException savedMeanwhile() {
        return new PersonFacingStateException(LvErrorCode.CFG_001,
                "Another change to the engine settings was saved meanwhile. Reload the page and try again.");
    }
}
