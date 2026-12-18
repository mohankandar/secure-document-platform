package com.securedoc.platform.domain.find;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.DocumentId;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What Find saw in one document: every value seen, covered, left visible or sent to a person, with its kind, place,
 * outcome, reason code and source, and the versions that decided it. Never a value: every field is an enum, a number,
 * a box or a code checked to be a code, so nothing read from a page can be carried here. The same page and versions
 * give an equal result (the seen values are kept in a fixed order), so two builds can be compared value by value.
 * {@code searchRecord} is the id of the search's record (which engines and settings made it); none for a result made
 * from saved findings alone, or before the search writes one.
 */
public record FindResult(DocumentId document, String kindsListVersion, Map<String, String> versions, List<Seen> seen,
                         UUID searchRecord) {

    /** What became of a value seen. */
    public enum Outcome {
        /** Covered in the finished file. */
        COVER,
        /** Left visible, with the reason it is not the kind (another kind's label, no label and a weak shape, ...). */
        VISIBLE,
        /** A person decides. */
        PERSON
    }

    /** Which reader saw it. */
    public enum Source { RULE, AI_TEXT, VISION, OCR, BARCODE }

    /** A code: capitals, digits after the first letter, and underscores; never a value from a page. */
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,59}");
    /** A version: letters, digits and . + - _ : (an engine's or a list's version, never page text). */
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.+\\-_:]{0,79}");

    private static final Comparator<Seen> ORDER = Comparator.comparingInt(Seen::page)
            .thenComparing(Seen::kind)
            .thenComparingDouble(s -> s.box() == null ? -1 : s.box().top())
            .thenComparingDouble(s -> s.box() == null ? -1 : s.box().left())
            .thenComparingDouble(s -> s.box() == null ? -1 : s.box().width())
            .thenComparingDouble(s -> s.box() == null ? -1 : s.box().height())
            .thenComparing(Seen::outcome)
            .thenComparing(s -> s.reason() == null ? "" : s.reason())
            .thenComparing(Seen::source)
            .thenComparing(Seen::keepLastFour);

    public FindResult {
        Objects.requireNonNull(document, "document");
        if (kindsListVersion != null && !VERSION.matcher(kindsListVersion).matches()) {
            throw new IllegalArgumentException("kinds list version is not a version");
        }
        Map<String, String> sorted = new TreeMap<>();
        (versions == null ? Map.<String, String>of() : versions).forEach((name, version) -> {
            if (!CODE.matcher(name).matches() || version == null || !VERSION.matcher(version).matches()) {
                throw new IllegalArgumentException("a version must be a code and a version");
            }
            sorted.put(name, version);
        });
        versions = java.util.Collections.unmodifiableMap(sorted);
        List<Seen> ordered = new ArrayList<>(seen == null ? List.of() : seen);
        ordered.forEach(Objects::requireNonNull);
        ordered.sort(ORDER);
        seen = List.copyOf(ordered);
    }

    /** A result with no search record yet. */
    public FindResult(DocumentId document, String kindsListVersion, Map<String, String> versions, List<Seen> seen) {
        this(document, kindsListVersion, versions, seen, null);
    }

    /** The same result, made by the search whose record is {@code record}. */
    public FindResult withSearchRecord(UUID record) {
        return new FindResult(document, kindsListVersion, versions, seen, Objects.requireNonNull(record, "record"));
    }

    /** One value seen: where, what became of it and why. */
    public record Seen(int page, EntityType kind, BoundingBox box, Outcome outcome, String reason, Source source,
                       boolean keepLastFour) {
        public Seen {
            if (page < 1) throw new IllegalArgumentException("page counts from 1");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(source, "source");
            if (reason != null && !CODE.matcher(reason).matches()) {
                throw new IllegalArgumentException("a reason is a code");
            }
            if (outcome == Outcome.VISIBLE && reason == null) {
                throw new IllegalArgumentException("a value left visible says why");
            }
        }
    }

    /** How many values of each kind, on each page, had each outcome. */
    public Map<EntityType, Map<Integer, Map<Outcome, Integer>>> counts() {
        Map<EntityType, Map<Integer, Map<Outcome, Integer>>> out = new EnumMap<>(EntityType.class);
        for (Seen s : seen) {
            out.computeIfAbsent(s.kind(), k -> new TreeMap<>())
                    .computeIfAbsent(s.page(), p -> new EnumMap<>(Outcome.class))
                    .merge(s.outcome(), 1, Integer::sum);
        }
        return out;
    }

    /** How many values of a kind had an outcome, on every page. */
    public int count(EntityType kind, Outcome outcome) {
        return (int) seen.stream().filter(s -> s.kind() == kind && s.outcome() == outcome).count();
    }
}
