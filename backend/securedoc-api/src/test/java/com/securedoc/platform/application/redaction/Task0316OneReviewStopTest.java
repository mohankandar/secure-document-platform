package com.securedoc.platform.application.redaction;

import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.redaction.command.RedactDocumentCommand;
import com.securedoc.platform.application.redaction.service.DocumentRedactionService;
import com.securedoc.platform.application.secondcheck.FinalPatternCheck;
import com.securedoc.platform.application.secondcheck.SecondCheck;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfPageImageAdapter;
import com.securedoc.platform.infrastructure.redaction.PdfBoxBurnFlatRedactionAdapter;
import com.securedoc.platform.infrastructure.redaction.PdfBoxRedactionVerificationAdapter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0316 (LV-077, owner 9 Dec 2026 15:47): one Review stop per case. Page 1 is typed, page 2 a picture page with
 * nothing on it to cover, page 3 typed. The vision model reads page 2 clean before the review and, as vision answers
 * vary, gives an answer that can't be used after it: without the stored reading the case stops a second time.
 * Fake values.
 */
class Task0316OneReviewStopTest {
    private static final String SSN_ONE = "412-55-7531";
    private static final String DOB = "01/25/1966";
    // Made up for these tests (an ascending-digit pattern, not a real number).
    private static final String SSN_THREE = "234-56-7891";
    private static final AiModel VISION = AiModel.of("vl:1", "second-check-vision-v1", "bb");

    private final TenantId tenant = TenantId.generate();
    private final DocumentPackage pkg = processingPackage(tenant);
    private Document document;
    private final List<Finding> stored = new ArrayList<>();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final List<byte[]> outputs = new ArrayList<>();
    /** C's look 17:03: a working file of the document (RELEASED_VALUES), beside the original. */
    private final List<Artifact> working = new ArrayList<>();
    private final List<Integer> visionAsked = new ArrayList<>();
    private final Set<String> decidedByAPerson = new HashSet<>();
    /** The stored readings (the table of migration 116), in memory. */
    private final java.util.Map<Integer, String> kept = new java.util.TreeMap<>();
    private boolean keepReadings = true;
    private boolean testLicence;
    /** Task 0343a: the copies the test mark was stamped on. */
    private int stamps;
    private boolean readsClean = true;
    private byte[] source;
    private boolean secondCheck;
    private boolean reread = true;
    /** Owner guardrail 14 Dec 15:52: securedoc.redaction.final-check-every-page.enabled. */
    private boolean everyPage;

    private final com.securedoc.platform.application.port.out.BeforeReviewReadings readings =
            new com.securedoc.platform.application.port.out.BeforeReviewReadings() {
                @Override public void replace(TenantId t, com.securedoc.platform.domain.identity.DocumentId d,
                                              java.util.Map<Integer, String> pages, Instant at) {
                    kept.clear();
                    kept.putAll(pages);
                }

                @Override public java.util.Map<Integer, String> cleanPages(TenantId t,
                                                                           com.securedoc.platform.domain.identity.DocumentId d) {
                    return java.util.Map.copyOf(kept);
                }
            };

    @BeforeEach
    void setUp() throws Exception {
        source = pdf();
        document = Document.reconstitute(com.securedoc.platform.domain.identity.DocumentId.generate(), tenant, pkg.id(),
                FileName.of("three-pages.pdf"), MimeType.pdf(), 64, Checksum.sha256("a"), DocumentType.PDF,
                Instant.now(), DocumentStatus.REDACTING,
                List.of(Page.of(1, 612, 792), Page.of(2, 612, 792), Page.of(3, 612, 792)), Instant.now());
    }

    @AfterEach
    void noValueAnywhere() {
        for (AuditRecord audit : audits) {
            for (String value : List.of(SSN_ONE, DOB, SSN_THREE)) {
                assertFalse(audit.detail() != null && audit.detail().contains(value), "an audit record holds a value");
            }
        }
        for (String fingerprint : kept.values()) {
            assertEquals(64, fingerprint.length(), "a SHA-256, never page text");
        }
    }

