package com.securedoc.platform.application.secondcheck;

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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0220 (B's v6 benchmark, v6-05 handwritten profile): the final check's vision called a handwritten contract number
 * (12 digits) and owner number (11 digits) payment cards; OCR read nothing in either box. A card item is no hit only where
 * the model gave digits and neither its characters nor the page's words in the box hold a card shape (13 to 19 digits,
 * Luhn). Made-up values; a white page, so only the words and covers decide.
 */
class Task0220CardNoHitTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));

    /** "Contract #:" read, its handwritten value not (as on the v6-05 page). */
    private static PageText contractRow() {
        return new Page().word("Contract", 0.10, 0.40, 0.06).word("#:", 0.17, 0.40, 0.02).build();
    }

    private static final BoundingBox VALUE = BoundingBox.of(0.22, 0.395, 0.20, 0.022);

    private static VisionPageResult.Item card(String text) {
        return new VisionPageResult.Item(Kind.CREDIT_CARD_NUMBER, VALUE, false, text, "Contract #:");
    }

    @Test
    void aContractOrOwnerNumberTheModelCallsACardIsNoHit() {
        for (String text : List.of("5203 4417 9028", "52034417902", "58204417902836", "4111 1111 1111 1113")) {
            assertTrue(read(contractRow(), answer(card(text))).isEmpty(), "characters of " + digits(text) + " digits");
        }
    }

    @Test
    void aCardShapeInTheModelsCharactersIsStillHeld() {
        for (String text : List.of("4111 1111 1111 1111", "4111-1111-1111-1111", "40128888888818810")) {
            List<SecondCheck.Seen> seen = read(contractRow(), answer(card(text)));
            assertEquals(1, seen.size(), "characters of " + digits(text) + " digits");
            assertEquals("CARD", seen.get(0).code());
        }
    }

    @Test
    void aCardShapeInThePagesWordsInTheBoxIsStillHeld() {
        PageText page = new Page().word("Contract", 0.10, 0.40, 0.06).word("#:", 0.17, 0.40, 0.02)
                .word("4111", 0.23, 0.40, 0.03).word("1111", 0.27, 0.40, 0.03).word("1111", 0.31, 0.40, 0.03)
                .word("1111", 0.35, 0.40, 0.03).build();
        assertEquals(1, read(page, answer(card("5203 4417 9028"))).size());
    }

    @Test
    void aCardItemWithoutDigitsFromTheModelStillGoesToAPerson() {
        for (String text : List.of("", "unreadable")) {
            assertEquals(1, read(contractRow(), answer(card(text))).size(), "characters '" + text + "'");
        }
    }

    @Test
    void theRuleNeedsThePagesWordsAndACardItem() {
        VisionPageResult.Item item = card("5203 4417 9028");
        assertTrue(SecondCheck.cardWithoutACardShape(EntityType.CREDIT_CARD_NUMBER, item, contractRow()));
        assertFalse(SecondCheck.cardWithoutACardShape(EntityType.CREDIT_CARD_NUMBER, item, null), "words unknown");
        VisionPageResult.Item account = new VisionPageResult.Item(Kind.BANK_ACCOUNT, VALUE, false, "5203 4417 9028",
                "Contract #:");
        assertFalse(SecondCheck.cardWithoutACardShape(EntityType.BANK_ACCOUNT_NUMBER, account, contractRow()));
    }

    @Test
    void anIdItemIsNotTouchedByTheCardRule() {
        // The other reading of the same page (2 of 6 runs) is task 0221's (Task0221IdUnderAnotherLabelTest).
        VisionPageResult.Item id = new VisionPageResult.Item(Kind.GOVERNMENT_ID, VALUE, false, "52034417902",
                "Owner no. (if known):");
        assertFalse(SecondCheck.cardWithoutACardShape(EntityType.DRIVERS_LICENSE_NUMBER, id, contractRow()));
    }

    @Test
    void theCardShape() {
        assertTrue(SecondCheck.cardShape("4111 1111 1111 1111"));
        assertTrue(SecondCheck.cardShape("card 4111-1111-1111-1111 exp 12/29"));
        assertTrue(SecondCheck.cardShape("40128888888818810"), "a card glued to another digit");
        assertFalse(SecondCheck.cardShape("4111 1111 1111 1113"), "fails Luhn");
        assertFalse(SecondCheck.cardShape("5203 4417 9028"), "12 digits");
        assertFalse(SecondCheck.cardShape(""));
        assertFalse(SecondCheck.cardShape(null));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static long digits(String text) {
        return text.chars().filter(Character::isDigit).count();
    }

    private static VisionPageResult answer(VisionPageResult.Item item) {
        return VisionPageResult.read(1, MODEL, List.of(item), false);
    }

    private static List<SecondCheck.Seen> read(PageText words, VisionPageResult answer) {
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(white(), 200, 200);
        List<RedactionTarget> covers = List.of();
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                covers, List.of(), new LinkedHashSet<>(), Set.of());
    }

    private static byte[] white() {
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
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ACCOUNT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(true, 0.85));
    }

    /** A read page built word by word: text, left, top, width (height 0.012), confidence 0.9. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double width) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
