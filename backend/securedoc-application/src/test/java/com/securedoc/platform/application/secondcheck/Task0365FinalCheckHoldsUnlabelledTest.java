package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.service.VisionFindings;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0365 (NA-0034, round 18 trap 14; design chat 13 Dec 16:50, fail closed): the final check holds a readable value of
 * a valid shape whose label it does not recognise for a person; it never lets it go. Made-up values.
 */
class Task0365FinalCheckHoldsUnlabelledTest {

    private static final java.time.LocalDate TODAY = java.time.LocalDate.of(2026, 12, 13);
    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));
    /** The account field of a voided check, the value on the label's row. */
    private static final BoundingBox FIELD = BoundingBox.of(0.30, 0.50, 0.20, 0.02);

    /** A voided check's lines: bank words, then the account row with {@code label} before the value. */
    private static PageText check(String... label) {
        return checkWith("40817263519", label);
    }

    private static PageText checkWith(String value, String... label) {
        Page p = new Page().word("First", 0.10, 0.10, 0.9).word("Bank", 0.17, 0.10, 0.9).word("VOID", 0.40, 0.20, 0.9)
                .word("Routing", 0.10, 0.45, 0.9).word("number", 0.17, 0.45, 0.9);
        double x = 0.10;
        for (String w : label) { p.word(w, x, 0.505, 0.9); x += 0.0075 * w.length() + 0.01; }
        return p.word(value, 0.32, 0.505, 0.9).build();
    }

    private static VisionPageResult.Item account() {
        return new VisionPageResult.Item(Kind.BANK_ACCOUNT, FIELD, false, "40817263519", "Account number");
    }

    @Test
    void naZero34TheValueWithStrayMarksAndNoKnownLabelIsHeldNotLetGo() {
        // r18 trap 14 (debug trace): the words in the box were the account number with "||'" after it, no label the
        // rules know: PERSON / LABEL_NOT_RECOGNISED, which the final check used to let go.
        List<SecondCheck.Seen> seen = read(checkWith("40817263519||'", "Feld", "A:"), List.of(), account());
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.BANK_ACCOUNT_NUMBER, seen.get(0).type());
        assertEquals("LABEL_NOT_RECOGNISED", seen.get(0).reason());
    }

    @Test
    void aValueUnderALabelTheRulesDoNotKnowIsHeldForAPerson() {
        List<SecondCheck.Seen> seen = read(check("Feld", "A:"), List.of(), account());
        assertEquals(1, seen.size(), seen.toString());
        assertEquals("LABEL_NOT_RECOGNISED", seen.get(0).reason());
    }

    @Test
    void wordsWithNoValueOfTheKindAreStillNoHold() {
        // Fail closed only for a value of a valid shape: a box on words that are no account number (the model read the
        // word that is there) is not held.
        PageText page = new Page().word("First", 0.10, 0.10, 0.9).word("Bank", 0.17, 0.10, 0.9)
                .word("Memo", 0.10, 0.505, 0.9).word("rent", 0.32, 0.505, 0.9).build();
        VisionPageResult.Item word = new VisionPageResult.Item(Kind.BANK_ACCOUNT, FIELD, false, "rent", "Memo");
        assertTrue(read(page, List.of(), word).isEmpty());
    }

    @Test
    void aLoneNumberWithNoLabelWordsOnABankPageIsNoHold() {
        // 0386 q6 (BANK-ADR-003): no Review from unlabelled numeric evidence. A statement's number with nothing before it
        // on its row and no check on the page is let go, as before 0365.
        PageText page = new Page().word("Monthly", 0.60, 0.10, 0.9).word("checking", 0.67, 0.10, 0.9)
                .word("summary", 0.76, 0.10, 0.9).word("40817263519", 0.32, 0.505, 0.9).build();
        List<SecondCheck.Seen> seen = read(page, List.of(), account());
        assertTrue(seen.isEmpty(), seen.toString());
    }

    @Test
    void aContractSayingNullAndVoidIsNoCheck() {
        // C's second look (21:14): "void" in a contract's text is no check; a lone number there is not held.
        PageText page = new Page().word("This", 0.10, 0.10, 0.9).word("agreement", 0.15, 0.10, 0.9).word("is", 0.24, 0.10, 0.9)
                .word("null", 0.27, 0.10, 0.9).word("and", 0.32, 0.10, 0.9).word("void", 0.36, 0.10, 0.9)
                .word("Monthly", 0.60, 0.15, 0.9).word("checking", 0.67, 0.15, 0.9)
                .word("40817263519", 0.32, 0.505, 0.9).build();
        List<SecondCheck.Seen> seen = read(page, List.of(), account());
        assertTrue(seen.isEmpty(), seen.toString());
    }

    @Test
    void theSameLoneNumberOnAVoidedCheckIsHeld() {
        // NA-0034's page: a voided check; the account number's check line broken by OCR, no label words before it.
        List<SecondCheck.Seen> seen = read(checkWith("40817263519||'"), List.of(), account());
        assertEquals(1, seen.size(), seen.toString());
        assertEquals("LABEL_NOT_RECOGNISED", seen.get(0).reason());
    }

    @Test
    void anItinShapedNumberIsNoHoldAsAnotherKind() {
        // Lambda 233456 (v6d bank application, ITIN off): nine digits starting with 9 proposed as a licence.
        PageText page = new Page().word("Feld", 0.10, 0.505, 0.9).word("A:", 0.145, 0.505, 0.9)
                .word("912-78-1234", 0.32, 0.505, 0.9).build();
        assertNull(VisionFindings.decideModelBox(EntityType.DRIVERS_LICENSE_NUMBER, FIELD, page, false, TODAY, false));
    }

    @Test
    void theAccountUnderAnUnknownLabelIsStillHeldAtTheMethod() {
        VisionFindings.Decision held = VisionFindings.decideModelBox(EntityType.BANK_ACCOUNT_NUMBER, FIELD,
                check("Feld", "A:"), false, TODAY, false);
        assertNotNull(held);
        assertEquals("LABEL_NOT_RECOGNISED", held.reason());
    }

    /** The vision model's date-of-birth box on a licence's date row (v6d-05: one row below the covered birth date). */
    private static final BoundingBox DATE_ROW = BoundingBox.of(0.437, 0.307, 0.12, 0.018);

    /** A licence's finished page as OCR reads it: the covered rows keep their field codes, "ISS" not read. */
    private static PageText licence(String... beforeTheDate) {
        Page p = new Page().word("VA", 0.30, 0.10, 0.9).word("DRIVER", 0.33, 0.10, 0.9).word("LICENSE", 0.40, 0.10, 0.9)
                .word("4d", 0.353, 0.168, 0.9).word("DLN", 0.374, 0.168, 0.9)
                .word("3", 0.353, 0.191, 0.9).word("DOB", 0.374, 0.191, 0.9);
        double x = 0.353;
        for (String w : beforeTheDate) { p.word(w, x, 0.309, 0.9); x += 0.0075 * w.length() + 0.005; }
        return p.word("03/15/2021", 0.441, 0.309, 0.9)
                .word("4b", 0.353, 0.333, 0.9).word("EXP", 0.374, 0.333, 0.9).word("03/15/2029", 0.441, 0.333, 0.9)
                .build();
    }

    @Test
    void bar0365v6dAnIssueDateBesideItsFieldNumberIsNoBirthDate() {
        // B's bar 0365 (rounds 024009, 073134; v6d-05): the model's birth-date box one row off, on the issue date,
        // whose name OCR did not read. The card's field number 4a (issue; 4b expiry) says what the date is.
        assertNull(VisionFindings.decideModelBox(EntityType.DATE_OF_BIRTH, DATE_ROW, licence("4a"), false, TODAY, false));
        assertNull(VisionFindings.decideModelBox(EntityType.DATE_OF_BIRTH, DATE_ROW, licence("4b"), false, TODAY, false));
    }

    @Test
    void aBirthDateWithNoLabelAndNoFieldNumberIsStillHeld() {
        // 0168's ID card: nothing on the row says what the date is, so a person decides (fail closed).
        VisionFindings.Decision held = VisionFindings.decideModelBox(EntityType.DATE_OF_BIRTH, DATE_ROW, licence(),
                false, TODAY, false);
        assertNotNull(held);
        assertEquals("LABEL_NOT_RECOGNISED", held.reason());
        // Another field number (15 is the sex field) does not name a date: still held.
        assertNotNull(VisionFindings.decideModelBox(EntityType.DATE_OF_BIRTH, DATE_ROW, licence("15"), false, TODAY,
                false));
    }

    private List<SecondCheck.Seen> read(PageText words, List<RedactionTarget> targets, VisionPageResult.Item item) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                targets, List.of(), new LinkedHashSet<>(), Set.of());
    }

    /** A white page: the cover is not drawn, so only the targets say where it is. */
    private byte[] png() {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 200, 200);
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER,
                EntityType.BANK_ROUTING_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true,
                PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
    }

    /** A read page built word by word: text, left, top, confidence. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, 0.0075 * word.length(), 0.012, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
