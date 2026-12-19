package com.securedoc.platform.application.redact;

import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.redaction.command.RedactDocumentCommand;
import com.securedoc.platform.application.redaction.result.RedactDocumentResult;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.find.FindResult.Seen;
import com.securedoc.platform.domain.find.FindResult.Source;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Redact covers what Find said to cover: a Find cover with no cover left stops the document before anything is built. */
class RedactorTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final DocumentId DOCUMENT = DocumentId.generate();
    private static final RedactDocumentCommand CASE_DOCUMENT = RedactDocumentCommand.of(DOCUMENT, PackageId.generate(),
            TENANT, CorrelationId.generate());
    private static final BoundingBox SSN_BOX = BoundingBox.of(0.1, 0.2, 0.2, 0.02);
    private static final BoundingBox DOB_BOX = BoundingBox.of(0.1, 0.4, 0.15, 0.02);

    private final List<Finding> saved = new ArrayList<>();
    private int redacted;
    private int checked;

    private final RedactDocumentUseCase service = new RedactDocumentUseCase() {
        @Override
        public RedactDocumentResult execute(RedactDocumentCommand command) {
            redacted++;
            return null;
        }

        @Override
        public boolean checkBeforeReview(RedactDocumentCommand command) {
            checked++;
            return false;
        }
    };

    private final FindingRepository findings = new FindingRepository() {
        @Override public void save(Finding finding) { saved.add(finding); }
        @Override public void saveAll(List<Finding> all) { saved.addAll(all); }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenant) { return Optional.empty(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId document, TenantId tenant) {
            return List.copyOf(saved);
        }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId document, TenantId tenant) { saved.clear(); }
    };

    private final Redactor redactor = new Redactor(service, findings);

    @Test
    void everyFindCoverStillCoveredRedactsAsToday() {
        saved.add(confirmed(EntityType.SSN, 1, SSN_BOX));
        saved.add(confirmed(EntityType.DATE_OF_BIRTH, 2, DOB_BOX));
        saved.add(confirmed(EntityType.CREDIT_CARD_NUMBER, 2, BoundingBox.of(0.5, 0.5, 0.2, 0.02)));
        redactor.redact(CASE_DOCUMENT, found(cover(EntityType.SSN, 1, SSN_BOX), cover(EntityType.DATE_OF_BIRTH, 2, DOB_BOX),
                visible(EntityType.SSN, 2)));
        assertEquals(1, redacted, "a cover more than Find's (the final check, a person) is allowed");
        redactor.checkBeforeReview(CASE_DOCUMENT, found(cover(EntityType.SSN, 1, SSN_BOX)));
        assertEquals(1, checked);
    }

    @Test
    void aFindCoverWithNoCoverLeftStopsTheDocumentAndBuildsNothing() {
        saved.add(confirmed(EntityType.SSN, 1, SSN_BOX));
        FindResult found = found(cover(EntityType.SSN, 1, SSN_BOX), cover(EntityType.DATE_OF_BIRTH, 2, DOB_BOX));
        TechnicalDependencyException stop = assertThrows(TechnicalDependencyException.class,
                () -> redactor.redact(CASE_DOCUMENT, found));
        assertEquals(TechnicalFailureCode.REDACTION_TARGETS_NOT_APPLIED, stop.failureCode());
        assertTrue(stop.getMessage().contains("DATE_OF_BIRTH page 2"), stop.getMessage());
        assertThrows(TechnicalDependencyException.class, () -> redactor.checkBeforeReview(CASE_DOCUMENT, found));
        assertEquals(0, redacted + checked, "nothing is built");
    }

    @Test
    void oneFindingCoversOneFindCoverOnly() {
        saved.add(confirmed(EntityType.SSN, 1, SSN_BOX));
        assertEquals(Map.of("SSN page 1", 1), Redactor.missing(
                found(cover(EntityType.SSN, 1, SSN_BOX), cover(EntityType.SSN, 1, SSN_BOX)), saved));
    }

    @Test
    void aCoverAPersonTookOffIsAccountedForButOneStillWaitingIsNot() {
        Finding waiting = finding(EntityType.SSN, 1, SSN_BOX);
        Finding removedByAPerson = confirmed(EntityType.DATE_OF_BIRTH, 2, DOB_BOX);
        removedByAPerson.override(ActorId.generate(), "removed by the reviewer");
        saved.add(waiting);
        saved.add(removedByAPerson);
        assertEquals(Map.of("SSN page 1", 1), Redactor.missing(found(cover(EntityType.SSN, 1, SSN_BOX),
                cover(EntityType.DATE_OF_BIRTH, 2, DOB_BOX)), saved), "a DETECTED finding covers nothing yet");
    }

    @Test
    void aCoverAPersonMovedIsStillItsCover() {
        Finding moved = confirmed(EntityType.SSN, 1, SSN_BOX);
        moved.placeByPerson(BoundingBox.of(0.12, 0.21, 0.2, 0.02), ActorId.generate(), java.time.Instant.now());
        saved.add(moved);
        assertEquals(Map.of(), Redactor.missing(found(cover(EntityType.SSN, 1, SSN_BOX)), saved));
        assertEquals(Map.of("SSN page 2", 1), Redactor.missing(found(cover(EntityType.SSN, 2, SSN_BOX)), saved),
                "a moved cover stays on its own page");
    }

    @Test
    void anotherDocumentsResultIsRefused() {
        FindResult other = new FindResult(DocumentId.generate(), "1", Map.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> redactor.redact(CASE_DOCUMENT, other));
        assertEquals(0, redacted);
    }

    @Test
    void theStopNamesKindsAndPagesNeverAValue() {
        FindResult found = found(cover(EntityType.SSN, 3, SSN_BOX));
        String message = assertThrows(TechnicalDependencyException.class, () -> redactor.redact(CASE_DOCUMENT, found))
                .getMessage();
        assertFalse(message.matches(".*\\d{4,}.*"), message);
    }

    private static FindResult found(Seen... seen) {
        return new FindResult(DOCUMENT, "1", Map.of(), List.of(seen));
    }

    private static Seen cover(EntityType kind, int page, BoundingBox box) {
        return new Seen(page, kind, box, Outcome.COVER, null, Source.RULE, false);
    }

    private static Seen visible(EntityType kind, int page) {
        return new Seen(page, kind, null, Outcome.VISIBLE, "OTHER_LABEL_CLAIMS", Source.RULE, false);
    }

    private static Finding confirmed(EntityType kind, int page, BoundingBox box) {
        Finding finding = finding(kind, page, box);
        finding.confirm(ActorId.generate(), "test");
        return finding;
    }

    private static Finding finding(EntityType kind, int page, BoundingBox box) {
        return Finding.create(TENANT, DOCUMENT, kind, FindingLocation.withBounds(page, 0, 9, box), Confidence.of(0.95),
                new DetectorSource("rules", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()));
    }
}
