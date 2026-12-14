package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.port.in.GetPackageQuery;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Task 0104: the case's batch history, ids and outcomes only, for whoever may open the case. */
class CaseBatchHistoryControllerTest {

    private final TenantId tenant = TenantId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenant, "reviewer", Set.of());
    private final GetPackageQuery packages = mock(GetPackageQuery.class);
    private final CaseBatchStore store = mock(CaseBatchStore.class);
    private final RequestContextResolver resolver = mock(RequestContextResolver.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final CaseBatchHistoryController controller = new CaseBatchHistoryController(packages, store, resolver);

    @Test
    void eachBatchSaysWhatEveryFileWasAndCountsProcessedAndSkipped() {
        when(resolver.resolvePrincipal(request)).thenReturn(principal);
        PackageId id = PackageId.generate();
        UUID v1 = UUID.randomUUID();
        UUID v2 = UUID.randomUUID();
        when(store.history(tenant, id)).thenReturn(List.of(
                new CaseBatchStore.HistoryBatch(1, "WATCHED_FOLDER", Instant.parse("2026-11-01T10:00:00Z"), "DELIVERED", false,
                        List.of(new CaseBatchStore.HistoryFile("NEW_DOCUMENT", "NONE", v1, 1, null))),
                new CaseBatchStore.HistoryBatch(2, "PUSH_API", Instant.parse("2026-12-01T10:00:00Z"), "RECEIVED", true,
                        List.of(new CaseBatchStore.HistoryFile("SKIPPED_IDENTICAL", "IDENTICAL", v1, null, null),
                                new CaseBatchStore.HistoryFile("NEW_VERSION", "SOURCE_ID", v2, 2, v1)))));

        var body = controller.history(id.value().toString(), request).getBody();

        assertEquals(2, body.size());
        assertEquals(1, body.get(0).processed());
        assertEquals(0, body.get(0).skipped());
        var second = body.get(1);
        assertTrue(second.earlierFilesDeleted(), "the history says the earlier files were deleted");
        assertEquals(1, second.processed());
        assertEquals(1, second.skipped());
        assertEquals(2, second.files().get(1).version());
        assertEquals(v1.toString(), second.files().get(1).replacesDocumentId(), "it follows version 1");
        verify(packages).execute(id, principal);
    }

    @Test
    void aCaseThePersonMayNotOpenGivesNoHistory() {
        when(resolver.resolvePrincipal(request)).thenReturn(principal);
        PackageId id = PackageId.generate();
        when(packages.execute(any(), any())).thenThrow(new NotFoundException("DocumentPackage", id.toString()));

        assertThrows(NotFoundException.class, () -> controller.history(id.value().toString(), request));
        verifyNoInteractions(store);
    }
}
