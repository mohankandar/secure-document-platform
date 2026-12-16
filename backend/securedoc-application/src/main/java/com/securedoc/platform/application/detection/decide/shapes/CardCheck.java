package com.securedoc.platform.application.detection.decide.shapes;

/**
 * The card number's check digit (Luhn). The one copy every reader and safety net calls, so the card's own check can
 * never mean two things. Length and grouping are the caller's rule; this answers only whether the digits sum right.
 */
public final class CardCheck {

    private CardCheck() {
    }

    /** Whether the digits pass the card check. Anything but a digit fails, so a misread is never counted as a card. */
    public static boolean passes(CharSequence digits) {
        if (digits == null || digits.isEmpty()) return false;
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (d < 0 || d > 9) return false;
            if (twice) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }
}
