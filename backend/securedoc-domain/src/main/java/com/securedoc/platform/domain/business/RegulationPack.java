package com.securedoc.platform.domain.business;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.kinds.KindsList;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Task 0062 (R1): a regulation pack is a named set of catalog kinds an entity switches on together. What it covers and
 * what it doesn't is said in plain words: a pack helps with a rule, it is not compliance with it. The names are stored.
 *
 * <p>Task 0317: a pack is a preset of the kinds list ({@link KindsList}); its words, its kinds and what it turns on
 * with it are read there. The constants stay, as the stored names; the list must hold exactly these presets.</p>
 */
public enum RegulationPack {
    GLBA,
    PCI_DSS,
    HIPAA,
    FRCP_5_2;

    static {
        for (KindsList.Preset preset : KindsList.builtIn().presets()) {
            boolean known = false;
            for (RegulationPack pack : values()) known |= pack.name().equals(preset.key());
            if (!known) throw new IllegalStateException("Kinds list preset " + preset.key() + " is no regulation pack");
        }
        for (RegulationPack pack : values()) pack.preset();
    }

    private KindsList.Preset preset() {
        return KindsList.builtIn().preset(name())
                .orElseThrow(() -> new IllegalStateException("Kinds list has no preset " + name()));
    }

    /** Task 0083: turning this pack on also turns the second check on (it can be turned off again by hand). */
    public boolean secondCheck() {
        return preset().secondCheck();
    }

    /** Task 0065: this pack suggests the document context; it stays off until the entity turns it on itself. */
    public boolean suggestsDocumentContext() {
        return preset().suggestsDocumentContext();
    }

    public String displayName() {
        return preset().name();
    }

    public String covers() {
        return preset().covers();
    }

    public String notCovered() {
        return preset().notCovered();
    }

    public Set<EntityType> kinds() {
        return builtIns(preset().kinds());
    }

    /** Task 0072: kinds that fit the rule and stay off with the pack, until the entity turns them on itself. */
    public Set<EntityType> suggested() {
        return builtIns(preset().suggestedKinds());
    }

    private static Set<EntityType> builtIns(Iterable<String> keys) {
        EnumSet<EntityType> kinds = EnumSet.noneOf(EntityType.class);
        for (String key : keys) {
            KindsList.builtIn().kind(key).flatMap(KindsList.Kind::builtIn).ifPresent(kinds::add);
        }
        return Collections.unmodifiableSet(kinds);
    }
}
