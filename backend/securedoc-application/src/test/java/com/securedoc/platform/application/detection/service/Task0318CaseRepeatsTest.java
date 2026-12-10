package com.securedoc.platform.application.detection.service;

import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.fingerprint.Fingerprinter;
import com.documentplatform.crypto.testkit.InMemoryKeyService;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.finding.CandidateEvidence;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Task 0318 fix (design chat 10 Dec 01:05): the record's label slots follow the own-label rule's verdict, and the case
 * gate fills {@code rep} by keyed fingerprint (same value covered elsewhere, same value as another kind, or neither);
 * unknown without a fingerprint, nothing filled when key versions differ. Made-up values only.
 */
class Task0318CaseRepeatsTest {

    private static final TenantId TENANT = TenantId.of(UUID.fromString("00000000-0000-0000-0000-000000000318"));
    private static final CandidateEvidence OWN_LABELLED = CandidateEvidence.UNKNOWN
            .withWordsFor(CandidateEvidence.WordsFor.OWN).withWordsAgainst(CandidateEvidence.WordsAgainst.NONE);

    private final InMemoryKeyService keys = new InMemoryKeyService();
    private final CustomerId customer = CustomerId.fromTenantId("TEN-TEST-0318");
    private final Fingerprinter fingerprinter = new Fingerprinter(keys);
    private final CaseBusinessNumbers.Fingerprints fingerprints =
            (tenant, value) -> fingerprinter.fingerprint(customer, "lexavault-finding-ssn:" + tenant.value(), value).text();
    private final Findings repository = new Findings();
    private final PackageId pkg = PackageId.generate();
    private final Document first = document();
    private final Document second = document();

    Task0318CaseRepeatsTest() {
        keys.createKeys(customer);
    }

    /* ---------- the label slots: the own-label rule's verdict ---------- */

    @Test
    void anotherLabelsClaimIsRecordedAsSuchEvenWithLabelWordsBeside() {
        CandidateEvidence e = EvidenceOf.verdict(OWN_LABELLED, placement("OTHER_LABEL_CLAIMS"));
        assertEquals(CandidateEvidence.WordsFor.NONE, e.wordsFor());
        assertEquals(CandidateEvidence.WordsAgainst.OTHER_LABEL, e.wordsAgainst());
    }

    @Test
    void twoLabelsClaimingKeepsTheOwnLabelAndAddsTheOther() {
        CandidateEvidence e = EvidenceOf.verdict(OWN_LABELLED, placement("TWO_LABELS_CLAIM"));
        assertEquals(CandidateEvidence.WordsFor.OWN, e.wordsFor());
        assertEquals(CandidateEvidence.WordsAgainst.OTHER_LABEL, e.wordsAgainst());
    }

    @Test
    void noRecognisedLabelIsNoOwnLabelAndABusinessHoldStays() {
        for (String reason : List.of("STRONG_SHAPE_NO_LABEL", "LABEL_NOT_RECOGNISED", "LABELS_NOT_RECOGNISED_ON_PAGE",
                "NO_OWN_LABEL")) {
            assertEquals(CandidateEvidence.WordsFor.NONE, EvidenceOf.verdict(OWN_LABELLED, placement(reason)).wordsFor(),
                    reason);
        }
        CandidateEvidence business = OWN_LABELLED.withWordsAgainst(CandidateEvidence.WordsAgainst.OTHER_LABEL);
        assertEquals(CandidateEvidence.WordsAgainst.OTHER_LABEL,
                EvidenceOf.verdict(business, placement("STRONG_SHAPE_NO_LABEL")).wordsAgainst());
    }

    @Test
    void otherReasonsAndNoReasonKeepTheRecord() {
        assertSame(OWN_LABELLED, EvidenceOf.verdict(OWN_LABELLED, placement("CHARACTERS_UNSURE")));
        assertSame(OWN_LABELLED, EvidenceOf.verdict(OWN_LABELLED, placement(null)));
        assertSame(OWN_LABELLED, EvidenceOf.verdict(OWN_LABELLED, null));
        assertNull(EvidenceOf.verdict(null, placement("OTHER_LABEL_CLAIMS")));
    }

    /* ---------- rep at the case gate ---------- */

    @Test
    void theSameValueCoveredElsewhereInTheCaseIsProvenElsewhere() {
        Finding held = finding(first, EntityType.DRIVERS_LICENSE_NUMBER, "D1234-5678");
        Finding covered = finding(second, EntityType.DRIVERS_LICENSE_NUMBER, "d1234 5678");
        covered.confirmAutomatically("CONFIDENCE_POLICY", "test");

        assertEquals(2, gate().mark(TENANT, List.of(first, second)));

        assertEquals(CandidateEvidence.Repeats.PROVEN_ELSEWHERE, held.evidence().repeats(), "separators and case ignored");
        assertEquals(CandidateEvidence.Repeats.NONE, covered.evidence().repeats(), "the other one is held, not proven");
        assertEquals(0, gate().mark(TENANT, List.of(first, second)), "running it again changes nothing");
    }

