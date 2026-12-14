package com.securedoc.platform.application.redaction;

import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.application.redaction.command.RedactDocumentCommand;
import com.securedoc.platform.application.redaction.service.DocumentRedactionService;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.business.RedactionStyle;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.document.Page;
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
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import com.securedoc.platform.infrastructure.redaction.PdfBoxBurnFlatRedactionAdapter;
import com.securedoc.platform.infrastructure.redaction.PdfBoxRedactionVerificationAdapter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0228 (design chat 5 Dec 15:45; a 0218 bug): with the Python reading, Find takes each finding's offsets from that
 * reading's text. The Redact step runs with the standard reading (0218), and read the covered values again with it,
 * so each cover carried another stretch of text for 0225 (c): the final check then held the page "not placed". The
 * covered values are now read with the reading Find used; the platform's standard reading is unchanged. A stand-in
 * reading gives another text under the standard reading than under the Python one. Fake values only.
 */
class Task0228CoveredValuesReadingTest {

    private static final String SSN = "412-55-7531";
    private static final String DOB = "03/14/1962";
    private static final PDType1Font FONT = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    private final TenantId tenantId = TenantId.generate();
    private final DocumentPackage pkg = processingPackage();
    private final Document document = redactingDocument();
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final PackageRepository packages = mock(PackageRepository.class);
    private final ArtifactRepository artifacts = mock(ArtifactRepository.class);
    private final FindingRepository findings = mock(FindingRepository.class);
    private final StoragePort storage = mock(StoragePort.class);
    private final ChecksumPort checksum = mock(ChecksumPort.class);
    private final TwoReadings readings = new TwoReadings();
    private final List<String> covered = new ArrayList<>();
    private final List<ReadingEngine> burnReadWith = new ArrayList<>();
    private byte[] source;

