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

    /**
     * C's look 15:05 (leak direction): the quote must stand at this value's own place. It is found in the page with any
     * run of spaces matching any other, case ignored, and one place of it must hold the value's span {@code [start, end)}
     * (a quote about another copy of the same digits releases nothing here).
     */
    static boolean releases(String what, String quote, String pageText, int start, int end) {
        if (!OTHER.equals(what) || quote == null || quote.isBlank() || pageText == null) return false;
        if (start < 0 || end > pageText.length() || end <= start) return false;
        String value = pageText.substring(start, end);
        String digits = value.replaceAll("\\D", "");
        if (digits.length() != 9 || !quote.replaceAll("\\D", "").contains(digits)) return false;
        if (!atThePlace(quote, pageText, start, end)) return false;
        return LanguagePack.containsBusinessIdentifier(quote) && !LanguagePack.namesSsnOrTaxId(quote);
    }

    private static boolean atThePlace(String quote, String pageText, int start, int end) {
        String[] words = quote.strip().split("\\s+");
        StringBuilder regex = new StringBuilder();
        for (String w : words) {
            if (!regex.isEmpty()) regex.append("\\s+");
            regex.append(java.util.regex.Pattern.quote(w));
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex.toString(),
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE).matcher(pageText);
        int from = 0;
        while (from <= pageText.length() && m.find(from)) {
            if (m.start() <= start && m.end() >= end) return true;
            from = m.start() + 1;
        }
        return false;
    }

    /** Design chat 15:23: the business identifier the quote names, for the product log (never the quote's words). */
    static String phrase(String quote) {
        return LanguagePack.businessIdentifierIn(quote).orElse("");
    }

    /** The quote for the test trace only (test builds): every digit masked, so no value is written. */
    static String masked(String quote) {
        return quote == null ? "" : quote.replaceAll("\\d", "#").replaceAll("\\s+", " ").strip();
    }
}