    @Test
    void theSameValueAsAnotherKindConflicts() {
        Finding ssn = finding(first, EntityType.SSN, "900-11-2222");
        Finding account = finding(second, EntityType.BANK_ACCOUNT_NUMBER, "900112222");
        gate().mark(TENANT, List.of(first, second));
        assertEquals(CandidateEvidence.Repeats.CONFLICTS, ssn.evidence().repeats());
        assertEquals(CandidateEvidence.Repeats.CONFLICTS, account.evidence().repeats());
    }

    @Test
    void aValueOnlyOnceIsNoneAndAValueWithoutAFingerprintStaysUnknown() {
        Finding once = finding(first, EntityType.SSN, "900-11-2222");
        Finding picture = finding(second, EntityType.SSN, null);
        gate().mark(TENANT, List.of(first, second));
        assertEquals(CandidateEvidence.Repeats.NONE, once.evidence().repeats());
        assertEquals(CandidateEvidence.Repeats.UNKNOWN, picture.evidence().repeats());
    }

    @Test
    void aDismissedFindingProvesNothing() {
        Finding held = finding(first, EntityType.SSN, "900-11-2222");
        Finding dismissed = finding(second, EntityType.SSN, "900-11-2222");
        dismissed.dismiss(Finding.SYSTEM, "test");
        gate().mark(TENANT, List.of(first, second));
        assertEquals(CandidateEvidence.Repeats.NONE, held.evidence().repeats());
    }

    @Test
    void twoKeyVersionsInOneCaseFillNothing() {
        Finding a = finding(first, EntityType.SSN, "900-11-2222");
        keys.rotateFingerprintKey(customer);
        Finding b = finding(second, EntityType.SSN, "900-11-2222");
        assertEquals(0, gate().mark(TENANT, List.of(first, second)));
        assertEquals(CandidateEvidence.Repeats.UNKNOWN, a.evidence().repeats());
        assertEquals(CandidateEvidence.Repeats.UNKNOWN, b.evidence().repeats());
    }

    @Test
    void theFingerprintIsOfLettersAndDigitsOnlyAndNullOnFailure() {
        String page = "Lic: D12-34 x";
        assertEquals(CaseRepeats.fingerprint(fingerprints, TENANT, page, 5, 11),
                CaseRepeats.fingerprint(fingerprints, TENANT, "d1234", 0, 5));
        assertNull(CaseRepeats.fingerprint(fingerprints, TENANT, page, 3, 5), "no letters or digits");
        assertNull(CaseRepeats.fingerprint(fingerprints, TENANT, page, 9, 40), "outside the text");
        assertNull(CaseRepeats.fingerprint((t, v) -> { throw new IllegalStateException(); }, TENANT, page, 5, 11));
        assertNull(CaseRepeats.fingerprint(null, TENANT, page, 5, 11));
    }

    private CaseRepeats gate() {
        return new CaseRepeats(repository);
    }

    private static FindingPlacement placement(String reason) {
        return new FindingPlacement(FindingPlacement.Reader.PDF_TEXT, FindingPlacement.Method.PATTERN,
                FindingPlacement.How.READER_WORDS, reason, null, null);
    }

    private Finding finding(Document document, EntityType type, String value) {
        Finding finding = Finding.create(TENANT, document.id(), type, FindingLocation.unlocated(1), Confidence.of(0.9),
                DetectorSource.of("test", "1"));
        finding.applyEvidence(OWN_LABELLED);
        if (value != null) {
            String text = "x " + value + " x";
            finding.applyValueFingerprint(CaseRepeats.fingerprint(fingerprints, TENANT, text, 2, 2 + value.length()));
        }
        repository.save(finding);
        return finding;
    }

    private Document document() {
        return Document.create(TENANT, pkg, FileName.of("case.pdf"), MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)),
                DocumentType.PDF);
    }

    private static final class Findings implements FindingRepository {
        private final List<Finding> all = new ArrayList<>();

        @Override public void save(Finding finding) {
            if (!all.contains(finding)) all.add(finding);
        }
        @Override public void saveAll(List<Finding> findings) {
            findings.forEach(this::save);
        }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenantId) {
            return all.stream().filter(f -> f.id().equals(id)).findFirst();
        }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) {
            return all.stream().filter(f -> f.documentId().equals(documentId)).toList();
        }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) {
            all.removeIf(f -> f.documentId().equals(documentId));
        }
    }
}
