package com.securedoc.platform.infrastructure.routing;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOptions;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.routing.service.DerivedDeliveryService;
import com.securedoc.platform.application.routing.service.DerivedRoutingService;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.domain.routing.*;
import com.securedoc.platform.domain.vo.*;
import com.securedoc.platform.infrastructure.redaction.PdfBoxBurnFlatRedactionAdapter;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Task 0326 (F1): a routing barcode on a page that also has a redaction. The redaction turns the page into a 150 dpi
 * picture, and the barcode's thin bars no longer read on the master. Routing reads the markers on the original (as
 * sent) and builds the split from the redacted master only. Synthetic values only; the page is built as in the owner
 * test set of 9 Dec (Code 128 in the top-right region, an SSN in the body).
 */
class Task0326RouteFromOriginalTest {
    private static final String CODE = "ROUTE-WEST-07";
    private static final String SSN = "845-31-2097";
    /** The SSN line, as shares of the page from its top left. */
    private static final RedactionTarget SSN_BOX = RedactionTarget.of(1, 70 / 612d, (792 - 612) / 792d, 230 / 612d, 20 / 792d);

    private final OcrPort noOcr = input -> {
        throw new AssertionError("A barcode rule reads no text");
    };
    private final PdfRoutingMarkerDetectionAdapter detector = new PdfRoutingMarkerDetectionAdapter(noOcr);
    private final TenantId tenant = TenantId.generate();

    @Test
    void theBarcodeReadsOnTheOriginalAndTheSplitIsBuiltFromTheRedactedMaster() throws Exception {
        byte[] original = originalPage();
        byte[] master = redacted(original);
        IntegrationConnection west = IntegrationConnection.create(tenant, "Barcode west", null,
                IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
                IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                "https://example.test/west", null, null, 3, 0, 24, 10, 10_000_000L, 100,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
        RoutingRule rule = RoutingRule.create(tenant, "West route", RoutingMarkerType.BARCODE, CODE,
                RoutingScanRegion.TOP_RIGHT, west.id(), true, Instant.now());

        // The defect as B found it: the master page no longer gives the barcode; the original does.
        assertEquals(List.of(1), detector.detect(new ByteArrayInputStream(original), List.of(rule)).pagesByRule().get(rule.id()));
        assertNull(detector.detect(new ByteArrayInputStream(master), List.of(rule)).pagesByRule().get(rule.id()),
                "the 150 dpi master is not read (F1)");

        // Routing with both kept: the original is scanned, the split is the master's page.
        DocumentPackage pkg = DocumentPackage.createIntake(tenant, PackageType.FOLDER_INTAKE, null, null, null,
                ActorId.generate(), PackageMetadata.empty(), SensitivityLevel.STANDARD);
        Document document = Document.create(tenant, pkg.id(), FileName.of("TS-425566-closing-statement.pdf"), MimeType.pdf(),
                original.length, Checksum.sha256("a".repeat(64)), DocumentType.PDF, SensitivityLevel.STANDARD);
        Map<String, byte[]> stored = new HashMap<>();
        Artifact originalArtifact = artifact(document, ArtifactType.ORIGINAL, "original.pdf", original, stored);
        Artifact masterArtifact = artifact(document, ArtifactType.REDACTED, "master.pdf", master, stored);

        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findByPackageIdAndTenantId(pkg.id(), tenant)).thenReturn(List.of(document));
        ArtifactRepository artifacts = mock(ArtifactRepository.class);
        when(artifacts.findByDocumentIdAndTenantId(document.id(), tenant)).thenReturn(List.of(originalArtifact, masterArtifact));
        StoragePort storage = mock(StoragePort.class);
        when(storage.retrieve(any())).thenAnswer(call ->
                new ByteArrayInputStream(stored.get(((ArtifactStorageReference) call.getArgument(0)).key())));
        List<byte[]> splits = new ArrayList<>();
        when(storage.storeForProcessingCycle(any(), any(), anyInt(), anyString(), any(), anyLong(), anyString())).thenAnswer(call -> {
            splits.add(((InputStream) call.getArgument(4)).readAllBytes());
            return ArtifactStorageReference.local("derived/split.pdf");
        });
        RoutingRuleRepository rules = mock(RoutingRuleRepository.class);
        when(rules.findEnabledByTenantId(tenant)).thenReturn(List.of(rule));
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        when(connections.findByTenantIdAndId(tenant, west.id())).thenReturn(Optional.of(west));
        DerivedDeliveryRepository deliveries = mock(DerivedDeliveryRepository.class);

        new DerivedRoutingService(rules, deliveries, connections, documents, artifacts, storage, detector,
                new PdfBoxDerivedPdfBuilderAdapter(), mock(DerivedDeliveryService.class), mock(AuditService.class))
                .processPackage(pkg.id(), tenant, 1, CorrelationId.generate());

        assertEquals(1, splits.size(), "one split for the West rule");
        try (PDDocument split = Loader.loadPDF(splits.get(0)); PDDocument m = Loader.loadPDF(master)) {
            assertEquals(1, split.getNumberOfPages());
            assertFalse(new PDFTextStripper().getText(split).contains(SSN), "never the original's text");
            BufferedImage fromSplit = new PDFRenderer(split).renderImageWithDPI(0, 72);
            BufferedImage fromMaster = new PDFRenderer(m).renderImageWithDPI(0, 72);
            for (int y = 0; y < fromMaster.getHeight(); y++)
                for (int x = 0; x < fromMaster.getWidth(); x++)
                    assertEquals(fromMaster.getRGB(x, y), fromSplit.getRGB(x, y), "the split is the master's page at " + x + "," + y);
        }
    }

