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
import com.securedoc.platform.application.port.out.TurnedLinesPort;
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
import com.securedoc.platform.infrastructure.redaction.TesseractTurnedLines;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0328 (R1/R3; design chat 10 Dec 09:40): a scanned-style page whose SSN is covered where it stands, with a copy in
 * a note printed up the margin. With the switch the copy is read before the burn, as the final check reads, and
 * covered, and the same final check passes. Without it, the burn now reads its own redacted page and covers the copy it
 * still finds there ({@code StillReadable}); before that, the final check stopped the document (LV-RED-005). Only the
 * same value is covered. The product's own burn, OCR and final check; made-up values.
 */
class Task0328TurnedLineCopiesTest {

    private static final String SSN = "412-55-7531";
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
    private final List<List<PdfRedactionPort.RedactionTarget>> burned = new ArrayList<>();

    private void given(String marginNote) throws Exception {
        byte[] source = sourcePdf(marginNote);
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
        when(findings.findByDocumentIdAndTenantId(document.id(), tenantId)).thenReturn(List.of(coveredSsn(source)));
    }

    @Test
    void switchedOffTheBurnStillCoversTheCopyItReadsAndTheSameFinalCheckPasses() throws Exception {
        // Before the burn looked at its own page (this test then expected the stop), the copy stopped the document.
        given("File copy for buyer " + SSN + " kept with this disclosure");

        assertDoesNotThrow(() -> service().execute(command()));

        assertEquals(1, burned.get(0).size(), "only the upright cover is asked for; the burn adds the copy's");
    }

    @Test
    void switchedOnTheTurnedCopyIsCoveredAndTheSameFinalCheckPasses() throws Exception {
        given("File copy for buyer " + SSN + " kept with this disclosure");

        assertDoesNotThrow(() -> service().withTurnedLines(new TesseractTurnedLines(new TesseractOcrProperties()))
                .execute(command()));

        List<PdfRedactionPort.RedactionTarget> targets = burned.get(0);
        assertEquals(2, targets.size(), "the upright cover and one over the turned copy");
        PdfRedactionPort.RedactionTarget copy = targets.get(1);
        assertTrue(copy.left() < 0.15 && copy.height() > copy.width(), "a tall cover in the left margin");
    }

    @Test
    void anotherValueOnATurnedLineIsNeverCovered() throws Exception {
        given("File copy for buyer 412-55-7532 kept with this disclosure");

        assertDoesNotThrow(() -> service().withTurnedLines(new TesseractTurnedLines(new TesseractOcrProperties()))
                .execute(command()));

        assertEquals(1, burned.get(0).size(), "one digit off: not the covered value, nothing added");
    }

    @Test
    void aReadingThatFailsAddsNothingAndTheBurnStillCoversTheCopy() throws Exception {
        // Before the burn looked at its own page (this test then expected the stop), the copy stopped the document.
        given("File copy for buyer " + SSN + " kept with this disclosure");
        TurnedLinesPort failing = (pdf, pages) -> {
            throw new IllegalStateException("reader down");
        };

        assertDoesNotThrow(() -> service().withTurnedLines(failing).execute(command()));

        assertEquals(1, burned.get(0).size());
    }

    // ------------------------------------------------------------------------------------------------ the stand-ins

    private DocumentRedactionService service() {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenantId, Set.of(EntityType.SSN),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true);
        TenantRedactionPolicyRepository policies = new TenantRedactionPolicyRepository() {
            @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId t) { return Optional.of(policy); }
            @Override public void save(TenantRedactionPolicy p) { }
        };
        PdfRedactionPort engine = new PdfBoxBurnFlatRedactionAdapter(new TesseractOcrAdapter(new TesseractOcrProperties()));
        PdfRedactionPort recording = new PdfRedactionPort() {
            @Override
            public RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets) {
                return redact(originalPdf, targets, RedactionOptions.IMAGE_ONLY);
            }

            @Override
            public RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets, RedactionOptions options) {
                burned.add(List.copyOf(targets));
                return engine.redact(originalPdf, targets, options);
            }
        };
        return new DocumentRedactionService(documents, packages, artifacts, findings, storage, recording,
                new PdfBoxRedactionVerificationAdapter(), checksum, mock(DomainEventPublisher.class),
                new AuditService(a -> { }), policies, new PdfBoxTextExtractionAdapter());
    }

    /** The upright SSN, covered as Find covers it: its offsets in the page text, its box from the page's own spans. */
    private Finding coveredSsn(byte[] source) {
        TextExtractionPort.PageText page = new PdfBoxTextExtractionAdapter()
                .extract(new ByteArrayInputStream(source), "application/pdf").pages().get(0);
        int at = page.text().indexOf("SSN: " + SSN) + "SSN: ".length();
        assertTrue(at >= "SSN: ".length());
        double left = 1, top = 1, right = 0, bottom = 0;
        for (TextExtractionPort.TextSpan s : page.spans()) {
            if (s.endOffset() <= at || s.startOffset() >= at + SSN.length()) continue;
            left = Math.min(left, s.left());
            top = Math.min(top, s.top());
            right = Math.max(right, s.left() + s.width());
            bottom = Math.max(bottom, s.top() + s.height());
        }
        FindingLocation location = FindingLocation.withBounds(1, at, at + SSN.length(),
                FindingLocation.BoundingBox.of(Math.max(0, left - 0.004), Math.max(0, top - 0.004),
                        right - left + 0.008, bottom - top + 0.008));
        return Finding.reconstitute(FindingId.generate(), tenantId, document.id(), EntityType.SSN, location,
                new Confidence(0.99), DetectorSource.of("test"), Instant.now(), FindingStatus.CONFIRMED,
                List.of(), Instant.now(), RedactionStyle.REMOVE_FULLY);
    }

    private static byte[] sourcePdf(String marginNote) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(612, 792));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = 700;
                for (String line : List.of("State disclosure for a test buyer", "Borrower SSN: " + SSN,
                        "The buyer has read this disclosure in full")) {
                    cs.beginText();
                    cs.setFont(FONT, 14);
                    cs.newLineAtOffset(90, y);
                    cs.showText(line);
                    cs.endText();
                    y -= 40;
                }
                cs.beginText();
                cs.setFont(FONT, 12);
                cs.setTextMatrix(Matrix.getRotateInstance(Math.PI / 2, 40, 180));
                cs.showText(marginNote);
                cs.endText();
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