    @BeforeEach
    void setUp() throws Exception {
        source = sourcePdf();
        readings.original = source;
        when(documents.findByIdAndTenantId(document.id(), tenantId)).thenReturn(Optional.of(document));
        when(packages.findByIdAndTenantId(pkg.id(), tenantId)).thenReturn(Optional.of(pkg));
        Artifact original = Artifact.create(tenantId, document.id(), ArtifactType.ORIGINAL, MimeType.pdf(), source.length,
                Checksum.sha256("original"));
        original.markAvailable(ArtifactStorageReference.local("t/p/d/ORIGINAL/a"));
        when(artifacts.findByDocumentIdAndTenantId(document.id(), tenantId)).thenReturn(List.of(original));
        when(storage.retrieve(any())).thenAnswer(i -> new ByteArrayInputStream(source));
        when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString())).thenAnswer(i -> {
            ((InputStream) i.getArgument(3)).readAllBytes();
            return ArtifactStorageReference.local("t/p/d/REDACTED/r");
        });
        when(checksum.compute(any())).thenReturn(Checksum.sha256("redacted"));
    }

    @Test
    void withThePythonReadingEachCoverCarriesTheCharactersFindReadAtItsOffsets() {
        // Find read the page with the Python reading: the offsets are into that text.
        when(findings.findByDocumentIdAndTenantId(document.id(), tenantId))
                .thenReturn(findingsIn(readings.text(ReadingEngine.PYTHON)));

        service().withFindReading(ReadingEngine.PYTHON).execute(command());

        assertEquals(List.of(SSN, DOB), covered, "each cover holds its own value's characters");
        assertEquals(Set.of(ReadingEngine.PYTHON), readings.valuesReadWith, "the covered values: Find's reading");
    }

    @Test
    void beforeTheFixTheStepsStandardReadingGaveTheCoversOtherCharacters() {
        // The red side of the fix: the same findings, the values read with the standard reading (as 0218 left it).
        when(findings.findByDocumentIdAndTenantId(document.id(), tenantId))
                .thenReturn(findingsIn(readings.text(ReadingEngine.PYTHON)));

        service().withFindReading(ReadingEngine.STANDARD).execute(command());

        assertEquals(Set.of(ReadingEngine.STANDARD), readings.valuesReadWith);
        assertFalse(covered.contains(SSN) || covered.contains(DOB), "another stretch of text, not the values");
    }

    @Test
    void withTheStandardReadingNothingChanges() {
        when(findings.findByDocumentIdAndTenantId(document.id(), tenantId))
                .thenReturn(findingsIn(readings.text(ReadingEngine.STANDARD)));

        service().execute(command()); // no reading given: the standard one

        assertEquals(List.of(SSN, DOB), covered);
        assertEquals(Set.of(ReadingEngine.STANDARD), readings.valuesReadWith);
    }

    @Test
    void theBurnStillRunsWithTheStandardReading() {
        when(findings.findByDocumentIdAndTenantId(document.id(), tenantId))
                .thenReturn(findingsIn(readings.text(ReadingEngine.PYTHON)));

        ReadingScope.standard(() -> service().withFindReading(ReadingEngine.PYTHON).execute(command()));

        assertEquals(List.of(ReadingEngine.STANDARD), burnReadWith, "the burn and its check: the standard reading");
        assertEquals(ReadingEngine.STANDARD, ReadingScope.current(), "the step's reading is put back");
    }

    // ------------------------------------------------------------------------------------------------ the stand-ins

    /**
     * The original's text as each reading gives it: the standard one reads a stray mark before the first line, so the
     * same value stands at other offsets.
     */
    private static final class TwoReadings implements TextExtractionPort {
        private final PdfBoxTextExtractionAdapter real = new PdfBoxTextExtractionAdapter();
        final Set<ReadingEngine> valuesReadWith = new java.util.HashSet<>();
        private byte[] original;

        String text(ReadingEngine engine) {
            return page(engine).text();
        }

        private PageText page(ReadingEngine engine) {
            PageText page = real.extract(new ByteArrayInputStream(original), "application/pdf").pages().get(0);
            String text = engine == ReadingEngine.STANDARD ? "~ Different reading of a mark ~ " + page.text() : page.text();
            return new PageText(1, page.width(), page.height(), text, page.spans(), ExtractionSource.OCR, 0.9);
        }

        @Override
        public TextExtractionOutput extract(InputStream content, String mimeType) {
            return real.extract(content, mimeType);
        }

        @Override
        public TextExtractionOutput extractReadable(InputStream content, String mimeType, Set<Integer> pageNumbers) {
            valuesReadWith.add(ReadingScope.current());
            PageText page = page(ReadingScope.current());
            return new TextExtractionOutput(List.of(page), page.text().length(), false, true);
        }
    }

    /** The product's engine, noting the characters each cover carries (in memory, as the final check gets them). */
    private PdfRedactionPort recording() {
        PdfRedactionPort engine = new PdfBoxBurnFlatRedactionAdapter(new TesseractOcrAdapter(new TesseractOcrProperties()));
        return new PdfRedactionPort() {
            @Override
            public RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets) {
                return redact(originalPdf, targets, RedactionOptions.IMAGE_ONLY);
            }

            @Override
            public RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets,
                                          RedactionOptions options) {
                targets.forEach(t -> covered.add(t.covered() == null ? null : t.covered().toCompare()));
                burnReadWith.add(ReadingScope.current());
                return engine.redact(originalPdf, targets, options);
            }
        };
    }

    private DocumentRedactionService service() {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, Set.of(EntityType.SSN, EntityType.DATE_OF_BIRTH),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true);
        TenantRedactionPolicyRepository policies = new TenantRedactionPolicyRepository() {
            @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId t) { return Optional.of(policy); }
            @Override public void save(TenantRedactionPolicy p) { }
        };
        return new DocumentRedactionService(documents, packages, artifacts, findings, storage, recording(),
                new PdfBoxRedactionVerificationAdapter(), checksum, mock(DomainEventPublisher.class),
                new AuditService(a -> { }), policies, readings);
    }

    /** Findings as Find makes them: offsets into the text it read, the box from the original's own spans. */
    private List<Finding> findingsIn(String findText) {
        TextExtractionPort.PageText page = new PdfBoxTextExtractionAdapter()
                .extract(new ByteArrayInputStream(source), "application/pdf").pages().get(0);
        List<Finding> out = new ArrayList<>();
        out.add(finding(page, findText, SSN, EntityType.SSN));
        out.add(finding(page, findText, DOB, EntityType.DATE_OF_BIRTH));
        return out;
    }

    private Finding finding(TextExtractionPort.PageText page, String findText, String value, EntityType kind) {
        int start = findText.indexOf(value);
        int at = page.text().indexOf(value);
        assertTrue(start >= 0 && at >= 0);
        double left = 1, top = 1, right = 0, bottom = 0;
        for (TextExtractionPort.TextSpan s : page.spans()) {
            if (s.endOffset() <= at || s.startOffset() >= at + value.length()) continue;
            left = Math.min(left, s.left());
            top = Math.min(top, s.top());
            right = Math.max(right, s.left() + s.width());
            bottom = Math.max(bottom, s.top() + s.height());
        }
        FindingLocation location = FindingLocation.withBounds(1, start, start + value.length(),
                FindingLocation.BoundingBox.of(Math.max(0, left - 0.004), Math.max(0, top - 0.004),
                        right - left + 0.008, bottom - top + 0.008));
        return Finding.reconstitute(FindingId.generate(), tenantId, document.id(), kind, location,
                new Confidence(0.99), DetectorSource.of("test"), Instant.now(), FindingStatus.CONFIRMED,
                List.of(), Instant.now(), RedactionStyle.REMOVE_FULLY);
    }

    private static byte[] sourcePdf() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(612, 792));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = 700;
                for (String line : List.of("Application for a test borrower", "Borrower SSN: " + SSN,
                        "Date of birth: " + DOB, "Monthly income is reviewed every year")) {
                    cs.beginText();
                    cs.setFont(FONT, 14);
                    cs.newLineAtOffset(72, y);
                    cs.showText(line);
                    cs.endText();
                    y -= 40;
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private RedactDocumentCommand command() {
        return RedactDocumentCommand.of(document.id(), pkg.id(), tenantId, CorrelationId.generate());
    }

    private DocumentPackage processingPackage() {
        DocumentPackage value = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, ActorId.generate(),
                PackageMetadata.empty());
        Document placeholder = Document.create(tenantId, value.id(), FileName.of("a.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("a"), DocumentType.PDF);
        value.addDocument(placeholder);
        value.submit();
        value.startProcessing();
        return value;
    }

    private Document redactingDocument() {
        return Document.reconstitute(DocumentId.generate(), tenantId, pkg.id(), FileName.of("a.pdf"), MimeType.pdf(),
                64, Checksum.sha256("a"), DocumentType.PDF, Instant.now(), DocumentStatus.REDACTING,
                List.of(Page.of(1, 612, 792)), Instant.now());
    }
}
