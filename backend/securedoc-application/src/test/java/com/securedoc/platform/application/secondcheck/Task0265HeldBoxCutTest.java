package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.service.OcrLabelBinding;
import com.securedoc.platform.application.port.out.PageImagePort;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0265 (design chat 6 Dec 18:42 (1), 19:12): a held vision item's box is cut back past label words and other values
 * on its rows, so a person confirming it never covers them; a placeholder item only past label words; never into the
 * value. Places as in A's replays (D2: v7x 739905100430 p1, standard reading; the owner's v7x 739905100172 p1 loan number);
 * synthetic values.
 */
class Task0265HeldBoxCutTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));

    @Test
    void d2TheLabelInsideAHeldBoxIsLeftOut() {
        // 430's layout (the finished page as the final check read it): the label, then the scribble read as "~/4".
        Page page = new Page().word("SSN;", 0.122, 0.154, 0.038, 0.011, 0.60)
                .word("~/4", 0.172, 0.154, 0.129, 0.012, 0.2)
                .word("Co-applicant", 0.121, 0.179, 0.097, 0.014, 0.93)
                .word("SSN:", 0.224, 0.180, 0.038, 0.011, 0.97);
        BoundingBox model = BoundingBox.of(0.114, 0.144, 0.186, 0.022);
        SecondCheck.Seen held = only(read(page, ssn(model, "___")));
        // Red before 0265: the held box was the model's, from 0.114, over the label.
        assertTrue(held.box().left() >= 0.122 + 0.038 - 1e-9, "the label is outside: " + held.box());
        assertTrue(held.box().left() <= 0.172 && held.box().left() + held.box().width() >= 0.300 - 1e-9,
                "the scribble stays inside, the right edge as the model's: " + held.box());
        assertEquals(model.top(), held.box().top());
        assertEquals(model.height(), held.box().height());
    }

    @Test
    void anotherValueBesideAHeldValueIsLeftOut() {
        // 172's case: the value read unsure, a loan number on its row inside the model's wide box.
        Page page = new Page().word("SSN:", 0.100, 0.300, 0.040, 0.012, 0.95)
                .word("900-12-3456", 0.160, 0.300, 0.120, 0.012, 0.30)
                .word("Loan", 0.450, 0.300, 0.040, 0.012, 0.95)
                .word("No.", 0.495, 0.300, 0.025, 0.012, 0.95)
                .word("4417-22", 0.530, 0.300, 0.070, 0.012, 0.95);
        BoundingBox model = BoundingBox.of(0.150, 0.294, 0.460, 0.024);
        SecondCheck.Seen held = only(read(page, ssn(model, "900-12-3456")));
        assertTrue(held.box().left() <= 0.160 && held.box().left() + held.box().width() >= 0.280 - 1e-9,
                "the value stays whole: " + held.box());
        // Red before 0265: the box reached to 0.610, over the loan number.
        assertTrue(held.box().left() + held.box().width() <= 0.450 + 1e-9, "the loan number is outside: " + held.box());
    }

    @Test
    void aPlaceholderItemIsCutOnlyPastLabelWords() {
        Page page = new Page().word("SSN:", 0.100, 0.300, 0.040, 0.012, 0.95)
                .word("XXX-XX-XXXX", 0.160, 0.300, 0.120, 0.012, 0.30)
                .word("4417-22", 0.300, 0.300, 0.070, 0.012, 0.95);
        BoundingBox model = BoundingBox.of(0.150, 0.294, 0.230, 0.024);
        BoundingBox cut = OcrLabelBinding.heldBoxCut(page.build(), EntityType.SSN, model, "XXX-XX-XXXX");
        assertEquals(model, cut, "we can't tell what the value is: kept whole");
        BoundingBox withLabel = BoundingBox.of(0.090, 0.294, 0.290, 0.024);
        BoundingBox labelCut = OcrLabelBinding.heldBoxCut(page.build(), EntityType.SSN, withLabel, "XXX-XX-XXXX");
        assertTrue(labelCut.left() >= 0.140 - 1e-9, "only the label goes: " + labelCut);
        assertEquals(0.380, labelCut.left() + labelCut.width(), 1e-9, "the right edge stays: " + labelCut);
    }

    @Test
    void neverPastTheValue() {
        // A label glued to the value, the value read only as look-alikes, a box of nothing but a label: unchanged.
        Page glued = new Page().word("SSN:900123456", 0.100, 0.300, 0.150, 0.012, 0.95);
        BoundingBox box = BoundingBox.of(0.095, 0.294, 0.160, 0.024);
        assertEquals(box, OcrLabelBinding.heldBoxCut(glued.build(), EntityType.SSN, box, "900-12-3456"));
        Page lookAlikes = new Page().word("9OO-l2-34S6", 0.100, 0.300, 0.120, 0.012, 0.95);
        assertEquals(box, OcrLabelBinding.heldBoxCut(lookAlikes.build(), EntityType.SSN, box, "900-12-3456"));
        Page label = new Page().word("SSN", 0.100, 0.300, 0.040, 0.012, 0.95);
        assertEquals(box, OcrLabelBinding.heldBoxCut(label.build(), EntityType.SSN, box, "900-12-3456"),
                "nothing would be left: the box stays (fail closed)");
        Page unsureOther = new Page().word("900-12-3456", 0.100, 0.300, 0.120, 0.012, 0.90)
                .word("4417-22", 0.230, 0.300, 0.020, 0.012, 0.50);
        assertEquals(box, OcrLabelBinding.heldBoxCut(unsureOther.build(), EntityType.SSN, box, "900-12-3456"),
                "a word read unsure may be the value: not cut");
        Page fieldCode = new Page().word("4d", 0.100, 0.300, 0.015, 0.012, 0.95)
                .word("DLN", 0.120, 0.300, 0.030, 0.012, 0.95)
                .word("D1234567", 0.160, 0.300, 0.080, 0.012, 0.95);
        BoundingBox dl = OcrLabelBinding.heldBoxCut(fieldCode.build(), EntityType.DRIVERS_LICENSE_NUMBER, box, "D1234567");
        assertTrue(dl.left() >= 0.150 - 1e-9 && dl.left() <= 0.160, "the field number and its name go: " + dl);
    }

    private static SecondCheck.Seen only(List<SecondCheck.Seen> seen) {
        assertEquals(1, seen.size(), "one hold: " + seen);
        assertTrue(seen.get(0).box() != null, "held with a box: " + seen);
        return seen.get(0);
    }

    private static VisionPageResult.Item ssn(BoundingBox box, String text) {
        return new VisionPageResult.Item(Kind.SSN, box, false, text, "SSN:");
    }

    private List<SecondCheck.Seen> read(Page page, VisionPageResult.Item item) {
        PageText words = page.build();
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, number, asked) -> answer;
        PageImagePort images = (pdf, number, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, null, policy(),
                InputStream::nullInputStream, List.of(), List.of(), new LinkedHashSet<>(), Set.of());
    }

    private static byte[] png() {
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
        EnumSet<EntityType> kinds = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER);
        return new TenantRedactionPolicy(TenantId.generate(), kinds, 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(),
                true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
    }

    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double width, double height) {
            return word(word, left, top, width, height, 0.9);
        }

        Page word(String word, double left, double top, double width, double height, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, height, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
