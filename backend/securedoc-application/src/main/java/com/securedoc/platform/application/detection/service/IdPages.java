package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.LanguagePack;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Owner decision 14 Dec 08:51 (design chat 09:10): an identity document's page (a driving licence, a passport, an ID
 * card) goes to a person for now, with switch {@code securedoc.detection.id-pages-to-person.enabled} (default on).
 * The signs come from the page's own reading (A's PoC, {@code queue/docs/id-page-poc/result.md}):
 * <ol>
 * <li>a title: a card or ID title's phrase (language pack {@code card-title}, {@code id-page-title}) at a line's start
 * (at most 3 words before it) with no value after it;</li>
 * <li>a machine-readable zone row: 25 or more of A-Z, 0-9 and {@code <}, two fillers at least;</li>
 * <li>two or more different ID card field codes (4a, 4b, 4c, 4d, DLN, ISS, EXP, "3 DOB", "5 DD", "15 SEX", "16 HGT",
 * "18 EYES").</li>
 * </ol>
 * A licence or passport number typed into an application stays the rules' business (its label carries a value, so it
 * is no title). Only the kinds of sign are logged, never a word of the page.
 */
public final class IdPages {

    /** The kinds of sign that hold a page. */
    public enum Sign { TITLE, ZONE_ROW, FIELD_CODES }

    /** The reason the page check carries. */
    public static final String REASON = "ID_PAGE_TO_PERSON";

    /** The page check's detector. */
    public static final String DETECTOR = "id-page-check";

    private static final int WORDS_BEFORE_TITLE = LanguagePack.TITLE_WORDS_BEFORE;

    /** A licence title OCR misread in one word ("DRIBR LICENSE"): one capital word, then LICENSE or LICENCE. */
    private static final Pattern CAPITAL_LICENCE = Pattern.compile("(?<![A-Za-z])[A-Z]{4,8}\\s+LICEN[CS]E(?![A-Za-z])");

    private static final Pattern ZONE_RUN = Pattern.compile("[A-Z0-9<]{25,}");

    private static final Pattern FIELD_CODE = Pattern.compile(
            "(?<![0-9A-Za-z])(4a|4b|4c|4d|dln|iss|exp|3\\s*dob|5\\s*dd|15\\s*sex|16\\s*hgt|18\\s*eyes)(?![a-z])",
            Pattern.CASE_INSENSITIVE);

    private IdPages() {
    }

    /** The signs on a page's text, one line per row; empty when it shows none. */
    public static Set<Sign> signs(String pageText) {
        Set<Sign> signs = EnumSet.noneOf(Sign.class);
        if (pageText == null || pageText.isBlank()) return signs;
        Set<String> codes = new HashSet<>();
        for (String line : pageText.split("\\R")) {
            if (!signs.contains(Sign.TITLE) && (LanguagePack.isIdTitle(line, WORDS_BEFORE_TITLE) || capitalLicence(line))) {
                signs.add(Sign.TITLE);
            }
            if (!signs.contains(Sign.ZONE_ROW) && zoneRow(line)) signs.add(Sign.ZONE_ROW);
            Matcher m = FIELD_CODE.matcher(line);
            while (m.find()) codes.add(m.group(1).toLowerCase(Locale.ROOT).replaceAll("\\s+", ""));
        }
        if (codes.size() >= 2) signs.add(Sign.FIELD_CODES);
        return signs;
    }

    private static boolean capitalLicence(String line) {
        Matcher m = CAPITAL_LICENCE.matcher(line);
        if (!m.find() || line.indexOf('#') >= 0 || line.indexOf(':') >= 0) return false;
        if (line.substring(0, m.start()).trim().split("\\s+").length > WORDS_BEFORE_TITLE) return false;
        return line.substring(m.end()).chars().noneMatch(Character::isDigit);
    }

    private static boolean zoneRow(String line) {
        String joined = line.replace(" ", "");
        if (joined.chars().filter(c -> c == '<').count() < 2) return false;
        return ZONE_RUN.matcher(joined).find();
    }
}
