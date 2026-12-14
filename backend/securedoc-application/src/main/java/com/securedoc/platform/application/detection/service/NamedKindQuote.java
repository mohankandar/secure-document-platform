package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.LanguagePack;

/**
 * W10 (owner 14 Dec 14:30, PoC passed 14:55: 0 of 175 true SSNs released): an SSN-shaped value held for a person is left
 * visible only when the text AI says it is something else and its quote proves it: the quote is on the page word for word
 * and holds the value, names a business identifier of the language pack ({@code business-identifier}), and holds no SSN
 * or tax-ID word. Anything else keeps the hold. Behind {@code securedoc.detection.ssn-named-kind-quote.enabled}.
 */
final class NamedKindQuote {

    private NamedKindQuote() {
    }

    /** The model's answer that the value is something else. */
    static final String OTHER = "OTHER";

    static boolean releases(String what, String quote, String value, String pageText) {
        if (!OTHER.equals(what) || quote == null || quote.isBlank() || value == null || pageText == null) return false;
        if (!fold(pageText).contains(fold(quote))) return false;
        String digits = value.replaceAll("\\D", "");
        if (digits.length() != 9 || !quote.replaceAll("\\D", "").contains(digits)) return false;
        return LanguagePack.containsBusinessIdentifier(quote) && !LanguagePack.namesSsnOrTaxId(quote);
    }

    /** The quote as logged: every digit masked, so no value is written. */
    static String masked(String quote) {
        return quote == null ? "" : quote.replaceAll("\\d", "#").replaceAll("\\s+", " ").strip();
    }

    private static String fold(String text) {
        return text.replaceAll("\\s+", " ").strip().toLowerCase(java.util.Locale.ROOT);
    }
}
