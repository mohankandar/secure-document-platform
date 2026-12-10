package com.securedoc.platform.domain.finding;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Task 0318: everything known about one candidate, in one place (the detection strategy's "one evidence record per
 * candidate"). Recorded only: no decision reads it before 0319's score. Never a value: no character of the value and no
 * text of the page; the label phrase stays in the placement's label words. A signal the code could not fill is
 * {@code UNKNOWN}, never guessed (0319 treats unknown as the middle, the safe direction).
 *
 * <p>Its stored form ({@link #encode()}) is a short versioned text, {@code e1;shape=MATCHED;proof=PASSED:luhn;...}; a
 * form with an unknown version, field or value is refused when read back ({@link #decode}), never half read.
 */
public record CandidateEvidence(Shape shape, Proof proof, String proofCheck, WordsFor wordsFor, WordsAgainst wordsAgainst,
                                Layout layout, Reader reader, Double readingQuality, Double labeller, Repeats repeats,
                                Ai ai) {

    /** How the value matches its kind's shapes. */
    public enum Shape { MATCHED, DAMAGED, NONE, UNKNOWN }

    /** What the kind's proof check said. */
    public enum Proof { PASSED, FAILED, MASKED, NO_PROOF, UNKNOWN }

    /** Words that say it is this kind. */
    public enum WordsFor { OWN, ABOVE, CONTEXT, NONE, UNKNOWN }

    /** Words that say it is something else. */
    public enum WordsAgainst { OTHER_LABEL, DATE_ROLE, NONE, UNKNOWN }

    /** Where on the page it stands. */
    public enum Layout { TEXT, TABLE, CELL, FORM_FIELD, PICTURE, NONE, UNKNOWN }

    /** What read it. */
    public enum Reader { PDF_TEXT, OCR, VISION, FORM_FIELD, PERSON, UNKNOWN }

    /** The same value elsewhere in the case. */
    public enum Repeats { PROVEN_ELSEWHERE, CONFLICTS, NONE, UNKNOWN }

    /** The AI's answer about it. */
    public enum Ai { AGREED, DISAGREED, NOT_ASKED, NOT_READ, UNKNOWN }

    /** The version of the stored form. */
    public static final String VERSION = "e1";

    /** Nothing known (every signal unknown). */
    public static final CandidateEvidence UNKNOWN = new CandidateEvidence(Shape.UNKNOWN, Proof.UNKNOWN, null,
            WordsFor.UNKNOWN, WordsAgainst.UNKNOWN, Layout.UNKNOWN, Reader.UNKNOWN, null, null, Repeats.UNKNOWN, Ai.UNKNOWN);

    private static final Pattern CHECK_NAME = Pattern.compile("[a-z][a-z0-9-]{0,23}");
    /** The longest stored form (the column's size). */
    public static final int MAX_LENGTH = 400;

    public CandidateEvidence {
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(proof, "proof");
        Objects.requireNonNull(wordsFor, "wordsFor");
        Objects.requireNonNull(wordsAgainst, "wordsAgainst");
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(repeats, "repeats");
        Objects.requireNonNull(ai, "ai");
        if (proofCheck != null && !CHECK_NAME.matcher(proofCheck).matches()) {
            throw new IllegalArgumentException("Not a proof check name");
        }
        readingQuality = share(readingQuality, "readingQuality");
        labeller = share(labeller, "labeller");
    }

    private static Double share(Double value, String name) {
        if (value == null) return null;
        if (value.isNaN() || value < 0.0 || value > 1.0) throw new IllegalArgumentException(name + " is not 0..1");
        return Math.round(value * 100.0) / 100.0;
    }

    public CandidateEvidence withShape(Shape s) {
        return new CandidateEvidence(s, proof, proofCheck, wordsFor, wordsAgainst, layout, reader, readingQuality,
                labeller, repeats, ai);
    }

    public CandidateEvidence withProof(Proof p, String check) {
        return new CandidateEvidence(shape, p, check, wordsFor, wordsAgainst, layout, reader, readingQuality, labeller,
                repeats, ai);
    }

    public CandidateEvidence withWordsFor(WordsFor w) {
        return new CandidateEvidence(shape, proof, proofCheck, w, wordsAgainst, layout, reader, readingQuality, labeller,
                repeats, ai);
    }

    public CandidateEvidence withWordsAgainst(WordsAgainst w) {
        return new CandidateEvidence(shape, proof, proofCheck, wordsFor, w, layout, reader, readingQuality, labeller,
                repeats, ai);
    }

    public CandidateEvidence withLayout(Layout l) {
        return new CandidateEvidence(shape, proof, proofCheck, wordsFor, wordsAgainst, l, reader, readingQuality,
                labeller, repeats, ai);
    }

    public CandidateEvidence withReading(Reader r, Double quality) {
        return new CandidateEvidence(shape, proof, proofCheck, wordsFor, wordsAgainst, layout, r, quality, labeller,
                repeats, ai);
    }

    public CandidateEvidence withRepeats(Repeats r) {
        return new CandidateEvidence(shape, proof, proofCheck, wordsFor, wordsAgainst, layout, reader, readingQuality,
                labeller, r, ai);
    }

    public CandidateEvidence withAi(Ai a) {
        return new CandidateEvidence(shape, proof, proofCheck, wordsFor, wordsAgainst, layout, reader, readingQuality,
                labeller, repeats, a);
    }

    /** The stored form: versioned, names and numbers only. */
    public String encode() {
        StringBuilder b = new StringBuilder(VERSION);
        b.append(";shape=").append(shape.name());
        b.append(";proof=").append(proof.name());
        if (proofCheck != null) b.append(':').append(proofCheck);
        b.append(";for=").append(wordsFor.name());
        b.append(";against=").append(wordsAgainst.name());
        b.append(";layout=").append(layout.name());
        b.append(";read=").append(reader.name());
        if (readingQuality != null) b.append(':').append(number(readingQuality));
        if (labeller != null) b.append(";labeller=").append(number(labeller));
        b.append(";rep=").append(repeats.name());
        b.append(";ai=").append(ai.name());
        return b.toString();
    }

    private static String number(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    /**
     * The record from its stored form; null for null or empty (a finding saved before 0318: not recorded).
     *
     * @throws IllegalArgumentException for another version, a missing, unknown or repeated field, or a bad value
     */
    public static CandidateEvidence decode(String stored) {
        if (stored == null || stored.isEmpty()) return null;
        if (stored.length() > MAX_LENGTH) throw new IllegalArgumentException("Evidence too long");
        String[] parts = stored.split(";", -1);
        if (!VERSION.equals(parts[0])) throw new IllegalArgumentException("Evidence version not read by this release");
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) throw new IllegalArgumentException("Evidence field without a name");
            if (fields.put(parts[i].substring(0, eq), parts[i].substring(eq + 1)) != null) {
                throw new IllegalArgumentException("Evidence field repeated");
            }
        }
        String[] proof = required(fields, "proof").split(":", 2);
        String[] read = required(fields, "read").split(":", 2);
        String labeller = fields.remove("labeller");
        CandidateEvidence e = new CandidateEvidence(
                Shape.valueOf(required(fields, "shape")),
                Proof.valueOf(proof[0]), proof.length > 1 ? proof[1] : null,
                WordsFor.valueOf(required(fields, "for")),
                WordsAgainst.valueOf(required(fields, "against")),
                Layout.valueOf(required(fields, "layout")),
                Reader.valueOf(read[0]), read.length > 1 ? Double.valueOf(read[1]) : null,
                labeller == null ? null : Double.valueOf(labeller),
                Repeats.valueOf(required(fields, "rep")),
                Ai.valueOf(required(fields, "ai")));
        fields.keySet().removeAll(java.util.Set.of("shape", "proof", "for", "against", "layout", "read", "rep", "ai"));
        if (!fields.isEmpty()) throw new IllegalArgumentException("Evidence field not read by this release");
        return e;
    }

    private static String required(Map<String, String> fields, String name) {
        String v = fields.get(name);
        if (v == null) throw new IllegalArgumentException("Evidence field missing: " + name);
        return v;
    }
}