    /** Before review the person's case is checked whole; the clean picture page is kept with its image's fingerprint. */
    private Finding reviewWithACleanPicturePage() {
        Finding ssn = finding(1, SSN_ONE, EntityType.SSN, FindingStatus.DETECTED);
        stored.add(ssn);
        stored.add(finding(3, SSN_THREE, EntityType.SSN, FindingStatus.CONFIRMED));
        assertFalse(service().checkBeforeReview(command()), "nothing more for the review");
        assertEquals(List.of(2), visionAsked, "the picture page is read once before the review");
        readsClean = false; // vision answers vary: after the review it would not read the page
        visionAsked.clear();
        personConfirms(ssn);
        return ssn;
    }

    @Test
    void onAPageReadCleanBeforeReviewIsNotReadAgainAndTheCaseStopsOnce() {
        reviewWithACleanPicturePage();
        assertEquals(Set.of(2), kept.keySet(), "page 2 kept as read clean");

        service().execute(command());

        assertEquals(1, outputs.size(), "kept after one review");
        assertEquals(DocumentStatus.PROCESSED, document.status());
        assertEquals(List.of(), visionAsked, "the unchanged clean page is not read again");
        assertTrue(stored.stream().noneMatch(f -> f.entityType() == EntityType.UNREAD_PAGE), "no second stop");
        assertTrue(finalCheck().contains("Final check: pages=3"), "every page's text is still searched: " + finalCheck());
    }

