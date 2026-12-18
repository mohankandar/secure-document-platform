package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.service.VisionKinds;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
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

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The final check's own picture reading asks only the entity's kinds; a kind that is off is never held. Made-up values. */
class FinalCheckOffKindsTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final BoundingBox ROUTING_BOX = BoundingBox.of(0.10, 0.80, 0.12, 0.02);
    private static final PageText EMPTY = new PageText(1, 612, 792, "", List.of(), ExtractionSource.OCR, 0.9);

    @Test
    void theModelIsAskedOnlyTheKindsThatAreOn() {
        List<Set<Kind>> asked = new ArrayList<>();
        VisionModelPort model = (image, page, kinds) -> {
            asked.add(kinds);
            return VisionPageResult.read(page, MODEL, List.of(), false);
        };
        read(model);
        assertEquals(1, asked.size());
        assertEquals(VisionKinds.asked(policy().enabledEntityTypes()), asked.get(0));
        assertFalse(asked.get(0).contains(Kind.ROUTING_NUMBER), "routing is off");
        assertFalse(asked.get(0).contains(Kind.BANK_ACCOUNT), "bank account is off");
    }

    @Test
    void anOffKindInAReadingSharedFromAnotherCheckIsNeverHeld() {
        Map<Integer, VisionPageResult> readings = new HashMap<>();
        // R25-A2: no characters, so it can't be shown to be an on kind (one whose characters fit an on kind: below).
        readings.put(1, VisionPageResult.read(1, MODEL,
                List.of(new VisionPageResult.Item(Kind.ROUTING_NUMBER, ROUTING_BOX, false, null, "Routing")),
                false));
        VisionModelPort notAsked = (image, page, kinds) -> {
            throw new AssertionError("the page was read already");
        };
        assertTrue(read(SecondCheck.sharing(notAsked, readings)).isEmpty());
    }

    /**
     * R25-A2 (design chat 17 Dec 03:30): the model names nine digits something else while SSN is on. The item is weighed
     * as an SSN, never dropped: the final check sees it.
     */
    @Test
    void nineDigitsTheModelNamedAnOffKindAreSeenAsAnSsnWhileSsnIsOn() {
        Map<Integer, VisionPageResult> readings = new HashMap<>();
        readings.put(1, VisionPageResult.read(1, MODEL,
                List.of(new VisionPageResult.Item(Kind.BANK_ACCOUNT, ROUTING_BOX, false, "589-26-2241", null)), false));
        VisionModelPort notAsked = (image, page, kinds) -> {
            throw new AssertionError("the page was read already");
        };
        List<SecondCheck.Seen> seen = read(SecondCheck.sharing(notAsked, readings));
        assertEquals(1, seen.size(), seen.toString());
    }

    private static List<SecondCheck.Seen> read(VisionModelPort model) {
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(new byte[]{1}, 200, 200);
        return SecondCheck.readItems(images, model, 1, EMPTY.text(), EMPTY, policy(), InputStream::nullInputStream,
                List.of(), List.of(), new LinkedHashSet<>(), Set.of());
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH),
                0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(),
                Set.of(), true, new VisionSettings(true, 0.85));
    }
}
