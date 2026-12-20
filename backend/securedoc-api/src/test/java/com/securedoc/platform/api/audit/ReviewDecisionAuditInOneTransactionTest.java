package com.securedoc.platform.api.audit;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.controller.FocusedReviewController;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ReviewAlreadyDecidedException;
import com.securedoc.platform.application.port.in.GetReviewPagePreviewQuery;
import com.securedoc.platform.application.port.in.ListReviewItemsQuery;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.review.service.FocusedReviewService;
import com.securedoc.platform.application.review.service.ReviewFoundTextReader;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * P1-B audit sweep, must 1: the review screen's Redact / Keep visible ({@code POST /review-items/{id}/confirm|dismiss})
 * saves the decision and writes its audit row in one transaction. Before, the decision was committed on its own and the
 * audit written after it, so a failed audit insert (full disk, a crash, a broken connection) left a redaction decision
 * that no audit row names.
 *
 * <p>No database: the findings repository keeps a decision only when the transaction around it commits (as Spring Data
 * and JDBC do), or at once when there is none; the transaction manager is Spring's real propagation, counting.
 */
class ReviewDecisionAuditInOneTransactionTest {

    private final TenantId tenant = TenantId.generate();
    private final CountingTransactions transactions = new CountingTransactions(false);
    private final List<Finding> committedDecisions = new ArrayList<>();
    private AuditService audit;
    private FindingRepository findings;
    private Finding finding;
    private FocusedReviewController controller;

