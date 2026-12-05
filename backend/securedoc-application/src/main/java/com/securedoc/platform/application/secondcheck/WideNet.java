package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageRows;
import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0180 (owner 3 Dec 09:38): the final check's second net for the two worst kinds. The final check reads the redacted
 * copy with detection's label rules and so shares their blind spots (v6d-26: a labelled last four the rules missed in
 * detection was missed again). This net does not depend on an exact label match: on the redacted copy, a readable value
 * with the <b>shape</b> of an SSN (an issuable 3-2-4, dashed or spaced; a masked {@code XXX-XX-dddd} when the entity covers
 * labelled last fours) or of a card number (check digit and issuer prefix) within the same row or the row above of an SSN
 * or card word (OCR-garbled forms one character off included) is held for a person. Not for other kinds, not for masked
 * cards or accounts, not for a kind turned off, not for a value a rule-out label claims ("Loan # 123-45-6789"). Task
 * 0188: a 9xx value is an ITIN, never an SSN; with ITIN on it is held as an ITIN.
 *
 * <p>Codes only: a hit names its kind, place and the kind word, never a value.</p>
 */
final class WideNet {

    /** The kind word that stood near a value (the label words of the hold) and where the value is. */
    record Hit(EntityType type, int start, int end, String word) {
    }

    /** Issuable SSN shapes: 3-2-4 dashed or spaced. */
    private static final Pattern SSN_FULL = Pattern.compile("(?<![\\w-])(\\d{3})([- ])(\\d{2})\\2(\\d{4})(?![\\w-])");
    /** A masked SSN with its last four readable. */
    private static final Pattern SSN_LAST_FOUR = Pattern.compile(
            "(?i)(?<![\\w*])(?:xxx|\\*{3})[- ]?(?:xx|\\*{2})[- ]?\\d{4}(?![\\w-])");
    /** Card numbers: 4-4-4-1..7 or Amex's 4-6-5, with spaces, dashes or none. */
    private static final Pattern CARD = Pattern.compile(
            "(?<![\\d-])(\\d{4}(?:[ -]?\\d{4}){2}[ -]?\\d{1,7}|\\d{4}[ -]?\\d{6}[ -]?\\d{5})(?![\\d-])");

    /** The words, lower case; a one-character OCR slip counts (substitution only for three-letter words). */
    private static final Map<EntityType, List<List<String>>> WORDS = Map.of(
            EntityType.SSN, List.of(List.of("ssn"), List.of("soc"), List.of("social"), List.of("security"),
                    List.of("tin")),
            // Task 0188: an ITIN is never an SSN, but stands under the same words, or its own.
            EntityType.ITIN, List.of(List.of("itin"), List.of("taxpayer"), List.of("ssn"), List.of("soc"),
                    List.of("social"), List.of("security"), List.of("tin")),
            EntityType.CREDIT_CARD_NUMBER, List.of(List.of("card"), List.of("visa"), List.of("mastercard"),
                    List.of("amex"), List.of("discover"), List.of("acct", "ending")));

    private WideNet() {
    }

    /**
     * The values this net holds on one page of the redacted copy.
     *
     * @param ssn      the entity covers SSNs
     * @param lastFour the entity covers labelled last fours
     * @param card     the entity covers card numbers
     */
    static List<Hit> find(PageText page, boolean ssn, boolean lastFour, boolean card, LocalDate today) {
        return find(page, ssn, lastFour, card, false, today);
    }

    /**
     * As {@link #find(PageText, boolean, boolean, boolean, LocalDate)}; task 0188 (owner 3 Dec 15:25): a 9xx value is an
     * ITIN, never an SSN, so with ITIN on ({@code itin}) the net holds it as an ITIN, near an ITIN or SSN word.
     */
    static List<Hit> find(PageText page, boolean ssn, boolean lastFour, boolean card, boolean itin, LocalDate today) {
        List<Hit> hits = new ArrayList<>();
        if (page == null || page.text() == null || page.text().isBlank() || !(ssn || card || itin)) return hits;
        PageWords words = PageWords.fromPageText(page);
        if (ssn) {
            scan(SSN_FULL, EntityType.SSN, ValueShape.STRONG, page, words, today, hits);
            if (lastFour) scan(SSN_LAST_FOUR, EntityType.SSN, ValueShape.MASKED, page, words, today, hits);
        }
        if (itin) scan(SSN_FULL, EntityType.ITIN, ValueShape.STRONG, page, words, today, hits);
        if (card) scan(CARD, EntityType.CREDIT_CARD_NUMBER, ValueShape.STRONG, page, words, today, hits);
        return hits;
    }

