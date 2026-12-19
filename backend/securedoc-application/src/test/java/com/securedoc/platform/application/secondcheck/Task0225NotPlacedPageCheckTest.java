package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0225 (ii, design chat 5 Dec 13:08): a "not placed" page check a person dismissed does not finish its page (0119):
 * the check before keeping still reads it again. Any other dismissed page check still does.
 */
class Task0225NotPlacedPageCheckTest {

    @Test
    void aNotPlacedPageCheckIsKnownByItsCauseFromDetectionOrTheChecks() {
        assertTrue(NotPlacedPageCheck.is(pageCheck("ITEM_NOT_PLACED")), "detection's");
        assertTrue(NotPlacedPageCheck.is(pageCheck(SecondCheck.ITEMS_NOT_PLACED)), "the final or second check's");
        assertTrue(NotPlacedPageCheck.is(pageCheck(com.securedoc.platform.application.detection.service.VisionFindings.BOX_ON_LETTERS)),
                "a box on letters: dismissing it does not finish the page either");
        assertFalse(NotPlacedPageCheck.is(pageCheck("ANSWER_NOT_USABLE")), "another cause finishes the page as before");
        assertFalse(NotPlacedPageCheck.is(pageCheck(null)), "a page check without a cause, as before");
    }

    @Test
    void aDismissedNotPlacedCheckDoesNotCountAsAPageAPersonChecked() {
        Finding notPlaced = pageCheck("ITEM_NOT_PLACED");
        Finding other = pageCheck("ANSWER_NOT_USABLE");
        ActorId person = ActorId.of(UUID.randomUUID());
        notPlaced.dismiss(person, "looked at");
        other.dismiss(person, "looked at");
        // The same filter as SecondCheck.run and FinalPatternCheck.run (the pages a person checked).
        List<Integer> checked = List.of(notPlaced, other).stream()
                .filter(f -> f.entityType() == EntityType.UNREAD_PAGE && !f.location().hasBoundingBox()
                        && !NotPlacedPageCheck.is(f))
                .map(f -> f.location().pageNumber()).toList();
        assertTrue(checked.equals(List.of(2)), "only the other page: " + checked);
    }

    private static int next = 1;

    private static Finding pageCheck(String cause) {
        Finding f = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.UNREAD_PAGE,
                FindingLocation.unlocated(next++), Confidence.of(0.0), new DetectorSource("vision-page-check", "p"),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        if (cause != null) {
            f.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.PAGE_CHECK, FindingPlacement.Method.CHECK,
                    FindingPlacement.How.PAGE, cause));
        }
        return f;
    }
}
