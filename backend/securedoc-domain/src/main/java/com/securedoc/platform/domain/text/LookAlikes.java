package com.securedoc.platform.domain.text;

import java.util.Locale;

/**
 * The letters a reader prints where a digit stands, one table per role, so that every place reading a value through
 * look-alikes reads it the same way. A character outside a table comes back unchanged.
 */
public final class LookAlikes {

    private LookAlikes() {
    }

    /** OCR in running text: O, o as 0; I, l, | as 1. The few confusions that are never a letter inside a number. */
    public static char narrow(char c) {
        return switch (c) {
            case 'O', 'o' -> '0';
            case 'I', 'l', '|' -> '1';
            default -> c;
        };
    }

    /** {@link #narrow(char)} for every character. */
    public static String narrow(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) out.append(narrow(c));
        return out.toString();
    }

    /**
     * A run already taken as a number (a card's or account's digits): {@link #narrow(char)} plus S as 5 and B as 8,
     * letters that only read as digits once the run is known to be one.
     */
    public static char wide(char c) {
        return switch (c) {
            case 'S' -> '5';
            case 'B' -> '8';
            default -> narrow(c);
        };
    }

    /**
     * A cheque's MICR line (E-13B): O, o as 0; I, l as 1; S as 5; b as 6; B as 8. Never "|", which is a transit or on-us
     * symbol's bar there, not a 1.
     */
    public static char micr(char c) {
        return switch (c) {
            case '|' -> c;
            case 'b' -> '6';
            default -> wide(c);
        };
    }

    /**
     * Two readings compared without case (the picture AI's text against the page's): upper-cased, then O as 0 and
     * I, L as 1, so a lower-case o or l reads as its digit too.
     */
    public static String upperCased(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toUpperCase(Locale.ROOT).toCharArray()) {
            out.append(switch (c) {
                case 'O' -> '0';
                case 'I', 'L' -> '1';
                default -> c;
            });
        }
        return out.toString();
    }

    /**
     * A value compared loosely with what a person typed (an upper-cased character): the machine-readable zone's
     * OCR-B confusions, O D Q as 0, I L | as 1, Z as 2, S as 5, G as 6, B as 8.
     */
    public static char loose(char c) {
        return switch (c) {
            case 'O', 'D', 'Q' -> '0';
            case 'I', 'L', '|' -> '1';
            case 'Z' -> '2';
            case 'S' -> '5';
            case 'G' -> '6';
            case 'B' -> '8';
            default -> c;
        };
    }
}
