package com.securedoc.platform.application.intake.batch;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0124, "Link as new version": refused on a closed case or when nothing can be linked; audited with ids only. */
class CaseVersionLinksTest {

    private final TenantId tenant = TenantId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenant, "reviewer", Set.of());
    private final PackageId kase = PackageId.generate();
    private final UUID document = UUID.randomUUID();
    private final UUID follows = UUID.randomUUID();
    private final List<AuditRecord> audit = new ArrayList<>();
    private final List<UUID> asked = new ArrayList<>();

    private CaseVersionLinks links(Optional<CaseBatchStore.Linked> answer) {
        CaseBatchStore store = (CaseBatchStore) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{CaseBatchStore.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("linkAsVersion")) throw new UnsupportedOperationException(method.getName());
                    assertEquals(tenant, args[0], "only this entity's case");
                    asked.add((UUID) args[2]);
                    return answer;
                });
        return new CaseVersionLinks(store, new AuditService(audit::add));
    }

    @Test
    void aPossibleVersionIsLinkedAndAudited() {
        var linked = links(Optional.of(new CaseBatchStore.Linked(document, follows, 2, follows)))
                .link(principal, kase, PackageStatus.PENDING_REVIEW, document, CorrelationId.generate());
        assertEquals(2, linked.version());
        assertEquals(List.of(document), asked);
        assertEquals(AuditAction.DOCUMENT_LINKED_AS_VERSION, audit.getLast().action());
        assertTrue(audit.getLast().toString().contains("version=2"));
    }

    @Test
    void nothingToLinkIsRefusedAndNotAudited() {
        assertThrows(ValidationException.class, () -> links(Optional.empty())
                .link(principal, kase, PackageStatus.COMPLETED, document, CorrelationId.generate()));
        assertTrue(audit.isEmpty());
    }

    @Test
    void aClosedCaseIsRefusedBeforeAnythingIsAsked() {
        for (PackageStatus closed : List.of(PackageStatus.REJECTED, PackageStatus.CANCELLED)) {
            assertThrows(ValidationException.class, () -> links(Optional.of(new CaseBatchStore.Linked(document, follows, 2, follows)))
                    .link(principal, kase, closed, document, CorrelationId.generate()));
        }
        assertTrue(asked.isEmpty());
        assertTrue(audit.isEmpty());
    }
}
