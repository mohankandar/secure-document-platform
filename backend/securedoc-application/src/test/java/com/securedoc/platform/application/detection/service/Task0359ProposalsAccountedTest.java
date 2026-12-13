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
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0359 (design chat 13 Dec 15:32): every picture-AI proposal of a kind that is on ends in a decision, a named drop or
 * its page held for a person; a page where one does not logs PROPOSALS_UNACCOUNTED. Made-up values.
 */
class Task0359ProposalsAccountedTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    private static final BoundingBox DD_BOX = BoundingBox.of(0.343, 0.389, 0.194, 0.028);
    private static final BoundingBox DLN_BOX = BoundingBox.of(0.343, 0.163, 0.194, 0.028);
    private static final BoundingBox VALUE_BOX = BoundingBox.of(0.343, 0.301, 0.194, 0.028);

    private static PageText card() {
        return new Page()
                .row(0.120, "TX", 0.36, "DRIVER", 0.39, "LICENSE", 0.45)
                .row(0.169, "4d", 0.30, "DLN", 0.32, "97214927", 0.36)
                .row(0.189, "3", 0.30, "DOB", 0.32, "08/10/1997", 0.36)
                .row(0.209, "SORENSEN", 0.36)
                .row(0.395, "3286958564", 0.36)
                .build();
    }

    @Test
    void aDropThatNoStepNamedBeforeIsNamedAndCounted() {
        // A weak value the model labels "Loan #": ruled out with no PROPOSAL_DROPPED line before 0359.
        PageText page = new Page().row(0.307, "589262241", 0.36).build();
        assertTrue(vision(page, List.of(item(Kind.SSN, VALUE_BOX, "589262241", "Loan #")), kinds()).isEmpty());
        assertArrayEquals(new int[]{1, 0, 1, 0, 0}, VisionFindings.lastAccount(),
                "proposed, decided, dropped, held, unaccounted");
    }

    @Test
    void onAPageOfSeveralItemsEachEndsInADecisionADropOrAHold() {
        List<Candidate> found = vision(card(), List.of(
                item(Kind.GOVERNMENT_ID, DLN_BOX, "97214927", "4d DLN"),   // covered
                item(Kind.GOVERNMENT_ID, DD_BOX, "3286958564", "5 DD"),    // dropped: the DD is no licence
                item(Kind.SSN, BoundingBox.of(0.343, 0.203, 0.194, 0.028), null, null)), kinds());
        int[] account = VisionFindings.lastAccount();
        assertEquals(3, account[0], "three proposals of kinds that are on");
        assertEquals(account[0], account[1] + account[2] + account[3], "each one accounted for");
        assertEquals(0, account[4], "none unaccounted");
        assertTrue(account[1] >= 1, "the licence is decided");
        assertTrue(account[2] >= 1, "the DD is dropped");
        assertFalse(found.isEmpty());
    }

    @Test
    void aKindThatIsOffIsNoProposal() {
        vision(card(), List.of(item(Kind.GOVERNMENT_ID, DLN_BOX, "97214927", "4d DLN")),
                policy(EnumSet.of(EntityType.SSN)));
        assertEquals(0, VisionFindings.lastAccount()[0]);
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static VisionPageResult.Item item(Kind kind, BoundingBox box, String text, String label) {
        return new VisionPageResult.Item(kind, box, false, text, label);
    }

    private static List<Candidate> vision(PageText page, List<VisionPageResult.Item> items, TenantRedactionPolicy policy) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, items, false), policy, page, false, TODAY);
    }

    private static TenantRedactionPolicy kinds() {
        return policy(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.BANK_ACCOUNT_NUMBER));
    }

    private static TenantRedactionPolicy policy(Set<EntityType> kinds) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.copyOf(kinds), 0.8, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
    }

    /** A read page built row by row: word, left, word, left, … at the row's top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                double width = i + 3 < wordsAndLefts.length
                        ? Math.min(0.0075 * word.length(), (Double) wordsAndLefts[i + 3] - left - 0.004)
                        : 0.0075 * word.length();
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