    /**
     * With -Drouting.proof.file=<a sent PDF> and -Drouting.proof.code=<its barcode>: the file's page 1 with any
     * redaction on it (so it becomes the 150 dpi picture) and as sent. Prints what each gives; holds that the original
     * is read. Used once for the owner's 9 Dec test-2 file; the file is not in the repository.
     */
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "routing.proof.file", matches = ".+")
    void proofOnASentFile() throws Exception {
        byte[] original = java.nio.file.Files.readAllBytes(java.nio.file.Path.of(System.getProperty("routing.proof.file")));
        RoutingRule rule = RoutingRule.create(tenant, "Proof", RoutingMarkerType.BARCODE, System.getProperty("routing.proof.code"),
                RoutingScanRegion.TOP_RIGHT, IntegrationConnectionId.generate(), true, Instant.now());
        var output = new PdfBoxBurnFlatRedactionAdapter().redact(new ByteArrayInputStream(original),
                List.of(RedactionTarget.of(1, 0.1, 0.5, 0.1, 0.02)), RedactionOptions.IMAGE_ONLY);
        byte[] master;
        try (var content = output.redactedPdfContent(); InputStream in = content.openStream()) {
            master = in.readAllBytes();
        }
        var onMaster = detector.detect(new ByteArrayInputStream(master), List.of(rule)).pagesByRule().get(rule.id());
        var onOriginal = detector.detect(new ByteArrayInputStream(original), List.of(rule)).pagesByRule().get(rule.id());
        System.out.println("ROUTING_PROOF master=" + onMaster + " original=" + onOriginal);
        assertEquals(List.of(1), onOriginal);
    }

    @Test
    void pagesAreCounted() throws Exception {
        assertEquals(1, detector.pageCount(new ByteArrayInputStream(originalPage())));
    }

    private Artifact artifact(Document document, ArtifactType type, String ref, byte[] bytes, Map<String, byte[]> stored) {
        Artifact a = Artifact.create(tenant, document.id(), type, MimeType.pdf(), bytes.length, Checksum.sha256("b".repeat(64)));
        a.markAvailable(ArtifactStorageReference.local(ref));
        stored.put(ArtifactStorageReference.local(ref).key(), bytes);
        return a;
    }

    private static byte[] redacted(byte[] original) throws IOException {
        var output = new PdfBoxBurnFlatRedactionAdapter().redact(new ByteArrayInputStream(original), List.of(SSN_BOX),
                RedactionOptions.IMAGE_ONLY);
        try (var content = output.redactedPdfContent(); InputStream in = content.openStream()) {
            return in.readAllBytes();
        }
    }

    /** As the 9 Dec generator drew it: Code 128 at 190 x 44 points in the top right; the SSN in the body. */
    @SuppressWarnings("deprecation")
    private static byte[] originalPage() throws Exception {
        BitMatrix m = new Code128Writer().encode(CODE, BarcodeFormat.CODE_128, 520, 120);
        BufferedImage bar = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < m.getHeight(); y++)
            for (int x = 0; x < m.getWidth(); x++) bar.setRGB(x, y, m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(LosslessFactory.createFromImage(doc, bar), 612 - 36 - 190, 792 - 36 - 50, 190, 44);
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(72, 600);
                cs.showText("Owner SSN: " + SSN);
                cs.newLineAtOffset(0, -40);
                cs.showText("Closing Statement, contract number TS-425566");
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
