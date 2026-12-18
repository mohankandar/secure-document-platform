package com.securedoc.platform.domain.vision;

import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;

import java.util.List;
import java.util.Objects;

/**
 * Task 0064: what the vision model answered for one page: kinds and boxes. Task 0184: an item may also carry the
 * characters and the label words the model read. They are values: kept in memory and in the vision job's file in the
 * case's processing store (with the page text, deleted with the case), written to the local debug trace, and never
 * logged or stored in the database.
 *
 * @param code       why the page was not read, as an LV code; null when it was read or vision is switched off
 * @param reason     an internal code only (for example MODEL_NOT_INSTALLED); null when the page was read, or (task 0190) READ_IN_PART for a page read in part
 * @param model      the model that read the page; null when it was not read
 * @param incomplete the model named items that could not be placed, or (task 0190) the answer stopped before the end: the page also goes to a person
 * @param looped     task 0249: for a page read in part, the items whose repeating made the answer loop, when every one of
 *                   them is a placeholder (characters without a digit) and the next asking was complete; empty otherwise.
 *                   Only the final check uses it (against its own covers); everywhere else the page is read in part.
 */
public record VisionPageResult(int page, boolean read, String code, String reason, AiModel model, List<Item> items,
                               boolean incomplete, List<Item> looped) {

    public VisionPageResult(int page, boolean read, String code, String reason, AiModel model, List<Item> items,
                            boolean incomplete) {
        this(page, read, code, reason, model, items, incomplete, List.of());
    }

    /** The kinds the prompt asks for. The names are the prompt's; never rename one. */
    public enum Kind {
        SSN, DATE_OF_BIRTH, CREDIT_CARD_NUMBER, CREDIT_SCORE, BANK_ACCOUNT, ROUTING_NUMBER, GOVERNMENT_ID, SIGNATURE,
        FACE_PHOTO,
        /** Task 0195 (prompt v5): a card's security code. */
        CVV
    }

    /**
     * @param checkLine  task 0092: the shape of a check's line said where it is, not the model
     * @param text       task 0184: the characters as the model read them; null when it gave none
     * @param labelWords task 0184: the label words printed beside or above the item, as the model read them; null when
     *                   it gave none
     */
    public record Item(Kind kind, BoundingBox box, boolean checkLine, String text, String labelWords) {
        public Item(Kind kind, BoundingBox box) {
            this(kind, box, false);
        }

        public Item(Kind kind, BoundingBox box, boolean checkLine) {
            this(kind, box, checkLine, null, null);
        }

        public Item {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(box, "box");
            text = blankToNull(text);
            labelWords = blankToNull(labelWords);
        }

        /** The same item at another place (an image half, a turned image put back on the page). */
        public Item withBox(BoundingBox place) {
            return new Item(kind, place, checkLine, text, labelWords);
        }

        private static String blankToNull(String s) {
            return s == null || s.isBlank() ? null : s.strip();
        }

        /** No value in the text form (it is used in messages and test names). */
        @Override
        public String toString() {
            return "Item[" + kind + " " + box + (checkLine ? " checkLine" : "") + (text != null ? " text" : "")
                    + (labelWords != null ? " label" : "") + "]";
        }
    }

    public VisionPageResult {
        if (page < 1) throw new IllegalArgumentException("Page must be >= 1");
        items = List.copyOf(items);
        looped = looped == null ? List.of() : List.copyOf(looped);
        // Task 0249: only a page read in part names the items its answer looped on.
        if (!looped.isEmpty() && !READ_IN_PART.equals(reason)) throw new IllegalArgumentException("Inconsistent vision result");
        // Task 0190: a page read in part carries READ_IN_PART and is always incomplete (it goes to a person).
        boolean consistent = read ? model != null && code == null && (reason == null || incomplete && READ_IN_PART.equals(reason))
                : model == null && reason != null && items.isEmpty() && !incomplete;
        if (!consistent) throw new IllegalArgumentException("Inconsistent vision result");
    }

    public static VisionPageResult read(int page, AiModel model, List<Item> items, boolean incomplete) {
        return new VisionPageResult(page, true, null, null, model, items, incomplete);
    }

    /**
     * Task 0190: the reason of a page whose answer stopped before the end (cut short at the answer limit): the complete
     * items it gave are kept, and the page always goes to a person to look over the rest. Never "read in full".
     */
    public static final String READ_IN_PART = "READ_IN_PART";

    /** Task 0190: see {@link #READ_IN_PART}. */
    public static VisionPageResult readInPart(int page, AiModel model, List<Item> items) {
        return new VisionPageResult(page, true, null, READ_IN_PART, model, items, true);
    }

    /**
     * Task 0249: a page read in part whose answer looped only on {@code looped}, each a placeholder, the next asking
     * complete. Still read in part everywhere; the final check may clear it where each lies on its own cover.
     */
    public static VisionPageResult readInPart(int page, AiModel model, List<Item> items, List<Item> looped) {
        return new VisionPageResult(page, true, null, READ_IN_PART, model, items, true, looped);
    }

    /** The same result with other items (boxes moved or added); a page read in part stays read in part. */
    public VisionPageResult withItems(List<Item> other) {
        return new VisionPageResult(page, read, code, reason, model, other, incomplete, looped);
    }

    /** Task 0249: the same result with the looped items at other places (a turned image put back on the page). */
    public VisionPageResult withLooped(List<Item> other) {
        return new VisionPageResult(page, read, code, reason, model, items, incomplete, other);
    }

    /**
     * The items of the asked kinds only: an item of a kind that was not asked is never weighed, unless its own characters
     * have the shape of an asked kind (R25-A2, design chat 17 Dec: 0 leaks first). Such an item is weighed as that kind
     * (the first that fits, in {@link #SHAPE_ORDER}), through the decision table like any other: nine digits the model
     * named something else while SSN is asked are an SSN item. An item with no characters, or whose characters fit no
     * asked kind, is discarded.
     */
    public VisionPageResult onlyOf(java.util.Set<Kind> asked) {
        return new VisionPageResult(page, read, code, reason, model, weighed(items, asked), incomplete,
                weighed(looped, asked));
    }

    private static List<Item> weighed(List<Item> items, java.util.Set<Kind> asked) {
        List<Item> kept = new java.util.ArrayList<>();
        for (Item item : items) {
            if (asked.contains(item.kind())) {
                kept.add(item);
                continue;
            }
            Kind fits = shapeOf(item.text(), asked);
            if (fits != null) kept.add(new Item(fits, item.box(), item.checkLine(), item.text(), item.labelWords()));
        }
        return List.copyOf(kept);
    }

    /** The order an off-kind item's characters are tried in: the strong shapes first, the loosest (an account) last. */
    static final List<Kind> SHAPE_ORDER = List.of(Kind.SSN, Kind.CREDIT_CARD_NUMBER, Kind.ROUTING_NUMBER,
            Kind.DATE_OF_BIRTH, Kind.CREDIT_SCORE, Kind.CVV, Kind.GOVERNMENT_ID, Kind.BANK_ACCOUNT);

    private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("[0-9][0-9 .\\-]*[0-9]|[0-9]");
    private static final java.util.regex.Pattern DATE = java.util.regex.Pattern.compile(
            "(?i).*(\\d{1,2}[/.\\- ]\\d{1,2}[/.\\- ]\\d{2,4}|\\d{4}[/.\\-]\\d{1,2}[/.\\-]\\d{1,2}"
                    + "|(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.? ?\\d{1,2},? ?\\d{2,4}"
                    + "|\\d{1,2} ?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.? ?\\d{2,4}).*");
    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("(?=.*[0-9])[A-Za-z0-9 \\-]{5,24}");

    /** The first asked kind (in {@link #SHAPE_ORDER}) whose shape the characters have; null: none, or no characters. */
    static Kind shapeOf(String text, java.util.Set<Kind> asked) {
        if (text == null) return null;
        String t = text.strip();
        boolean number = NUMBER.matcher(t).matches();
        int digits = t.replaceAll("[^0-9]", "").length();
        for (Kind kind : SHAPE_ORDER) {
            if (!asked.contains(kind)) continue;
            boolean fits = switch (kind) {
                case SSN, ROUTING_NUMBER -> number && digits == 9;
                case CREDIT_CARD_NUMBER -> number && digits >= 13 && digits <= 19;
                case DATE_OF_BIRTH -> DATE.matcher(t).matches();
                case CREDIT_SCORE -> number && digits == 3 && Integer.parseInt(t.replaceAll("[^0-9]", "")) >= 300
                        && Integer.parseInt(t.replaceAll("[^0-9]", "")) <= 850;
                case CVV -> number && (digits == 3 || digits == 4);
                case GOVERNMENT_ID -> ID.matcher(t).matches() && digits >= 4;
                case BANK_ACCOUNT -> number && digits >= 4 && digits <= 17;
                case SIGNATURE, FACE_PHOTO -> false;
            };
            if (fits) return kind;
        }
        return null;
    }

    public static VisionPageResult notRead(int page, String code, String reason) {
        return new VisionPageResult(page, false, code, reason, null, List.of(), false);
    }
}