    @BeforeEach
    void setUp() {
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(), PackageMetadata.empty());
        Document document = Document.reconstitute(DocumentId.generate(), tenant, pkg.id(), FileName.of("loan.pdf"),
                MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF, Instant.now(),
                DocumentStatus.PROCESSED, List.of(), Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        pkg.completeProcessing();
        finding = Finding.create(tenant, document.id(), EntityType.SSN,
                FindingLocation.withBounds(1, 0, 9, FindingLocation.BoundingBox.of(0.1, 0.2, 0.3, 0.04)),
                Confidence.of(0.62), DetectorSource.of("test"));

        findings = mock(FindingRepository.class);
        DocumentRepository documents = mock(DocumentRepository.class);
        PackageRepository packages = mock(PackageRepository.class);
        audit = mock(AuditService.class);
        when(findings.findByIdAndTenantId(finding.id(), tenant)).thenReturn(Optional.of(finding));
        // Another finding is still open, so the case stays in review (the dispatch path is not what this test is about).
        Finding other = Finding.create(tenant, document.id(), EntityType.SSN,
                FindingLocation.withBounds(1, 0, 9, FindingLocation.BoundingBox.of(0.5, 0.5, 0.1, 0.04)),
                Confidence.of(0.62), DetectorSource.of("test"));
        when(findings.findByDocumentIdAndTenantId(any(), eq(tenant))).thenReturn(List.of(finding, other));
        when(findings.saveDecisionIfPending(any())).thenAnswer(call -> {
            Finding decided = call.getArgument(0);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { committedDecisions.add(decided); }
                });
            } else {
                committedDecisions.add(decided);
            }
            return true;
        });
        when(documents.findByIdAndTenantId(document.id(), tenant)).thenReturn(Optional.of(document));
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        when(packages.changeStatus(any(), any())).thenReturn(true);
        FocusedReviewService service = new FocusedReviewService(packages, documents, findings,
                mock(TenantRedactionPolicyRepository.class), mock(PackageProcessingDispatcher.class), audit,
                mock(ReviewFoundTextReader.class));
        controller = new FocusedReviewController(mock(ListReviewItemsQuery.class), service,
                mock(GetReviewPagePreviewQuery.class), context(), transactions);
    }

    @Test
    void whenTheDecisionsAuditCannotBeWrittenTheDecisionIsNotKept() {
        doThrow(new IllegalStateException("audit insert failed")).when(audit).recordSuccess(eq(tenant), any(),
                eq(AuditAction.FINDING_DISMISSED), anyString(), anyString(), any(PackageId.class), any(), anyString());

        assertThrows(IllegalStateException.class, () -> controller.dismiss(finding.id().toString(),
                new FocusedReviewController.DismissRequest("not personal", null), new MockHttpServletRequest()));

        assertTrue(committedDecisions.isEmpty(), "a decision with no audit row is never kept");
        assertEquals(1, transactions.rollbacks);
        assertEquals(0, transactions.commits);
    }

    @Test
    void whenTheRedactAuditCannotBeWrittenTheRedactIsNotKept() {
        doThrow(new IllegalStateException("audit insert failed")).when(audit).recordSuccess(eq(tenant), any(),
                eq(AuditAction.FINDING_CONFIRMED), anyString(), anyString(), any(PackageId.class), any(), anyString());

        assertThrows(IllegalStateException.class, () -> controller.confirm(finding.id().toString(),
                new FocusedReviewController.ConfirmRequest(null, null), new MockHttpServletRequest()));

        assertTrue(committedDecisions.isEmpty());
        assertEquals(1, transactions.rollbacks);
    }

    @Test
    void aDecisionAndItsAuditAreKeptTogether() {
        controller.dismiss(finding.id().toString(), new FocusedReviewController.DismissRequest("not personal", null),
                new MockHttpServletRequest());

        assertEquals(List.of(finding), committedDecisions);
        assertEquals(1, transactions.commits);
        verify(audit).recordSuccess(eq(tenant), any(), eq(AuditAction.FINDING_DISMISSED), eq("Finding"),
                eq(finding.id().toString()), any(PackageId.class), any(), anyString());
    }

    @Test
    void twoReviewersMeetingAtCommitGiveTheAlreadyDecidedCode() {
        // As the page check does (ReviewPageCheckController): a save that meets another one when the transaction
        // commits is "already decided by someone else", never a 500.
        CountingTransactions meetsAnother = new CountingTransactions(true);
        FocusedReviewService service = new FocusedReviewService(mock(PackageRepository.class), mock(DocumentRepository.class),
                findings, mock(TenantRedactionPolicyRepository.class), mock(PackageProcessingDispatcher.class), audit,
                mock(ReviewFoundTextReader.class));
        FocusedReviewService spy = spy(service);
        doReturn(new com.securedoc.platform.application.review.result.ResolveReviewItemResult(finding.id(),
                PackageId.generate(), finding.status(), false)).when(spy).execute(any());
        FocusedReviewController racing = new FocusedReviewController(mock(ListReviewItemsQuery.class), spy,
                mock(GetReviewPagePreviewQuery.class), context(), meetsAnother);

        ReviewAlreadyDecidedException ex = assertThrows(ReviewAlreadyDecidedException.class, () -> racing.dismiss(
                finding.id().toString(), new FocusedReviewController.DismissRequest(null, null), new MockHttpServletRequest()));
        assertEquals(ReviewAlreadyDecidedException.ERROR_CODE, ex.errorCode());
    }

    /** Spring's real propagation and synchronization; counts, and can fail its commit as a row met at commit does. */
    static final class CountingTransactions extends AbstractPlatformTransactionManager {
        private final boolean commitMeetsAnother;
        int commits;
        int rollbacks;

        CountingTransactions(boolean commitMeetsAnother) { this.commitMeetsAnother = commitMeetsAnother; }

        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected boolean isExistingTransaction(Object transaction) {
            return TransactionSynchronizationManager.isActualTransactionActive();
        }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { }
        @Override protected void doCommit(DefaultTransactionStatus status) {
            if (commitMeetsAnother) throw new OptimisticLockingFailureException("row changed meanwhile");
            commits++;
        }
        @Override protected void doRollback(DefaultTransactionStatus status) { rollbacks++; }
    }

    private RequestContextResolver context() {
        RequestContextResolver context = mock(RequestContextResolver.class);
        AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenant, "reviewer",
                Set.of("REVIEWER"));
        when(context.resolvePrincipal(any(HttpServletRequest.class))).thenReturn(principal);
        when(context.resolveCorrelationId(any(HttpServletRequest.class))).thenReturn(CorrelationId.generate());
        return context;
    }
}
