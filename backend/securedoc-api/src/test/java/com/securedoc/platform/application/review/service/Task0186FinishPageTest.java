package com.securedoc.platform.application.review.service;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task 0186 (owner design 1 Dec): "Finish this page" covers what the person was shown as open on one page, with one
 * audit row per value and one for the page; anything that is not an open, placed value of that page is refused and
 * nothing is done (fail closed).
 */
class Task0186FinishPageTest {

    private static final FindingLocation.BoundingBox BOX = FindingLocation.BoundingBox.of(0.1, 0.2, 0.3, 0.04);

    private final TenantId tenant = TenantId.generate();
    private final ActorId reviewer = ActorId.generate();
    private final DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, reviewer, PackageMetadata.empty());
    private final Document document = document();
    private final Document otherDocument = document();
    private final List<Finding> stored = new ArrayList<>();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final FindingRepository findings = mock(FindingRepository.class);
    private final PackageProcessingDispatcher dispatcher = mock(PackageProcessingDispatcher.class);
    private FocusedReviewService service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(pkg, "status", PackageStatus.PENDING_REVIEW);
        when(findings.findByIdAndTenantId(any(), any())).thenAnswer(call -> stored.stream()
                .filter(f -> f.id().equals(call.getArgument(0))).findFirst());
        when(findings.findByDocumentIdAndTenantId(any(), any())).thenAnswer(call -> stored.stream()
                .filter(f -> f.documentId().equals(call.getArgument(0))).toList());
        when(findings.saveDecisionIfPending(any())).thenReturn(true);
        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findByIdAndTenantId(document.id(), tenant)).thenReturn(Optional.of(document));
        when(documents.findByIdAndTenantId(otherDocument.id(), tenant)).thenReturn(Optional.of(otherDocument));
        when(documents.findByPackageIdAndTenantId(pkg.id(), tenant)).thenReturn(List.of(document, otherDocument));
        PackageRepository packages = mock(PackageRepository.class);
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        when(packages.changeStatus(any(), any())).thenReturn(true);
        service = new FocusedReviewService(packages, documents, findings, mock(TenantRedactionPolicyRepository.class),
                dispatcher, new AuditService(audits::add), mock(ReviewFoundTextReader.class));
    }

    @Test
    void theOpenValuesOfThePageAreCoveredEachWithItsOwnAuditRowAndThePageWithOne() {
        Finding a = value(document, 2, EntityType.SSN);
        Finding b = value(document, 2, EntityType.DATE_OF_BIRTH);
        Finding elsewhere = value(document, 3, EntityType.SSN);

        var result = finish(document, 2, a, b);

        assertEquals(2, result.covered());
        assertEquals(0, result.alreadyDecided());
        assertFalse(result.processingResumed(), "page 3 still waits");
        assertEquals(List.of(FindingStatus.CONFIRMED, FindingStatus.CONFIRMED, FindingStatus.DETECTED),
                List.of(a.status(), b.status(), elsewhere.status()));
        List<AuditRecord> confirmed = audits.stream().filter(r -> r.action() == AuditAction.FINDING_CONFIRMED).toList();
        assertEquals(List.of(a.id().toString(), b.id().toString()), confirmed.stream().map(AuditRecord::resourceId).toList());
        assertEquals(List.of("Focused review confirmed finding by finishing the page: type=SSN",
                        "Focused review confirmed finding by finishing the page: type=DATE_OF_BIRTH"),
                confirmed.stream().map(AuditRecord::detail).toList());
        List<AuditRecord> page = audits.stream().filter(r -> r.action() == AuditAction.REVIEW_PAGE_FINISHED).toList();
        assertEquals(1, page.size());
        assertEquals("Page finished in review: document=" + document.id() + ", page=2, covered=2, pagesChecked=0, alreadyDecided=0",
                page.get(0).detail());
        assertTrue(audits.stream().allMatch(r -> r.actorId().equals(reviewer)));
        verify(dispatcher, never()).dispatch(any());
    }

    @Test
    void finishingTheLastOpenPageLetsTheCaseGoOn() {
        Finding a = value(document, 1, EntityType.SSN);

        assertTrue(finish(document, 1, a).processingResumed());
        verify(dispatcher, times(1)).dispatch(any());
        assertEquals(PackageStatus.PROCESSING, pkg.status());
    }

    @Test
    void aValueDecidedMeanwhileIsLeftAsDecidedAndCounted() {
        Finding a = value(document, 2, EntityType.SSN);
        Finding dismissedBefore = value(document, 2, EntityType.SSN);
        dismissedBefore.dismiss(ActorId.generate(), "someone else");
        Finding racing = value(document, 2, EntityType.BANK_ACCOUNT_NUMBER);
        when(findings.saveDecisionIfPending(any())).thenAnswer(call -> !call.getArgument(0).equals(racing));

        var result = finish(document, 2, a, dismissedBefore, racing);

        assertEquals(1, result.covered());
        assertEquals(2, result.alreadyDecided());
        assertEquals(FindingStatus.DISMISSED, dismissedBefore.status());
        assertEquals(1, audits.stream().filter(r -> r.action() == AuditAction.FINDING_CONFIRMED).count(),
                "no audit row for a value this person did not decide");
        assertTrue(audits.stream().anyMatch(r -> r.action() == AuditAction.REVIEW_PAGE_FINISHED
                && r.detail().endsWith("covered=1, pagesChecked=0, alreadyDecided=2")));
    }

    @Test
    void aValueOfAnotherPageOrDocumentIsRefusedAndNothingIsDone() {
        Finding a = value(document, 2, EntityType.SSN);
        Finding otherPage = value(document, 3, EntityType.SSN);
        Finding otherDoc = value(otherDocument, 2, EntityType.SSN);

        assertRefused(LvErrorCode.REV_006, () -> finish(document, 2, a, otherPage));
        assertRefused(LvErrorCode.REV_006, () -> finish(document, 2, a, otherDoc));
        assertNothingDone(a, otherPage, otherDoc);
    }

    @Test
    void aPageToCheckOrAValueWithoutAPlaceIsRefusedAndNothingIsDone() {
        Finding a = value(document, 2, EntityType.SSN);
        Finding pageCheck = Finding.create(tenant, document.id(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(2),
                Confidence.of(0.0), new DetectorSource("vision-page-check", "LV-PRC-002"));
        stored.add(pageCheck);
        Finding unplaced = Finding.create(tenant, document.id(), EntityType.SSN, FindingLocation.textOnly(2, 0, 9),
                Confidence.of(0.6), DetectorSource.of("test"));
        stored.add(unplaced);

        assertRefused(LvErrorCode.REV_004, () -> finish(document, 2, a, pageCheck));
        assertRefused(LvErrorCode.REV_006, () -> finish(document, 2, a, unplaced));
        assertNothingDone(a, pageCheck, unplaced);
    }

    @Test
    void withNothingElseReadableTheAddedPageCheckIsClosedAsNothingReadableAndAudited() {
        Finding a = value(document, 2, EntityType.SSN);
        Finding pageCheck = Finding.create(tenant, document.id(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(2),
                Confidence.of(0.0), new DetectorSource("vision-page-check", "LV-PRC-002"));
        stored.add(pageCheck);

        var result = service.finishPage(document.id(), 2, List.of(a.id(), pageCheck.id()), true, tenant, reviewer,
                CorrelationId.generate());

        assertEquals(1, result.covered());
        assertEquals(1, result.pagesChecked());
        assertTrue(result.processingResumed());
        assertEquals(FindingStatus.CONFIRMED, a.status());
        assertEquals(FindingStatus.DISMISSED, pageCheck.status());
        assertEquals(List.of("Unreadable page checked by hand: document=" + document.id() + ", page=2, boxes=0"),
                audits.stream().filter(r -> r.action() == AuditAction.REVIEW_PAGE_CHECKED).map(AuditRecord::detail).toList());
        assertTrue(audits.stream().anyMatch(r -> r.action() == AuditAction.REVIEW_PAGE_FINISHED
                && r.detail().endsWith("covered=1, pagesChecked=1, alreadyDecided=0")));
    }

    @Test
    void noneOrTooManyValuesAreRefused() {
        assertRefused(LvErrorCode.REV_006, () -> service.finishPage(document.id(), 2, List.of(), tenant, reviewer,
                CorrelationId.generate()));
        assertRefused(LvErrorCode.REV_006, () -> service.finishPage(document.id(), 2,
                Collections.nCopies(501, FindingId.generate()), tenant, reviewer, CorrelationId.generate()));
        assertThrows(NotFoundException.class, () -> service.finishPage(document.id(), 2, List.of(FindingId.generate()),
                tenant, reviewer, CorrelationId.generate()));
        assertTrue(audits.isEmpty());
    }

    @Test
    void onlyWhileTheCaseWaitsInReview() {
        Finding a = value(document, 2, EntityType.SSN);
        for (PackageStatus status : List.of(PackageStatus.REJECTED, PackageStatus.PROCESSING, PackageStatus.COMPLETED)) {
            ReflectionTestUtils.setField(pkg, "status", status);
            assertRefused(LvErrorCode.REV_002, () -> finish(document, 2, a));
        }
        assertNothingDone(a);
    }

    private void assertNothingDone(Finding... values) {
        for (Finding f : values) assertEquals(FindingStatus.DETECTED, f.status(), "nothing was decided");
        verify(findings, never()).saveDecisionIfPending(any());
        assertTrue(audits.isEmpty(), "nothing was audited");
    }

    private FocusedReviewService.FinishPageResult finish(Document on, int page, Finding... values) {
        return service.finishPage(on.id(), page, java.util.Arrays.stream(values).map(Finding::id).toList(), tenant,
                reviewer, CorrelationId.generate());
    }

    private Finding value(Document on, int page, EntityType type) {
        Finding finding = Finding.create(tenant, on.id(), type, FindingLocation.withBounds(page, 0, 9, BOX),
                Confidence.of(0.6), DetectorSource.of("test"));
        stored.add(finding);
        return finding;
    }

    private Document document() {
        return Document.reconstitute(DocumentId.generate(), tenant, pkg.id(), FileName.of("loan.pdf"), MimeType.pdf(), 100,
                Checksum.sha256("d".repeat(64)), DocumentType.PDF, Instant.now(), DocumentStatus.REDACTING, List.of(),
                Instant.now());
    }

    private static void assertRefused(LvErrorCode code, org.junit.jupiter.api.function.Executable call) {
        assertEquals(code, assertThrows(ValidationException.class, call).lvCode());
    }
}
