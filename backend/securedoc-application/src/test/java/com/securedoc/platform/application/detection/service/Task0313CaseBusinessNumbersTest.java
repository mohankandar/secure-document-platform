package com.securedoc.platform.application.detection.service;

import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.fingerprint.Fingerprinter;
import com.documentplatform.crypto.testkit.InMemoryKeyService;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0313 (a), the case gate: a business hold is let go only when its digits are no other SSN or ITIN finding of the
 * case; a missing or unreadable fingerprint, or a key changed during the case, keeps every hold. Synthetic digits only.
 */
class Task0313CaseBusinessNumbersTest {

    private static final TenantId TENANT = TenantId.of(UUID.fromString("00000000-0000-0000-0000-000000000313"));
    private static final String BUSINESS_DIGITS = "900112222";
    private static final String OTHER_DIGITS = "900334444";

    private final InMemoryKeyService keys = new InMemoryKeyService();
    private final CustomerId customer = CustomerId.fromTenantId("TEN-TEST-0313");
    private final Fingerprinter fingerprinter = new Fingerprinter(keys);
    private final CaseBusinessNumbers.Fingerprints fingerprints =
            (tenant, digits) -> fingerprinter.fingerprint(customer, "lexavault-finding-ssn:" + tenant.value(), digits).text();
    private final Findings repository = new Findings();
    private final PackageId pkg = PackageId.generate();
    private final Document first = document();
    private final Document second = document();

    Task0313CaseBusinessNumbersTest() {
        keys.createKeys(customer);
    }

    @Test
    void aBusinessHoldWhoseDigitsAreNoOtherSsnIsLetGo() {
        Finding hold = finding(first, EntityType.SSN, BUSINESS_DIGITS, true);
        Finding ssn = finding(second, EntityType.SSN, OTHER_DIGITS, false);

        assertEquals(1, gate().letGo(TENANT, List.of(first, second)));

        assertEquals(FindingStatus.DISMISSED, hold.status());
        assertTrue(hold.decision().automatic());
        assertEquals(FindingStatus.DETECTED, ssn.status());
        assertEquals(0, gate().letGo(TENANT, List.of(first, second)), "running it again changes nothing");
    }

    @Test
    void theSameDigitsAsAnSsnInAnotherDocumentKeepTheHold() {
        Finding hold = finding(first, EntityType.SSN, BUSINESS_DIGITS, true);
        finding(second, EntityType.ITIN, BUSINESS_DIGITS, false);

        assertEquals(0, gate().letGo(TENANT, List.of(first, second)));
        assertEquals(FindingStatus.DETECTED, hold.status());
    }

    @Test
    void aHoldWithoutAFingerprintIsKept() {
        Finding hold = finding(first, EntityType.SSN, null, true);

        assertEquals(0, gate().letGo(TENANT, List.of(first)));
        assertEquals(FindingStatus.DETECTED, hold.status());
    }

    @Test
    void anSsnWhoseDigitsAreNotKnownKeepsEveryHoldOfTheCase() {
        Finding hold = finding(first, EntityType.SSN, BUSINESS_DIGITS, true);
        finding(second, EntityType.SSN, null, false); // found in the page picture: no digits to compare

        assertEquals(0, gate().letGo(TENANT, List.of(first, second)));
        assertEquals(FindingStatus.DETECTED, hold.status());
    }

    @Test
    void aDismissedSsnWithoutAFingerprintDoesNotKeepTheHold() {
        Finding hold = finding(first, EntityType.SSN, BUSINESS_DIGITS, true);
        finding(second, EntityType.SSN, null, false).dismiss(Finding.SYSTEM, "test");

        assertEquals(1, gate().letGo(TENANT, List.of(first, second)));
        assertEquals(FindingStatus.DISMISSED, hold.status());
    }

