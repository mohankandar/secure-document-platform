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
 * Task 0221 (design chat 22:52, v6-05 handwritten profile): the final check's vision sometimes calls the handwritten
 * owner number (11 digits) under "Owner no. (if known):" a licence or ID. An ID item is no hit only under another
 * number's own label, with no ID label word, no SSN, ITIN or card shape in either reading, and characters given.
 * Made-up values; a white page, so only the words and covers decide.
 */
class Task0221IdUnderAnotherLabelTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final BoundingBox VALUE = BoundingBox.of(0.28, 0.395, 0.22, 0.022);

    /** The label's words left of the value on its row; the value itself unread (handwriting). */
    private static PageText row(String... label) {
        Page page = new Page();
        double left = 0.08;
        for (String word : label) {
            page.word(word, left, 0.40, 0.04);
            left += 0.045;
        }
        return page.build();
    }

    private static PageText ownerRow() {
        return row("Owner", "no.", "(if", "known):");
    }

    private static VisionPageResult.Item id(String text, String label) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, VALUE, false, text, label);
    }

    @Test
    void anOwnerNumberTheModelCallsAnIdIsNoHit() {
        assertTrue(read(ownerRow(), answer(id("52034417902", "Owner no. (if known):"))).isEmpty());
    }

    @Test
    void everyListedLabelWithItsNumberWord() {
        for (String label : List.of("Contract #:", "Contract#", "Member Number", "Policy No.", "Loan #", "Account No.",
                "Reference no", "Order Number", "Invoice #", "Confirmation No.", "Acct #", "Ref No")) {
            String[] words = label.split(" ");
            assertTrue(read(row(words), answer(id("52034417902", label))).isEmpty(), label);
        }
    }

    @Test
    void thePagesRowLabelServesWhereTheModelGaveNone() {
        assertTrue(read(row("Contract", "#:"), answer(id("52034417902", ""))).isEmpty());
        assertEquals(1, read(row("Licence", "#:"), answer(id("52034417902", ""))).size());
    }

    @Test
    void anSsnOrCardShapeUnderAnOwnerLabelIsStillHeld() {
        for (String text : List.of("521-44-7902", "521447902", "521 44 7902", "4111 1111 1111 1111")) {
            assertEquals(1, read(ownerRow(), answer(id(text, "Owner no. (if known):"))).size(), "a shape");
        }
        PageText ssnInTheBox = new Page().word("Owner", 0.08, 0.40, 0.04).word("no.", 0.125, 0.40, 0.03)
                .word("521-44-7902", 0.30, 0.40, 0.08).build();
        // A word read in the box is judged by the box check too; the rule itself must say no.
        assertFalse(SecondCheck.idUnderAnotherNumbersLabel(id("52034417902", "Owner no."), ssnInTheBox));
    }

    @Test
    void anIdLabelWordAnywhereKeepsTheHold() {
        assertEquals(1, read(row("Member", "ID", "#"), answer(id("52034417902", "Member ID #"))).size(), "model label");
        assertEquals(1, read(row("Drivers", "lic", "#:"), answer(id("52034417902", "Owner no."))).size(), "page row");
        PageText dlInTheBox = new Page().word("Owner", 0.08, 0.40, 0.04).word("no.", 0.125, 0.40, 0.03)
                .word("DL", 0.30, 0.40, 0.02).build();
        assertFalse(SecondCheck.idUnderAnotherNumbersLabel(id("52034417902", "Owner no."), dlInTheBox), "in the box");
    }

    @Test
    void otherLabelsAndMissingCharactersStillGoToAPerson() {
        assertEquals(1, read(row("Customer", "no."), answer(id("52034417902", "Customer no."))).size(), "not listed");
        assertEquals(1, read(row("Owner"), answer(id("52034417902", "Owner"))).size(), "no number word");
        for (String text : List.of("", "unreadable")) {
            assertEquals(1, read(ownerRow(), answer(id(text, "Owner no. (if known):"))).size(), "'" + text + "'");
        }
    }

    @Test
    void theRuleIsForIdItemsWithThePagesWords() {
        VisionPageResult.Item item = id("52034417902", "Owner no.");
        assertTrue(SecondCheck.idUnderAnotherNumbersLabel(item, ownerRow()));
        assertFalse(SecondCheck.idUnderAnotherNumbersLabel(item, null), "words unknown");
        assertFalse(SecondCheck.idUnderAnotherNumbersLabel(new VisionPageResult.Item(Kind.BANK_ACCOUNT, VALUE, false,
                "52034417902", "Owner no."), ownerRow()), "another kind");
        assertFalse(SecondCheck.idUnderAnotherNumbersLabel(new VisionPageResult.Item(Kind.GOVERNMENT_ID, VALUE, true,
                "52034417902", "Owner no."), ownerRow()), "a check line");
    }

    // ------------------------------------------------------------------------------------------------ helpers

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
