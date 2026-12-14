package com.securedoc.platform.application.review.service;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ReviewTaskRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.review.command.DismissFindingCommand;
import com.securedoc.platform.application.review.command.ResolveReviewItemCommand;
import com.securedoc.platform.application.review.model.ReviewResolution;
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
import com.securedoc.platform.domain.identity.ReviewTaskId;
import com.securedoc.platform.domain.review.ReviewStatus;
import com.securedoc.platform.domain.review.ReviewTask;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task 0258 (round 10 Review safety rule, owner 6 Dec 09:06; U6): a finding the AI couldn't place is never kept visible in
 * one click: the reviewer draws a box, or ticks "I checked, there is no &lt;kind&gt; here", recorded with their name. An
 * adjusted box is audited with its position only, never the value.
 */
class Task0258ReviewSafetyTest {

    private final TenantId tenant = TenantId.generate();
    private final ActorId reviewer = ActorId.generate();
    private final DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, reviewer,
            PackageMetadata.empty());
    private final Document document = Document.reconstitute(DocumentId.generate(), tenant, pkg.id(),
            FileName.of("form.pdf"), MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF,
            Instant.now(), DocumentStatus.REDACTING, List.of(), Instant.now());
    private final List<Finding> stored = new ArrayList<>();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final FindingRepository findings = mock(FindingRepository.class);
    private final PackageProcessingDispatcher dispatcher = mock(PackageProcessingDispatcher.class);
    private FocusedReviewService service;
    private Finding placed;
    private Finding unplaced;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(pkg, "status", PackageStatus.PENDING_REVIEW);
        placed = finding(EntityType.SSN, FindingLocation.withBounds(1, 10, 21,
                FindingLocation.BoundingBox.of(0.1, 0.2, 0.2, 0.03)));
        unplaced = finding(EntityType.DATE_OF_BIRTH, FindingLocation.unlocated(1));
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
                dispatcher, new AuditService(audits::add), mock(ReviewFoundTextReader.class));
    }

    @Test
    void anUnplacedFindingIsNeverKeptVisibleWithoutTheTick() {
        ValidationException refused = assertThrows(ValidationException.class,
                () -> service.execute(keep(unplaced, false)));
        assertEquals(LvErrorCode.REV_004, refused.lvCode());
        assertEquals(FindingStatus.DETECTED, unplaced.status());
        assertTrue(audits.isEmpty(), "a refused decision leaves no audit row");
    }

    @Test
    void theTickKeepsItVisibleAndIsAuditedWithTheReviewersName() {
        service.execute(keep(unplaced, true));
        assertEquals(FindingStatus.DISMISSED, unplaced.status());
        AuditRecord row = only(AuditAction.FINDING_DISMISSED);
        assertEquals(reviewer, row.actorId(), "the person who ticked it");
        assertTrue(row.detail().contains("checked, no value of this type on the page"), row.detail());
        assertTrue(row.detail().contains("DATE_OF_BIRTH"), row.detail());
    }

    @Test
    void aPlacedFindingIsKeptVisibleAsBeforeAndTheTickChangesNothingForIt() {
        service.execute(keep(placed, false));
        assertEquals(FindingStatus.DISMISSED, placed.status());
        assertTrue(only(AuditAction.FINDING_DISMISSED).detail().startsWith("Focused review dismissed finding"));
    }

    @Test
    void drawingTheBoxRedactsItAsBefore() {
        service.execute(redact(unplaced, 0.40, 0.30, 0.20, 0.03));
        assertEquals(FindingStatus.CONFIRMED, unplaced.status());
    }

    @Test
    void anAdjustedBoxIsAuditedWithItsPositionOnlyNeverTheValue() {
        service.execute(redact(placed, 0.12, 0.21, 0.25, 0.04));
        assertEquals(FindingStatus.CONFIRMED, placed.status());
        AuditRecord moved = only(AuditAction.FINDING_BOUNDING_BOX_UPDATED);
        assertEquals(reviewer, moved.actorId());
        assertEquals("Box adjusted during focused review: page=1, left=0.1200, top=0.2100, width=0.2500, height=0.0400",
                moved.detail());
    }

    @Test
    void theOlderTaskRouteRefusesToKeepAnUnplacedFindingVisible() {
        ReviewTask task = ReviewTask.reconstitute(ReviewTaskId.generate(), tenant, pkg.id(), Instant.now(),
                ReviewStatus.IN_PROGRESS, reviewer, List.of(), Instant.now());
        ReviewTaskRepository tasks = mock(ReviewTaskRepository.class);
        when(tasks.findByIdAndTenantId(task.id(), tenant)).thenReturn(Optional.of(task));
        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findByIdAndTenantId(document.id(), tenant)).thenReturn(Optional.of(document));
        FindingReviewService older = new FindingReviewService(findings, tasks, documents, new AuditService(audits::add));

        ValidationException refused = assertThrows(ValidationException.class, () -> older.execute(DismissFindingCommand.of(
                unplaced.id(), task.id(), tenant, reviewer, "not sensitive", CorrelationId.generate())));
        assertEquals(LvErrorCode.REV_004, refused.lvCode());
        assertEquals(FindingStatus.DETECTED, unplaced.status());
        assertTrue(audits.isEmpty());

        older.execute(DismissFindingCommand.of(placed.id(), task.id(), tenant, reviewer, "not sensitive", CorrelationId.generate()));
        assertEquals(FindingStatus.DISMISSED, placed.status(), "a placed finding is kept visible as before");
    }

    @Test
    void theSameBoxSentAgainIsNotAnAdjustment() {
        service.execute(redact(placed, 0.1, 0.2, 0.2, 0.03));
        assertTrue(audits.stream().noneMatch(a -> a.action() == AuditAction.FINDING_BOUNDING_BOX_UPDATED));
    }

    private AuditRecord only(AuditAction action) {
        List<AuditRecord> rows = audits.stream().filter(a -> a.action() == action).toList();
        assertEquals(1, rows.size(), action.name());
        return rows.get(0);
    }

    private ResolveReviewItemCommand keep(Finding finding, boolean checked) {
        return new ResolveReviewItemCommand(finding.id(), tenant, reviewer, ReviewResolution.DISMISS, null,
                null, null, null, null, CorrelationId.generate(), checked);
    }

    private ResolveReviewItemCommand redact(Finding finding, double left, double top, double width, double height) {
        return new ResolveReviewItemCommand(finding.id(), tenant, reviewer, ReviewResolution.CONFIRM, null,
                left, top, width, height, CorrelationId.generate());
    }

    private Finding finding(EntityType kind, FindingLocation location) {
        Finding finding = Finding.create(tenant, document.id(), kind, location, Confidence.of(0.9),
                new DetectorSource("local-rule-based", "1.8.0"));
        stored.add(finding);
        return finding;
    }
}
