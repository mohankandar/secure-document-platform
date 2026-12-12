package com.securedoc.platform.application.review.service;

import com.securedoc.platform.application.footprint.CaseFootprintRecorder;
import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.review.result.ReviewFoundText;
import com.securedoc.platform.application.review.result.ReviewKind;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingDecision;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;

/**
 * Task 0311 (design 3.1, design chat 10 Dec 10:15 point 3): the case's REVIEW_DECIDED footprint row, written when a
 * person ends the case's Review (it goes on, or it is rejected). The true and system review counts (0295) are stored
 * nowhere else, so they are worked out here once, from the case's items a person decided, the same way the Review list
 * does ({@link ReviewKind}); a field check a person decided counts as one system review item. Counts, codes and the deciding person's actor id only: never a value or a page's text (the
 * text at an item's place is read only to tell whether anything readable is there, and is not kept).
 */
public final class ReviewDecidedFootprint {

    /** How the person ended the case's Review. */
    public enum Outcome { APPROVED, REJECTED, REJECTED_AT_APPROVAL }

    /** Records nothing: for tests and for code built without a footprint. */
    public static final ReviewDecidedFootprint NONE = new ReviewDecidedFootprint(CaseFootprintRecorder.NONE, null, null, null, null);

    private final CaseFootprintRecorder recorder;
    private final DocumentRepository documents;
    private final FindingRepository findings;
    private final ReviewFoundTextReader foundText;
    /** Whether a person decided the case's field check for its latest batch; null when there is no field check. */
    private final BiPredicate<TenantId, PackageId> fieldCheckDecided;

    public ReviewDecidedFootprint(CaseFootprintRecorder recorder, DocumentRepository documents,
                                  FindingRepository findings, ReviewFoundTextReader foundText,
                                  BiPredicate<TenantId, PackageId> fieldCheckDecided) {
        this.recorder = Objects.requireNonNull(recorder);
        this.documents = documents;
        this.findings = findings;
        this.foundText = foundText;
        this.fieldCheckDecided = fieldCheckDecided;
    }

    /** The row for the case: who ended its Review, how, and its decided items split into true and system review. */
    public void record(DocumentPackage pkg, ActorId decidedBy, Outcome outcome) {
        if (this == NONE) return;
        int trueReview = 0;
        int systemReview = 0;
        for (Document document : documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId())) {
            List<Finding> decided = findings.findByDocumentIdAndTenantId(document.id(), pkg.tenantId()).stream()
                    .filter(ReviewDecidedFootprint::decidedInReview).toList();
            if (decided.isEmpty()) continue;
            List<Finding> needText = decided.stream().filter(ReviewDecidedFootprint::kindHangsOnText).toList();
            Map<FindingId, ReviewFoundText> texts = needText.isEmpty() || foundText == null ? Map.of()
                    : foundText.read(document, needText);
            for (Finding finding : decided) {
                if (trueReview(finding, texts)) trueReview++;
                else systemReview++;
            }
        }
        // The field check held for a person is readable by definition (the values are printed): system review.
        if (fieldCheckDecided != null && fieldCheckDecided.test(pkg.tenantId(), pkg.id())) systemReview++;
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("decidedBy", decidedBy.value().toString());
        about.put("outcome", outcome.name());
        about.put("trueReview", trueReview);
        about.put("systemReview", systemReview);
        about.put("itemsDecided", trueReview + systemReview);
        recorder.record(pkg, FootprintEvent.Kind.REVIEW_DECIDED, about);
    }

    /** An item a person decided after it was held for Review (task 0294 keeps why it was held with the decision). */
    static boolean decidedInReview(Finding finding) {
        FindingDecision decision = finding.decision();
        return decision != null && !decision.automatic() && decision.heldReason() != null;
    }

    static ReviewKind kindOf(Finding finding, ReviewFoundText text) {
        return ReviewKind.of(reasonCode(finding), FocusedReviewService.pageCheckReason(finding),
                finding.origin().paths().stream().map(Enum::name).toList(), text);
    }

    private static String reasonCode(Finding finding) {
        return finding.placement() == null ? null : finding.placement().reason();
    }

    /**
     * Whether the item's kind depends on the text at its place (a label with nothing read after it, no vision reading,
     * not an unreadable page): only for these is the document's text read, once per document.
     */
    static boolean kindHangsOnText(Finding finding) {
        return FocusedReviewService.pageCheckReason(finding) == null && kindOf(finding, null) == ReviewKind.TRUE_REVIEW;
    }

    /**
     * True review only when proven: an unreadable page, or nothing readable at the place as read from the stored text.
     * When that text cannot be read, the item counts as system review (when unsure, system review: {@link ReviewKind}).
     */
    static boolean trueReview(Finding finding, Map<FindingId, ReviewFoundText> texts) {
        if (!kindHangsOnText(finding)) return kindOf(finding, null) == ReviewKind.TRUE_REVIEW;
        ReviewFoundText text = texts.get(finding.id());
        return text != null && kindOf(finding, text) == ReviewKind.TRUE_REVIEW;
    }
}
