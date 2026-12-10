package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Task 0325 (b) (design chat 10 Dec 08:08, R2): a date printed more than once on a page is one date. When a copy stands
 * under a label of something else (a sale, signing or payment date: "Date", "Date signed", a signature line's caption)
 * and under no birth label, the date is no date of birth at any place on the page where it has no birth label of its own.
 * Labels are read by the own-label rule at each copy ({@link OwnLabelRule#evidence}), so every language pack counts.
 * Behind {@code securedoc.detection.date-of-birth-place.enabled}, default off; the callers ask only when it is on.
 */
public final class DateCopies {

    /** Shorter than this (letters and digits), a run is no date worth comparing ("2024", "9/1"). */
    static final int MIN_CHARACTERS = 6;
    /** A date is printed in at most this many words ("March 9, 1985"; "9 de marzo de 1985"). */
    static final int MAX_WORDS = 6;

    private DateCopies() {
    }

    /**
     * True when the value at {@code place} has no birth label of its own and another copy of it on the page stands under
     * a label of something else and under no birth label.
     */
    public static boolean labelledOtherwiseElsewhere(PageWords page, ValuePlace place) {
        if (page == null || place == null) return false;
        List<PageWord> value = page.wordsAt(place);
        if (value.isEmpty()) return false;
        String wanted = comparable(value);
        if (wanted.length() < MIN_CHARACTERS) return false;
        if (OwnLabelRule.evidence(EntityType.DATE_OF_BIRTH, ValueShape.VALID, page, place, false).ownLabel() != null) {
            return false;
        }
        Set<PageWord> own = new HashSet<>(value);
        List<PageWord> words = page.words();
        for (int i = 0; i < words.size(); i++) {
            StringBuilder run = new StringBuilder();
            for (int j = i; j < Math.min(words.size(), i + MAX_WORDS); j++) {
                if (own.contains(words.get(j))) break;
                run.append(comparable(List.of(words.get(j))));
                if (!wanted.startsWith(run.toString())) break;
                if (run.length() == wanted.length()) {
                    Evidence copy = OwnLabelRule.evidence(EntityType.DATE_OF_BIRTH, ValueShape.VALID, page,
                            ValuePlace.ofText(words.get(i).start(), words.get(j).end()), false);
                    if (copy.ownLabel() == null && copy.otherLabel() != null) return true;
                    break;
                }
            }
        }
        return false;
    }

    private static String comparable(List<PageWord> words) {
        StringBuilder s = new StringBuilder();
        for (PageWord w : words) {
            for (char c : w.text().toLowerCase(Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(c)) s.append(c);
        }
        return s.toString();
    }
}
