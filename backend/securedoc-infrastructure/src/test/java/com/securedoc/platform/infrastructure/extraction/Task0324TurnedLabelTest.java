package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0324 (owner's test 9 Dec 2026, owner-2026-12-09/4, TS-611209): a typed state-disclosure page with a margin note
 * turned 90° at its left edge ("ID chk - SSN ... ok / KT"). The page's own text is sparse, so it is read by OCR (the
 * Python reading); docTR reads only stray letters where the note is printed, and the note's own text, read as a line by
 * 0300, is added after the OCR text ({@link HiddenNativeText#with}). Its SSN went to a person, STRONG_SHAPE_NO_LABEL,
 * though "SSN" stands right before it on its line. The page is the generator's (owner-2026-12-09 gen, {@code
 * turnedNote}, made-up values); the OCR words are docTR's own reading of that page at 300 dpi (9 Dec, reading service
 * contract 1, engine doctr), as text and boxes in pixels of a 2550 x 3301 image. Part 2 (design chat 9 Dec 22:06): the
 * same note at 180° and 270°, in both reading paths (OCR with the page's own lines, and the page's own text alone).
 */
class Task0324TurnedLabelTest {

    private static final int W = 2550;
    private static final int H = 3301;

    /** docTR's words for the note at 90°, 180° and 270°: text, line (block * 100 + line), left, top, width, height,
     * confidence (0-100). */
    private static final Object[][] DOCTR_90 = {
            {"State", 101, 372, 335, 152, 58, 100.0},
            {"Disclosure", 101, 534, 335, 303, 55, 100.0},
            {"Statement", 101, 849, 335, 287, 55, 100.0},
            {"Contract", 102, 372, 429, 184, 45, 100.0},
            {"number:", 102, 559, 429, 174, 45, 99.8},
            {"TS-611209", 102, 740, 429, 235, 45, 100.0},
            {"Purchaser:", 103, 376, 513, 225, 45, 100.0},
            {"Thaddeus", 103, 608, 513, 212, 45, 100.0},
            {"Wren-Ozawa", 103, 824, 513, 274, 45, 100.0},
            {"The", 104, 369, 593, 94, 52, 100.0},
            {"purchaser", 104, 466, 596, 213, 55, 100.0},
            {"acknowledges", 104, 682, 596, 296, 55, 100.0},
            {"receipt", 104, 988, 600, 142, 48, 100.0},
            {"of", 104, 1130, 590, 58, 55, 100.0},
            {"the", 104, 1182, 593, 77, 52, 100.0},
            {"public", 104, 1262, 593, 132, 58, 100.0},
            {"offering", 104, 1397, 600, 155, 48, 100.0},
            {"statement", 104, 1562, 596, 209, 46, 100.0},
            {"and", 105, 372, 677, 84, 48, 100.0},
            {"the", 105, 459, 677, 78, 48, 100.0},
            {"right", 105, 540, 680, 97, 52, 100.0},
            {"to", 105, 640, 680, 48, 45, 100.0},
            {"cancel", 105, 692, 677, 141, 48, 100.0},
            {"within", 105, 833, 677, 129, 48, 100.0},
            {"the", 105, 966, 677, 74, 48, 100.0},
            {"statutory", 105, 1043, 677, 184, 58, 100.0},
            {"rescission", 105, 1233, 680, 210, 45, 100.0},
            {"period.", 105, 1446, 677, 151, 58, 100.0},
            {"Purchaser", 106, 376, 761, 216, 45, 100.0},
            {"date", 106, 595, 761, 97, 48, 100.0},
            {"of", 106, 695, 761, 51, 45, 100.0},
            {"birth:", 106, 750, 761, 109, 48, 100.0},
            {"02/25/1979", 106, 862, 761, 239, 45, 100.0},
            {"Sales", 107, 372, 845, 126, 48, 100.0},
            {"office", 107, 498, 845, 119, 48, 100.0},
            {"reference:", 107, 624, 845, 213, 45, 100.0},
            {"SO-1182", 107, 843, 845, 190, 45, 99.4},
            {"(not", 107, 1036, 845, 91, 54, 100.0},
            {"sensitive)", 107, 1130, 848, 200, 48, 100.0},
            {"E", 201, 137, 1647, 36, 52, 98.0},
            {"/", 202, 134, 1692, 39, 36, 56.6},
            {"o", 203, 134, 1721, 39, 52, 85.2},
            {"I", 204, 134, 1773, 42, 222, 66.8},
            {"6", 205, 131, 1995, 45, 91, 57.5},
            {"?", 206, 134, 2108, 39, 65, 25.2},
            {"9", 207, 134, 2176, 42, 45, 99.3},
    };
    private static final Object[][] DOCTR_180 = {
            {"State", 101, 372, 335, 152, 58, 100.0},
            {"Disclosure", 101, 534, 335, 303, 55, 100.0},
            {"Statement", 101, 849, 335, 287, 55, 100.0},
            {"Contract", 102, 372, 429, 184, 45, 100.0},
            {"number:", 102, 559, 429, 174, 45, 99.8},
            {"TS-611209", 102, 740, 429, 235, 45, 100.0},
            {"Purchaser:", 103, 376, 513, 225, 45, 100.0},
            {"Thaddeus", 103, 608, 513, 212, 45, 100.0},
            {"Wren-Ozawa", 103, 824, 513, 274, 45, 100.0},
            {"The", 104, 369, 593, 94, 52, 100.0},
            {"purchaser", 104, 466, 596, 213, 55, 100.0},
            {"acknowledges", 104, 682, 596, 296, 55, 100.0},
            {"receipt", 104, 988, 600, 142, 48, 100.0},
            {"of", 104, 1130, 590, 58, 55, 100.0},
            {"the", 104, 1182, 593, 77, 52, 100.0},
            {"public", 104, 1262, 593, 132, 58, 100.0},
            {"offering", 104, 1397, 600, 155, 48, 100.0},
            {"statement", 104, 1562, 596, 209, 46, 100.0},
            {"and", 105, 372, 677, 84, 48, 100.0},
            {"the", 105, 459, 677, 78, 48, 100.0},
            {"right", 105, 540, 680, 97, 52, 100.0},
            {"to", 105, 640, 680, 48, 45, 100.0},
            {"cancel", 105, 692, 677, 141, 48, 100.0},
            {"within", 105, 833, 677, 129, 48, 100.0},
            {"the", 105, 966, 677, 74, 48, 100.0},
            {"statutory", 105, 1043, 677, 184, 58, 100.0},
            {"rescission", 105, 1233, 680, 210, 45, 100.0},
            {"period.", 105, 1446, 677, 151, 58, 100.0},
            {"Purchaser", 106, 376, 761, 216, 45, 100.0},
            {"date", 106, 595, 761, 97, 48, 100.0},
            {"of", 106, 695, 761, 51, 45, 100.0},
            {"birth:", 106, 750, 761, 109, 48, 100.0},
            {"02/25/1979", 106, 862, 761, 239, 45, 100.0},
            {"Sales", 107, 372, 845, 126, 48, 100.0},
            {"office", 107, 498, 845, 119, 48, 100.0},
            {"reference:", 107, 624, 845, 213, 45, 100.0},
            {"SO-1182", 107, 843, 845, 190, 45, 99.4},
            {"(not", 107, 1036, 845, 91, 54, 100.0},
            {"sensitive)", 107, 1130, 848, 200, 48, 100.0},
            {"Y", 201, 1178, 3046, 62, 39, 92.2},
            {"1/Y0", 201, 1223, 3040, 87, 51, 63.9},
            {"8161-22-989", 201, 1307, 3043, 223, 42, 40.5},
            {"NSS", 201, 1530, 3043, 90, 45, 100.0},
            {"-", 201, 1620, 3050, 22, 29, 100.0},
            {"yy0", 201, 1636, 3040, 77, 48, 38.9},
            {"II", 201, 1710, 3046, 45, 39, 93.9},
    };
    private static final Object[][] DOCTR_270 = {
            {"State", 101, 372, 335, 152, 58, 100.0},
            {"Disclosure", 101, 534, 335, 303, 55, 100.0},
            {"Statement", 101, 849, 335, 287, 55, 100.0},
            {"Contract", 102, 372, 429, 184, 45, 100.0},
            {"number:", 102, 559, 429, 174, 45, 99.8},
            {"TS-611209", 102, 740, 429, 235, 45, 100.0},
            {"Purchaser:", 103, 376, 513, 225, 45, 100.0},
            {"Thaddeus", 103, 608, 513, 212, 45, 100.0},
            {"Wren-Ozawa", 103, 824, 513, 274, 45, 100.0},
            {"The", 104, 369, 593, 94, 52, 100.0},
            {"purchaser", 104, 466, 596, 213, 55, 100.0},
            {"acknowledges", 104, 682, 596, 296, 55, 100.0},
            {"receipt", 104, 988, 600, 142, 48, 100.0},
            {"of", 104, 1130, 590, 58, 55, 100.0},
            {"the", 104, 1182, 593, 77, 52, 100.0},
            {"public", 104, 1262, 593, 132, 58, 100.0},
            {"offering", 104, 1397, 600, 155, 48, 100.0},
            {"statement", 104, 1562, 596, 209, 46, 100.0},
            {"and", 105, 372, 677, 84, 48, 100.0},
            {"the", 105, 459, 677, 78, 48, 100.0},
            {"right", 105, 540, 680, 97, 52, 100.0},
            {"to", 105, 640, 680, 48, 45, 100.0},
            {"cancel", 105, 692, 677, 141, 48, 100.0},
            {"within", 105, 833, 677, 129, 48, 100.0},
            {"the", 105, 966, 677, 74, 48, 100.0},
            {"statutory", 105, 1043, 677, 184, 58, 100.0},
            {"rescission", 105, 1233, 680, 210, 45, 100.0},
            {"period.", 105, 1446, 677, 151, 58, 100.0},
            {"Purchaser", 106, 376, 761, 216, 45, 100.0},
            {"date", 106, 595, 761, 97, 48, 100.0},
            {"of", 106, 695, 761, 51, 45, 100.0},
            {"birth:", 106, 750, 761, 109, 48, 100.0},
            {"02/25/1979", 106, 862, 761, 239, 45, 100.0},
            {"Sales", 107, 372, 845, 126, 48, 100.0},
            {"office", 107, 498, 845, 119, 48, 100.0},
            {"reference:", 107, 624, 845, 213, 45, 100.0},
            {"SO-1182", 107, 843, 845, 190, 45, 99.4},
            {"(not", 107, 1036, 845, 91, 54, 100.0},
            {"sensitive)", 107, 1130, 848, 200, 48, 100.0},
            {"o", 201, 2377, 1128, 42, 49, 37.4},
            {"2", 202, 2374, 1173, 49, 81, 98.6},
            {"I", 203, 2384, 1244, 29, 26, 65.1},
            {"8", 204, 2377, 1264, 46, 96, 46.2},
            {"I", 205, 2377, 1357, 46, 223, 83.9},
            {"&", 206, 2374, 1576, 49, 91, 44.0},
            {"A", 207, 2377, 1650, 42, 59, 95.6},
    };