    @Test
    void thePageBatchFileKeepsTheFingerprint() throws Exception {
        String hold = CaseBusinessNumbers.BUSINESS + fingerprints.of(TENANT, BUSINESS_DIGITS);
        var with = new PageBatchFindings.Candidate(EntityType.SSN, FindingLocation.unlocated(1), 0.9,
                DetectorSource.of("test", "1"), com.securedoc.platform.domain.finding.FindingOrigin.NOT_RECORDED, null, hold);
        var without = new PageBatchFindings.Candidate(EntityType.SSN, FindingLocation.unlocated(2), 0.9,
                DetectorSource.of("test", "1"), com.securedoc.platform.domain.finding.FindingOrigin.NOT_RECORDED, null);
        var out = new java.io.ByteArrayOutputStream();
        PageBatchFindings.write(new java.io.DataOutputStream(out),
                new PageBatchFindings.Result("stamp", 1, List.of(with, without), List.of()));
        var read = PageBatchFindings.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(out.toByteArray())));

        assertEquals(hold, read.candidates().get(0).valueFingerprint());
        assertNull(read.candidates().get(1).valueFingerprint());
    }

    @Test
    void twoCandidatesAtOnePlaceKeepTheirCommonDigits() {
        String plain = fingerprints.of(TENANT, BUSINESS_DIGITS);
        String other = fingerprints.of(TENANT, OTHER_DIGITS);
        assertEquals(plain, PageBatchFindings.fingerprint(candidate(CaseBusinessNumbers.BUSINESS + plain), candidate(plain)),
                "a business hold and a plain SSN of the same digits: not a business hold");
        assertEquals(plain, PageBatchFindings.fingerprint(candidate(null), candidate(plain)));
        assertNull(PageBatchFindings.fingerprint(candidate(plain), candidate(other)), "different digits: none");
    }

    private static PageBatchFindings.Candidate candidate(String fingerprint) {
        return new PageBatchFindings.Candidate(EntityType.SSN, FindingLocation.unlocated(1), 0.9,
                DetectorSource.of("test", "1"), com.securedoc.platform.domain.finding.FindingOrigin.NOT_RECORDED, null,
                fingerprint);
    }

    @Test
    void anUnreadableFingerprintKeepsEveryHoldOfTheCase() {
        Finding hold = finding(first, EntityType.SSN, BUSINESS_DIGITS, true);
        Finding unreadable = finding(second, EntityType.SSN, null, false);
        unreadable.applyValueFingerprint("not-a-fingerprint");

        assertEquals(0, gate().letGo(TENANT, List.of(first, second)));
        assertEquals(FindingStatus.DETECTED, hold.status());
    }

    @Test
    void aKeyChangedDuringTheCaseKeepsEveryHold() {
        finding(first, EntityType.SSN, BUSINESS_DIGITS, false);
        keys.rotateFingerprintKey(customer);
        Finding hold = finding(second, EntityType.SSN, BUSINESS_DIGITS, true);

        assertEquals(0, gate().letGo(TENANT, List.of(first, second)));
        assertEquals(FindingStatus.DETECTED, hold.status());
    }

    @Test
    void aDecidedFindingAndOtherKindsAreNotTouched() {
        Finding confirmed = finding(first, EntityType.SSN, BUSINESS_DIGITS, true);
        confirmed.confirmAutomatically("CONFIDENCE_POLICY", "test");
        Finding account = finding(first, EntityType.SSN, OTHER_DIGITS, true);
        Finding notAKind = Finding.create(TENANT, first.id(), EntityType.PERSON_NAME, FindingLocation.unlocated(1),
                Confidence.of(0.9), DetectorSource.of("test", "1"));
        notAKind.applyValueFingerprint(CaseBusinessNumbers.BUSINESS + fingerprints.of(TENANT, "1"));
        repository.save(notAKind);

        assertEquals(1, gate().letGo(TENANT, List.of(first)));
        assertEquals(FindingStatus.CONFIRMED, confirmed.status());
        assertEquals(FindingStatus.DISMISSED, account.status());
        assertEquals(FindingStatus.DETECTED, notAKind.status());
    }

    @Test
    void theFingerprintIsOfTheDigitsOnlyAndMarkedForABusinessHold() {
        String page = "Ref 900-11-2222 and 900112222.";
        String dashed = CaseBusinessNumbers.fingerprint(fingerprints, TENANT, page, 4, 15, false);
        String plain = CaseBusinessNumbers.fingerprint(fingerprints, TENANT, page, 20, 29, true);

        assertNotNull(dashed);
        assertEquals(CaseBusinessNumbers.BUSINESS + dashed, plain);
        assertTrue(!dashed.contains(BUSINESS_DIGITS), "never the value");
        assertNotEquals(dashed, CaseBusinessNumbers.fingerprint(fingerprints, TENANT, page, 4, 14, false));
    }

    @Test
    void anyFailureGivesNoFingerprint() {
        String page = "Ref 900-11-2222";
        assertNull(CaseBusinessNumbers.fingerprint(null, TENANT, page, 4, 15, true), "no keys");
        assertNull(CaseBusinessNumbers.fingerprint(fingerprints, TENANT, page, 4, 99, true), "outside the text");
        assertNull(CaseBusinessNumbers.fingerprint(fingerprints, TENANT, page, 0, 3, true), "no digits");
        assertNull(CaseBusinessNumbers.fingerprint((t, d) -> {
            throw new IllegalStateException("key service down");
        }, TENANT, page, 4, 15, true), "refused");
        assertNull(CaseBusinessNumbers.fingerprint((t, d) -> null, TENANT, page, 4, 15, true), "none made");
    }

    private CaseBusinessNumbers gate() {
        return new CaseBusinessNumbers(repository);
    }

    private Finding finding(Document document, EntityType type, String digits, boolean business) {
        Finding finding = Finding.create(TENANT, document.id(), type, FindingLocation.unlocated(1), Confidence.of(0.9),
                DetectorSource.of("test", "1"));
        if (digits != null) {
            String text = "x " + digits + " x";
            finding.applyValueFingerprint(CaseBusinessNumbers.fingerprint(fingerprints, TENANT, text, 2, 2 + digits.length(),
                    business));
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
