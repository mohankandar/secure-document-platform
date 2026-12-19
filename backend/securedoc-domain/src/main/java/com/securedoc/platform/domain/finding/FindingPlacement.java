package com.securedoc.platform.domain.finding;

import com.securedoc.platform.domain.identity.ActorId;

import java.time.Instant;
import java.util.Objects;

/**
 * Task 0105: how a finding was read, found and placed, kept on the finding itself so a plain query shows where work and
 * misses come from. Names are stored; never rename one. Never a value.
 *
 * <p>Task 0163 (owner decision D1): the placement also carries the decision of the own-label rule. No reason: the value
 * has its own label and a valid shape and may be covered without a person. A reason: a person decides, and
 * {@code labelWords} (the label phrase as printed, never the value) says which label the rule saw.</p>
 *
 * @param reader    what read the value; never null for a new finding
 * @param method    a pattern rule, an AI model, or a check
 * @param how       how its place on the page was found
 * @param reason    why a person is needed (which placement step failed); null when none is
 * @param placedBy  the person who placed or drew it; null when LexaVault placed it
 * @param placedAt  when the person did
 * @param labelWords task 0163: the label phrase the own-label rule saw; null when none
 */
public record FindingPlacement(Reader reader, Method method, How how, String reason, ActorId placedBy, Instant placedAt,
                               String labelWords) {

    /** Task 0163: the longest label phrase kept (the column's width). */
    public static final int MAX_LABEL_WORDS = 120;

    /** What read the value. */
    public enum Reader {
        /** The PDF's own text. */
        PDF_TEXT,
        /** OCR of a scanned or photographed page. */
        OCR,
        /** The vision model. */
        VISION,
        /** A form field's value or an annotation's text. */
        FORM_FIELD,
        /** The signature detector. */
        SIGNATURE,
        /** A page check: the page itself goes to a person. */
        PAGE_CHECK,
        /** A person drew it: LexaVault missed it. */
        PERSON
    }

    public enum Method { PATTERN, AI_MODEL, CHECK, PERSON }

    /** How the place was found, in the order LexaVault tries. */
    public enum How {
        /** The reader's own words (PDF text, OCR words, form field box). */
        READER_WORDS,
        /** The vision model's box, checked to lie on the page. */
        MODEL_BOX,
        /** The value matched in the page's words, allowing OCR's usual confusions and separators. */
        MATCHED_WORDS,
        /** The field area right of or below the value's label. */
        LABEL_FIELD_AREA,
        /** No place found: the whole line or field area is covered and a person checks it. */
        GENEROUS_COVER,
        /** A page check: the whole page. */
        PAGE,
        /** No place could be found: a person places it (the reason says which step failed). */
        NONE,
        /** A person placed or moved the box. */
        PERSON
    }

    /** Reasons a person is needed. Stored; never rename one. */
    public static final String NO_PLACE = "NO_PLACE_FOUND";
    public static final String LABEL_WITHOUT_VALUE = "LABEL_WITHOUT_VALUE";
    /** Task 0163 (E6): marks after a sensitive field's label that no reader could read or settle. */
    public static final String UNREADABLE_AFTER_LABEL = "UNREADABLE_AFTER_LABEL";
    /** Task 0163 (E11): two readers name different kinds at one place. */
    public static final String KINDS_DISAGREE = "KINDS_DISAGREE";
    /** Task 0163 (D2, E1): the words under a vision box hold no value of its kind; the person draws the box. */
    public static final String BOX_WORDS_NOT_KIND = "BOX_WORDS_NOT_KIND";
    /**
     * Task 0163 (audit bug 3, 0160 V14): the vision model named a kind the entity turned off, and only a kind it can't
     * tell from it (ITIN for SSN, passport for licence) is on: never covered without a person.
     */
    public static final String KIND_UNSURE = "KIND_UNSURE";
    /**
     * A sideways line holds a long number that no finder recognised (a damaged digit group hides it from the rules); a
     * person checks it, the box over the whole line.
     */
    public static final String TURNED_DIGITS_UNREAD = "TURNED_DIGITS_UNREAD";
    /**
     * Task 0165 (E5, D9): the final check found a value its own label and its shape mark as one to cover still readable in
     * the redacted copy. A person decides; the box shows where.
     */
    public static final String LEFT_READABLE = "LEFT_READABLE";
    /**
     * Task 0180: the final check's wide net held a readable SSN or card shape near an SSN or card word that the label
     * rules did not bind (logged as reader {@code final-check-wide}).
     */
    public static final String SHAPE_NEAR_KIND_WORD = "SHAPE_NEAR_KIND_WORD";
    /** Task 0168 part 3: an AI or vision proposal with a label the rules do not know; a person decides. */
    public static final String LABEL_NOT_RECOGNISED = "LABEL_NOT_RECOGNISED";
    /**
     * Task 0168 part 3.2: one of 3 or more such proposals on one page; the page's boxes are one item for a person (every
     * box kept).
     */
    public static final String LABELS_NOT_RECOGNISED_ON_PAGE = "LABELS_NOT_RECOGNISED_ON_PAGE";

    public FindingPlacement {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(how, "how");
        labelWords = labelWords == null || labelWords.isBlank() ? null
                : labelWords.strip().replace('|', '/').replaceAll("\\s+", " ");
        if (labelWords != null && labelWords.length() > MAX_LABEL_WORDS) labelWords = labelWords.substring(0, MAX_LABEL_WORDS);
    }

    /** Before task 0163: no label words. */
    public FindingPlacement(Reader reader, Method method, How how, String reason, ActorId placedBy, Instant placedAt) {
        this(reader, method, how, reason, placedBy, placedAt, null);
    }

    /**
     * Task 0163 (D1): the own-label rule's decision on this placement. {@code reason} null: covered without a person
     * (unless the placement already asks for one, which stays); otherwise a person decides, for that reason.
     */
    public FindingPlacement decided(String decisionReason, String words) {
        String kept = reason != null ? reason : decisionReason;
        return new FindingPlacement(reader, method, how, kept, placedBy, placedAt, words);
    }

    public static FindingPlacement automatic(Reader reader, Method method, How how) {
        return new FindingPlacement(reader, method, how, null, null, null);
    }

    public static FindingPlacement forPerson(Reader reader, Method method, How how, String reason) {
        return new FindingPlacement(reader, method, how, Objects.requireNonNull(reason, "reason"), null, null);
    }

    /** A person placed or moved the box: what read and found the value stays. */
    public FindingPlacement placedBy(ActorId actor, Instant at) {
        return new FindingPlacement(reader, method, How.PERSON, reason, Objects.requireNonNull(actor),
                Objects.requireNonNull(at), labelWords);
    }

    /** For the page-batch files: names and the label phrase, never a value. */
    public String encode() {
        return reader + "|" + method + "|" + how + "|" + (reason == null ? "" : reason)
                + (labelWords == null ? "" : "|" + labelWords);
    }

    /** Null for empty text or a name this version does not know. */
    public static FindingPlacement decode(String text) {
        if (text == null || text.isBlank()) return null;
        String[] parts = text.split("\\|", -1);
        if (parts.length != 4 && parts.length != 5) return null;
        try {
            return new FindingPlacement(Reader.valueOf(parts[0]), Method.valueOf(parts[1]), How.valueOf(parts[2]),
                    parts[3].isEmpty() ? null : parts[3], null, null, parts.length == 5 ? parts[4] : null);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    /** A region a person drew: LexaVault missed it. */
    public static FindingPlacement drawnBy(ActorId actor, Instant at) {
        return new FindingPlacement(Reader.PERSON, Method.PERSON, How.PERSON, null, Objects.requireNonNull(actor),
                Objects.requireNonNull(at));
    }
}
