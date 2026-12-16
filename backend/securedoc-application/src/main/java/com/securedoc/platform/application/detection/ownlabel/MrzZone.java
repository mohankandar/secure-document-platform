package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;

import java.util.ArrayList;
import java.util.List;

/**
 * Task 0291 (R1/R3; design chat 8 Dec 20:40, owner 21:03): a travel document's machine-readable zone (ICAO 9303) whose
 * check digits all pass. Three formats: TD3 (passport, 2 lines of 44 characters), TD2 (2 of 36) and TD1 (ID card, 3 of
 * 30). A line is a page text line with its spaces taken out ("«" read as "&lt;"); it must hold exactly the format's
 * characters, all of them letters, digits or "&lt;". The zone is <b>confirmed</b> only when the document number's, the
 * date of birth's, the expiry's and the composite check digit all pass (and, in TD3, the personal number's): that proves
 * every character of those fields was read as printed, so the values are of their kind and at their place.
 *
 * <p>Kind by the document code's first letter: P (passport) gives {@link EntityType#PASSPORT_NUMBER}; I, A or C (an ID
 * card) gives {@link EntityType#NATIONAL_ID_NUMBER}. Any other code (a visa, V) is no zone here (today's reading).
 * Optional data holding a digit (TD3's personal number, TD2's and TD1's optional fields, where many countries print the
 * holder's national number) is a {@link EntityType#NATIONAL_ID_NUMBER} too.
 *
 * <p>No I/O. One setting: {@link #repair(boolean)} (task 0398), held here so that detection, the final check and the
 * check of the redacted copy read a zone alike. Places are offsets in the page text, [start, end), spaces inside a value
 * included.
 */
public final class MrzZone {

    public enum Format {
        TD1(3, 30), TD2(2, 36), TD3(2, 44);

        private final int lines;
        private final int characters;

        Format(int lines, int characters) {
            this.lines = lines;
            this.characters = characters;
        }

        public int lines() {
            return lines;
        }

        public int characters() {
            return characters;
        }
    }

    /** A value of the zone: its kind, its characters (fillers taken out) and its place in the page text. */
    public record Field(EntityType kind, String value, int start, int end) {
    }

    /**
     * A confirmed zone.
     *
     * @param lineStarts the page-text offset of each of its lines' first character
     * @param lineEnds   the page-text offset after each of its lines' last character
     * @param number     the document number
     * @param birth      the date of birth (YYMMDD, as printed)
     * @param personal   optional data holding a digit (each a national ID number); may be empty
     */
    public record Zone(Format format, String documentCode, int[] lineStarts, int[] lineEnds, Field number, Field birth,
                       List<Field> personal) {
        public Zone {
            personal = List.copyOf(personal);
        }
    }

    private MrzZone() {
    }

    /**
     * Task 0398 (design chat 14 Dec 02:00; ts1w-08/21/36/46, fs1w-10): three more of OCR's misreadings repaired in the
     * OCR-tolerant reading ({@code securedoc.detection.mrz-zone-repair.enabled}, default off). Every check digit must
     * still pass, so a repair never makes a zone of what is not one:
     * <ul>
     *   <li>a letter where a check digit stands read as the digit it looks like (O, Q, D as 0; I, L as 1; Z as 2;
     *   S as 5; G as 6; B as 8): a check digit is never a letter;</li>
     *   <li>a line one or two characters short that ends in a digit after a filler gets its fillers back before that
     *   digit (OCR drops one from the run before the last check digit);</li>
     *   <li>a TD2 or TD3 first line (code, issuer, names: no check digit) that ends in a filler gets fillers at its end,
     *   however many OCR dropped, when it holds at least {@value #SHORT_FIRST_LINE} characters.</li>
     * </ul>
     */
    private static volatile boolean repair;

    /** Task 0398: the shortest TD2 or TD3 first line the repair pads with fillers. */
    static final int SHORT_FIRST_LINE = 10;

