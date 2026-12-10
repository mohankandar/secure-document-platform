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
 * contract 1, engine doctr), as text and boxes in pixels of a 2550 x 3301 image.
 */
class Task0324TurnedLabelTest {

    private static final int W = 2550;
    private static final int H = 3301;

    /** docTR's words: text, line (block * 100 + line), left, top, width, height, confidence (0-100). */
    private static final Object[][] DOCTR = {
            {"State", 101, 376, 332, 167, 58, 100.0},
            {"Disclosure", 101, 559, 332, 342, 55, 100.0},
            {"Statement", 101, 917, 332, 326, 55, 100.0},
            {"Contract", 201, 372, 513, 184, 45, 100.0},
            {"number:", 201, 559, 513, 174, 45, 99.9},
            {"TS-611209", 201, 740, 513, 235, 45, 100.0},
            {"Purchaser:", 202, 376, 596, 225, 46, 100.0},
            {"Thaddeus", 202, 608, 596, 212, 46, 100.0},
            {"Wren-Ozawa", 202, 824, 596, 274, 46, 100.0},
            {"The", 203, 372, 677, 91, 48, 100.0},
            {"purchaser", 203, 466, 683, 209, 46, 100.0},
            {"acknowledges", 203, 682, 683, 293, 46, 100.0},
            {"receipt", 203, 982, 677, 151, 58, 100.0},
            {"of", 203, 1130, 674, 58, 55, 100.0},
            {"the", 203, 1182, 677, 77, 48, 100.0},
            {"public", 203, 1262, 677, 132, 58, 100.0},
            {"offering", 203, 1394, 677, 161, 58, 100.0},
            {"statement", 203, 1562, 680, 209, 45, 100.0},
            {"and", 204, 372, 761, 84, 48, 100.0},
            {"the", 204, 459, 761, 75, 48, 100.0},
            {"right", 204, 540, 761, 97, 55, 100.0},
            {"to", 204, 640, 764, 48, 42, 100.0},
            {"cancel", 204, 692, 761, 141, 48, 100.0},
            {"within", 204, 837, 761, 125, 48, 100.0},
            {"the", 204, 966, 761, 74, 48, 100.0},
            {"statutory", 204, 1046, 764, 177, 48, 100.0},
            {"rescission", 204, 1227, 758, 219, 54, 100.0},
            {"period.", 204, 1449, 764, 145, 48, 100.0},
            {"Purchaser", 205, 376, 845, 216, 45, 100.0},
            {"date", 205, 595, 845, 97, 48, 100.0},
            {"of", 205, 695, 845, 51, 45, 100.0},
            {"birth:", 205, 750, 845, 109, 48, 100.0},
            {"02/25/1979", 205, 862, 845, 239, 45, 100.0},
            {"Sales", 206, 372, 928, 126, 46, 100.0},
            {"office", 206, 498, 928, 119, 46, 100.0},
            {"reference:", 206, 624, 928, 213, 46, 100.0},
            {"SO-1182", 206, 843, 928, 190, 46, 99.4},
            {"(not", 206, 1040, 928, 87, 55, 100.0},
            {"sensitive)", 206, 1133, 932, 197, 48, 100.0},
            {"E", 301, 137, 1647, 36, 52, 98.0},
            {"/", 302, 134, 1692, 39, 36, 56.6},
            {"o", 303, 134, 1721, 39, 52, 85.2},
            {"I", 304, 134, 1773, 42, 222, 66.8},
            {"6", 305, 131, 1995, 45, 91, 57.5},
            {"?", 306, 134, 2108, 39, 65, 25.2},
            {"9", 307, 134, 2176, 42, 45, 99.3},
    };

    /** The generator's page ({@code Gen.turnedNote}). */
    static byte[] page(String note) throws Exception {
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
                cs.setTextMatrix(Matrix.getRotateInstance(Math.PI / 2, 40, 260));
                cs.showText(note);
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** docTR's reading as the OCR path makes it a page: one text line per docTR line, boxes as shares of the image. */
    static PageText docTr() {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        int line = -1;
        for (Object[] w : DOCTR) {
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
        PageText nativePage = new PdfBoxTextExtractionAdapter().withTurnedText(true)
                .extract(new ByteArrayInputStream(page(note)), "application/pdf").pages().get(0);
        return HiddenNativeText.with(docTr(), nativePage);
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
