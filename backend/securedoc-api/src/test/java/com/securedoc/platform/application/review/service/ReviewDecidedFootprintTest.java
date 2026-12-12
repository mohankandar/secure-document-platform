package com.securedoc.platform.application.review.service;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.footprint.CaseFootprintRecorder;
import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRejectionRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.review.command.ResolveReviewItemCommand;
import com.securedoc.platform.application.review.model.ReviewResolution;
import com.securedoc.platform.application.review.result.ReviewFoundText;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task 0311: the case's REVIEW_DECIDED footprint row: written when a person ends the case's Review (it goes on, or it is
 * rejected), with the true and system review counts worked out from the decided items, in the same transaction as the
 * case leaving Review.
 */
class ReviewDecidedFootprintTest {
    private final TenantId tenant = TenantId.generate();
    private final ActorId reviewer = ActorId.generate();
    private final List<FootprintEvent> written = new ArrayList<>();
    private final CaseFootprintRecorder recorder = new CaseFootprintRecorder(written::add, null,
            Clock.fixed(Instant.parse("2026-12-11T17:00:00Z"), ZoneOffset.UTC));
    private final FindingRepository findings = mock(FindingRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final PackageRepository packages = mock(PackageRepository.class);
    private final ReviewFoundTextReader texts = mock(ReviewFoundTextReader.class);
    private DocumentPackage pkg;
    private Document document;

    @BeforeEach
    void setUp() {
        pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(), PackageMetadata.empty());
        document = Document.reconstitute(DocumentId.generate(), tenant, pkg.id(), FileName.of("contract.pdf"),
                MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF, Instant.now(),
                DocumentStatus.PROCESSED, List.of(), Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        pkg.completeProcessing();
        when(documents.findByPackageIdAndTenantId(pkg.id(), tenant)).thenReturn(List.of(document));
        when(documents.findByIdAndTenantId(document.id(), tenant)).thenReturn(Optional.of(document));
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
    }

    private Finding finding(EntityType type, String placementReason) {
        Finding f = Finding.create(tenant, document.id(), type,
                FindingLocation.withBounds(1, 0, 9, FindingLocation.BoundingBox.of(0.1, 0.2, 0.3, 0.04)),
                Confidence.of(0.62), DetectorSource.of("test"));
        if (placementReason != null) {
            f.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.OCR, FindingPlacement.Method.PATTERN,
                    FindingPlacement.How.LABEL_FIELD_AREA, placementReason));
        }
        return f;
    }

    /** Held for a person, then decided by one (task 0294 notes why it was held). */
    private Finding decidedInReview(Finding f) {
        f.noteHeldReason("LOW_CONFIDENCE");
        f.dismiss(reviewer, null);
        return f;
    }

    private ReviewDecidedFootprint footprint(boolean fieldCheckDecided) {
        return new ReviewDecidedFootprint(recorder, documents, findings, texts, (t, p) -> fieldCheckDecided);
    }

    @Test
    void theCountsSplitTrueFromSystemReviewAndLeaveOutWhatNoPersonDecided() {
        Finding readable = decidedInReview(finding(EntityType.SSN, FindingPlacement.KIND_UNSURE));
        Finding blankAfterLabel = decidedInReview(finding(EntityType.SSN, FindingPlacement.UNREADABLE_AFTER_LABEL));
        Finding digitsAfterLabel = decidedInReview(finding(EntityType.DATE_OF_BIRTH, FindingPlacement.UNREADABLE_AFTER_LABEL));
        Finding textNotRead = decidedInReview(finding(EntityType.CREDIT_CARD_NUMBER, FindingPlacement.LABEL_WITHOUT_VALUE));
        Finding automatic = finding(EntityType.SSN, null);
        automatic.confirmAutomatically("CONFIDENCE_POLICY", null); // never held for a person: not a Review item
        Finding open = finding(EntityType.SSN, null); // still waiting: not counted
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant))
                .thenReturn(List.of(readable, blankAfterLabel, digitsAfterLabel, textNotRead, automatic, open));
        // The stored text is read once, for the three items whose kind hangs on it; the fourth's cannot be read.
        when(texts.read(eq(document), anyList())).thenReturn(Map.of(
                blankAfterLabel.id(), new ReviewFoundText(" - ", "", ""),
                digitsAfterLabel.id(), new ReviewFoundText("04/12/1961", "", "")));

        footprint(true).record(pkg, reviewer, ReviewDecidedFootprint.Outcome.APPROVED);

        FootprintEvent row = written.getFirst();
        assertEquals(FootprintEvent.Kind.REVIEW_DECIDED, row.kind());
        assertEquals(pkg.id().value(), row.packageId());
        assertEquals(reviewer.value().toString(), row.about().get("decidedBy"));
        assertEquals("APPROVED", row.about().get("outcome"));
        // True: nothing readable after the label. System: the readable one, the dates' digits, the text no one could
        // read back (when unsure, system review) and the field check a person decided.
        assertEquals(1, row.about().get("trueReview"));
        assertEquals(4, row.about().get("systemReview"));
        assertEquals(5, row.about().get("itemsDecided"));
        verify(texts).read(eq(document), eq(List.of(blankAfterLabel, digitsAfterLabel, textNotRead)));
    }

    @Test
    void noItemNeedsTheTextSoItIsNotRead() {
        Finding readable = decidedInReview(finding(EntityType.SSN, FindingPlacement.KIND_UNSURE));
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant)).thenReturn(List.of(readable));

        footprint(false).record(pkg, reviewer, ReviewDecidedFootprint.Outcome.REJECTED);

        assertEquals(Map.of("decidedBy", reviewer.value().toString(), "outcome", "REJECTED", "trueReview", 0,
                "systemReview", 1, "itemsDecided", 1), written.getFirst().about());
        verify(texts, never()).read(any(), anyList());
    }

    private FocusedReviewService focused(AtomicInteger transactions) {
        return new FocusedReviewService(packages, documents, findings, mock(TenantRedactionPolicyRepository.class),
                mock(PackageProcessingDispatcher.class), new AuditService(r -> { }), texts)
                .withFootprint(footprint(false), work -> {
                    transactions.incrementAndGet();
                    work.run();
                });
    }

    private ResolveReviewItemCommand dismiss(FindingId id) {
        return new ResolveReviewItemCommand(id, tenant, reviewer, ReviewResolution.DISMISS, null, null, null, null, null,
                CorrelationId.generate());
    }

    @Test
    void theLastDecisionWritesTheRowWithTheCaseLeavingReviewInOneTransaction() {
        Finding last = finding(EntityType.SSN, FindingPlacement.KIND_UNSURE);
        when(findings.findByIdAndTenantId(last.id(), tenant)).thenReturn(Optional.of(last));
        when(findings.saveDecisionIfPending(any())).thenReturn(true);
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant)).thenReturn(List.of(last));
        when(packages.changeStatus(any(), any())).thenReturn(true);
        AtomicInteger transactions = new AtomicInteger();

        focused(transactions).execute(dismiss(last.id()));

        assertEquals(1, transactions.get());
        assertEquals(1, written.size());
        assertEquals("APPROVED", written.getFirst().about().get("outcome"));
        assertEquals(1, written.getFirst().about().get("systemReview"));
    }

    @Test
    void aDecisionWithItemsStillOpenWritesNoRow() {
        Finding decided = finding(EntityType.SSN, FindingPlacement.KIND_UNSURE);
        Finding stillOpen = finding(EntityType.DATE_OF_BIRTH, FindingPlacement.KIND_UNSURE);
        when(findings.findByIdAndTenantId(decided.id(), tenant)).thenReturn(Optional.of(decided));
        when(findings.saveDecisionIfPending(any())).thenReturn(true);
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant)).thenReturn(List.of(decided, stillOpen));
        AtomicInteger transactions = new AtomicInteger();

        focused(transactions).execute(dismiss(decided.id()));

        assertEquals(0, transactions.get());
        assertTrue(written.isEmpty());
    }

    @Test
    void aCaseRejectedMeanwhileGetsNoApprovedRow() {
        Finding last = finding(EntityType.SSN, FindingPlacement.KIND_UNSURE);
        when(findings.findByIdAndTenantId(last.id(), tenant)).thenReturn(Optional.of(last));
        when(findings.saveDecisionIfPending(any())).thenReturn(true);
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant)).thenReturn(List.of(last));
        when(packages.changeStatus(any(), any())).thenReturn(false); // rejected by someone else meanwhile

        assertThrows(ValidationException.class, () -> focused(new AtomicInteger()).execute(dismiss(last.id())));

        assertTrue(written.isEmpty());
    }

    @Test
    void aRejectionWritesItsRowWithTheStepItWasRejectedAt() {
        when(packages.changeStatus(any(), any())).thenReturn(true);
        PackageLifecycleService lifecycle = mock(PackageLifecycleService.class);
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant)).thenReturn(List.of());
        RejectCaseService reject = new RejectCaseService(packages, mock(PackageRejectionRepository.class), lifecycle,
                mock(PipelineJobRepository.class), new AuditService(r -> { })).withFootprint(footprint(false));

        reject.reject(pkg.id(), tenant, reviewer, CorrelationId.generate(), RejectCaseService.Step.REVIEW,
                com.securedoc.platform.domain.review.RejectionReason.values()[0].code().code());

        assertEquals(PackageStatus.REJECTED, pkg.status());
        assertEquals("REJECTED", written.getFirst().about().get("outcome"));
        assertEquals(0, written.getFirst().about().get("itemsDecided"));
    }
}
