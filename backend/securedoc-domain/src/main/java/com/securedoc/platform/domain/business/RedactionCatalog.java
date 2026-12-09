package com.securedoc.platform.domain.business;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.kinds.KindsList;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Task 0062 (R1): the redaction catalog, one entry per identifier kind. It is the only list of the kinds an entity's
 * policy can hold; the defaults, the locked items, what the AI is asked for and the styles allowed are read here.
 */
public final class RedactionCatalog {

    /** How a kind is found. */
    public enum DetectionMethod {
        /** The AI and the pattern detectors. */
        AI_AND_PATTERN,
        /** Pattern detectors only. */
        PATTERN,
        /** The AI only (task 0072); every finding goes to a person. */
        AI,
        /** On the page image: the signature detector and the vision model (task 0064). */
        IMAGE
    }

    /**
     * @param onByDefault     on for a new entity
     * @param locked          always on, always removed in full, not switchable
     * @param lastFourAllowed the style "keep the last 4" can be chosen
     */
    public record Entry(EntityType kind, String name, DetectionMethod detection, RedactionStyle defaultStyle,
                        boolean onByDefault, boolean locked, boolean lastFourAllowed) {
        public Entry {
            if (locked && (lastFourAllowed || !onByDefault || defaultStyle != RedactionStyle.REMOVE_FULLY)) {
                throw new IllegalArgumentException("A locked item is on and always removed in full");
            }
            if (defaultStyle == RedactionStyle.KEEP_LAST_FOUR && !lastFourAllowed) {
                throw new IllegalArgumentException("The default style must be one the kind allows");
            }
        }
    }

    /**
     * Task 0317: read from the kinds list ({@link KindsList}), the kinds with their own enum constant, in the list's
     * order. The list holds today's answers (names, detection, default, locked, styles), proven by RedactionCatalogTest.
     */
    private static final Map<EntityType, Entry> ENTRIES = index(KindsList.builtIn());

    private static final Set<EntityType> LOCKED = where(Entry::locked);
    private static final Set<EntityType> ON_BY_DEFAULT = where(Entry::onByDefault);
    private static final Set<EntityType> ASKED_OF_AI = where(e -> e.detection() == DetectionMethod.AI_AND_PATTERN
            || e.detection() == DetectionMethod.AI);
    private static final Set<EntityType> ALWAYS_REVIEWED = where(e -> e.detection() == DetectionMethod.AI);
    private static final Set<EntityType> LAST_FOUR = where(Entry::lastFourAllowed);
    private static final Set<EntityType> ON_WHEN_NOT_STORED =
            Collections.unmodifiableSet(EnumSet.of(EntityType.NATIONAL_ID_NUMBER));

    private RedactionCatalog() {
    }

    /** In the order the screens list them. */
    public static List<Entry> entries() {
        return List.copyOf(ENTRIES.values());
    }

    public static Set<EntityType> kinds() {
        return ENTRIES.keySet();
    }

    public static Set<EntityType> lockedKinds() {
        return LOCKED;
    }

    public static Set<EntityType> onByDefault() {
        return ON_BY_DEFAULT;
    }

    public static Set<EntityType> askedOfAi() {
        return ASKED_OF_AI;
    }

    /** Task 0072: a finding of these kinds is never applied without a person, whatever the policy and its confidence. */
    public static Set<EntityType> alwaysReviewed() {
        return ALWAYS_REVIEWED;
    }

    public static Set<EntityType> lastFourAllowed() {
        return LAST_FOUR;
    }

    /**
     * Task 0291: on-by-default kinds added after the entities' switches were stored (migration 070 wrote one row per kind
     * then). An entity whose stored switches have no row for one of these has it on, as a new entity has, until its
     * policy is next saved (which writes the row). No data migration.
     */
    public static Set<EntityType> onWhenNotStored() {
        return ON_WHEN_NOT_STORED;
    }

    public static boolean isLocked(EntityType kind) {
        return LOCKED.contains(kind);
    }

    private static Map<EntityType, Entry> index(KindsList list) {
        Map<EntityType, Entry> map = new LinkedHashMap<>();
        for (KindsList.Kind kind : list.kinds()) {
            EntityType type = kind.builtIn().orElse(null);
            if (type == null) continue;
            Entry entry = new Entry(type, kind.name(), kind.detection(), kind.styles().get(0), kind.onByDefault(),
                    kind.locked(), kind.styles().contains(RedactionStyle.KEEP_LAST_FOUR));
            if (map.put(entry.kind(), entry) != null) throw new IllegalStateException("One entry per kind");
        }
        return Collections.unmodifiableMap(map);
    }

    private static Set<EntityType> where(Predicate<Entry> test) {
        EnumSet<EntityType> kinds = EnumSet.noneOf(EntityType.class);
        ENTRIES.values().stream().filter(test).forEach(e -> kinds.add(e.kind()));
        return Collections.unmodifiableSet(kinds);
    }
}
