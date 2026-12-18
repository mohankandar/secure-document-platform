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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Before the replay keeps the file (BEFORE_KEEPING), a person accepts what was proposed, so nothing waits and what the
 * final check holds afterwards is the check's own; then, as a run's stand-in reviewer, each held value with a place is
 * accepted and the file checked again. The check runs with the app's switches. Made-up places; no values.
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

    @Test
    void theStandInAcceptsWhatTheCheckHeldWithAPlaceAndStopsAtAValueWithNone() {
        ActorId person = ActorId.of(UUID.randomUUID());
        Finding boxed = finding(EntityType.DATE_OF_BIRTH, true);
        Finding pageCheck = finding(EntityType.UNREAD_PAGE, true);
        assertTrue(PageReplayTool.standInActs(List.of(boxed, pageCheck), person), "the file is made and checked again");
        assertEquals(FindingStatus.CONFIRMED, boxed.status());
        assertEquals(FindingStatus.DISMISSED, pageCheck.status());

        Finding placed = finding(EntityType.SSN, true);
        Finding unplaced = finding(EntityType.PASSPORT_NUMBER, false);
        assertFalse(PageReplayTool.standInActs(List.of(placed, unplaced), person), "a person must place it: the case stops");
        assertEquals(FindingStatus.DETECTED, placed.status(), "nothing is decided when the case stops");
        assertEquals(FindingStatus.DETECTED, unplaced.status());
    }

    @Test
    void beforeReviewThePagesWithAWaitingFindingCountAsSeenByAPerson() {
        Finding one = finding(EntityType.SSN, true);
        Finding three = Finding.create(tenant, document, EntityType.CVV,
                FindingLocation.withBounds(3, 0, 0, BoundingBox.of(0.1, 0.2, 0.1, 0.02)), Confidence.of(0.9),
                DetectorSource.of("test"));
        assertEquals(Set.of(1, 3), PageReplayTool.pagesAPersonWillSee(List.of(one, three)));
    }

    @Test
    void everySwitchOfTheCheckBeforeKeepingThatIsOnByDefaultIsSetByTheReplay() throws Exception {
        Path backend = Path.of("").toAbsolutePath().getParent();
        String config = Files.readString(backend.resolve(
                "securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/ManagerConfig.java"),
                StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("DetectionSettings\\.([A-Z_]+)_VALUE\\b").matcher(config);
        Set<String> onByDefault = new TreeSet<>();
        while (m.find()) {
            String name = m.group(1);
            Object value = com.securedoc.platform.application.settings.DetectionSettings.class
                    .getField(name + "_DEFAULT").get(null);
            if ("true".equals(String.valueOf(value).strip())) onByDefault.add(name);
        }
        assertFalse(onByDefault.isEmpty(), "ManagerConfig names no switch that is on by default");
        Set<String> missing = new TreeSet<>(onByDefault);
        missing.removeAll(PageReplayTool.KEEPING_SWITCHES_SET);
        assertEquals(Set.of(), missing, "switches on by default in the app's redaction that the replay leaves off");
    }

    private Finding finding(EntityType type, boolean box) {
        FindingLocation place = box
                ? FindingLocation.withBounds(1, 0, 0, BoundingBox.of(0.1, 0.2, 0.1, 0.02))
                : FindingLocation.unlocated(1);
        return Finding.create(tenant, document, type, place, Confidence.of(0.9), DetectorSource.of("test"));
    }
}
