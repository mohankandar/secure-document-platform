package com.securedoc.platform.application.detection.kinds;

import com.securedoc.platform.domain.kinds.KindsList;
import com.securedoc.platform.domain.kinds.ShapeNotation;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0317: the pattern finder for the kinds list's <b>data-only</b> kinds (a kind with no code constant, added to the
 * list as data). A value is found only where it has the kind's shape <b>and</b> the kind's own label stands before it on
 * its line, or alone on the line directly above a value that begins its line (the label words are the language packs' {@code kind.<KEY>.words-for}); a shape alone is never enough, so a
 * new kind cannot cover numbers that only look like it. The kind's proofs then decide: passed or nothing to prove,
 * covered; failed, a person decides; masked or not of the form, not a finding. Pure; a value lives in memory for the
 * call and is never logged. Built-in kinds keep their own readers.
 */
public final class ListKindFinder {

    /** What the label may be followed by before the value. */
    private static final String AFTER_LABEL = "[\\s:#.=\\-]{0,8}$";
    /** How far back on the line a label is looked for. */
    private static final int LOOK_BACK = 80;

    /** One value found: its kind's key, its place, whether its proof failed, and the label words (never the value). */
    public record Hit(String kindKey, int start, int end, boolean proofFailed, String labelWords) { }

    private ListKindFinder() {
    }

    /** True when {@code kind} is one this finder reads: a data-only kind with the {@code pattern} finder. */
    public static boolean reads(KindsList.Kind kind) {
        return kind.builtIn().isEmpty() && kind.finders().contains("pattern");
    }

    /**
     * The values of the kinds in {@code onKeys} on one page's text, in text order, one per place (where two shapes
     * overlap, the longer wins).
     *
     * @param packs a language-pack list's phrases by its key (each phrase its words, lower case); a kind's labels are
     *              {@code kind.<KEY>.words-for}, its page words the lists it names
     */
    public static List<Hit> find(KindsList list, Set<String> onKeys, Function<String, List<List<String>>> packs,
                                 String text, LocalDate today) {
        if (text == null || text.isEmpty() || onKeys.isEmpty()) return List.of();
        List<Hit> found = new ArrayList<>();
        String lower = text.toLowerCase(Locale.ROOT);
        for (KindsList.Kind kind : list.kinds()) {
            if (!reads(kind) || !onKeys.contains(kind.key())) continue;
            if (!kind.pageWords().isEmpty() && kind.pageWords().stream().noneMatch(k -> holds(lower, packs.apply(k)))) continue;
            if (kind.notOnPage().stream().anyMatch(k -> holds(lower, packs.apply(k)))) continue;
            List<Pattern> phrases = phrases(packs.apply("kind." + kind.key() + ".words-for"));
            if (phrases.isEmpty()) continue; // no label words: never found by shape alone (fail closed: not guessed)
            for (String shape : kind.shapes()) {
                Matcher m = ShapeNotation.compile(shape).matcher(text);
                while (m.find()) {
                    String label = labelBefore(text, m.start(), phrases);
                    if (label == null) continue;
                    ProofCheck.Result proof = ProofChecks.check(kind.proofs(), m.group(), today);
                    if (proof == ProofCheck.Result.MASKED || proof == ProofCheck.Result.NOT_THIS) continue;
                    found.add(new Hit(kind.key(), m.start(), m.end(), proof == ProofCheck.Result.FAILED, label));
                }
            }
        }
        found.sort(Comparator.comparingInt(Hit::start).thenComparing(Comparator.comparingInt((Hit h) -> h.end() - h.start()).reversed()));
        List<Hit> kept = new ArrayList<>();
        for (Hit h : found) {
            if (kept.stream().noneMatch(k -> k.start() < h.end() && h.start() < k.end())) kept.add(h);
        }
        return List.copyOf(kept);
    }

    /** True when the page holds one of the phrases (whole words, any spacing or dots between them). */
    private static boolean holds(String lower, List<List<String>> words) {
        if (words == null) return false;
        for (List<String> phrase : words) {
            if (phrase.isEmpty()) continue;
            StringBuilder regex = new StringBuilder("(?<![\\p{L}0-9])");
            for (int i = 0; i < phrase.size(); i++) {
                if (i > 0) regex.append("[\\s.\\-]+");
                regex.append(Pattern.quote(phrase.get(i).toLowerCase(Locale.ROOT)));
            }
            if (Pattern.compile(regex.append("(?![\\p{L}0-9])").toString()).matcher(lower).find()) return true;
        }
        return false;
    }

    private static List<Pattern> phrases(List<List<String>> words) {
        List<Pattern> phrases = new ArrayList<>();
        if (words == null) return phrases;
        for (List<String> phrase : words) {
            if (phrase.isEmpty()) continue;
            StringBuilder regex = new StringBuilder("(?<![\\p{L}0-9])(");
            for (int i = 0; i < phrase.size(); i++) {
                if (i > 0) regex.append("[\\s.\\-]+");
                regex.append(Pattern.quote(phrase.get(i).toLowerCase(Locale.ROOT)));
            }
            phrases.add(Pattern.compile(regex.append(")").append(AFTER_LABEL).toString()));
        }
        return phrases;
    }

    /**
     * The label words standing right before {@code start} on its line; or, for a value that begins its line, a line
     * directly above that holds the label alone (a form's field). Null when neither.
     */
    private static String labelBefore(String text, int start, List<Pattern> phrases) {
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        String before = text.substring(Math.max(lineStart, start - LOOK_BACK), start).toLowerCase(Locale.ROOT);
        for (Pattern p : phrases) {
            Matcher m = p.matcher(before);
            if (m.find()) return m.group(1);
        }
        if (!before.isBlank() || lineStart == 0) return null;
        int aboveStart = text.lastIndexOf('\n', lineStart - 2) + 1;
        String above = text.substring(aboveStart, lineStart - 1).toLowerCase(Locale.ROOT);
        for (Pattern p : phrases) {
            Matcher m = p.matcher(above);
            if (m.find() && above.substring(0, m.start(1)).isBlank()) return m.group(1);
        }
        return null;
    }
}
