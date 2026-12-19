package com.securedoc.platform.application.review;

import com.securedoc.platform.application.compliance.SensitiveTypeNames;
import com.securedoc.platform.domain.finding.FindingPlacement;

import java.util.Locale;
import java.util.Map;

/**
 * Task 0303: plain words for a {@link ReviewReasons} code, for a business reader (the trial report). One table; the
 * words follow the Review screen's. A code with no words of its own gets a fixed phrase with the code, never free text.
 */
public final class ReviewReasonWords {

    /** A page check's cause. */
    static final Map<String, String> PAGE_CHECK = Map.ofEntries(
            Map.entry("UNREAD", "the page could not be read"),
            Map.entry("PAGE_CHECK", "the page could not be read"),
            Map.entry("TEXT_NOT_READABLE", "the text on the page could not be read"),
            Map.entry("READ_IN_PART", "the page could be read only in part"),
            Map.entry("ITEM_NOT_PLACED", "something sensitive was seen on the page, but its place is unknown"),
            Map.entry("BOX_ON_LETTERS", "a value was seen on the page, but the reading placed it on a label or on letters, not on the value"),
            Map.entry("VISION_OFF", "the page needs the picture reading, which is off for this entity"),
            Map.entry("SLANTED_TEXT_TO_PERSON", "the page has text set at a slant, which the rules cannot check"),
            Map.entry("READING_DOUBTFUL", "the page was read too poorly to trust what the rules found on it"),
            Map.entry("GROUP_INCOMPLETE", "a date of birth without a Social Security Number (an earlier rule)"),
            Map.entry("AI_ANSWER_NOT_USABLE", "the AI's answer for the page could not be used"),
            Map.entry("AI_NOT_CONFIGURED", "no AI was set up to read the page"),
            Map.entry("AI_EMPTY_ON_LONG_PAGE", "the AI found nothing on a long page"),
            Map.entry("AI_EMPTY_WITH_INSTRUCTIONS", "the AI found nothing on a page with words written to an AI"));

    /** A placement's reason; %s is the kind's name. */
    static final Map<String, String> PERSON = Map.ofEntries(
            Map.entry(FindingPlacement.NO_PLACE, "a %s was found in the text, but not where it is on the page"),
            Map.entry(FindingPlacement.LABEL_WITHOUT_VALUE, "a %s label is there, but no value beside it"),
            Map.entry(FindingPlacement.UNREADABLE_AFTER_LABEL, "the marks after a %s label could not be read"),
            Map.entry(FindingPlacement.KINDS_DISAGREE, "two readings disagree whether it is a %s"),
            Map.entry(FindingPlacement.BOX_WORDS_NOT_KIND, "the picture reading says %s, but the words there are not one"),
            Map.entry(FindingPlacement.KIND_UNSURE, "not sure it is a %s"),
            Map.entry(FindingPlacement.TURNED_DIGITS_UNREAD, "a sideways line with a long number not recognised"),
            Map.entry(FindingPlacement.LEFT_READABLE, "a %s still readable in the finished file"),
            Map.entry(FindingPlacement.SHAPE_NEAR_KIND_WORD, "the shape of a %s next to its name, still readable"),
            Map.entry(FindingPlacement.LABEL_NOT_RECOGNISED, "its label is not one LexaVault knows for a %s"),
            Map.entry(FindingPlacement.LABELS_NOT_RECOGNISED_ON_PAGE,
                    "several labels on the page are not known for a %s"),
            Map.entry("PERSON", "a person's decision on a %s"));

    /** The case field check's outcome. */
    static final Map<String, String> FIELD_CHECK = Map.ofEntries(
            Map.entry("DIFFERENT", "the case's fields do not match the documents"),
            Map.entry("CLOSE_UNCONFIRMED", "the case's fields nearly match the documents, not confirmed"));

    private ReviewReasonWords() {
    }

    /** Plain words for one code. */
    public static String words(String code) {
        if (code == null || code.isBlank()) return "no reason recorded";
        if (code.equals("FIELD_CHECK")) return "the case's fields need a person's check";
        int colon = code.indexOf(':');
        if (colon < 0) return "held for a person (code " + code + ")";
        String head = code.substring(0, colon);
        String tail = code.substring(colon + 1);
        return switch (head) {
            case "FINAL_CHECK" -> tail.equals("UNREAD") ? "the final check could not read the page"
                    : "the final check found " + article(kind(tail)) + " still readable";
            case "SECOND_CHECK" -> tail.equals("UNREAD") ? "the second check could not read the page"
                    : "the second check found " + article(kind(tail));
            case "PAGE_CHECK" -> PAGE_CHECK.getOrDefault(tail, "the page needs a person's look (code " + tail + ")");
            case "VISION_SCORE" -> "the picture reading was not sure enough of " + article(kind(tail));
            case "LOW_CONFIDENCE" -> "not sure it is " + article(kind(tail));
            case "FIELD_CHECK" -> FIELD_CHECK.getOrDefault(tail, "the case's fields need a person's check (code " + tail + ")");
            default -> PERSON.containsKey(head) ? String.format(Locale.ROOT, PERSON.get(head), kind(tail))
                    : "held for a person (code " + head + ") on " + article(kind(tail));
        };
    }

    /** True when {@link #words} has words of its own for the code (no fallback with the code in it). */
    public static boolean known(String code) {
        return !words(code).contains("(code ");
    }

    /** The kind's name inside a sentence: "date of birth", but "Social Security Number" and "ITIN" as they are. */
    static String kind(String key) {
        String name = SensitiveTypeNames.name(key);
        if (name.length() < 2 || name.startsWith("Social Security")) return name;
        String first = name.split(" ", 2)[0];
        if (first.equals(first.toUpperCase(Locale.ROOT))) return name;
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    private static String article(String name) {
        if (name.isEmpty()) return name;
        char c = Character.toLowerCase(name.charAt(0));
        return ("aeiou".indexOf(c) >= 0 ? "an " : "a ") + name;
    }
}
