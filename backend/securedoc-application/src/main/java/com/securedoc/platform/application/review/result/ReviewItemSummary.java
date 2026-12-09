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
        /* Task 0131: why the vision page check holds this page (TEXT_NOT_READABLE, ITEM_NOT_PLACED, READ_IN_PART (0190), GROUP_INCOMPLETE before 0163,
           an LV code, VISION_OFF); null for every other item. A code, never a value. */
        String pageCheck,
        /* Task 0163 (D1): why a person decides (the own-label rule's or a placement step's code); null when none. */
        String reasonCode,
        /* Task 0163 (D1): the label phrase the rule saw, as printed; never a value. Null when none. */
        String labelWords,
        /* Task 0186: which reader placed it (PDF_TEXT, OCR, VISION, FORM_FIELD, SIGNATURE, PAGE_CHECK, PERSON), so the
           screen says typed, scan or photo; null for findings saved before 0105. A name, never a value. */
        String reader,
        /* Task 0317: the key of a data-only kind of the kinds list (the item is CUSTOM); null for every built-in kind. */
        String kindKey,
        /* Task 0318: the evidence record's codes (names and numbers only) and its reason sentence; null when not recorded. */
        String evidence,
        String because
) {
    /** Before task 0318: no evidence record. */
    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText,
                             java.util.List<String> foundBy, java.util.List<String> secondCheck, String pageCheck,
                             String reasonCode, String labelWords, String reader, String kindKey) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, foundBy, secondCheck, pageCheck, reasonCode, labelWords, reader, kindKey,
                null, null);
    }

    /** Before task 0317: no kind key. */
    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText,
                             java.util.List<String> foundBy, java.util.List<String> secondCheck, String pageCheck,
                             String reasonCode, String labelWords, String reader) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, foundBy, secondCheck, pageCheck, reasonCode, labelWords, reader, null);
    }

    /** Task 0317: the kind as the screen names it: the data-only kind's key, else the built-in kind's name. */
    public String kind() {
        return kindKey != null ? kindKey : entityType.name();
    }

    public ReviewItemSummary {
        foundBy = foundBy == null ? java.util.List.of() : java.util.List.copyOf(foundBy);
        secondCheck = secondCheck == null ? null : java.util.List.copyOf(secondCheck);
    }

    /** Task 0295: true review (nothing readable at the place) or system review (readable, not decided). */
    public ReviewKind reviewKind() {
        return ReviewKind.of(reasonCode, pageCheck, foundBy, foundText);
    }

    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText,
                             java.util.List<String> foundBy, java.util.List<String> secondCheck, String pageCheck,
                             String reasonCode, String labelWords) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, foundBy, secondCheck, pageCheck, reasonCode, labelWords, null);
    }

    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText,
                             java.util.List<String> foundBy, java.util.List<String> secondCheck, String pageCheck) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, foundBy, secondCheck, pageCheck, null, null, null);
    }

    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText,
                             java.util.List<String> foundBy, java.util.List<String> secondCheck) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, foundBy, secondCheck, null, null, null, null);
    }

    public ReviewItemSummary(FindingId findingId, PackageId packageId, DocumentId documentId, String fileName,
                             EntityType entityType, double confidence, int pageNumber, boolean hasBoundingBox,
                             ReviewBoundingBoxSummary boundingBox, ReviewReason reason, ReviewFoundText foundText) {
        this(findingId, packageId, documentId, fileName, entityType, confidence, pageNumber, hasBoundingBox,
                boundingBox, reason, foundText, java.util.List.of(), null, null, null, null, null);
    }

    public ReviewItemSummary withFoundText(ReviewFoundText text) {
        return new ReviewItemSummary(findingId, packageId, documentId, fileName, entityType,
                confidence, pageNumber, hasBoundingBox, boundingBox, reason, text, foundBy, secondCheck, pageCheck,
                reasonCode, labelWords, reader, kindKey, evidence, because);
    }

    @Override
    public String toString() {
        return "ReviewItemSummary[findingId=" + findingId + ", packageId=" + packageId
                + ", documentId=" + documentId + ", entityType=" + entityType
                + ", pageNumber=" + pageNumber + ", reason=" + reason
                + ", foundText=" + (foundText == null ? "absent" : "redacted") + "]";
    }
}
