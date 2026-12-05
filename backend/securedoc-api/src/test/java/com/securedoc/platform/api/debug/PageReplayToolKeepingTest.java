package com.securedoc.platform.api.debug;

import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0201: before the replay keeps the file (BEFORE_KEEPING), a person accepts what was proposed, so nothing waits
 * and what the final check holds afterwards is the check's own. Made-up places; no values.
 */
class PageReplayToolKeepingTest {

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    @Test
    void boxedFindingsAreRedactedAsProposedAndTheRestAreLookedAt() {
        Finding boxed = finding(EntityType.SSN, true);
        Finding noBox = finding(EntityType.DATE_OF_BIRTH, false);
        Finding pageCheck = finding(EntityType.UNREAD_PAGE, true);
        Finding decided = finding(EntityType.CVV, true);
        ActorId person = ActorId.of(UUID.randomUUID());
        decided.dismiss(person, "already decided");

        assertEquals(1, PageReplayTool.acceptAsProposed(List.of(boxed, noBox, pageCheck, decided), person));
        assertEquals(FindingStatus.CONFIRMED, boxed.status());
        assertEquals(FindingStatus.DISMISSED, noBox.status());
        assertEquals(FindingStatus.DISMISSED, pageCheck.status(), "a page check is looked at, not a cover");
        assertEquals(FindingStatus.DISMISSED, decided.status(), "a decided finding is left as it is");
    }

    private Finding finding(EntityType type, boolean box) {
        FindingLocation place = box
                ? FindingLocation.withBounds(1, 0, 0, BoundingBox.of(0.1, 0.2, 0.1, 0.02))
                : FindingLocation.unlocated(1);
        return Finding.create(tenant, document, type, place, Confidence.of(0.9), DetectorSource.of("test"));
    }
}
