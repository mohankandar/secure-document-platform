package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.service.ValueShapes;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which on kinds have a value in a barcode's decoded text. A barcode is one more reading of the page, so it goes through
 * the kinds' own shape checks ({@link ValueShapes}); only a VALID value counts, as the decoded text is exact (no
 * reading damage). The text is cut into candidates: each piece between separators, the piece without a leading
 * field code (a licence barcode writes "DBB19700101", "DAQT64235789"), an eight-digit date written without separators,
 * and digit groups split by single spaces (a card number). Nothing is kept or logged: the text lives for the call.
 */
final class BarcodeValues {

    /** Separators between pieces; '-', '.' and '/' stay inside a piece (dates, SSNs, numbers with dashes). */
    private static final Pattern PIECE = Pattern.compile("[^\\s,;:=?&#|\"'()<>\\[\\]{}]+");
    private static final Pattern FIELD_CODE = Pattern.compile("^[A-Z]{2,4}(?=\\d)");
    private static final Pattern EIGHT_DIGITS = Pattern.compile("(?<!\\d)\\d{8}(?!\\d)");
    private static final Pattern SPACED_DIGITS = Pattern.compile("(?<!\\d)\\d{3,6}(?: \\d{2,6}){1,5}(?!\\d)");

    private BarcodeValues() {
    }

    static Set<EntityType> onKindsIn(String decoded, Set<EntityType> on, LocalDate today) {
        Set<EntityType> found = EnumSet.noneOf(EntityType.class);
        if (decoded == null || decoded.isBlank() || on == null || on.isEmpty()) return found;
        for (String candidate : candidates(decoded)) {
            for (EntityType kind : on) {
                if (!found.contains(kind) && ValueShapes.of(kind, candidate, today) == ValueShapes.Shape.VALID) {
                    found.add(kind);
                }
            }
        }
        return found;
    }

    static Set<String> candidates(String decoded) {
        Set<String> out = new LinkedHashSet<>();
        Matcher piece = PIECE.matcher(decoded);
        while (piece.find()) {
            String p = piece.group();
            out.add(p);
            Matcher code = FIELD_CODE.matcher(p);
            if (code.find()) out.add(p.substring(code.end()));
        }
        for (String p : Set.copyOf(out)) {
            Matcher eight = EIGHT_DIGITS.matcher(p);
            while (eight.find()) {
                String d = eight.group();
                out.add(d.substring(0, 2) + "/" + d.substring(2, 4) + "/" + d.substring(4)); // MMDDYYYY
                out.add(d.substring(0, 4) + "-" + d.substring(4, 6) + "-" + d.substring(6)); // YYYYMMDD
            }
        }
        Matcher spaced = SPACED_DIGITS.matcher(decoded);
        while (spaced.find()) out.add(spaced.group());
        return out;
    }
}
