package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.text.LookAlikes;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An ID number of a format the shape rules don't know (a licence from outside the US, a passport or a national ID card)
 * is never dropped when two readers read the same characters there.
 *
 * The picture model's characters and the page's own words in the model's box are the same number: the item is kept at
 * its box and goes to a person ({@code SHAPE_NOT_VALID}), never dropped. A card's field code ("5", "4d") printed before
 * the number, read by one reader and not the other, or glued to it, is set aside in the comparison.
 * Off by default ({@code securedoc.detection.id-two-readers.enabled}).
 */
final class IdTwoReaders {

    /** The kinds whose formats differ by country: the shape rules know only some of them. */
    static final Set<EntityType> KINDS = Set.of(EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER,
            EntityType.NATIONAL_ID_NUMBER);

    /** The fewest characters both readers must share: shorter runs are too common to be one number by chance. */
    static final int AGREED_CHARACTERS = 6;

    /**
     * A card's field code at the start of the characters: a field number of one or two digits, maybe a letter. Glued to
     * a number that may start with a digit or a letter itself, each length is tried.
     */
    private static final List<Pattern> FIELD_CODES = List.of(Pattern.compile("^\\d"), Pattern.compile("^\\d\\d"),
            Pattern.compile("^\\d[A-Z]"), Pattern.compile("^\\d\\d[A-Z]"));

    private static volatile boolean on = Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.ID_TWO_READERS_DEFAULT);

    private IdTwoReaders() { }

    static void on(boolean value) {
        on = value;
    }

    static boolean on() {
        return on;
    }

    /**
     * The model's characters and the words in its box are the same number: at least {@link #AGREED_CHARACTERS}
     * characters with a digit, read alike (separators, case and look-alikes aside), as they are or with a field code
     * before them set aside on either side ({@link #readings}). The switch must be on and the kind one of
     * {@link #KINDS}.
     */
    static boolean agree(EntityType type, String model, String inBox) {
        if (!on || !KINDS.contains(type) || model == null || inBox == null) return false;
        Set<String> inBoxRead = readings(characters(inBox));
        for (String x : readings(characters(model))) {
            if (x.length() >= AGREED_CHARACTERS && x.matches(".*\\d.*") && inBoxRead.contains(x)) return true;
        }
        return false;
    }

    /**
     * The characters as they are and without each field code they may start with ({@link #FIELD_CODES}), never with
     * fewer than {@link #AGREED_CHARACTERS} left.
     */
    static Set<String> readings(String characters) {
        Set<String> out = new LinkedHashSet<>();
        out.add(characters);
        for (Pattern code : FIELD_CODES) {
            Matcher m = code.matcher(characters);
            if (m.find() && characters.length() - m.end() >= AGREED_CHARACTERS) out.add(characters.substring(m.end()));
        }
        return out;
    }

    private static String characters(String s) {
        return LookAlikes.upperCased(s).replaceAll("[^0-9A-Z]", "");
    }
}
