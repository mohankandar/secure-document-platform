package com.securedoc.platform.application.settings.engine;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0351: one engine profile, the values of the engine's real choices as saved once ({@code engine_profiles},
 * changelog 126). A profile is never changed: a change writes a new one, and the newest is the current one. A case keeps
 * the profile it started with ({@code document_packages.engine_profile_id}), so a change reaches new cases only.
 *
 * @param id        the profile's id
 * @param choices   the value of each choice; a choice this profile does not hold has no entry
 * @param createdAt when it was saved
 * @param createdBy who saved it (an actor id, or {@link #FROM_INSTALL} for the profile written from the install's
 *                  settings at the first start)
 */
public record EngineProfile(UUID id, Map<EngineChoice, String> choices, Instant createdAt, String createdBy) {

    /** The writer of the first profile, made from the install's settings at the first start after the upgrade. */
    public static final String FROM_INSTALL = "install-settings";

    public EngineProfile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(createdBy, "createdBy");
        EnumMap<EngineChoice, String> copy = new EnumMap<>(EngineChoice.class);
        if (choices != null) choices.forEach((k, v) -> {
            if (k != null && v != null) copy.put(k, v);
        });
        choices = Collections.unmodifiableMap(copy);
    }

    /** The choice's value; the product's default when the profile does not hold it. */
    public String value(EngineChoice choice) {
        String v = choices.get(choice);
        return v != null ? v : choice.defaultValue();
    }

    /** Whether an on/off choice is on (the value {@link EngineChoice#ON}). */
    public boolean on(EngineChoice choice) {
        return EngineChoice.ON.equals(value(choice));
    }
}
