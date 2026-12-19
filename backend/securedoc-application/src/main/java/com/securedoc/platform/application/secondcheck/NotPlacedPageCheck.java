package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;

import java.util.Set;

/**
 * Task 0225 (design chat 5 Dec 13:08, (ii)): a page check raised because a vision model read a value whose characters
 * stand on none of the page's words and whose box can't be trusted (detection's {@code ITEM_NOT_PLACED}, the checks'
 * {@code ITEMS_NOT_PLACED}). A person who dismisses it has not finished the page (task 0119): the check before keeping
 * still reads the page again, and only this same cause is let stand there, so the page never loops back for it.
 */
public final class NotPlacedPageCheck {

    /** The causes, as a page check's placement names them. */
    public static final Set<String> CAUSES = Set.of("ITEM_NOT_PLACED", SecondCheck.ITEMS_NOT_PLACED,
            com.securedoc.platform.application.detection.service.VisionFindings.BOX_ON_LETTERS);

    private NotPlacedPageCheck() {
    }

    /** The finding is such a page check. */
    public static boolean is(Finding finding) {
        return finding.entityType() == EntityType.UNREAD_PAGE && !finding.location().hasBoundingBox()
                && finding.placement() != null && CAUSES.contains(finding.placement().reason());
    }
}
