package com.securedoc.platform.application.casefields.check;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.ReviewPageRenderPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A page of a document that is not in the case is not found (404), whether or not the case's check is waiting for a
 * person: the case's state is only told about its own documents.
 */
class CaseFieldCheckPageAnswersTest {

    private final TenantId tenant = TenantId.of(UUID.randomUUID());
    private final PackageId thisCase = PackageId.of(UUID.randomUUID());
    private final CaseFieldCheckService checks = mock(CaseFieldCheckService.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final CaseFieldCheckPages pages = new CaseFieldCheckPages(checks, documents, mock(ArtifactRepository.class),
            mock(StoragePort.class), mock(ReviewPageRenderPort.class));

    @Test
    void aDocumentOfAnotherCaseIsNotFoundWhileTheCheckIsNotWaiting() {
        Document elsewhere = mock(Document.class);
        when(elsewhere.packageId()).thenReturn(PackageId.of(UUID.randomUUID()));
        when(documents.findByIdAndTenantId(any(), any())).thenReturn(Optional.of(elsewhere));
        when(checks.held(tenant, thisCase)).thenReturn(false);

        assertThrows(NotFoundException.class, () -> pages.page(tenant, thisCase, DocumentId.of(UUID.randomUUID()), 1));
    }

    @Test
    void aDocumentTheEntityDoesNotHaveIsNotFoundWhileTheCheckIsNotWaiting() {
        when(documents.findByIdAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(checks.held(tenant, thisCase)).thenReturn(false);

        assertThrows(NotFoundException.class, () -> pages.page(tenant, thisCase, DocumentId.of(UUID.randomUUID()), 1));
    }

    @Test
    void aDocumentOfTheCaseIsStillRefusedWhileTheCheckIsNotWaiting() {
        Document own = mock(Document.class);
        when(own.packageId()).thenReturn(thisCase);
        when(documents.findByIdAndTenantId(any(), any())).thenReturn(Optional.of(own));
        when(checks.held(tenant, thisCase)).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> pages.page(tenant, thisCase, DocumentId.of(UUID.randomUUID()), 1));
    }
}
