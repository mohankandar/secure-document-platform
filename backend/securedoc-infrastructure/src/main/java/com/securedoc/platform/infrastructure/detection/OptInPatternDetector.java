package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.service.MicrLine;
import com.securedoc.platform.application.detection.service.ValueShapes;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0043 (R1 part 1): deterministic detectors for the opt-in pattern kinds. Every kind here is off by default for
 * every entity; the detection service keeps a finding only when the entity's policy has the kind switched on.
 *
 * <ul>
 *   <li>{@code BANK_ROUTING_NUMBER}: 9 digits with the ABA 3-7-1 checksum, bound to a routing label, or on a check's
 *       MICR line (transit symbols, or the routing / account / check-number pattern).</li>
 *   <li>{@code BANK_ACCOUNT_NUMBER}: 4-17 digits bound to an account label, or the account field of a MICR line;
 *       never a phone, date, amount, ZIP+4 or another kind's value.</li>
 *   <li>{@code ITIN}: 9NN-NN-NNNN with the group in 70-88, 90-92 or 94-99, bound to an ITIN label (an SSN label
 *       nearer the value wins, so an SSN stays an SSN).</li>
 *   <li>{@code EIN}: NN-NNNNNNN with a valid IRS prefix, bound to an EIN or tax-ID label.</li>
 *   <li>{@code DRIVERS_LICENSE_NUMBER} and {@code PASSPORT_NUMBER}: a plausible number, only with its label. A
 *       driver's licence label names the driver (task 0047): "license number" alone is not enough.</li>
 * </ul>
 *
 * <p>"Bound to a label": the label is on the same line with only filler between ("number", "no.", "#", ":"), or the
 * label is on the line above (a form's header row) and, of all the labels before the value that could own it, it is
 * the nearest. Nothing here keeps or logs a value: findings are offsets only.
 */
final class OptInPatternDetector {

    static final String DETECTOR_NAME = "local-pattern-kinds";
    static final String DETECTOR_VERSION = "1.3.0"; // 1.3.0: task 0103 (any wording, no label, split, damaged); 1.1.0: task 0047 (ITIN or SSN label, driver context); 1.2.0: task 0069 (US state licence formats)

    static final String ROUTING = "BANK_ROUTING_NUMBER";
    static final String ACCOUNT = "BANK_ACCOUNT_NUMBER";
    static final String ITIN = "ITIN";
    static final String EIN = "EIN";
    static final String DRIVERS_LICENSE = "DRIVERS_LICENSE_NUMBER";
    static final String PASSPORT = "PASSPORT_NUMBER";

    /** How far before a value a label is looked for. */
    private static final int LABEL_WINDOW = 100;
    /** A corrected OCR misread (O for 0, l for 1, ...) lowers confidence so the finding goes to a person. */
    private static final double MISREAD_PENALTY = 0.20;

    // ---------------------------------------------------------------- labels

    // Task 0103: old, short and Spanish wordings too ("Bnk Rte", "Acct.", "Fed. Employer No.", "Numero de cuenta").
    private static final Pattern ROUTING_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:rout(?:ing|1ng|lng|mg|in9)|aba|rtn|r/t|transit\\s+(?:number|no\\.?|#)|(?:bnk|bank)\\.?\\s*rte|"
                    + "rte|n[uú]mero\\s+de\\s+ruta|ruta(?:\\s+bancaria)?)(?![a-z])");
    // Task 0147 (D18): "Account Owner", "Account Holder", "Account Type", "Name on Account" name something else than the
    // account's number.
    private static final Pattern ACCOUNT_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?<!on\\s)(?:account|acc[o0]unt|acct|acc't|a/c|acc(?=\\.?\\s*(?:no\\b|#|number))|cuenta|"
                    + "checking|savings|chk|sav(?=\\.?\\s*(?:no\\b|#|acct)))(?![a-z])"
                    + "(?!\\s+(?:owner|holder|name|type|information|info)\\b)");
    private static final Pattern ITIN_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:itin|individual\\s+taxpayer\\s+identification(?:\\s+number)?|"
                    + "indiv(?:idual|\\.)?\\s+taxpayer\\s+id(?:\\.|entification)?(?:\\s+(?:number|no\\.?))?)(?![a-z])");
    private static final Pattern EIN_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:e\\.?i\\.?n\\.?|f\\.?e\\.?i\\.?n\\.?|employer\\s+identification(?:\\s+number)?|"
                    + "federal\\s+(?:tax|employer)\\s+id(?:entification)?(?:\\s+number)?|federal\\s+id(?:\\s+number)?|"
                    + "fed(?:eral|\\.)?\\s*(?:employer|emp\\.?)\\s*(?:no\\.?|id|number|#)|employer\\s+id|"
                    + "(?:n[uú]mero\\s+de\\s+)?identificaci[oó]n\\s+patronal|"
                    + "tax\\s+id(?:entification)?(?:\\s+number)?|t\\.?i\\.?n\\.?)(?![a-z])");
    /**
     * Task 0047, item 4: a driver's licence label names the driver ("driver's license/licence", "DL", "D.L.", or the
     * DMV wording: driving / operator's / chauffeur's licence, "DMV number"). "License number" alone is
     * {@link #GENERIC_LICENSE_LABEL}, which counts only with driver wording near it.
     */
    private static final Pattern DRIVERS_LICENSE_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:dri[vy][eo]r[\u2019']?s?[\\s-]*(?:licen[cs]e|lic\\.?)|driving\\s+licen[cs]e|"
                    + "(?:operator|chauffeur)[\u2019']?s?\\s+licen[cs]e|d\\.?l\\.?(?:\\s*(?:n[o0]\\.?|#|number))?|"
                    + "drv\\.?\\s*lic\\.?|licencia\\s+(?:de\\s+)?(?:conducir|manejo)|lic\\.?\\s+de\\s+conducir|"
                    + "dmv\\s*(?:number|n[o0]\\.?|#))(?![a-z])");
    private static final Pattern PASSPORT_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:passport|pasaporte|pp\\.?\\s*(?:no\\.?|#|number)|pass\\.?\\s*no\\.?)(?![a-z])");

    private static final Pattern SSN_LABEL = Pattern.compile("(?i)(?<![a-z])(?:ssn|social\\s+security)(?![a-z])");
    private static final Pattern CARD_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:card|visa|master\\s*card|amex|discover)(?![a-z])");
    private static final Pattern PHONE_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:phone|telephone|tel|fax|mobile|cell)(?![a-z])");
    private static final Pattern DATE_LABEL = Pattern.compile("(?i)(?<![a-z])(?:date|dob|birth|born|expires?|issued?)(?![a-z])");
    private static final Pattern SCORE_LABEL = Pattern.compile("(?i)(?<![a-z])(?:score|fico)(?![a-z])");
    private static final Pattern ZIP_LABEL = Pattern.compile("(?i)(?<![a-z])(?:zip|postal\\s+code)(?![a-z])");
    /** Other identifiers that own any value next to them (a loan number is not a bank account). */
    private static final Pattern OTHER_ID_LABEL = Pattern.compile(
            "(?i)(?<![a-z])(?:loan|order|invoice|reference|ref|member|policy|claim|case|customer|confirmation|tracking|"
                    + "transaction|serial|contract|application|file|check|cheque|receipt|ticket|employee|student|"
                    + "patient|medical\\s+record|vin)\\s*(?:number|no\\.?|num|#|id)(?![a-z])");

    /** Only filler between a label and its value on the same line. */
    private static final Pattern FILLER = Pattern.compile(
            "(?i)[\\s:#.\\-()=]*(?:(?:number|numbers|n[o0]|num|nbr|#|is|id)[\\s:#.\\-()=]*)*");

    // ---------------------------------------------------------------- values

    private static final Pattern ITIN_VALUE = Pattern.compile("(?<![\\w-])(9\\d{2})([- ]?)(\\d{2})\\2(\\d{4})(?![\\w-])");
    private static final Pattern DRIVERS_LICENSE_VALUE = Pattern.compile(
            "(?<![A-Za-z0-9*-])([A-Z]{0,3}\\d[A-Z0-9\\-]{3,18}[A-Z0-9]|[A-Z][A-Z*]{4}[A-Z][A-Z*]\\d{3}[A-Z0-9]{2}"
                    + "|WDL[A-Z0-9]{9})(?![A-Za-z0-9*-])");
    private static final Pattern PASSPORT_VALUE = Pattern.compile("(?<![A-Za-z0-9])([A-Z]{0,2}\\d{6,9})(?![A-Za-z0-9])");

    private static final Pattern DATE_SHAPE = Pattern.compile("\\d{1,4}[-/.]\\d{1,2}[-/.]\\d{1,4}");
    private static final Pattern PHONE_SHAPE = Pattern.compile("1?-?\\d{3}-\\d{3}-\\d{4}");
    private static final Pattern ZIP4_SHAPE = Pattern.compile("\\d{5}-\\d{4}");
    private static final Pattern SSN_SHAPE = Pattern.compile("\\d{3}-\\d{2}-\\d{4}");

    /** MICR symbols as printed (U+2446..U+2449) and as OCR commonly reads them. */
    private static final String MICR_DELIMITERS = "\u2446\u2447\u2448\u2449:;|[]!\"'";
    /** A digit group on a MICR line, misreads included; kept only when most of it is real digits. */
    private static final Pattern DIGIT_GROUP = Pattern.compile("[0-9OoIlSBb]{3,}");
    /** Words printed on a check; with them, a transit-delimited routing number counts even on a noisy OCR line. */
    private static final Pattern CHECK_PAGE_WORDS = Pattern.compile(
            "(?i)(?<![a-z])(?:pay\\s+to\\s+the\\s+order\\s+of|order\\s+of|dollars|memo|check|cheque)(?![a-z])");

    // ---------------------------------------------------------------- label ownership

    private record LabelKind(String kind, Pattern label, Predicate<String> claims) {
    }

    private static final List<LabelKind> LABELS = List.of(
            new LabelKind(ROUTING, ROUTING_LABEL, v -> isAbaValid(digits(v))),
            // A checksum-valid 9-digit value is left to a routing label ("Routing number Account number" header rows).
            new LabelKind(ACCOUNT, ACCOUNT_LABEL, v -> v.matches("[\\d-]+") && between(digits(v).length(), 4, 17)
                    && !isAbaValid(digits(v))),
            new LabelKind(ITIN, ITIN_LABEL, OptInPatternDetector::isItinShaped),
            new LabelKind(EIN, EIN_LABEL, v -> digits(v).length() == 9 && v.matches("[\\d-]+")),
            new LabelKind(DRIVERS_LICENSE, DRIVERS_LICENSE_LABEL, v -> plausibleLicense(v)),
            new LabelKind(PASSPORT, PASSPORT_LABEL, v -> plausiblePassport(v)),
            new LabelKind("SSN", SSN_LABEL, v -> digits(v).length() == 9 && v.matches("[\\d -]+")),
            new LabelKind("CARD", CARD_LABEL, v -> v.matches("[\\d -]+") && between(digits(v).length(), 13, 19)
                    && isLuhnValid(digits(v))),
            new LabelKind("PHONE", PHONE_LABEL, v -> v.matches("[\\d ()+.-]+") && between(digits(v).length(), 10, 11)),
            new LabelKind("DATE", DATE_LABEL, v -> DATE_SHAPE.matcher(v).matches()
                    || (v.matches("\\d{8}") && plausibleCompactDate(v))),
            new LabelKind("SCORE", SCORE_LABEL, v -> v.matches("\\d{3}")),
            new LabelKind("ZIP", ZIP_LABEL, v -> v.matches("\\d{5}(?:-?\\d{4})?")),
            new LabelKind("OTHER_ID", OTHER_ID_LABEL, v -> true));

    // ---------------------------------------------------------------- detection

    /** Task 0162: the MICR check-line fields only; every other opt-in kind is read by {@link OwnLabelRuleReader}. */
    void detectCheckLinesOnly(String text, int pageNumber, List<DetectedEntity> results) {
        List<DetectedEntity> found = new ArrayList<>();
        detectCheckLines(text, pageNumber, found);
        for (DetectedEntity e : found) {
            boolean known = results.stream().anyMatch(x -> x.entityType().equals(e.entityType())
                    && x.pageNumber() == e.pageNumber() && x.startOffset() < e.endOffset() && e.startOffset() < x.endOffset());
            if (!known) results.add(e);
        }
    }

    // ---------------------------------------------------------------- task 0103: found by what a value is

    private static boolean overlaps(List<DetectedEntity> others, int pageNumber, int start, int end) {
        return others.stream().anyMatch(e -> e.pageNumber() == pageNumber
                && !e.entityType().equals("PHONE_NUMBER") && !e.entityType().equals("EMAIL_ADDRESS") && e.startOffset() < end && start < e.endOffset());
    }

    // ---------------------------------------------------------------- check (MICR) line

    private void detectCheckLines(String text, int pageNumber, List<DetectedEntity> found) {
        boolean checkPage = CHECK_PAGE_WORDS.matcher(text).find();
        int lineStart = 0;
        while (lineStart <= text.length()) {
            int lineEnd = text.indexOf('\n', lineStart);
            if (lineEnd < 0) lineEnd = text.length();
            detectCheckLine(text, lineStart, lineEnd, pageNumber, checkPage, found);
            lineStart = lineEnd + 1;
        }
    }

    /**
     * A MICR line: either mostly digits and MICR symbols (by itself), or, on a page that reads like a check, any line
     * with a transit-delimited checksum-valid routing number (OCR often adds letter noise to the MICR line).
     */
    private void detectCheckLine(String text, int lineStart, int lineEnd, int pageNumber, boolean checkPage,
                                 List<DetectedEntity> found) {
        String line = text.substring(lineStart, lineEnd);
        int nonSpace = 0, digitsOrSymbols = 0, digitCount = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (Character.isWhitespace(c)) continue;
            nonSpace++;
            if (Character.isDigit(c)) digitCount++;
            if (Character.isDigit(c) || c == 'O' || MICR_DELIMITERS.indexOf(c) >= 0) digitsOrSymbols++;
        }
        boolean micrLike = nonSpace > 0 && digitCount >= 15 && digitsOrSymbols >= 0.85 * nonSpace;
        if (!micrLike && !checkPage) return;

        List<int[]> groups = new ArrayList<>();
        Matcher g = DIGIT_GROUP.matcher(line);
        while (g.find()) {
            String token = line.substring(g.start(), g.end());
            long real = token.chars().filter(Character::isDigit).count();
            if (real >= 3 && real * 10 >= token.length() * 7L) groups.add(new int[]{g.start(), g.end()});
        }
        if (groups.size() < 2 && !checkPage) return;

        boolean anySymbol = line.chars().anyMatch(c -> MICR_DELIMITERS.indexOf(c) >= 0);
        for (int i = 0; i < groups.size(); i++) {
            int[] group = groups.get(i);
            String token = line.substring(group[0], group[1]);
            MappedDigits mapped = mapMisreads(token);
            if (mapped == null || mapped.substitutions() > 2) continue;
            // Task 0237: a reader may join the bar of the closing transit symbol to the routing number as a "1"
            // ("...1:"). Ten digits whose first nine pass the check digit, with that "1" right before the symbol, are
            // the routing number and the bar, covered together.
            boolean barRead = mapped.digits().length() == 10 && token.charAt(token.length() - 1) == '1'
                    && group[1] < line.length() && MICR_DELIMITERS.indexOf(line.charAt(group[1])) >= 0
                    && isAbaValid(mapped.digits().substring(0, 9));
            if (!barRead && (mapped.digits().length() != 9 || !isAbaValid(mapped.digits()))) continue;
            boolean transit = touchesSymbol(line, group[0], group[1]);
            // Without symbols, only the plain "routing account check-number" line counts.
            boolean plainTriple = micrLike && !anySymbol && groups.size() == 3 && i == 0;
            if (!(transit && (micrLike || checkPage)) && !plainTriple) continue;
            double base = transit ? 0.90 : 0.85;
            addMicr(found, ROUTING, pageNumber, lineStart + group[0], lineStart + group[1],
                    base - mapped.substitutions() * MISREAD_PENALTY);
            if (i + 1 < groups.size()) {
                int[] account = groups.get(i + 1);
                String accountToken = line.substring(account[0], account[1]);
                MappedDigits accountDigits = mapMisreads(accountToken);
                if (accountDigits == null || accountDigits.substitutions() > 2
                        || !between(accountDigits.digits().length(), 4, 17)) return;
                // A short last group is usually the check number; take it as the account only with its on-us symbol.
                boolean last = i + 2 == groups.size();
                if (accountDigits.digits().length() < 6 && last && !touchesSymbol(line, account[0], account[1])) return;
                addMicr(found, ACCOUNT, pageNumber, lineStart + account[0], lineStart + account[1],
                        base - 0.05 - accountDigits.substitutions() * MISREAD_PENALTY);
            }
            return;
        }
    }

    private static boolean touchesSymbol(String line, int start, int end) {
        return (start > 0 && MICR_DELIMITERS.indexOf(line.charAt(start - 1)) >= 0)
                || (end < line.length() && MICR_DELIMITERS.indexOf(line.charAt(end)) >= 0);
    }

    // ---------------------------------------------------------------- binding a value to its label

    private enum Binding { NONE, SAME_LINE, HEADER_ROW }

    /**
     * SAME_LINE: the kind's label is before the value on its line with only filler between. HEADER_ROW: the kind's
     * label is on the line above and is the nearest label before the value that could own it.
     */
    private Binding bind(String text, int start, int end, String value, String kind, Pattern ownLabel) {
        return bind(text, start, value, kind::equals, ownLabel);
    }

    /** As above; {@code ownerOk} says which nearest owner lets a header-row label count. */
    private Binding bind(String text, int start, String value, Predicate<String> ownerOk, Pattern ownLabel) {
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        Matcher same = ownLabel.matcher(text);
        same.region(lineStart, start);
        int lastEnd = -1;
        while (same.find()) lastEnd = same.end();
        if (lastEnd >= 0 && FILLER.matcher(text.substring(lastEnd, start)).matches()) return Binding.SAME_LINE;

        String owner = nearestOwner(text, start, value);
        if (owner == null || !ownerOk.test(owner)) return Binding.NONE;
        int windowStart = Math.max(0, start - LABEL_WINDOW);
        Matcher label = ownLabel.matcher(text);
        label.region(windowStart, start);
        int nearestEnd = -1;
        while (label.find()) nearestEnd = label.end();
        if (nearestEnd < 0) return Binding.NONE;
        long newlines = text.substring(nearestEnd, start).chars().filter(c -> c == '\n').count();
        // The label is on the line right above (a form's header row). A label earlier on the same line with words
        // between ("keep your account details safe. 4410...") does not own the value.
        return newlines == 1 ? Binding.HEADER_ROW : Binding.NONE;
    }

    /** The kind of the nearest label before the value (within the window) that could own this value, or null. */
    private String nearestOwner(String text, int start, String value) {
        int windowStart = Math.max(0, start - LABEL_WINDOW);
        String owner = null;
        int bestGap = Integer.MAX_VALUE;
        for (LabelKind kind : LABELS) {
            if (!kind.claims().test(value)) continue;
            Matcher label = kind.label().matcher(text);
            label.region(windowStart, start);
            while (label.find()) {
                int gap = start - label.end();
                if (gap < bestGap || (gap == bestGap && owner != null && isMoreSpecific(kind.kind(), owner))) {
                    bestGap = gap;
                    owner = kind.kind();
                }
            }
        }
        return owner;
    }

    /** On a tie ("SSN or ITIN"), the specific kind of this task wins over the generic labels. */
    private static boolean isMoreSpecific(String candidate, String current) {
        return !candidate.equals("OTHER_ID") && current.equals("OTHER_ID");
    }

    /**
     * Task 0130 (owner decision 2): the kind's own label owns the value on its line, with only filler between: the same
     * binding these rules give 0.85-0.95. False for a kind this class does not read.
     */
    boolean ownLabelOnLine(String kind, String text, int start, int end) {
        Pattern label = switch (kind) {
            case ROUTING -> ROUTING_LABEL;
            case ACCOUNT -> ACCOUNT_LABEL;
            case ITIN -> ITIN_LABEL;
            case EIN -> EIN_LABEL;
            case DRIVERS_LICENSE -> DRIVERS_LICENSE_LABEL;
            case PASSPORT -> PASSPORT_LABEL;
            default -> null;
        };
        if (label == null) return false;
        return bind(text, start, end, text.substring(start, end), kind, label) == Binding.SAME_LINE;
    }

    /** Task 0130 (item 4): a routing label before the value in this context, with at most 40 characters between. */
    static boolean routingLabelBefore(String context, String value) {
        if (context == null || value == null || value.isBlank()) return false;
        int at = context.indexOf(value);
        while (at >= 0) {
            Matcher label = ROUTING_LABEL.matcher(context);
            label.region(Math.max(0, at - 60), at);
            while (label.find()) {
                if (at - label.end() <= 40) return true;
            }
            at = context.indexOf(value, at + 1);
        }
        return false;
    }

    // ---------------------------------------------------------------- value rules

    static boolean isAbaValid(String digits) {
        if (digits == null || digits.length() != 9 || digits.chars().distinct().count() == 1) return false;
        int[] d = digits.chars().map(c -> c - '0').toArray();
        int sum = 3 * (d[0] + d[3] + d[6]) + 7 * (d[1] + d[4] + d[7]) + (d[2] + d[5] + d[8]);
        return sum % 10 == 0;
    }

    static boolean isItinShaped(String value) {
        Matcher m = ITIN_VALUE.matcher(value);
        if (!m.matches()) return false;
        int group = Integer.parseInt(m.group(3));
        return (group >= 70 && group <= 88) || (group >= 90 && group <= 92) || (group >= 94 && group <= 99);
    }

    /** IRS prefixes: one copy, in {@link ValueShapes#validEinPrefix} (task 0317, the kinds list's ein-prefix proof). */
    static boolean isValidEinPrefix(int prefix) {
        return ValueShapes.validEinPrefix(prefix);
    }

    static boolean plausibleLicense(String value) {
        if (!DRIVERS_LICENSE_VALUE.matcher(value).matches()) return false;
        if (ValueShapes.washingtonLicence(value)) return true;
        String alnum = value.replace("-", "");
        long digitCount = alnum.chars().filter(Character::isDigit).count();
        long letters = alnum.length() - digitCount;
        if (alnum.length() < 5 || alnum.length() > 16 || digitCount < 4 || letters > 3) return false;
        // Task 0130 (D12): a value is taken for a date only when its parts form a real one. Indiana's NNNN-NN-NNNN
        // ("0387-13-4909") has a date's shape, but no month 13 or year 387 exists, so it stays a licence.
        return !(DATE_SHAPE.matcher(value).matches() && plausibleDateParts(value)) && !SSN_SHAPE.matcher(value).matches()
                && !PHONE_SHAPE.matcher(value).matches() && !ZIP4_SHAPE.matcher(value).matches()
                && US_LICENSE_FORMATS.matcher(alnum).matches();
    }

    /**
     * Check 1, work10c leak (ts1w-29): every {@link #plausibleLicense} test but the known state formats. A licence read one
     * character off (a handwritten New Hampshire 2+3+5 read 3+2+5) or a foreign licence fits no state format; it is still
     * licence-like: 5-16 letters and digits, at least 4 digits, at most 3 letters, and no date, SSN, phone or ZIP+4 shape.
     */
    static boolean licenceLikeAnyFormat(String value) {
        if (!DRIVERS_LICENSE_VALUE.matcher(value).matches()) return false;
        String alnum = value.replace("-", "");
        long digitCount = alnum.chars().filter(Character::isDigit).count();
        long letters = alnum.length() - digitCount;
        if (alnum.length() < 5 || alnum.length() > 16 || digitCount < 4 || letters > 3) return false;
        return !(DATE_SHAPE.matcher(value).matches() && plausibleDateParts(value)) && !SSN_SHAPE.matcher(value).matches()
                && !PHONE_SHAPE.matcher(value).matches() && !ZIP4_SHAPE.matcher(value).matches();
    }

    /**
     * Task 0130 (D12): the three parts of a date-shaped value form a real calendar date as month-day-year,
     * year-month-day or day-month-year. A year is two digits, or four from 1900 to 2100.
     */
    static boolean plausibleDateParts(String value) {
        String[] parts = value.split("[-/.]");
        if (parts.length != 3) return false;
        return realDate(parts[2], parts[0], parts[1]) || realDate(parts[0], parts[1], parts[2])
                || realDate(parts[2], parts[1], parts[0]);
    }

    private static boolean realDate(String year, String month, String day) {
        if (month.length() > 2 || day.length() > 2) return false;
        int y;
        if (year.length() == 2) y = 2000 + Integer.parseInt(year);
        else if (year.length() == 4) y = Integer.parseInt(year);
        else return false;
        if (year.length() == 4 && (y < 1900 || y > 2100)) return false;
        try {
            java.time.LocalDate.of(y, Integer.parseInt(month), Integer.parseInt(day));
            return true;
        } catch (java.time.DateTimeException e) {
            return false;
        }
    }

    /**
     * Task 0069: the common US state formats, dashes left out. Not covered: other countries, and formats that mix letters
     * and digits freely. Washington's two forms are checked before this ({@code ValueShapes.washingtonLicence}).
     * docs/operations/REDACTION_CATALOG.md lists them.
     */
    private static final Pattern US_LICENSE_FORMATS = Pattern.compile(
            "\\d{5,14}"                    // TX, PA, GA, NC, OR, TN, LA, NY, AZ and others: digits only
                    + "|[A-Z]\\d{4,14}"     // CA, IL, FL, MI, MN, MD, VA, MA, NJ, WI, AZ, MO and others: a letter, then digits
                    + "|[A-Z]{2}\\d{4,7}"   // OH, CO, RI and WV: two letters, then digits
                    + "|[A-Z]{2}\\d{6}[A-Z]" // ID
                    + "|[A-Z]{3}\\d{6}"     // ND
                    + "|\\d{3}[A-Z]{2}\\d{4}" // IA
                    + "|\\d{2}[A-Z]{3}\\d{5}" // NH
                    + "|\\d{7}[A-Z]"        // VT
                    + "|[A-Z]\\d{2}[A-Z]\\d[A-Z]"); // KS

    static boolean plausiblePassport(String value) {
        return PASSPORT_VALUE.matcher(value).matches() && value.length() >= 6 && value.length() <= 11;
    }

    private static boolean plausibleCompactDate(String v) {
        int month = Integer.parseInt(v.substring(0, 2));
        int day = Integer.parseInt(v.substring(2, 4));
        int year = Integer.parseInt(v.substring(4));
        return month >= 1 && month <= 12 && day >= 1 && day <= 31 && year >= 1900 && year <= 2100;
    }

    static boolean isAmount(String text, int start, int end) {
        int before = start - 1;
        while (before >= 0 && text.charAt(before) == ' ') before--;
        if (before >= 0 && (text.charAt(before) == '$' || text.charAt(before) == '\u20ac' || text.charAt(before) == '\u00a3')) {
            return true;
        }
        String after = text.substring(end, Math.min(text.length(), end + 4)).trim().toLowerCase();
        return after.startsWith("usd") || after.startsWith("dollars");
    }

    /**
     * True when the value is one group of a number written in short groups ("4000 0012 3456 7899", "555 123 4567"):
     * three or more space-separated digit groups of at most four digits each.
     */
    static boolean partOfGroupedNumber(String text, int start, int end) {
        int left = start;
        while (left >= 2 && text.charAt(left - 1) == ' ' && Character.isDigit(text.charAt(left - 2))) {
            left -= 2;
            while (left > 0 && Character.isDigit(text.charAt(left - 1))) left--;
        }
        int right = end;
        while (right + 1 < text.length() && text.charAt(right) == ' ' && Character.isDigit(text.charAt(right + 1))) {
            right += 2;
            while (right < text.length() && Character.isDigit(text.charAt(right))) right++;
        }
        String[] groups = text.substring(left, right).split(" ");
        if (groups.length < 3) return false;
        for (String group : groups) {
            if (group.length() > 4) return false;
        }
        return true;
    }

    static boolean isLuhnValid(String digits) {
        int sum = 0;
        boolean alternate = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int n = digits.charAt(i) - '0';
            if (alternate) {
                n *= 2;
                if (n > 9) n -= 9;
            }
            sum += n;
            alternate = !alternate;
        }
        return sum % 10 == 0;
    }

    private record MappedDigits(String digits, int substitutions) {
    }

    /** Common OCR misreads in a digit field: O/o for 0, I/l for 1, S for 5, b for 6, B for 8. Null if another letter. */
    private static MappedDigits mapMisreads(String token) {
        StringBuilder out = new StringBuilder(token.length());
        int substitutions = 0;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            char d;
            switch (c) {
                case 'O', 'o' -> d = '0';
                case 'I', 'l' -> d = '1';
                case 'S' -> d = '5';
                case 'b' -> d = '6';
                case 'B' -> d = '8';
                default -> d = c;
            }
            if (d != c) substitutions++;
            else if (!Character.isDigit(c)) return null;
            out.append(d);
        }
        return new MappedDigits(out.toString(), substitutions);
    }

    private static String digits(String value) {
        return value.replaceAll("[^0-9]", "");
    }

    private static boolean between(int value, int min, int max) {
        return value >= min && value <= max;
    }

    private static boolean overlaps(List<DetectedEntity> found, int start, int end) {
        return found.stream().anyMatch(e -> e.startOffset() < end && start < e.endOffset());
    }

    /**
     * Task 0178 (E2): a value the MICR line placed; the line is its label ({@link MicrLine#LABEL_WORDS}), so it is
     * covered with no reason for a person and wins its place over another reader's different kind.
     */
    private static void addMicr(List<DetectedEntity> found, String kind, int pageNumber, int start, int end,
                                double confidence) {
        if (overlaps(found, start, end)) return;
        found.add(new DetectedEntity(kind, pageNumber, start, end, Math.max(0.5, Math.min(1.0, confidence)),
                DETECTOR_NAME, DETECTOR_VERSION, null, MicrLine.LABEL_WORDS));
    }

    private static void add(List<DetectedEntity> found, String kind, int pageNumber, int start, int end,
                            double confidence) {
        if (overlaps(found, start, end)) return;
        found.add(new DetectedEntity(kind, pageNumber, start, end, Math.max(0.5, Math.min(1.0, confidence)),
                DETECTOR_NAME, DETECTOR_VERSION));
    }
}