    /** Task 0398: sets the repair (startup, from its setting; tests). */
    public static void repair(boolean on) {
        repair = on;
    }

    /** Task 0398: whether the repair is on. */
    public static boolean repair() {
        return repair;
    }

    /**
     * {@code securedoc.detection.mrz-number-check.enabled} (default off): in the OCR-tolerant reading, a passport's two
     * 44-character lines whose number keeps its check digit are a zone even when another check digit fails. Stripes or
     * specks cost a digit of the birth date or the expiry (fs1w-02's striped passport), and the zone line was left
     * readable. Measure (queue/docs/check1-map/zone_partial_check_measure.py, every recorded reading): all 24 such lines
     * are passports' zones.
     */
    private static volatile boolean numberCheck;

    /** Sets it (startup, from its setting; tests). */
    public static void numberCheck(boolean on) {
        numberCheck = on;
    }

    /** Task 0398: the check-digit positions of each line of each format. */
    private static int[][] checkPositions(Format format) {
        return switch (format) {
            case TD1 -> new int[][]{{14}, {6, 14, 29}, {}};
            case TD2 -> new int[][]{{}, {9, 19, 27, 35}};
            case TD3 -> new int[][]{{}, {9, 19, 27, 42, 43}};
        };
    }

    /** Task 0398: the digit a letter at a check digit's place is read as; the character itself when none. */
    private static char lookAlikeDigit(char c) {
        return switch (c) {
            case 'O', 'Q', 'D' -> '0';
            case 'I', 'L' -> '1';
            case 'Z' -> '2';
            case 'S' -> '5';
            case 'G' -> '6';
            case 'B' -> '8';
            default -> c;
        };
    }

    /** Every confirmed zone on the page, top to bottom; a line is in one zone at most. Read as printed (0291). */
    public static List<Zone> find(String text) {
        return find(text, false);
    }

    /**
     * Every confirmed zone on the page. {@code ocrTolerant} (task 0302): OCR's usual misreadings of a zone's fillers are
     * read back as fillers before the check digits are asked, which must all still pass as in {@link #find(String)}:
     * <ul>
     *   <li>a character no zone holds (a lower-case letter, a mark) is a filler: OCR reads "&lt;" as "c", "e", "k" or
     *   "#"; at most half a line's characters are read so;</li>
     *   <li>a line one or two characters short that ends in a filler gets fillers at its end (OCR drops one from a long
     *   run); a line one or two characters long whose extra end is fillers loses them;</li>
     *   <li>when the composite check fails, one letter standing alone in an optional-data field (fillers or the
     *   field's edge on both sides) is tried as a filler, one at a time: OCR reads a filler beside a letter as a
     *   letter. The composite then passing confirms the zone; the number's, the birth date's and the expiry's own
     *   check digits never see that letter.</li>
     * </ul>
     */
    public static List<Zone> find(String text, boolean ocrTolerant) {
        List<Line> lines = lines(text);
        List<Zone> zones = new ArrayList<>();
        int i = 0;
        while (i < lines.size()) {
            Zone zone = null;
            for (Format format : Format.values()) {
                if (i + format.lines() > lines.size()) continue;
                List<Line> candidate = lines.subList(i, i + format.lines());
                zone = ocrTolerant ? tolerant(format, candidate) : zone(format, candidate);
                if (zone != null) break;
            }
            if (zone != null) {
                zones.add(zone);
                i += zone.format().lines();
            } else {
                i++;
            }
        }
        return zones;
    }

    /** Task 0323: the stand-in for a character of a value the zone covers, in {@link #knownLines}. */
    public static final char COVERED = '\u0000';

    /**
     * Task 0323 (owner's test 9 Dec, TS-530781): a confirmed zone's lines as the page text holds them, every character
     * known: spaces taken out, "«" as "&lt;", a character no zone holds as "&lt;" (OCR's filler misreadings, as 0302 reads
     * them), and each character of a value the zone covers (number, date of birth, optional data holding a digit) as
     * {@link #COVERED}. What is left is the zone's other positions (code, issuer, check digits, sex, expiry, nationality,
     * names, fillers): no value of the catalog. In memory only; never saved or logged.
     */
    public static List<String> knownLines(String text, Zone zone) {
        return knownLines(text, zone, true);
    }

