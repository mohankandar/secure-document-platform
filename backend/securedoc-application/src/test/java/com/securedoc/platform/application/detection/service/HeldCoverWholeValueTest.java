package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A member block of a points contract: a caption, the member's name, then "DOB" and the date under it. The vision
 * model's box stands mostly on the name and reaches only the top of the date's row; the item goes to a person. With the
 * switch on, the held box takes in the whole date, so a person's yes covers it; off, it covers only part of the date.
 * Made-up names and dates.
 */
class HeldCoverWholeValueTest {

    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v4", "d".repeat(64));
    /** The date's word on the page: left, top, width, height. */
    private static final double[] DATE = {0.12, 0.270, 0.075, 0.012};

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        VisionFindings.heldCoverWholeValue(false);
    }

    @AfterEach
    void off() {
        VisionFindings.heldCoverWholeValue(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.HELD_COVER_WHOLE_VALUE_DEFAULT));
    }

    private static PageText memberBlock() {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        Object[][] words = {{"JOINT", 0.08, 0.230}, {"MEMBER", 0.14, 0.230}, {"John", 0.08, 0.250}, {"R.", 0.12, 0.250},
                {"Sample", 0.14, 0.250}, {"DOB", 0.08, 0.270}, {"07/02/1960", DATE[0], DATE[1]}};
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            String word = (String) w[0];
            text.append(word);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], 0.0075 * word.length(), 0.012, 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    private static Candidate held(double boxHeight) {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.DATE_OF_BIRTH),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.DATE_OF_BIRTH,
                BoundingBox.of(0.075, 0.247, 0.12, boxHeight), false, "07/02/1960", "DOB");
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy,
                memberBlock(), false, LocalDate.of(2026, 12, 18));
        assertEquals(1, found.size());
        Candidate c = found.get(0);
        assertNotNull(c.placement().reason(), "held for a person");
        return c;
    }

    /** The share of the date's word inside the item's box. */
    private static double dateCovered(Candidate c) {
        BoundingBox b = c.location().boundingBox();
        double across = Math.max(0, Math.min(b.left() + b.width(), DATE[0] + DATE[2]) - Math.max(b.left(), DATE[0]));
        double down = Math.max(0, Math.min(b.top() + b.height(), DATE[1] + DATE[3]) - Math.max(b.top(), DATE[1]));
        return across * down / (DATE[2] * DATE[3]);
    }

    @Test
    void offABoxMostlyOnTheNameCoversOnlyPartOfTheDate() {
        assertTrue(dateCovered(held(0.026)) < 0.95, "part of the date only");
    }

    @Test
    void onTheHeldBoxTakesInTheWholeDate() {
        VisionFindings.heldCoverWholeValue(true);
        for (double h : new double[] {0.026, 0.028, 0.030}) {
            assertEquals(1.0, dateCovered(held(h)), 1e-9, "box height " + h);
        }
    }

    @Test
    void onTheHeldBoxOnlyGrows() {
        VisionFindings.heldCoverWholeValue(true);
        BoundingBox b = held(0.026).location().boundingBox();
        assertTrue(b.top() <= 0.247 && b.left() <= 0.075, "never moved or shrunk");
    }
}
