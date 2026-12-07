package com.securedoc.platform.application.casefields.check;

import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldType;
import com.documentplatform.fields.Normalisation;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Task 0107: how each case field is looked for in the documents, from its type and rules. A list (dropdown) code is never
 * printed, and neither is a field the Business Admin marked "not printed in documents": those are not checked.
 */
public final class CaseFieldCheckKinds {

    private static final Pattern NUMBER_ONLY = Pattern.compile("[\\d\\s\\-./]+");
    /** Words of an address that are written many ways (St, Street ...), and the state: not compared. */
    private static final Set<String> ADDRESS_NOISE = Set.of("street", "st", "avenue", "ave", "av", "road", "rd", "drive",
            "dr", "lane", "ln", "boulevard", "blvd", "court", "ct", "suite", "ste", "apt", "apartment", "unit", "place",
            "pl", "way", "highway", "hwy", "parkway", "pkwy", "circle", "cir", "terrace", "ter", "north", "south", "east",
            "west", "floor", "fl", "po", "box", "us", "usa");

    private CaseFieldCheckKinds() { }

    public static Kind kind(FieldSpec spec, boolean notPrinted, List<String> values) {
        if (notPrinted) return Kind.NOT_CHECKED;
        FieldType type = spec.type();
        return switch (type) {
            case DROPDOWN -> Kind.NOT_CHECKED;
            case NUMBER -> Kind.DIGITS;
            case DECIMAL, MONEY -> Kind.MONEY;
            case DATE, DATE_TIME -> Kind.DATE;
            case EMAIL, ADDRESS -> Kind.WORDS;
            case UUID -> Kind.IDENTIFIER;
            case TEXT, CUSTOM_PATTERN -> text(spec, values);
        };
    }

    /** Whether the admin can be told a field is never checked whatever its values (a list). */
    public static boolean neverPrinted(FieldSpec spec) {
        return spec.type() == FieldType.DROPDOWN;
    }

    /**
     * Whether a person can enter or correct the field's value in Review's field check: not an address, a list code or a
     * field with several values (those are corrected on the case). Task 0268: also the Admin rule for "required at
     * export" only (design chat 2026-12-07 01:12, Q3).
     */
    public static boolean enterableInReview(FieldSpec spec) {
        return spec.type() != FieldType.ADDRESS && spec.type() != FieldType.DROPDOWN && !spec.multiValue();
    }

    private static final Pattern NAME_LABEL = Pattern.compile("(?<![\\p{L}])name(?![\\p{L}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * Task 0268 part 6: with the name comparison on, a person's name: plain text of words (no digit) whose display name
     * holds the word "name" ("Borrower name", "Owner name"). An address, an e-mail or other text stays WORDS, so the name
     * rules never hold a case for, say, a branch or a product type.
     */
    public static Kind withNames(Kind kind, FieldSpec spec) {
        boolean text = spec.type() == FieldType.TEXT || spec.type() == FieldType.CUSTOM_PATTERN;
        return kind == Kind.WORDS && text && spec.label() != null && NAME_LABEL.matcher(spec.label()).find() ? Kind.NAME : kind;
    }

    private static Kind text(FieldSpec spec, List<String> values) {
        Normalisation n = spec.normalisation();
        if (n != null && n.strip() == Normalisation.Strip.NON_DIGITS) return Kind.DIGITS;
        if (!values.isEmpty() && values.stream().allMatch(v -> NUMBER_ONLY.matcher(v).matches() && v.matches(".*\\d.*"))) {
            return Kind.DIGITS;
        }
        if (values.stream().anyMatch(v -> v.matches(".*\\d.*"))) return Kind.IDENTIFIER;
        return Kind.WORDS;
    }

    /** The values as compared: an address without its numbers, state and the words written many ways. */
    public static List<String> comparable(FieldSpec spec, List<String> values) {
        if (spec.type() != FieldType.ADDRESS) return values;
        List<String> out = new ArrayList<>();
        for (String value : values) {
            StringBuilder kept = new StringBuilder();
            String[] parts = value.split(",");
            for (int i = 0; i < parts.length; i++) {
                // The last part is "STATE ZIP": compared by neither (the state is written in full or as two letters).
                if (i == parts.length - 1 && parts.length > 2) continue;
                for (String word : parts[i].trim().split("\\s+")) {
                    String w = word.replaceAll("[^\\p{L}]", "").toLowerCase(Locale.ROOT);
                    if (w.length() >= 2 && !ADDRESS_NOISE.contains(w)) kept.append(word).append(' ');
                }
            }
            if (!kept.isEmpty()) out.add(kept.toString().trim());
        }
        return out;
    }
}