    private static void scan(Pattern pattern, EntityType type, ValueShape shape, PageText page, PageWords words,
                             LocalDate today, List<Hit> hits) {
        Matcher m = pattern.matcher(page.text());
        while (m.find()) {
            int start = m.start();
            int end = m.end();
            if (OwnLabelRule.shapeOf(type, m.group(), today) != shape) continue;
            ValuePlace place = ValuePlace.ofText(start, end);
            List<PageWord> value = words.wordsAt(place);
            if (value.isEmpty()) continue;
            if (claimedByAnotherLabel(type, words, place, today)) continue;
            String word = kindWordNear(type, words, value);
            if (word != null) hits.add(new Hit(type, start, end, word));
        }
    }

    /** A rule-out label or one of another kind owns the value ("Loan #", "Ref", "Member"): not this net's. */
    private static boolean claimedByAnotherLabel(EntityType type, PageWords words, ValuePlace place, LocalDate today) {
        Outcome outcome = OwnLabelRule.evaluate(type, words, place, today);
        if (outcome.reason() == ReasonCode.OTHER_LABEL_CLAIMS) return true;
        return outcome.dropped() && "OTHER_LABEL".equals(OwnLabelRule.proposalDropReason(type, words, place, today));
    }

    /** The first SSN or card word on the value's row or on the row above it; null when none. */
    static String kindWordNear(EntityType type, PageWords words, List<PageWord> value) {
        PageWord first = value.getFirst();
        List<PageWord> row = new ArrayList<>();
        PageWord above = null;
        for (PageWord w : words.words()) {
            if (value.contains(w)) continue;
            if (PageRows.sameRow(w, first)) row.add(w);
            else if (w.centre() < first.top() && (above == null || w.centre() > above.centre())) above = w;
        }
        if (above != null) {
            for (PageWord w : words.words()) {
                if (!value.contains(w) && !row.contains(w) && PageRows.sameRow(w, above)) row.add(w);
            }
        }
        // The row above first, then the value's row, each left to right (character words on one row differ in top).
        row.sort(Comparator.comparingInt((PageWord w) -> PageRows.sameRow(w, first) ? 1 : 0)
                .thenComparingDouble(PageWord::left));
        List<String> tokens = new ArrayList<>();
        StringBuilder run = new StringBuilder();
        PageWord prev = null;
        for (PageWord w : row) {
            if (!glued(prev, w)) {
                addTokens(run, tokens);
                run.setLength(0);
            }
            run.append(w.text());
            prev = w;
        }
        addTokens(run, tokens);
        for (List<String> phrase : WORDS.get(type)) {
            for (int i = 0; i + phrase.size() <= tokens.size(); i++) {
                boolean same = true;
                for (int k = 0; k < phrase.size() && same; k++) same = near(tokens.get(i + k), phrase.get(k));
                if (same) return String.join(" ", phrase).toUpperCase(Locale.ROOT);
            }
        }
        return null;
    }

    /**
     * A text layer of one word per character (a finished copy's re-read, v6d-26): a single character touching its
     * neighbour on the same row is part of the neighbour's word. Two words of more than one character never join.
     */
    private static boolean glued(PageWord prev, PageWord w) {
        if (prev == null || !PageRows.sameRow(prev, w)) return false;
        if (prev.text().length() > 1 && w.text().length() > 1) return false;
        return w.left() - prev.right() < GLUED * Math.max(prev.height(), w.height());
    }

    /** At most this share of the character height between two characters of one word. */
    private static final double GLUED = 0.25;

    private static void addTokens(CharSequence run, List<String> tokens) {
        for (String t : run.toString().toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!t.isEmpty() && t.chars().anyMatch(Character::isLetter)) tokens.add(letters(t));
        }
    }

    /** OCR's digits for letters: 0 for o, 1 for l, 5 for s, 8 for b. */
    private static String letters(String t) {
        return t.replace('0', 'o').replace('1', 'l').replace('5', 's').replace('8', 'b');
    }

    /**
     * The word itself or one character off: a letter changed, added or lost ("SN", "Sc", "ISSN" with a table's ruling
     * line read as "I", v6d-26). Design chat 3 Dec 11:50: "TIN" only by a changed letter, because its shorter readings
     * ("IN", "TN", "TI") are common words.
     */
    static boolean near(String token, String word) {
        if (token.equals(word)) return true;
        if (SUBSTITUTION_ONLY.contains(word)) {
            if (token.length() != word.length()) return false;
            int diff = 0;
            for (int i = 0; i < word.length(); i++) if (token.charAt(i) != word.charAt(i)) diff++;
            return diff == 1;
        }
        return Math.abs(token.length() - word.length()) <= 1 && distance(token, word) <= 1;
    }

    /** Kind words one character off only by a changed letter. */
    private static final Set<String> SUBSTITUTION_ONLY = Set.of("tin");

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int sub = prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(sub, Math.min(prev[j] + 1, cur[j - 1] + 1));
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