    @Test
    void underATestLicenceTheFinishedFileStillMatchesItsTrial() {
        testLicence = true;
        reviewWithACleanPicturePage();
        service().execute(command());
        assertEquals(1, outputs.size(), "kept after one review");
        assertEquals(List.of(), visionAsked, "task 0343a: neither the trial nor the checked file carries the mark, so the page is the same");
        assertEquals(1, stamps, "the delivered copy is stamped once, after the checks");
        try (var out = org.apache.pdfbox.Loader.loadPDF(outputs.get(0))) {
            assertTrue(out.getDocumentInformation().getCOSObject().getBoolean("NonProduction", false));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Task 0343a: a document a check holds for a person is not stamped; it is stamped only when it finishes. */
    @Test
    void underATestLicenceAHeldDocumentIsNotStamped() {
        testLicence = true;
        keepReadings = false;
        reviewWithACleanPicturePage();

        service().execute(command());

        assertEquals(List.of(), outputs, "held for a person: nothing stored");
        assertEquals(0, stamps, "nothing stamped while held");
    }

    /** C's look 17:03 on ssn-release-final-check: a kept document's RELEASED_VALUES file goes. */
    @Test
    void aKeptDocumentDiscardsItsReleasedValues() {
        Artifact releases = releasedValuesFile();
        reviewWithACleanPicturePage();
        service().execute(command());
        assertEquals(1, outputs.size(), "kept");
        assertEquals(com.securedoc.platform.domain.artifact.ArtifactStatus.DELETED, releases.status(), "gone once kept");
    }

    /** And a document held for a person keeps it, for the final check after the review. */
    @Test
    void aHeldDocumentKeepsItsReleasedValues() {
        Artifact releases = releasedValuesFile();
        keepReadings = false;
        reviewWithACleanPicturePage();
        service().execute(command());
        assertEquals(List.of(), outputs, "held for a person");
        assertEquals(com.securedoc.platform.domain.artifact.ArtifactStatus.AVAILABLE, releases.status());
    }

    private Artifact releasedValuesFile() {
        Artifact a = Artifact.create(tenant, document.id(), ArtifactType.RELEASED_VALUES, MimeType.of("application/octet-stream"),
                8, Checksum.sha256("releases"));
        a.markAvailable(ArtifactStorageReference.local("t/p/d/RELEASED_VALUES/x"));
        working.add(a);
        return a;
    }

    @Test
    void offTheSamePageIsReadAgainAndStopsTheCaseASecondTime() {
        keepReadings = false;
        reviewWithACleanPicturePage();
        assertEquals(java.util.Map.of(), kept, "nothing kept while off");

        service().execute(command());

        assertEquals(List.of(), outputs, "LV-077 as before: a second stop");
        assertTrue(visionAsked.contains(2));
        assertEquals(1, stored.stream().filter(f -> f.entityType() == EntityType.UNREAD_PAGE).count());
    }

    /**
     * Owner guardrail 14 Dec 15:52 (partial-page hold): with every page read again after review, the page read clean
     * before review is read again too, even with its reading kept; what it finds goes to a person.
     */
    @Test
    void withEveryPageOnTheCleanPageIsReadAgainEvenWithItsReadingKept() {
        everyPage = true;
        reviewWithACleanPicturePage();
        assertEquals(Set.of(2), kept.keySet(), "page 2 kept as read clean before review");

        service().execute(command());

        assertTrue(visionAsked.contains(2), "read again after review: " + visionAsked);
        assertEquals(List.of(), outputs, "held for a person, never kept unchecked");
        assertEquals(1, stored.stream().filter(f -> f.entityType() == EntityType.UNREAD_PAGE).count());
    }

    @Test
    void aMissingRecordMeansThePageIsReadAgain() {
        reviewWithACleanPicturePage();
        kept.clear();

        service().execute(command());

        assertTrue(visionAsked.contains(2), "read again");
        assertEquals(List.of(), outputs, "and its unusable answer goes to a person");
    }

    @Test
    void aDifferentFingerprintMeansThePageIsReadAgain() {
        reviewWithACleanPicturePage();
        kept.put(2, "0".repeat(64));
        service().execute(command());
        assertTrue(visionAsked.contains(2), "a different image: read again");
        assertEquals(List.of(), outputs);
    }

    @Test
    void anUnreadableRecordMeansThePageIsReadAgain() {
        reviewWithACleanPicturePage();
        kept.put(2, "");
        service().execute(command());
        assertTrue(visionAsked.contains(2), "an unreadable record: read again");
        assertEquals(List.of(), outputs);
        kept.clear();
    }

    @Test
    void aPageWithABurnedBoxIsStillRead() {
        // A value on page 2 the system confirmed: a box is burned there, so page 2 is never taken as read clean.
        stored.add(finding(2, "Handwritten", EntityType.PERSON_NAME, FindingStatus.CONFIRMED));
        reviewWithACleanPicturePage();
        assertNull(kept.get(2), "a page with a box is not kept");

        service().execute(command());

        assertTrue(visionAsked.contains(2), "a page with a box is read after the review");
    }

    @Test
    void aStoredPageThatNowHasABoxIsStillRead() {
        reviewWithACleanPicturePage();
        assertEquals(Set.of(2), kept.keySet());
        // In the review a value on page 2 is confirmed by the system (no person on page 2): the page now has a box.
        stored.add(finding(2, "Handwritten", EntityType.PERSON_NAME, FindingStatus.CONFIRMED));

        service().execute(command());

        assertTrue(visionAsked.contains(2), "read again: the burned box changes the page");
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private void personConfirms(Finding finding) {
        finding.confirm(ActorId.generate(), "checked");
        decidedByAPerson.add(finding.id().value().toString());
    }

    private void personDismisses(Finding finding) {
        finding.dismiss(ActorId.generate(), "keep");
        decidedByAPerson.add(finding.id().value().toString());
    }

    private void personChecksPage(Finding page) {
        page.dismiss(ActorId.generate(), "Page reviewed by hand");
        decidedByAPerson.add(page.id().value().toString());
    }

    /** Task 0165: what the final check holds (a value with its box, or a page check). */
    private List<Finding> held() {
        return stored.stream().filter(f -> f.detectorSource() != null
                && FinalPatternCheck.SOURCE.equals(f.detectorSource().detectorName())).toList();
    }

    private Finding onlyHeld() {
        List<Finding> held = held();
        assertEquals(1, held.size(), held.toString());
        return held.get(0);
    }

    private Finding onlyPageCheck() {
        List<Finding> pages = stored.stream().filter(f -> f.entityType() == EntityType.UNREAD_PAGE).toList();
        assertEquals(1, pages.size(), pages.toString());
        return pages.get(0);
    }

    private String finalCheck() {
        return audits.stream().filter(a -> a.action() == AuditAction.DOCUMENT_FINAL_CHECK).reduce((a, b) -> b)
                .orElseThrow().detail();
    }

    private static DocumentPackage processingPackage(TenantId tenant) {
        DocumentPackage value = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(),
                PackageMetadata.empty());
        value.addDocument(Document.create(tenant, value.id(), FileName.of("a.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("a"), DocumentType.PDF));
        value.submit();
        value.startProcessing();
        return value;
    }

    private RedactDocumentCommand command() {
        return RedactDocumentCommand.of(document.id(), pkg.id(), tenant, CorrelationId.generate());
    }

    private DocumentRedactionService service() {
        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findByIdAndTenantId(document.id(), tenant)).thenAnswer(i -> Optional.of(document));
        PackageRepository packages = mock(PackageRepository.class);
        when(packages.findByIdAndTenantId(pkg.id(), tenant)).thenReturn(Optional.of(pkg));
        Artifact original = Artifact.create(tenant, document.id(), ArtifactType.ORIGINAL, MimeType.pdf(), source.length,
                Checksum.sha256("original"));
        original.markAvailable(ArtifactStorageReference.local("t/p/d/ORIGINAL/a"));
        ArtifactRepository artifacts = mock(ArtifactRepository.class);
        when(artifacts.findByDocumentIdAndTenantId(document.id(), tenant)).thenAnswer(i -> {
            List<Artifact> all = new ArrayList<>(List.of(original));
            all.addAll(working);
            return all;
        });
        StoragePort storage = mock(StoragePort.class);
        when(storage.retrieve(any())).thenAnswer(i -> new ByteArrayInputStream(source));
        when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString())).thenAnswer(i -> {
            outputs.add(((InputStream) i.getArgument(3)).readAllBytes());
            return ArtifactStorageReference.local("t/p/d/REDACTED/r");
        });
        FindingRepository findings = mock(FindingRepository.class);
        when(findings.findByDocumentIdAndTenantId(document.id(), tenant)).thenAnswer(i -> List.copyOf(stored));
        doAnswer(i -> {
            for (Finding f : i.<List<Finding>>getArgument(0)) if (!stored.contains(f)) stored.add(f);
            return null;
        }).when(findings).saveAll(any());
        doAnswer(i -> {
            Document saved = i.getArgument(0);
            document = saved;
            return null;
        }).when(documents).save(any());
        ChecksumPort checksum = mock(ChecksumPort.class);
        when(checksum.compute(any())).thenReturn(Checksum.sha256("redacted"));
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenant,
                EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH), 0.8, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now(), false, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), false,
                new VisionSettings(true, 0.85), secondCheck, false, reread);
        TenantRedactionPolicyRepository policies = new TenantRedactionPolicyRepository() {
            @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId t) { return Optional.of(policy); }
            @Override public void save(TenantRedactionPolicy p) { }
        };
        // Page 2 was a picture in the original (read by OCR, 0.88).
        PageRouteRepository routes = new PageRouteRepository() {
            @Override public void save(TenantId t, com.securedoc.platform.domain.identity.DocumentId d,
                                       List<PageRoute> r) { }
            @Override public List<PageRoute> findByDocument(TenantId t,
                                                            com.securedoc.platform.domain.identity.DocumentId d) {
                return List.of(new PageRoute(1, PageRoute.Path.FAST, Set.of(), null, List.of()),
                        new PageRoute(2, PageRoute.Path.FAST, Set.of(), 0.88, List.of()),
                        new PageRoute(3, PageRoute.Path.FAST, Set.of(), null, List.of()));
            }
        };
        com.securedoc.platform.application.port.out.VisionModelPort vision = (image, page, asked) -> {
            visionAsked.add(page);
            return readsClean ? VisionPageResult.read(page, VISION, List.of(), false)
                    : VisionPageResult.notRead(page, "LV-AI-005", "ANSWER_NOT_READABLE");
        };
        AuditQueryPort decisions = new AuditQueryPort() {
            @Override public List<com.securedoc.platform.application.audit.query.AuditRecordSummary> findByFilter(
                    com.securedoc.platform.application.audit.query.AuditRecordFilter filter) {
                return List.of();
            }

            @Override public Set<String> findingsDecidedByAPerson(TenantId t, String caseId) {
                assertEquals(pkg.id().value().toString(), caseId);
                return Set.copyOf(decidedByAPerson);
            }
        };
        SensitiveContentAnalysisPort text = request -> new SensitiveContentAnalysisPort.AnalysisOutput(List.of(),
                List.of(AiModel.of("text:1", "second-check-text-v1", "aa")));
        PdfBoxTextExtractionAdapter reading = new PdfBoxTextExtractionAdapter();
        return new DocumentRedactionService(documents, packages, artifacts, findings, storage,
                new PdfBoxBurnFlatRedactionAdapter(), new PdfBoxRedactionVerificationAdapter(), checksum,
                mock(DomainEventPublisher.class), new AuditService(audits::add), policies, reading)
                .withFinalCheck(new FinalPatternCheck(reading, new LocalRuleBasedDetectionAdapter())
                        .withVision(routes, new PdfPageImageAdapter(), vision).withEveryPage(everyPage))
                .withSecondCheck(new SecondCheck(reading, text, new PdfPageImageAdapter(), vision))
                .withPersonDecisions(decisions)
                .withBeforeReviewReadings(keepReadings ? readings : null)
                .withFinalCheckEveryPage(everyPage)
                .withNonProductionMark(() -> testLicence)
                .withTestMark(new com.securedoc.platform.application.port.out.TestMarkPort() {
                    private final com.securedoc.platform.infrastructure.redaction.PdfBoxTestMark real =
                            new com.securedoc.platform.infrastructure.redaction.PdfBoxTestMark();

                    @Override public com.securedoc.platform.application.port.out.ReplayableContent stamp(
                            com.securedoc.platform.application.port.out.ReplayableContent finished,
                            List<com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget> targets) {
                        stamps++;
                        return real.stamp(finished, targets);
                    }

                    @Override public Check onlyTheMark(com.securedoc.platform.application.port.out.ReplayableContent finished,
                                                       com.securedoc.platform.application.port.out.ReplayableContent stamped) {
                        return real.onlyTheMark(finished, stamped);
                    }
                });
    }

    private Finding finding(int number, String value, EntityType kind, FindingStatus status) {
        var page = new PdfBoxTextExtractionAdapter().extract(new ByteArrayInputStream(source), "application/pdf").pages()
                .get(number - 1);
        int start = page.text().indexOf(value);
        assertTrue(start >= 0, value);
        int end = start + value.length();
        double left = 1, top = 1, right = 0, bottom = 0;
        for (var s : page.spans()) {
            if (s.endOffset() <= start || s.startOffset() >= end) continue;
            left = Math.min(left, s.left());
            top = Math.min(top, s.top());
            right = Math.max(right, s.left() + s.width());
            bottom = Math.max(bottom, s.top() + s.height());
        }
        return Finding.reconstitute(FindingId.generate(), tenant, document.id(), kind,
                FindingLocation.withBounds(number, start, end, BoundingBox.of(left - 0.004, top - 0.004,
                        right - left + 0.008, bottom - top + 0.008)), new Confidence(0.99), DetectorSource.of("test"),
                Instant.now(), status, List.of(), Instant.now(),
                com.securedoc.platform.domain.business.RedactionStyle.REMOVE_FULLY);
    }

    private static byte[] pdf() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String line : List.of("Borrower SSN: " + SSN_ONE, "Handwritten note, nothing to cover",
                    "Co-borrower of the same loan, SSN: " + SSN_THREE)) {
                PDPage page = new PDPage(new PDRectangle(612, 792));
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    cs.newLineAtOffset(72, 700);
                    cs.showText(line);
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
