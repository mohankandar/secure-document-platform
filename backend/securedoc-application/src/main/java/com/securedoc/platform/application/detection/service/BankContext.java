package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.EntityType;

import java.util.regex.Pattern;

/**
 * Task 0147 (owner, defect D16): a bank account or routing number needs bank context on its page. Without one of these
 * words (or a check: its MICR symbols, "pay to the order of"), no number on the page is a bank number, on any path. It
 * replaces task 0103's unlabelled account and routing numbers on pages with no bank words (an ID copy's member and
 * contract numbers were "accounts").
 */
public final class BankContext {

    static final Pattern WORDS = Pattern.compile("(?i)(?<![a-z])(?:"
            + "accounts?|acc[o0]unt|acct|a/c|routing|rout1ng|aba|rtn|transit|checking|savings|bank(?:ing)?|"
            // the old short labels the rule readers know ("Bnk Rte", "R/T", "Chk", "Sav")
            + "bnk|rte|r/t|chk|sav|"
            + "credit\\s+union|deposit|direct\\s+debit|ach|iban|swift|cuenta|ruta|banco|"
            + "pay\\s+to\\s+the\\s+order|cheque|check\\s+(?:no|number|#)"
            + ")(?![a-z])|[\\u2446\\u2447\\u2448\\u2449]");

    private BankContext() {
    }

    /** Below this many letters and digits a page's text says too little to rule bank numbers out (a picture page). */
    static final int TOO_LITTLE_TEXT = 40;

    /**
     * Whether the page's text has bank context. No text known, or too little to judge (a picture page OCR read little
     * of, such as a photo of a check): true, so nothing is dropped (fail closed).
     */
    public static boolean present(String pageText) {
        if (pageText == null) return true;
        long readable = pageText.chars().filter(Character::isLetterOrDigit).count();
        return readable < TOO_LITTLE_TEXT || WORDS.matcher(pageText).find();
    }

    /** A phone's own shape ("(876) 555-0123", "876-555-0123", "555-0123"). */
    private static final Pattern PHONE_ANY = Pattern.compile("(?:1[ .-]?)?(?:\\(\\d{3}\\)\\s*|\\d{3}[ .-])?\\d{3}[ .-]\\d{4}");
    /** A phone label right before the value on its line, with filler only. */
    private static final Pattern PHONE_LABEL_BEFORE = Pattern.compile(
            "(?i)(?<![a-z])(?:phone|telephone|tel|fax|mobile|cell)\\.?\\s*(?:number|no\\.?|#)?[\\s:#.]*(?:\\(\\d{3}\\)\\s*)?$");
    /** A bracketed area code right before the value: "(876) 555-0123". */
    private static final Pattern AREA_CODE_BEFORE = Pattern.compile("\\(\\d{3}\\)\\s*$");

    /**
     * Task 0147 (owner, D18): the value at [start, end) of the page text is a phone number by its shape or its label, so
     * never a bank account or routing number (phones are not redacted in V1).
     */
    public static boolean phoneLike(String text, int start, int end) {
        if (text == null || start < 0 || end > text.length() || start >= end) return false;
        String value = text.substring(start, end);
        int lineStart = text.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
        String before = text.substring(lineStart, start);
        if (PHONE_LABEL_BEFORE.matcher(before).find() || AREA_CODE_BEFORE.matcher(before).find()) return true;
        return PHONE_ANY.matcher(value).matches() && !value.matches("\\d+");
    }

    /** The bank kinds the rule is about. */
    public static boolean bankKind(EntityType type) {
        return type == EntityType.BANK_ACCOUNT_NUMBER || type == EntityType.BANK_ROUTING_NUMBER;
    }
}
