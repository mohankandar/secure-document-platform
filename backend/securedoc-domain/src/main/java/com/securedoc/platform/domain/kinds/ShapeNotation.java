package com.securedoc.platform.domain.kinds;

import java.util.regex.Pattern;

/**
 * Task 0317: the small, closed notation the kinds list writes a kind's shapes in, so that a patch to the list can never
 * add a slow or broken regular expression. {@code N} is a digit, {@code A} a letter, {@code X} a letter or a digit;
 * {@code {a}} or {@code {a,b}} after one of them is a count (1 to 40); a space, {@code -}, {@code /} and {@code .} are
 * themselves. Anything else is refused.
 */
public final class ShapeNotation {

    private static final int MOST = 40;

    private ShapeNotation() {
    }

    /**
     * The shape as a pattern that matches the whole of a value (never a part of a longer run of letters or digits).
     *
     * @throws IllegalArgumentException for a shape outside the notation
     */
    public static Pattern compile(String shape) {
        if (shape == null || shape.isBlank()) throw new IllegalArgumentException("A shape is empty");
        StringBuilder regex = new StringBuilder("(?<![A-Za-z0-9])");
        int i = 0;
        int classes = 0;
        while (i < shape.length()) {
            char c = shape.charAt(i);
            String cls = switch (c) {
                case 'N' -> "[0-9]";
                case 'A' -> "[A-Za-z]";
                case 'X' -> "[A-Za-z0-9]";
                default -> null;
            };
            if (cls != null) {
                classes++;
                regex.append(cls);
                i++;
                if (i < shape.length() && shape.charAt(i) == '{') {
                    int close = shape.indexOf('}', i);
                    if (close < 0) throw new IllegalArgumentException("A count is not closed in shape " + shape);
                    regex.append(count(shape, shape.substring(i + 1, close)));
                    i = close + 1;
                }
                continue;
            }
            if (c == ' ' || c == '-' || c == '/' || c == '.') {
                regex.append(c == ' ' ? " " : "\\" + c);
                i++;
                continue;
            }
            throw new IllegalArgumentException("Character '" + c + "' is outside the shape notation in " + shape);
        }
        if (classes == 0) throw new IllegalArgumentException("A shape has no letter or digit: " + shape);
        return Pattern.compile(regex.append("(?![A-Za-z0-9])").toString());
    }

    private static String count(String shape, String inside) {
        String[] parts = inside.split(",", -1);
        if (parts.length > 2) throw new IllegalArgumentException("A count has more than two numbers in " + shape);
        int from = number(shape, parts[0]);
        int to = parts.length == 2 ? number(shape, parts[1]) : from;
        if (from < 1 || to < from || to > MOST) {
            throw new IllegalArgumentException("A count must be 1 to " + MOST + ", the first not above the second, in "
                    + shape);
        }
        return from == to ? "{" + from + "}" : "{" + from + "," + to + "}";
    }

    private static int number(String shape, String text) {
        if (!text.matches("[0-9]{1,2}")) throw new IllegalArgumentException("A count is not a number in " + shape);
        return Integer.parseInt(text);
    }
}
