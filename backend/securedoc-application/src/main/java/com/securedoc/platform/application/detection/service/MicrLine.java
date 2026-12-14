package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingPlacement;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0178 (owner 3 Dec 09:10; E2 "own label ... or the MICR field"): a check's machine-readable (MICR) line is the label
 * of its routing and account numbers. The routing number is the nine digits between the transit symbols (ABA check digit
 * required), the account number the field before the on-us symbol; the check number is no finding. A value the MICR line
 * placed carries the label words {@value #LABEL_WORDS} and no reason for a person, and it wins its kind and place over
 * another reader's different kind at the same spot (no {@code KINDS_DISAGREE}).
 */
public final class MicrLine {
    /** The label words of a value placed by the MICR line (never a value). */
    public static final String LABEL_WORDS = "MICR";

    private static final Pattern DIGITS = Pattern.compile("\\d+");

    private MicrLine() {
    }

    /** A rule reading the MICR line placed it, with nothing for a person. */
    static boolean placed(DetectedEntity e) {
        return e != null && LABEL_WORDS.equals(e.labelWords()) && e.reasonCode() == null && bankKind(e.entityType());
    }

    /** A finding the MICR line placed, on any path, with nothing for a person. */
    static boolean placed(PageBatchFindings.Candidate c) {
        FindingPlacement p = c == null ? null : c.placement();
        return p != null && p.reason() == null && LABEL_WORDS.equals(p.labelWords())
                && (c.type() == EntityType.BANK_ROUTING_NUMBER || c.type() == EntityType.BANK_ACCOUNT_NUMBER);
    }

    /**
     * The words inside a check-line box hold a value of its kind: a routing number nine digits with a valid ABA check
     * digit; an account number 4 to 17 digits. MICR symbols, as printed or as OCR reads them, are not part of a value.
     */
    static boolean holds(EntityType type, String boxText) {
        if (boxText == null) return false;
        Matcher m = DIGITS.matcher(boxText);
        while (m.find()) {
            String d = m.group();
            if (type == EntityType.BANK_ROUTING_NUMBER && d.length() == 9 && OwnLabelRule.aba(d)) return true;
            if (type == EntityType.BANK_ACCOUNT_NUMBER && d.length() >= 4 && d.length() <= 17) return true;
        }
        return false;
    }

    private static boolean bankKind(String type) {
        return "BANK_ROUTING_NUMBER".equals(type) || "BANK_ACCOUNT_NUMBER".equals(type);
    }
}
