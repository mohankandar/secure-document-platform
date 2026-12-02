package com.securedoc.platform.application.review.result;

import com.securedoc.platform.application.review.model.ReviewReason;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.PackageId;

/**
 * Queue item for the focused Manual Review workbench. {@code foundText} is the only sensitive
 * value: it is read on demand for MANUAL_REVIEW callers, is null when it cannot be read safely,
 * and is left out of {@link #toString()} so it never reaches a log line.
 */
public record ReviewItemSummary(
        FindingId findingId,
        PackageId packageId,
        DocumentId documentId,
        String fileName,
        EntityType entityType,
        double confidence,
        int pageNumber,
        boolean hasBoundingBox,
        ReviewBoundingBoxSummary boundingBox,
        ReviewReason reason,
        ReviewFoundText foundText,
        /* Task 0064: the path(s) that found it (names only); empty for findings saved before. */
        java.util.List<String> foundBy,
        /* Task 0083: the kinds the second check of the finished file found on this page; null for every other item. */
        java.util.List<String> secondCheck,
        /* Task 0131: why the vision page check holds this page (TEXT_NOT_READABLE, ITEM_NOT_PLACED, GROUP_INCOMPLETE before 0163,
           an LV code, VISION_OFF); null for every other item. A code, never a value. */
        String pageCheck
) {
    public ReviewItemSummary {
        foundBy = foundBy == null ? java.util.List.of() : java.util.List.copyOf(foundBy);
        secondCheck = secondCheck == null ? null : java.util.List.copyOf(secondCheck);
    }

    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText,
                             java.util.List<String> foundBy, java.util.List<String> secondCheck) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, foundBy, secondCheck, null);
    }

    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, java.util.List.of(), null, null);
    }

    public ReviewItemSummary withFoundText(ReviewFoundText text) {
        return new ReviewItemSummary(findingId, packageId, documentId, fileName, entityType,
                confidence, pageNumber, hasBoundingBox, boundingBox, reason, text, foundBy, secondCheck, pageCheck);
    }

    @Override
    public String toString() {
        return "ReviewItemSummary[findingId=" + findingId + ", packageId=" + packageId
                + ", documentId=" + documentId + ", entityType=" + entityType
                + ", pageNumber=" + pageNumber + ", reason=" + reason
                + ", foundText=" + (foundText == null ? "absent" : "redacted") + "]";
    }
}
