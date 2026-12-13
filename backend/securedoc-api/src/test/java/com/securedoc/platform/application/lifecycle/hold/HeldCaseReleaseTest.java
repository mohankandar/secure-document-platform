package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Task 0361: lifting a hold releases, once, every waiting case that no longer needs approval, past any page size. */
class HeldCaseReleaseTest {

    private final PackageRepository packages = mock(PackageRepository.class);
    private final PackageLifecycleService lifecycle = mock(PackageLifecycleService.class);
    private final PackageProcessingDispatcher dispatcher = mock(PackageProcessingDispatcher.class);
    private final HeldCaseRelease release = new HeldCaseRelease(packages, lifecycle, dispatcher,
            new AuditService(r -> { }));

    private static DocumentPackage waiting() {
        TenantId tenant = TenantId.generate();
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(),
                PackageMetadata.empty());
        java.time.Instant now = java.time.Instant.now();
        pkg.addDocument(com.securedoc.platform.domain.document.Document.reconstitute(
                com.securedoc.platform.domain.identity.DocumentId.generate(), tenant, pkg.id(),
                com.securedoc.platform.domain.vo.FileName.of("case.pdf"),
                com.securedoc.platform.domain.vo.MimeType.pdf(), 10,
                com.securedoc.platform.domain.vo.Checksum.sha256("a".repeat(64)),
                com.securedoc.platform.domain.document.DocumentType.PDF, now,
                com.securedoc.platform.domain.document.DocumentStatus.PROCESSED, List.of(), now));
        pkg.submit();
        pkg.startProcessing();
        pkg.holdForFinalApproval();
        return pkg;
    }

    @Test
    void everyWaitingCaseIsReachedAndOnlyThoseNotNeedingApprovalGoOnOnce() {
        List<DocumentPackage> all = new ArrayList<>();
        for (int i = 0; i < HeldCaseRelease.PAGE * 2 + 7; i++) all.add(waiting());
        all.sort(Comparator.comparing(p -> p.id().value()));
        // The keyset walk: in id order after the last one seen, a page at a time; released cases stay in the list
        // here (the walk must not depend on them leaving it).
        when(packages.findByStatusAfter(eq(PackageStatus.PENDING_FINAL_APPROVAL), any(), anyInt())).thenAnswer(i -> {
            PackageId after = i.getArgument(1);
            int limit = i.getArgument(2);
            return all.stream().filter(p -> after == null || p.id().value().compareTo(after.value()) > 0)
                    .limit(limit).toList();
        });
        when(packages.changeStatus(any(), any())).thenReturn(true);
        Set<PackageId> stay = new HashSet<>();
        for (int i = 0; i < all.size(); i += 3) stay.add(all.get(i).id()); // their entity asks for approval
        when(lifecycle.requiresFinalApproval(any(), any())).thenAnswer(i -> stay.contains(i.<PackageId>getArgument(0)));

        release.accept(CorrelationId.generate());

        ArgumentCaptor<TriggerPackageProcessingCommand> sent = ArgumentCaptor.forClass(TriggerPackageProcessingCommand.class);
        verify(dispatcher, atLeastOnce()).dispatch(sent.capture());
        Set<PackageId> released = new HashSet<>();
        sent.getAllValues().forEach(c -> released.add(c.packageId()));
        assertEquals(all.size() - stay.size(), sent.getAllValues().size(), "each released once");
        assertEquals(all.size() - stay.size(), released.size());
        all.forEach(p -> assertEquals(stay.contains(p.id()) ? PackageStatus.PENDING_FINAL_APPROVAL
                : PackageStatus.PROCESSING, p.status()));
    }

    @Test
    void aCaseThatCanNotGoOnStaysAndTheOthersAreReleased() {
        DocumentPackage broken = waiting();
        DocumentPackage fine = waiting();
        when(packages.findByStatusAfter(eq(PackageStatus.PENDING_FINAL_APPROVAL), any(), anyInt()))
                .thenReturn(List.of(broken, fine));
        when(packages.changeStatus(any(), any())).thenReturn(true);
        when(lifecycle.requiresFinalApproval(eq(broken.id()), any())).thenThrow(new IllegalStateException("x"));

        release.accept(CorrelationId.generate());

        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, broken.status());
        assertEquals(PackageStatus.PROCESSING, fine.status());
        verify(dispatcher).dispatch(any());
    }
}
