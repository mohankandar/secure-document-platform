package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.kinds.KindsList;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0162 (owner decision D4): the label phrases, one table for every reader. A label is a whole phrase of words
 * ("credit score", "account no.", "date of birth", "born"), never a word that merely contains one ("score" alone, "sign"
 * in "design"). Words are compared lower case, without the marks around them, a trailing "#" ignored
 * ("Acct#" = "acct"). {@link #OTHER} holds labels of something else, which rule a number out.
 */
final class KindLabels {

    /** A label phrase and the kinds it names (empty: the label of something else). */
    record Phrase(List<String> words, Set<EntityType> kinds) {
        /**
         * Task 0178 (v6d-03): OCR's readings of a card's small bold "DL" ({@link #MISREAD_ONLY}). They are ordinary words
         * too (a street's "Pl", Place), so they label a value only before it on its row or after an ID card's field code,
         * never from the row above, a column header, after the value or the page before.
         */
        boolean misreadOnly() {
            return MISREAD_ONLY.contains(words);
        }

        /** The kind to report: {@code wanted} when the phrase names it, else its first kind, else null. */
        EntityType kindFor(EntityType wanted) {
            if (kinds.contains(wanted)) return wanted;
            return kinds.isEmpty() ? null : kinds.iterator().next();
        }
    }

    /**
     * Words that may stand between a label and its value ("SSN No.: …", "born on …", "SSN ending in …",
     * "SSN (last four only) …"). Marks alone (":", "-", "…") normalise to the empty word.
     */
    static final Set<String> FILLER = Set.of("", "no", "number", "num", "nr", "nbr", "is", "on", "was", "ending", "in",
            "last", "four", "4", "digits", "digit", "only", "the", "of", "el", "de", "file");

    /**
     * True for a word that may stand between a label and its value: a filler word (also as OCR misreads it, "N0."), or
     * a word in brackets ("Credit score (Experian): 742").
     */
    static boolean filler(PageWord w) {
        String k = key(w);
        String t = w.text().strip();
        return FILLER.contains(k) || FILLER.contains(lettersFor(k, 'i')) || t.startsWith("(") || t.endsWith(")")
                || t.endsWith("):");
    }

    /** An ID card's field code before its label ("3 DOB", "4d DLN", "4a ISS"). */
    static boolean fieldCode(String norm) {
        return norm.matches("\\d{1,2}[a-z]?");
    }

    /** Task 0178: label words that are only OCR's misreading of a real label ("pl", "d1" for "DL"). */
    static final Set<List<String>> MISREAD_ONLY = Set.of(List.of("pl"), List.of("d1"));

    /**
     * Task 0177: the word read as an ID card's field code glued to a label ("5DD", "4aISS", "3D0B"): the possible label
     * words after the code (each way the code may end: "4aiss" is "4a" + "iss" or "4" + "aiss"), as {@link #matches}
     * compares them. Empty when the word does not start with a field code followed by letters.
     */
    static List<String> afterFieldCode(String k) {
        List<String> rests = new ArrayList<>(2);
        for (int p = 1; p <= 3 && p < k.length() - 1; p++) {
            String rest = k.substring(p);
            if (fieldCode(k.substring(0, p)) && Character.isLetter(rest.charAt(0))) rests.add(rest);
        }
        // Task 0188 (v6d-19): OCR reads a card's field code 5 as "S" ("SDD" for "5DD"). Only before a card's own field
        // labels, so an everyday word that starts with "s" is never taken for a label.
        if (k.length() > 2 && k.charAt(0) == 's' && S_FOR_FIVE.contains(k.substring(1))) rests.add(k.substring(1));
        return rests;
    }

    /** Task 0188: the card field labels a code read as "S" may stand before. */
    private static final Set<String> S_FOR_FIVE = Set.of("dd", "dob", "d0b", "dln", "iss", "exp");

    /** Task 0177: {@code w} is a field code glued to {@code labelWord} ("5DD" for "dd", "3D0B" for "dob"). */
    static boolean matchesAfterFieldCode(String labelWord, PageWord w) {
        for (String rest : afterFieldCode(key(w))) {
            if (labelWord.equals(rest) || labelWord.equals(lettersFor(rest, 'i')) || labelWord.equals(lettersFor(rest, 'l'))) {
                return true;
            }
        }
        return false;
    }

    /** A phrase's first word: the word itself, or (task 0177) a field code glued to it. */
    static boolean matchesFirst(String labelWord, PageWord w) {
        return matches(labelWord, w) || matchesAfterFieldCode(labelWord, w);
    }

    /** Task 0177: the label word starts with a glued field code ("5DD"), so the label stands at its field code. */
    static boolean gluedFieldCode(PageWord w, String labelWord) {
        return !matches(labelWord, w) && matchesAfterFieldCode(labelWord, w);
    }

    static final Map<EntityType, List<List<String>>> OWN = own();

    static final List<List<String>> OTHER = other();

    /** Every phrase, longest first, so the longest label wins ("account holder" before "account"). */
    static final List<Phrase> ALL = all();

    private KindLabels() {
    }

    /**
     * Task 0317: the labels of each kind, read from the language pack ({@code kind.<KEY>.words-for}, every language).
     * Task 0188 (owner 3 Dec 15:25, replaces 0138): an ITIN is never an SSN; its label is not an SSN label. A 9xx value
     * is an ITIN whatever its label, so an SSN label over it is its own label too (the ITIN shape takes only 9xx values,
     * so an SSN under an SSN label is never an ITIN). A pack key naming no kind of the kinds list, or a built-in kind
     * left with no label, refuses the class (fail closed).
     */
    private static Map<EntityType, List<List<String>>> own() {
        KindsList list = KindsList.builtIn();
        for (String key : LanguagePack.keys()) {
            if (key.startsWith("kind.") && key.endsWith(".words-for")) {
                String kind = key.substring(5, key.length() - ".words-for".length());
                if (list.kind(kind).isEmpty()) throw new IllegalStateException("Language pack names kind " + kind
                        + ", which the kinds list does not hold");
            }
        }
        Map<EntityType, List<List<String>>> m = new EnumMap<>(EntityType.class);
        for (EntityType kind : EntityType.values()) {
            List<List<String>> phrases = LanguagePack.asWritten("kind." + kind.name() + ".words-for");
            if (!phrases.isEmpty()) m.put(kind, phrases);
        }
        List<List<String>> ssn = m.get(EntityType.SSN);
        List<List<String>> itin = m.get(EntityType.ITIN);
        if (ssn == null || itin == null) throw new IllegalStateException("Language pack has no SSN or ITIN labels");
        List<List<String>> itinOwn = new ArrayList<>(itin);
        itinOwn.addAll(ssn);
        m.put(EntityType.ITIN, List.copyOf(itinOwn));
        return m;
    }

    /**
     * Labels of something else ({@code other-label} in the language pack, task 0317): business references, transaction
     * and trace numbers, an ID card's document discriminator and issue/expiry fields, vehicle, parcel and loan numbers,
     * phones, addresses, other dates.
     */
    private static List<List<String>> other() {
        List<List<String>> other = LanguagePack.asWritten("other-label");
        if (other.isEmpty()) throw new IllegalStateException("Language pack has no other-label list");
        return other;
    }

    private static List<Phrase> all() {
        java.util.Map<List<String>, Set<EntityType>> byWords = new java.util.LinkedHashMap<>();
        OWN.forEach((kind, phrases) -> phrases.forEach(words ->
                byWords.computeIfAbsent(words, w -> java.util.EnumSet.noneOf(EntityType.class)).add(kind)));
        OTHER.forEach(words -> byWords.putIfAbsent(words, java.util.EnumSet.noneOf(EntityType.class)));
        List<Phrase> all = new ArrayList<>();
        byWords.forEach((words, kinds) -> all.add(new Phrase(words, Set.copyOf(kinds))));
        all.sort((a, b) -> Integer.compare(b.words().size(), a.words().size()));
        return List.copyOf(all);
    }

    /** Check 1 phase 1: the short labels the misread table reads ({@code label-misread-short}, every language). */
    static final List<String> MISREAD_SHORT = LanguagePack.asWritten("label-misread-short").stream()
            .filter(p -> p.size() == 1).map(p -> p.get(0)).toList();

    /** Check 1 phase 1: letters a "#" after a short label is read as ({@code label-misread-hash}). */
    static final Set<String> MISREAD_HASH = LanguagePack.asWritten("label-misread-hash").stream()
            .filter(p -> p.size() == 1).map(p -> p.get(0)).collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Check 1 phase 1: pairs of characters read one for the other ({@code label-misread-swap}, "o0", "od"…). */
    static final Set<String> MISREAD_SWAP = LanguagePack.asWritten("label-misread-swap").stream()
            .filter(p -> p.size() == 1 && p.get(0).length() == 2).map(p -> p.get(0))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Every word of every pack phrase: a word that is one is read as written, never as a misread. */
    private static final Set<String> PACK_WORDS = ALL.stream().flatMap(p -> p.words().stream())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /**
     * Check 1 phase 1 (misread table; design §3): the short label word that {@code w} is a misreading of, or null. One change per word (C's should 2): a "#" read as a letter after the whole label ("SSNE", "LICH"), or one
     * character read as another ("DDB" for DOB), never both ("S5NE", "D0BH" are no label). A word that is itself a pack
     * word is never a misread. Where it counts (only directly before a value on its row) is the caller's.
     */
    static String misread(PageWord w) {
        String k = key(w);
        if (k.length() < 2 || PACK_WORDS.contains(k)) return null;
        for (String label : MISREAD_SHORT) {
            boolean hash = k.length() == label.length() + 1 && k.startsWith(label)
                    && MISREAD_HASH.contains(k.substring(label.length()));
            if (hash || (k.length() == label.length() && oneSwap(label, k))) return label;
        }
        return null;
    }

    /** {@code read} differs from {@code label} in exactly one place, by a pair of the swap table. */
    private static boolean oneSwap(String label, String read) {
        int diff = -1;
        for (int i = 0; i < label.length(); i++) {
            if (label.charAt(i) == read.charAt(i)) continue;
            if (diff >= 0) return false;
            diff = i;
        }
        if (diff < 0) return false;
        char a = label.charAt(diff);
        char b = read.charAt(diff);
        return MISREAD_SWAP.contains("" + a + b) || MISREAD_SWAP.contains("" + b + a);
    }

    /** True when {@code w} reads as the label word, also as OCR misreads it with digits ("Acc0unt", "Rout1ng"). */
    static boolean matches(String labelWord, PageWord w) {
        String k = key(w);
        if (labelWord.equals(k)) return true;
        // Task 0236 (v6e-10, "(SS.N.)"): an abbreviation's full stops, wherever they stand, do not change it.
        if (k.indexOf('.') >= 0 && k.length() > 1 && labelWord.replace(".", "").equals(k.replace(".", ""))) return true;
        return k.chars().anyMatch(Character::isLetter) && (labelWord.equals(lettersFor(k, 'i'))
                || labelWord.equals(lettersFor(k, 'l')));
    }

    /** OCR's digits for letters in a word: 0 for o, 1 for i or l, 5 for s, 8 for b. */
    static String lettersFor(String k, char one) {
        return k.replace('0', 'o').replace('1', one).replace('5', 's').replace('8', 'b');
    }

    /** A word as labels compare it: lower case, typographic apostrophe straightened, a trailing "#" dropped. */
    static String key(PageWord w) {
        String n = w.norm().replace('’', '\'');
        while (n.endsWith("#")) n = n.substring(0, n.length() - 1);
        if (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        return n;
    }
}
