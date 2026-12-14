package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.*;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.vo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Task 0326 (F1): what routing reads its markers on. The original when it is still kept, is a PDF and has the master's
 * pages; the master otherwise, with the reason. Never a failure of routing.
 */
class DerivedRoutingScanSourceTest {
    private final TenantId tenant = TenantId.generate();
    private Document document;
    private ArtifactRepository artifacts;
    private RoutingMarkerDetectionPort detector;
    private DerivedRoutingService routing;
    private final Map<String, Integer> pages = new HashMap<>();
    private Artifact master;

    @BeforeEach
    void setUp() throws Exception {
        document = Document.create(tenant, PackageId.generate(), FileName.of("deed.pdf"), MimeType.pdf(), 10,
                Checksum.sha256("a".repeat(64)), DocumentType.PDF, SensitivityLevel.STANDARD);
        artifacts = mock(ArtifactRepository.class);
        StoragePort storage = mock(StoragePort.class);
        // Each stored file reads back as its own name, so the counts can be told apart.
        when(storage.retrieve(any())).thenAnswer(call -> new ByteArrayInputStream(
                ((ArtifactStorageReference) call.getArgument(0)).key().getBytes(StandardCharsets.UTF_8)));
        detector = mock(RoutingMarkerDetectionPort.class);
        when(detector.pageCount(any())).thenAnswer(call -> {
            String name = new String(((InputStream) call.getArgument(0)).readAllBytes(), StandardCharsets.UTF_8);
            Integer n = pages.get(name);
            if (n == null) throw new IllegalStateException("unreadable");
            return n;
        });
        routing = new DerivedRoutingService(mock(RoutingRuleRepository.class), mock(DerivedDeliveryRepository.class),
                mock(IntegrationConnectionRepository.class), mock(DocumentRepository.class), artifacts, storage, detector,
                mock(DerivedPdfBuilderPort.class), mock(DerivedDeliveryService.class), mock(AuditService.class));
        master = artifact(ArtifactType.REDACTED, "master.pdf", MimeType.pdf(), 3);
    }

    private Artifact artifact(ArtifactType type, String ref, MimeType mime, Integer pageCount) {
        Artifact a = Artifact.create(tenant, document.id(), type, mime, 10, Checksum.sha256("b".repeat(64)));
        a.markAvailable(ArtifactStorageReference.local(ref));
        if (pageCount != null) pages.put(ref, pageCount);
        return a;
    }

    private void kept(Artifact... all) {
        when(artifacts.findByDocumentIdAndTenantId(document.id(), tenant)).thenReturn(List.of(all));
    }

    @Test
    void theOriginalWithTheMastersPagesIsScanned() {
        Artifact original = artifact(ArtifactType.ORIGINAL, "original.pdf", MimeType.pdf(), 3);
        kept(original, master);
        DerivedRoutingService.ScanSource s = routing.scanSource(document, tenant, master);
        assertSame(original, s.artifact());
        assertEquals("ORIGINAL", s.scanned());
        assertNull(s.why());
    }

    @Test
    void withoutTheOriginalTheMasterIsScannedAsBefore() {
        kept(master);
        DerivedRoutingService.ScanSource s = routing.scanSource(document, tenant, master);
        assertSame(master, s.artifact());
        assertEquals("MASTER", s.scanned());
        assertEquals("ORIGINAL_MISSING", s.why());
        verify(detector, never()).pageCount(any());
    }

    @Test
    void aDeletedOriginalIsNotUsed() {
        Artifact original = artifact(ArtifactType.ORIGINAL, "original.pdf", MimeType.pdf(), 3);
        original.delete();
        kept(original, master);
        assertEquals("ORIGINAL_MISSING", routing.scanSource(document, tenant, master).why());
    }

    @Test
    void anOriginalThatIsNotAPdfIsNotScanned() {
        kept(artifact(ArtifactType.ORIGINAL, "original.tif", MimeType.of("image/tiff"), 3), master);
        DerivedRoutingService.ScanSource s = routing.scanSource(document, tenant, master);
        assertSame(master, s.artifact());
        assertEquals("ORIGINAL_NOT_PDF", s.why());
    }

    @Test
    void pagesThatDifferKeepTheMaster() {
        kept(artifact(ArtifactType.ORIGINAL, "original.pdf", MimeType.pdf(), 4), master);
        DerivedRoutingService.ScanSource s = routing.scanSource(document, tenant, master);
        assertSame(master, s.artifact());
        assertEquals("PAGES_DIFFER", s.why());
    }

    @Test
    void pagesThatCannotBeCountedKeepTheMaster() {
        kept(artifact(ArtifactType.ORIGINAL, "original.pdf", MimeType.pdf(), null), master);
        DerivedRoutingService.ScanSource s = routing.scanSource(document, tenant, master);
        assertSame(master, s.artifact());
        assertEquals("PAGES_UNREAD", s.why());
    }

    @Test
    void aDetectorThatCannotCountKeepsTheMaster() {
        RoutingMarkerDetectionPort old = (pdf, rules) -> new RoutingMarkerDetectionResult(Map.of(), Set.of());
        assertThrows(UnsupportedOperationException.class, () -> old.pageCount(InputStream.nullInputStream()));
    }
}
