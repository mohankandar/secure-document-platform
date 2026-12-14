package com.securedoc.platform.application.review.service;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.LabelSpellingStore;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.review.command.ResolveReviewItemCommand;
import com.securedoc.platform.application.review.model.ReviewResolution;
import com.securedoc.platform.application.service.AuditService;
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
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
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
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task 0168 part 3a (owner 2 Dec 08:10): a reviewer's Redact on a proposal whose label the rules do not know counts its
 * document for that label's normalised spelling, per entity. Keep visible does not count, nor does an item with no
 * label read or another reason; a failure to count never fails the decision.
 */
class LabelSpellingCountOnRedactTest {

    private final TenantId tenant = TenantId.generate();
    private final ActorId reviewer = ActorId.generate();
    private final DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, reviewer,
            PackageMetadata.empty());
    private final Document document = Document.reconstitute(DocumentId.generate(), tenant, pkg.id(),
            FileName.of("id.pdf"), MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF,
            Instant.now(), DocumentStatus.REDACTING, List.of(), Instant.now());
    private final List<Finding> stored = new ArrayList<>();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final FindingRepository findings = mock(FindingRepository.class);
    private final LabelSpellingStore spellings = mock(LabelSpellingStore.class);
    private FocusedReviewService service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(pkg, "status", PackageStatus.PENDING_REVIEW);
        when(findings.findByIdAndTenantId(any(), any())).thenAnswer(call -> stored.stream()
                .filter(f -> f.id().equals(call.getArgument(0))).findFirst());
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant)).thenAnswer(call -> List.copyOf(stored));
        when(findings.saveDecisionIfPending(any())).thenReturn(true);
        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findByIdAndTenantId(document.id(), tenant)).thenReturn(Optional.of(document));
        when(documents.findByPackageIdAndTenantId(pkg.id(), tenant)).thenReturn(List.of(document));
        PackageRepository packages = mock(PackageRepository.class);
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        when(packages.changeStatus(any(), any())).thenReturn(true);
        service = new FocusedReviewService(packages, documents, findings, mock(TenantRedactionPolicyRepository.class),
                mock(PackageProcessingDispatcher.class), new AuditService(audits::add), mock(ReviewFoundTextReader.class))
                .withLabelSpellings(spellings);
    }

    @Test
    void redactCountsTheNormalisedSpellingForItsDocument() {
        Finding dob = proposal(FindingPlacement.LABEL_NOT_RECOGNISED, "D.O.B.:");
        Finding page = proposal(FindingPlacement.LABELS_NOT_RECOGNISED_ON_PAGE, "Birth Dt Code");
        service.execute(decide(dob, ReviewResolution.CONFIRM));
        service.execute(decide(page, ReviewResolution.CONFIRM));
        verify(spellings).countRedact(eq(tenant), eq(EntityType.DATE_OF_BIRTH), eq("d o b"), eq(document.id()), any());
        verify(spellings).countRedact(eq(tenant), eq(EntityType.DATE_OF_BIRTH), eq("birth dt code"), eq(document.id()),
                any());
    }

    @Test
    void keepVisibleNoLabelReadAndOtherReasonsCountNothing() {
        Finding kept = proposal(FindingPlacement.LABEL_NOT_RECOGNISED, "DOB:");
        Finding noLabel = proposal(FindingPlacement.LABEL_NOT_RECOGNISED, null);
        Finding other = proposal("CHARACTERS_UNSURE", "DOB:");
        service.execute(decide(kept, ReviewResolution.DISMISS));
        service.execute(decide(noLabel, ReviewResolution.CONFIRM));
        service.execute(decide(other, ReviewResolution.CONFIRM));
        verify(spellings, never()).countRedact(any(), any(), any(), any(), any());
    }

    @Test
    void aFailureToCountNeverFailsTheDecision() {
        when(spellings.countRedact(any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("down"));
        Finding dob = proposal(FindingPlacement.LABEL_NOT_RECOGNISED, "DOB:");
        service.execute(decide(dob, ReviewResolution.CONFIRM));
        assertEquals(FindingStatus.CONFIRMED, dob.status());
    }

    private Finding proposal(String reason, String labelWords) {
        Finding finding = Finding.create(tenant, document.id(), EntityType.DATE_OF_BIRTH,
                FindingLocation.withBounds(1, 0, 0, FindingLocation.BoundingBox.of(0.4, 0.3, 0.08, 0.012)),
                Confidence.of(0.75), new DetectorSource("vision", "1"));
        finding.applyPlacement(new FindingPlacement(FindingPlacement.Reader.VISION, FindingPlacement.Method.AI_MODEL,
                FindingPlacement.How.MODEL_BOX, reason, null, null, labelWords));
        stored.add(finding);
        return finding;
    }

    private ResolveReviewItemCommand decide(Finding finding, ReviewResolution resolution) {
        return new ResolveReviewItemCommand(finding.id(), tenant, reviewer, resolution, null, null, null, null, null,
                CorrelationId.generate());
    }
}