    /**
     * Task 0390 (design chat 13 Dec 22:37; v6e-06 on Lambda): as {@link #knownLines(String, Zone)}, with the document
     * number's characters marked {@link #COVERED} only when {@code numberCovered} (a cover holds them). With the number's
     * kind off nothing covers it: it is then one of the zone's own positions, so a final-check item that reads it (the
     * number, its check digit, the country) is explained by the zone, whatever its box reaches. The date of birth and
     * optional data holding a digit stay {@link #COVERED} either way.
     */
    public static List<String> knownLines(String text, Zone zone, boolean numberCovered) {
        List<Field> covered = new ArrayList<>(zone.personal());
        if (numberCovered) covered.add(zone.number());
        covered.add(zone.birth());
        List<String> lines = new ArrayList<>(zone.lineStarts().length);
        for (int n = 0; n < zone.lineStarts().length; n++) {
            StringBuilder line = new StringBuilder();
            for (int i = zone.lineStarts()[n]; i < zone.lineEnds()[n]; i++) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) continue;
                boolean ofAValue = false;
                for (Field field : covered) {
                    if (i >= field.start() && i < field.end()) {
                        ofAValue = true;
                        break;
                    }
                }
                boolean zoneCharacter = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '<';
                line.append(ofAValue ? COVERED : zoneCharacter ? c : '<');
            }
            lines.add(line.toString());
        }
        return List.copyOf(lines);
    }

    /** ICAO 9303 part 3, 4.9: weights 7, 3, 1; digits as themselves, A-Z as 10-35, "&lt;" as 0. -1: a character outside. */
    public static int checkDigit(CharSequence characters) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < characters.length(); i++) {
            int value = value(characters.charAt(i));
            if (value < 0) return -1;
            sum += value * weights[i % 3];
        }
        return sum % 10;
    }

    // ------------------------------------------------------------------------------------------------------- inside

    /** A page text line: its characters without spaces, and each one's offset in the page text. */
    private record Line(String joined, int[] at, int start, int end) {
    }

    private static List<Line> lines(String text) {
        List<Line> lines = new ArrayList<>();
        int from = 0;
        while (from <= text.length()) {
            int newline = text.indexOf('\n', from);
            int to = newline < 0 ? text.length() : newline;
            StringBuilder joined = new StringBuilder();
            int[] at = new int[to - from];
            for (int i = from; i < to; i++) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) continue;
                at[joined.length()] = i;
                joined.append(c == '«' ? '<' : c);
            }
            if (!joined.isEmpty()) {
                lines.add(new Line(joined.toString(), java.util.Arrays.copyOf(at, joined.length()),
                        at[0], at[joined.length() - 1] + 1));
            }
            if (newline < 0) break;
            from = newline + 1;
        }
        return lines;
    }

    /** Task 0302: the zone read with OCR's filler misreadings read back ({@link #find(String, boolean)}). */
    private static Zone tolerant(Format format, List<Line> lines) {
        boolean repairing = repair;
        int[][] checks = checkPositions(format);
        List<Line> read = new ArrayList<>(lines.size());
        for (int n = 0; n < lines.size(); n++) {
            Line fillers = fillers(lines.get(n), format.characters(),
                    repairing, repairing && format != Format.TD1 && n == 0);
            if (fillers == null) return null;
            if (repairing) fillers = checkDigitsRead(fillers, checks[n]);
            read.add(fillers);
        }
        Zone zone = zone(format, read);
        if (zone != null) return zone;
        // One lone letter in an optional-data field read as a filler, one at a time.
        int[][] optional = switch (format) {
            case TD1 -> new int[][]{{0, 15, 30}, {1, 18, 29}};
            case TD2 -> new int[][]{{1, 28, 35}};
            case TD3 -> new int[][]{{1, 28, 42}};
        };
        for (int[] field : optional) {
            String l = read.get(field[0]).joined();
            for (int k = field[1]; k < field[2]; k++) {
                char c = l.charAt(k);
                boolean alone = (k == field[1] || l.charAt(k - 1) == '<') && (k + 1 == field[2] || l.charAt(k + 1) == '<');
                if (c < 'A' || c > 'Z' || !alone) continue;
                List<Line> tried = new ArrayList<>(read);
                Line line = read.get(field[0]);
                tried.set(field[0], new Line(l.substring(0, k) + '<' + l.substring(k + 1), line.at(), line.start(), line.end()));
                zone = zone(format, tried);
                if (zone != null) return zone;
            }
        }
        return numberCheck && format == Format.TD3 ? passportByNumber(read) : null;
    }

    /** A passport's zone known by its number's check digit alone ({@link #numberCheck}). */
    private static Zone passportByNumber(List<Line> lines) {
        Line first = lines.get(0);
        Line second = lines.get(1);
        String l = second.joined();
        if (!first.joined().matches("P[A-Z<]{43}") || !l.matches("[A-Z0-9<]{44}") || !passes(l, 0, 9, 9)) return null;
        Field number = field(EntityType.PASSPORT_NUMBER, second, 0, 9);
        if (number == null) return null;
        // The birth date's own check failed, so a letter there is read as the digit it looks like; never a non-digit.
        StringBuilder born = new StringBuilder(6);
        for (char c : l.substring(13, 19).toCharArray()) born.append(lookAlikeDigit(c));
        if (!born.toString().matches("[0-9]{6}")) return null;
        Field birth = new Field(EntityType.DATE_OF_BIRTH, born.toString(), second.at()[13], second.at()[18] + 1);
        return new Zone(Format.TD3, first.joined().substring(0, 2), starts(lines), ends(lines), number, birth, List.of());
    }

    /**
     * Task 0302: the line with characters no zone holds read as fillers and its length made {@code characters} by
     * fillers at its end; null when more than half its characters are read so, or its length cannot be made so.
     */
    private static Line fillers(Line line, int characters) {
        return fillers(line, characters, false, false);
    }

    /**
     * As {@link #fillers(Line, int)}; with {@code repairing} (task 0398) a line one or two short ending in a filler and
     * a digit gets its fillers before that digit, and with {@code padFirstLine} a line ending in a filler, at least
     * {@link #SHORT_FIRST_LINE} long, gets fillers at its end however short it is.
     */
    private static Line fillers(Line line, int characters, boolean repairing, boolean padFirstLine) {
        String joined = line.joined();
        StringBuilder read = new StringBuilder(characters + 2);
        int odd = 0;
        for (int i = 0; i < joined.length(); i++) {
            char c = joined.charAt(i);
            boolean zoneCharacter = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '<';
            if (!zoneCharacter) odd++;
            read.append(zoneCharacter ? c : '<');
        }
        if (odd * 2 > joined.length()) return null;
        int difference = read.length() - characters;
        int[] at = line.at();
        if (padFirstLine && difference < -2 && read.length() >= SHORT_FIRST_LINE && read.charAt(read.length() - 1) == '<') {
            int last = at[at.length - 1];
            at = java.util.Arrays.copyOf(at, characters);
            for (int i = read.length(); i < characters; i++) at[i] = last;
            while (read.length() < characters) read.append('<');
            return new Line(read.toString(), at, line.start(), line.end());
        }
        if (difference < -2 || difference > 2) return null;
        int length = read.length();
        if (repairing && difference < 0 && length >= 2 && Character.isDigit(read.charAt(length - 1))
                && read.charAt(length - 2) == '<') {
            // Task 0398: the fillers OCR dropped from the run before the last check digit, put back before it.
            char lastDigit = read.charAt(length - 1);
            int lastAt = at[at.length - 1];
            int fillerAt = at[at.length - 2];
            read.setLength(length - 1);
            int[] grown = java.util.Arrays.copyOf(at, characters);
            for (int i = length - 1; i < characters - 1; i++) {
                read.append('<');
                grown[i] = fillerAt;
            }
            read.append(lastDigit);
            grown[characters - 1] = lastAt;
            return new Line(read.toString(), grown, line.start(), line.end());
        }
        if (difference < 0) {
            if (read.charAt(read.length() - 1) != '<') return null;
            int last = at[at.length - 1];
            at = java.util.Arrays.copyOf(at, characters);
            for (int i = read.length(); i < characters; i++) at[i] = last;
            while (read.length() < characters) read.append('<');
        } else if (difference > 0) {
            for (int i = characters; i < read.length(); i++) if (read.charAt(i) != '<') return null;
            read.setLength(characters);
            at = java.util.Arrays.copyOf(at, characters);
        }
        return new Line(read.toString(), at, line.start(), line.end());
    }

    /** Task 0398: the line with a letter at each check digit's place read as the digit it looks like. */
    private static Line checkDigitsRead(Line line, int[] positions) {
        char[] chars = line.joined().toCharArray();
        boolean changed = false;
        for (int at : positions) {
            if (at >= chars.length) continue;
            char digit = lookAlikeDigit(chars[at]);
            if (digit != chars[at]) {
                chars[at] = digit;
                changed = true;
            }
        }
        return changed ? new Line(new String(chars), line.at(), line.start(), line.end()) : line;
    }

    private static Zone zone(Format format, List<Line> lines) {
        for (Line line : lines) {
            if (line.joined().length() != format.characters() || !line.joined().matches("[A-Z0-9<]+")) return null;
        }
        Line first = lines.get(0);
        String code = first.joined().substring(0, 2);
        EntityType kind = switch (code.charAt(0)) {
            case 'P' -> EntityType.PASSPORT_NUMBER;
            case 'I', 'A', 'C' -> EntityType.NATIONAL_ID_NUMBER;
            default -> null;
        };
        if (kind == null) return null;
        return format == Format.TD1 ? td1(lines, code, kind) : td2or3(format, lines, code, kind);
    }

    /** TD2 and TD3: line 2 holds number, nationality, birth, sex, expiry, optional data, composite. */
    private static Zone td2or3(Format format, List<Line> lines, String code, EntityType kind) {
        Line second = lines.get(1);
        String l = second.joined();
        int last = format.characters() - 1;
        if (!passes(l, 0, 9, 9) || !passes(l, 13, 19, 19) || !passes(l, 21, 27, 27)) return null;
        // TD3: the personal number (29-42) has its own check digit (position 43), "<" when the field is all fillers.
        int optionalEnd = format == Format.TD3 ? 42 : last;
        if (format == Format.TD3) {
            String personal = l.substring(28, 42);
            boolean empty = personal.chars().allMatch(c -> c == '<');
            if (!(empty && (l.charAt(42) == '<' || l.charAt(42) == '0')) && !passes(l, 28, 42, 42)) return null;
        }
        String composite = l.substring(0, 10) + l.substring(13, 20) + l.substring(21, last);
        if (checkDigit(composite) != digit(l.charAt(last))) return null;
        Field number = field(kind, second, 0, 9);
        if (number == null) return null;
        Field birth = new Field(EntityType.DATE_OF_BIRTH, l.substring(13, 19), second.at()[13], second.at()[18] + 1);
        List<Field> personal = new ArrayList<>();
        Field optional = personal(second, 28, optionalEnd);
        if (optional != null) personal.add(optional);
        return new Zone(format, code, starts(lines), ends(lines), number, birth, personal);
    }

    /**
     * TD1: line 1 holds code, issuer, number (6-14), its check digit (15) and optional data (16-30); line 2 birth,
     * sex, expiry, nationality, optional data (19-29) and the composite (30). A number longer than 9 characters goes on
     * into line 1's optional data: position 15 is then "&lt;", and the number's last characters and its check digit
     * (the last character before the first filler) follow there.
     */
    private static Zone td1(List<Line> lines, String code, EntityType kind) {
        Line first = lines.get(0);
        Line second = lines.get(1);
        String l1 = first.joined();
        String l2 = second.joined();
        if (!passes(l2, 0, 6, 6) || !passes(l2, 8, 14, 14)) return null;
        String composite = l1.substring(5, 30) + l2.substring(0, 7) + l2.substring(8, 15) + l2.substring(18, 29);
        if (checkDigit(composite) != digit(l2.charAt(29))) return null;
        Field number;
        int optionalFrom;
        if (l1.charAt(14) == '<') {
            int filler = l1.indexOf('<', 15);
            if (filler < 0) filler = 30;
            if (filler - 15 < 2) return null; // at least one more character and the check digit
            String whole = l1.substring(5, 14) + l1.substring(15, filler - 1);
            if (checkDigit(whole) != digit(l1.charAt(filler - 1))) return null;
            Field head = field(kind, first, 5, 14);
            if (head == null) return null;
            number = new Field(kind, whole.replace("<", ""), head.start(), first.at()[filler - 2] + 1);
            optionalFrom = filler;
        } else {
            if (!passes(l1, 5, 14, 14)) return null;
            number = field(kind, first, 5, 14);
            if (number == null) return null;
            optionalFrom = 15;
        }
        Field birth = new Field(EntityType.DATE_OF_BIRTH, l2.substring(0, 6), second.at()[0], second.at()[5] + 1);
        List<Field> personal = new ArrayList<>();
        if (optionalFrom < 30) {
            Field optional = personal(first, optionalFrom, 30);
            if (optional != null) personal.add(optional);
        }
        Field optional2 = personal(second, 18, 29);
        if (optional2 != null) personal.add(optional2);
        return new Zone(Format.TD1, code, starts(lines), ends(lines), number, birth, personal);
    }

    /** The check digit at {@code check} passes for the characters [from, to). */
    private static boolean passes(String line, int from, int to, int check) {
        int digit = digit(line.charAt(check));
        return digit >= 0 && checkDigit(line.substring(from, to)) == digit;
    }

    /** The characters [from, to) of the line with trailing fillers taken off; null when nothing is left. */
    private static Field field(EntityType kind, Line line, int from, int to) {
        String raw = line.joined().substring(from, to);
        int length = raw.length();
        while (length > 0 && raw.charAt(length - 1) == '<') length--;
        if (length == 0) return null;
        String value = raw.substring(0, length);
        if (value.indexOf('<') >= 0) return null; // a filler inside the number: not a number we can place
        return new Field(kind, value, line.at()[from], line.at()[from + length - 1] + 1);
    }

    /** Optional data [from, to): its characters between fillers, when they hold a digit; else null. */
    private static Field personal(Line line, int from, int to) {
        String raw = line.joined().substring(from, to);
        int a = 0;
        while (a < raw.length() && raw.charAt(a) == '<') a++;
        int b = raw.length();
        while (b > a && raw.charAt(b - 1) == '<') b--;
        if (b <= a) return null;
        String value = raw.substring(a, b);
        if (value.chars().noneMatch(Character::isDigit)) return null;
        return new Field(EntityType.NATIONAL_ID_NUMBER, value.replace("<", ""), line.at()[from + a],
                line.at()[from + b - 1] + 1);
    }

    private static int[] starts(List<Line> lines) {
        return lines.stream().mapToInt(Line::start).toArray();
    }

    private static int[] ends(List<Line> lines) {
        return lines.stream().mapToInt(Line::end).toArray();
    }

    private static int value(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'A' && c <= 'Z') return c - 'A' + 10;
        if (c == '<') return 0;
        return -1;
    }

    /** A check digit's value: a digit, or "&lt;" (0). -1 for anything else. */
    private static int digit(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c == '<') return 0;
        return -1;
    }
}