    /** The generator's page ({@code Gen.turnedNote}): the note at 90° as there. */
    static byte[] page(String note) throws Exception {
        return page(note, 90);
    }

    /**
     * The generator's page with the note turned {@code angle}°: 90 (bottom to top at the left edge, as the generator),
     * 270 (top to bottom at the right edge) or 180 (upside down at the foot).
     */
    static byte[] page(String note, int angle) throws Exception {
        PDType1Font helv = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(bold, 14);
                cs.newLineAtOffset(90, 700);
                cs.showText("State Disclosure Statement");
                cs.setFont(helv, 11);
                for (String line : List.of("Contract number: TS-611209", "Purchaser: Thaddeus Wren-Ozawa",
                        "The purchaser acknowledges receipt of the public offering statement",
                        "and the right to cancel within the statutory rescission period.",
                        "Purchaser date of birth: 02/25/1979", "Sales office reference: SO-1182 (not sensitive)")) {
                    cs.newLineAtOffset(0, -20);
                    cs.showText(line);
                }
                cs.endText();
                cs.beginText();
                cs.setFont(helv, 9);
                float[] at = switch (angle) {
                    case 90 -> new float[]{40, 260};
                    case 270 -> new float[]{572, 520};
                    case 180 -> new float[]{420, 60};
                    default -> throw new IllegalArgumentException("angle");
                };
                cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(angle), at[0], at[1]));
                cs.showText(note);
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** docTR's reading as the OCR path makes it a page: one text line per docTR line, boxes as shares of the image. */
    static PageText docTr(int angle) {
        Object[][] words = switch (angle) {
            case 90 -> DOCTR_90;
            case 180 -> DOCTR_180;
            case 270 -> DOCTR_270;
            default -> throw new IllegalArgumentException("angle");
        };
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        int line = -1;
        for (Object[] w : words) {
            if ((int) w[1] != line) {
                if (line != -1) text.append('\n');
                line = (int) w[1];
            } else {
                text.append(' ');
            }
            int start = text.length();
            text.append((String) w[0]);
            spans.add(new TextSpan(start, text.length(), (int) w[2] / (double) W, (int) w[3] / (double) H,
                    (int) w[4] / (double) W, (int) w[5] / (double) H, (double) w[6] / 100.0));
        }
        return new PageText(1, 612, 792, text.toString(), spans, List.of(), ExtractionSource.OCR, 0.9);
    }

    /** The page Find reads: docTR's words, then the page's own lines OCR did not read (the turned note among them). */
    static PageText found(String note) throws Exception {
        return found(note, 90);
    }

    /** The page Find reads by OCR with the note at {@code angle}°. */
    static PageText found(String note, int angle) throws Exception {
        return HiddenNativeText.with(docTr(angle), own(note, angle));
    }

    /** The page's own text (the PDF's text and its turned lines), as Find reads a page that needs no OCR. */
    static PageText own(String note, int angle) throws Exception {
        return new PdfBoxTextExtractionAdapter().withTurnedText(true)
                .extract(new ByteArrayInputStream(page(note, angle)), "application/pdf").pages().get(0);
    }

    /** The SSN entities the rules find: {value, reason code (null: covered)}. */
    static List<String[]> ssns(PageText page) {
        return new LocalRuleBasedDetectionAdapter().detect(List.of(new SensitiveDataDetectionPort.PageInput(1,
                        page.text(), page.spans()))).entities().stream()
                .filter(e -> "SSN".equals(e.entityType()))
                .map(e -> new String[]{page.text().substring(e.startOffset(), e.endOffset()), e.reasonCode()})
                .toList();
    }

    @Test
    void ts611209TheTurnedNotesOwnLabelCoversItsSsn() throws Exception {
        PageText page = found("ID chk - SSN 536-72-1948 ok / KT");
        List<String[]> found = ssns(page);
        assertEquals(List.of("536-72-1948"), found.stream().map(f -> f[0]).distinct().toList(),
                page.text().replace('\n', '|'));
        for (String[] f : found) assertNull(f[1], "covered under its own label, no person: " + f[1]);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {90, 180, 270})
    void atEveryTurnInEveryReadingPathTheLabelOnItsLineCovers(int angle) throws Exception {
        // Red before part 2: at 270° the ordinary reading's pieces held a second, unlabelled copy (a person); at 180°
        // the line reads right to left and its label stood right of the value (a person).
        for (PageText page : List.of(found("ID chk - SSN 536-72-1948 ok / KT", angle),
                own("ID chk - SSN 536-72-1948 ok / KT", angle))) {
            List<String[]> found = ssns(page);
            assertEquals(1, found.size(), angle + "°: one SSN, read once: " + page.text().replace('\n', '|'));
            assertEquals("536-72-1948", found.get(0)[0]);
            assertNull(found.get(0)[1], angle + "°: covered under its own label: " + found.get(0)[1]);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {180, 270})
    void atEveryTurnAnUnlabelledSsnStillGoesToAPerson(int angle) throws Exception {
        for (PageText page : List.of(found("ID chk - 536-72-1948 ok / KT", angle), own("ID chk - 536-72-1948 ok / KT",
                angle))) {
            List<String[]> found = ssns(page);
            assertEquals(1, found.size(), angle + "°");
            assertEquals("STRONG_SHAPE_NO_LABEL", found.get(0)[1], angle + "°: no label on its line: a person");
        }
    }

    @Test
    void theLabelAfterTheValueOnTheTurnedLineCountsToo() throws Exception {
        List<String[]> found = ssns(found("chk 536-72-1948 (SSN) ok / KT"));
        assertEquals(1, found.size());
        assertNull(found.get(0)[1], "its label in brackets after it: covered");
    }

    @Test
    void aTurnedSsnWithoutALabelStillGoesToAPerson() throws Exception {
        List<String[]> found = ssns(found("ID chk - 536-72-1948 ok / KT"));
        assertEquals(1, found.size());
        assertEquals("STRONG_SHAPE_NO_LABEL", found.get(0)[1], "no label on its line: a person, as before");
    }

    @Test
    void aRuleOutLabelOnTheTurnedLineClaimsIt() throws Exception {
        List<String[]> found = ssns(found("Ref 536-72-1948 ok / KT"));
        assertEquals(1, found.size());
        assertEquals("OTHER_LABEL_CLAIMS", found.get(0)[1], "a reference number's label: a person (an SSN keeps one)");
    }

    @Test
    void theBodysWordsNeverLabelTheTurnedValue() throws Exception {
        // The body's "number:" and "birth:" lines stand to the right of the note on the page; on the turned line set
        // upright they are not there, so they claim nothing and label nothing.
        List<String[]> found = ssns(found("chk 536-72-1948 ok"));
        assertEquals(1, found.size());
        assertEquals("STRONG_SHAPE_NO_LABEL", found.get(0)[1]);
    }
}
