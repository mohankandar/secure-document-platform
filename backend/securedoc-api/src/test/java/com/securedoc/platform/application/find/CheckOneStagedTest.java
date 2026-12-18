package com.securedoc.platform.application.find;

import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.result.DetectSensitiveDataResult;
import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.find.FindResult.Source;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A staged search (page batches on their own jobs, then one completion that weighs the vision pages) gives the same
 * FindResult as the whole document searched at once. The search here is a stand-in that records what a reader would.
 */
class CheckOneStagedTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final DocumentId DOCUMENT = DocumentId.generate();
    private static final PackageId CASE = PackageId.generate();
    private static final PageBatch PAGES_1_2 = new PageBatch(UUID.randomUUID(), 1, 2);
    private static final PageBatch PAGES_3_4 = new PageBatch(UUID.randomUUID(), 3, 4);
    private static final PageBatch VISION_3 = new PageBatch(UUID.randomUUID(), 3, 3);

    private final MapFindParts parts = new MapFindParts();
    private boolean failBatch;

    /** Page 1: a rules drop of an on kind; page 3: one of an off kind; the vision page: an item left visible. */
    private final DetectSensitiveDataUseCase search = new DetectSensitiveDataUseCase() {
        @Override
        public DetectSensitiveDataResult execute(DetectSensitiveDataCommand command) {
            rules(PAGES_1_2);
            rules(PAGES_3_4);
            vision();
            return null;
        }

        @Override
        public void detectBatch(PageBatchCommand command) {
            rules(command.batch());
            if (failBatch) throw new IllegalStateException("the batch failed");
        }

        @Override
        public DetectSensitiveDataResult completeFromBatches(DetectSensitiveDataCommand command, List<PageBatch> batches,
                                                             List<PageBatch> visionPages) {
            vision();
            return null;
        }

        private void rules(PageBatch batch) {
            if (batch.covers(1)) FindLog.visible(1, EntityType.SSN, null, Source.RULE, "OTHER_LABEL_CLAIMS");
            if (batch.covers(3)) FindLog.visible(3, EntityType.ITIN, null, Source.RULE, "OTHER_LABEL_CLAIMS");
        }

        private void vision() {
            FindLog.visible(3, EntityType.DATE_OF_BIRTH, BoundingBox.of(0.1, 0.2, 0.1, 0.02), Source.VISION,
                    "NOT_ON_PAGE");
        }
    };

    private final FindingRepository findings = new FindingRepository() {
        @Override public void save(Finding finding) { }
        @Override public void saveAll(List<Finding> all) { }
        @Override public Optional<Finding> findByIdAndTenantId(
                com.securedoc.platform.domain.identity.FindingId id, TenantId tenant) { return Optional.empty(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId document, TenantId tenant) {
            return List.of();
        }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId document, TenantId tenant) { }
    };

    private final TenantRedactionPolicyRepository policies = new TenantRedactionPolicyRepository() {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) {
            return Optional.of(new TenantRedactionPolicy(TENANT, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH),
                    0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now()));
        }
        @Override public void save(TenantRedactionPolicy policy) { }
    };

    private final CheckOne find = new CheckOne(search, findings, policies, parts);

    @Test
    void batchesThenCompletionGiveTheWholeDocumentsResult() {
        FindResult whole = find.run(document());
        find.batch(batch(PAGES_1_2));
        find.batch(batch(PAGES_3_4));
        FindResult staged = find.complete(document(), List.of(PAGES_1_2, PAGES_3_4), List.of(VISION_3));
        assertEquals(whole, staged);
        assertEquals(2, staged.seen().size(), "the off kind (ITIN) is left out: " + staged);
        assertEquals(1, staged.count(EntityType.SSN, Outcome.VISIBLE));
        assertEquals(0, parts.documents(), "the parts are let go once the result is made");
    }

    @Test
    void aBatchRunTwiceCountsOnce() {
        find.batch(batch(PAGES_1_2));
        find.batch(batch(PAGES_1_2));
        find.batch(batch(PAGES_3_4));
        FindResult staged = find.complete(document(), List.of(PAGES_1_2, PAGES_3_4), List.of(VISION_3));
        assertEquals(1, staged.count(EntityType.SSN, Outcome.VISIBLE), staged.toString());
    }

    @Test
    void aFailedBatchKeepsNoPart() {
        failBatch = true;
        assertThrows(IllegalStateException.class, () -> find.batch(batch(PAGES_1_2)));
        assertEquals(0, parts.documents());
    }

    private static DetectSensitiveDataCommand document() {
        return DetectSensitiveDataCommand.of(DOCUMENT, CASE, TENANT, CorrelationId.generate());
    }

    private static PageBatchCommand batch(PageBatch pages) {
        return new PageBatchCommand(pages, DOCUMENT, CASE, TENANT, CorrelationId.generate());
    }
}
