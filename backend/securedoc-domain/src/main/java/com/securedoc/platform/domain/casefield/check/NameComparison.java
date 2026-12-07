package com.securedoc.platform.domain.casefield.check;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Task 0268 part 6 (owner, round 10 decisions; design chat 2026-12-07 05:55): how an entered name is compared with the
 * name printed in its place. Behind the switch {@code securedoc.casefields.name-comparison}.
 * <ul>
 *   <li>The primary owner only: the first name printed is compared with the first entered, unless the case gives a
 *   second ("Maria Alvarez and John Alvarez"), when each is compared with the one printed in the same order.</li>
 *   <li>Letter case, spacing, punctuation and accents are ignored; "Alvarez, Maria" is "Maria Alvarez".</li>
 *   <li>A middle name (or initial) on one side only still matches.</li>
 *   <li>One or two letters off is {@link Result#CLOSE}: a person decides. More is {@link Result#DIFFERENT}.</li>
 *   <li>Nothing is ever changed: this only says how the two compare.</li>
 * </ul>
 * In memory only; never logs or returns a name.
 */
public final class NameComparison {

    public enum Result { MATCHES, CLOSE, DIFFERENT }

    /** Between two people's names: "and", "&", "+", ";", "/". */
    private static final Pattern PEOPLE = Pattern.compile("\\s+(?:and|&|\\+)\\s+|\\s*[;/&]\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern LETTERS = Pattern.compile("[^\\p{L}\\s]+");
    /** Up to this many letters off is Close. */
    static final int CLOSE_LETTERS = 2;

    private NameComparison() {
    }

    /** The entered name(s) against the printed name(s). Blank on either side is Different (nothing to match). */
    public static Result compare(String entered, String printed) {
        List<List<String>> want = people(entered);
        List<List<String>> seen = people(printed);
        if (want.isEmpty() || seen.isEmpty()) return Result.DIFFERENT;
        Result worst = Result.MATCHES;
        // The primary owner only, unless the case gives more: then each in order, as far as the page prints them.
        int compared = Math.min(want.size(), seen.size());
        for (int i = 0; i < compared; i++) {
            Result one = person(want.get(i), seen.get(i));
            if (one.ordinal() > worst.ordinal()) worst = one;
        }
        return worst;
    }

    static Result person(List<String> entered, List<String> printed) {
        if (entered.isEmpty() || printed.isEmpty()) return Result.DIFFERENT;
        String a = String.join("", entered);
        String b = String.join("", printed);
        if (a.equals(b)) return Result.MATCHES; // spacing ignored: "Mc Donald" is "McDonald"
        List<String> shortA = firstAndLast(entered);
        List<String> shortB = firstAndLast(printed);
        // A middle name on one side only: the same first and last name, every other word of the shorter one in the longer.
        if (shortA.equals(shortB) && middleFits(entered, printed)) return Result.MATCHES;
        int off = Math.min(distance(a, b), distance(String.join("", shortA), String.join("", shortB)));
        return off <= CLOSE_LETTERS ? Result.CLOSE : Result.DIFFERENT;
    }

    /** Both have middle names: each of the fewer is one of the others (an initial fits its name). */
    private static boolean middleFits(List<String> a, List<String> b) {
        List<String> midA = a.size() > 2 ? a.subList(1, a.size() - 1) : List.of();
        List<String> midB = b.size() > 2 ? b.subList(1, b.size() - 1) : List.of();
        if (midA.isEmpty() || midB.isEmpty()) return true; // on one side only
        List<String> fewer = midA.size() <= midB.size() ? midA : midB;
        List<String> more = fewer == midA ? midB : midA;
        return fewer.stream().allMatch(w -> more.stream().anyMatch(m -> m.equals(w)
                || ((m.length() == 1 || w.length() == 1) && m.charAt(0) == w.charAt(0))));
    }

    private static List<String> firstAndLast(List<String> words) {
        return words.size() <= 2 ? words : List.of(words.get(0), words.get(words.size() - 1));
    }

    /** Each person's words: lower case, no accents, letters only; "Last, First" turned round. */
    static List<List<String>> people(String names) {
        List<List<String>> out = new ArrayList<>();
        if (names == null || names.isBlank()) return out;
        for (String one : PEOPLE.split(names.strip())) {
            String person = one;
            int comma = person.indexOf(',');
            if (comma > 0 && person.indexOf(',', comma + 1) < 0) {
                person = person.substring(comma + 1) + " " + person.substring(0, comma);
            }
            String plain = LETTERS.matcher(Normalizer.normalize(person, Normalizer.Form.NFD).replaceAll("\\p{M}+", ""))
                    .replaceAll(" ").toLowerCase(Locale.ROOT).strip();
            List<String> words = new ArrayList<>();
            for (String w : plain.split("\\s+")) if (!w.isEmpty()) words.add(w);
            if (!words.isEmpty()) out.add(words);
        }
        return out;
    }

    /** Letters added, removed or changed (Levenshtein). */
    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int same = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + same);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
