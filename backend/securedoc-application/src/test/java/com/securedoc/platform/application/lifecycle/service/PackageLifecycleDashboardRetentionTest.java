package com.securedoc.platform.application.lifecycle.service;

import com.securedoc.platform.application.lifecycle.command.PurgeDueRetentionCommand;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.lifecycle.PackageExportRecord;
import com.securedoc.platform.domain.lifecycle.PackageLifecycle;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class PackageLifecycleDashboardRetentionTest {

    @Test
    void completedExportStaysOnDashboardUntilConfiguredOriginalRetentionPurgeThenIsHidden() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        CorrelationId correlationId = CorrelationId.generate();

        DocumentPackage pkg = DocumentPackage.create(
                tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(
                tenantId, pkg.id(), FileName.of("retention.pdf"), MimeType.pdf(), 128,
                Checksum.sha256("document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        document.startExtraction();
        document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
        document.startRedaction();
        document.completeProcessing();
        pkg.completeSuccessfully();

        MutablePackageRepository packages = new MutablePackageRepository(pkg);
        MutableDocumentRepository documents = new MutableDocumentRepository(document);
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact original = availableArtifact(tenantId, document.id(), ArtifactType.ORIGINAL, "original.pdf");
        artifacts.values.add(original);
        CapturingStorage storage = new CapturingStorage();
        CapturingVisibility visibility = new CapturingVisibility();
        CapturingAudit audit = new CapturingAudit();
        FixedPolicyRepository policies = new FixedPolicyRepository(tenantId, 48);

        PackageLifecycleService service = new PackageLifecycleService(
                policies, lifecycles, new CapturingExportRepository(), packages, visibility,
                documents, artifacts, new com.securedoc.platform.application.port.out.DirectErasure(artifacts, storage), new AuditService(audit));

        service.recordSuccessfulExport(
                pkg.id(), tenantId, 1, "LOCAL_FOLDER",
                List.of(new PackageExportRecord.ExportedDocument(
                        document.id(), "retention.pdf", 128, Checksum.sha256("exported"), "local/retention.pdf")),
                correlationId);

        PackageLifecycle lifecycle = lifecycles.lifecycle.orElseThrow();
        Instant exportedAt = lifecycle.lastExportedAt().orElseThrow();
        Instant originalDeleteAt = lifecycle.originalDeleteAt().orElseThrow();
        assertEquals(Duration.ofHours(48), Duration.between(exportedAt, originalDeleteAt),
                "dashboard timing must follow the Business Admin original-retention policy, not a hard-coded 24h timer");

        var beforeDue = service.execute(new PurgeDueRetentionCommand(
                exportedAt.plus(Duration.ofHours(24)), 100, actorId, CorrelationId.generate()));

        assertEquals(0, beforeDue.packagesFullyPurged());
        assertTrue(visibility.hidden.isEmpty(), "completed package must remain visible before configured retention expires");
        assertEquals(ArtifactStatus.AVAILABLE, original.status());
        assertTrue(lifecycle.purgedAt().isEmpty());

        var atDue = service.execute(new PurgeDueRetentionCommand(
                originalDeleteAt, 100, actorId, CorrelationId.generate()));

        assertEquals(1, atDue.packagesFullyPurged());
        assertEquals(ArtifactStatus.DELETED, original.status(), "processing artifact should be purged first");
        assertEquals(1, storage.deleted.size());
        assertEquals(1, visibility.hidden.size(), "the same final-retention purge should hide the Dashboard row");
        assertEquals(pkg.id(), visibility.hidden.get(0).packageId());
        assertEquals(tenantId, visibility.hidden.get(0).tenantId());
        assertEquals(originalDeleteAt, visibility.hidden.get(0).hiddenAt());
        assertTrue(lifecycle.purgedAt().isPresent());
        assertSame(pkg, packages.pkg, "durable package metadata must remain; retention only changes visibility/artifacts");
    }

    /**
     * Task 0154 (owner 30 Nov 2026): a rejected, Support-closed or cancelled case deletes each file at its own keep
     * setting, counted from the close (original; redacted copy): 24 h / 5 days, 5 days / 24 h, 7 days / 7 days.
     */
    @Test
    void rejectedSupportClosedAndCancelledCasesDeleteEachFileAtItsOwnKeepSettingAfterTheClose() {
        int[][] settings = {{24, 120}, {120, 24}, {168, 168}};
        for (int[] keep : settings) {
            for (String closedBy : java.util.List.of("REJECTED", "SUPPORT", "CANCELLED")) {
                TenantId tenantId = TenantId.generate();
                ActorId actorId = ActorId.generate();
                DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, actorId,
                        PackageMetadata.empty());
                pkg.addDocument(Document.create(tenantId, pkg.id(), FileName.of("closed.pdf"), MimeType.pdf(), 64,
                        Checksum.sha256("closed-" + closedBy), DocumentType.PDF));
                pkg.submit();
                pkg.startProcessing();
                if ("SUPPORT".equals(closedBy)) pkg.fail();
                if ("CANCELLED".equals(closedBy)) pkg.cancel();
                MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
                PackageLifecycleService service = new PackageLifecycleService(
                        new FixedPolicyRepository(tenantId, keep[0], keep[1]), lifecycles, new CapturingExportRepository(),
                        new MutablePackageRepository(pkg), new CapturingVisibility(), new EmptyDocumentRepository(),
                        new MutableArtifactRepository(), new com.securedoc.platform.application.port.out.DirectErasure(
                                new MutableArtifactRepository(), new CapturingStorage()), new AuditService(new CapturingAudit()));

                Instant before = Instant.now();
                switch (closedBy) {
                    case "REJECTED" -> service.recordRejection(pkg.id(), tenantId, CorrelationId.generate());
                    case "SUPPORT" -> service.scheduleDeletionAfterSupportClosed(pkg.id(), tenantId, actorId,
                            CorrelationId.generate());
                    default -> service.recordCancelled(pkg.id(), tenantId, actorId, CorrelationId.generate());
                }
                Instant after = Instant.now();

                PackageLifecycle lifecycle = lifecycles.lifecycle.orElseThrow();
                String what = closedBy + " " + keep[0] + "h/" + keep[1] + "h";
                assertBetween(before.plus(Duration.ofHours(keep[0])), after.plus(Duration.ofHours(keep[0])),
                        lifecycle.technicalHoldUntil().orElseThrow(), what + ": original");
                assertBetween(before.plus(Duration.ofHours(keep[1])), after.plus(Duration.ofHours(keep[1])),
                        lifecycle.redactedDeleteAt().orElseThrow(), what + ": redacted copy");
                assertTrue(lifecycle.originalDeleteAt().isEmpty(), what + ": not marked as delivered");
            }
        }
    }

    private static void assertBetween(Instant from, Instant to, Instant actual, String what) {
        assertFalse(actual.isBefore(from), what + " not before " + from + ": " + actual);
        assertFalse(actual.isAfter(to), what + " not after " + to + ": " + actual);
    }

    @Test
    void aFailedCaseClosedBySupportIsPurgedAfterTheKeepSettingAndLeavesTheDashboardButKeepsDurablePackage() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(
                tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(
                tenantId, pkg.id(), FileName.of("failed.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("failed-document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        pkg.fail();

        MutablePackageRepository packages = new MutablePackageRepository(pkg);
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        CapturingVisibility visibility = new CapturingVisibility();
        CapturingAudit audit = new CapturingAudit();
        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 24), lifecycles, new CapturingExportRepository(), packages, visibility,
                new EmptyDocumentRepository(), new MutableArtifactRepository(), new com.securedoc.platform.application.port.out.DirectErasure(new MutableArtifactRepository(), new CapturingStorage()), new AuditService(audit));

        CorrelationId correlationId = CorrelationId.generate();
        // Task 0141 (owner Q2): a failed case has no deletion time until Support closes it. Task 0154: then the keep
        // setting for originals (24 h here), counted from the close (it was a fixed 7 days in 0141).
        Instant before = Instant.now();
        service.scheduleDeletionAfterSupportClosed(pkg.id(), tenantId, actorId, correlationId);
        PackageLifecycle lifecycle = lifecycles.lifecycle.orElseThrow();
        Instant holdUntil = lifecycle.technicalHoldUntil().orElseThrow();
        assertFalse(holdUntil.isBefore(before.plus(Duration.ofHours(24))), "24 hours after closing");
        assertTrue(holdUntil.isBefore(Instant.now().plus(Duration.ofHours(24)).plusSeconds(1)), "not later");

        var result = service.execute(new PurgeDueRetentionCommand(
                holdUntil, 100, actorId, CorrelationId.generate()));

        assertEquals(1, result.packagesFullyPurged());
        assertEquals(1, visibility.hidden.size(),
                "expired Technical Attention must leave the operational Dashboard when its processing retention purges");
        assertEquals(pkg.id(), visibility.hidden.get(0).packageId());
        assertTrue(lifecycle.purgedAt().isPresent());
        assertSame(pkg, packages.pkg, "durable failed package history must remain after operational cleanup");
    }

    @Test
    void dashboardVisibilityFailureDoesNotMarkFinalPurgeCompleteAndCanRetry() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(
                tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(
                tenantId, pkg.id(), FileName.of("retry.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("retry-document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        document.startExtraction();
        document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
        document.startRedaction();
        document.completeProcessing();
        pkg.completeSuccessfully();

        MutablePackageRepository packages = new MutablePackageRepository(pkg);
        MutableDocumentRepository documents = new MutableDocumentRepository(document);
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact original = availableArtifact(tenantId, document.id(), ArtifactType.ORIGINAL, "retry-original.pdf");
        artifacts.values.add(original);
        FailingThenVisibility visibility = new FailingThenVisibility();
        CapturingAudit audit = new CapturingAudit();
        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 24), lifecycles, new CapturingExportRepository(), packages, visibility,
                documents, artifacts, new com.securedoc.platform.application.port.out.DirectErasure(artifacts, new CapturingStorage()), new AuditService(audit));

        service.recordSuccessfulExport(
                pkg.id(), tenantId, 1, "LOCAL_FOLDER",
                List.of(new PackageExportRecord.ExportedDocument(
                        document.id(), "retry.pdf", 64, Checksum.sha256("retry-exported"), "local/retry.pdf")),
                CorrelationId.generate());
        PackageLifecycle lifecycle = lifecycles.lifecycle.orElseThrow();
        Instant dueAt = lifecycle.originalDeleteAt().orElseThrow();

        var failedAttempt = service.execute(new PurgeDueRetentionCommand(
                dueAt, 100, actorId, CorrelationId.generate()));

        assertEquals(0, failedAttempt.packagesFullyPurged());
        assertEquals(ArtifactStatus.DELETED, original.status());
        assertTrue(lifecycle.purgedAt().isEmpty(),
                "final lifecycle state must stay retryable when Dashboard visibility persistence fails");

        visibility.fail = false;
        // Task 0137 (X-15): a failing row backs off; it is not tried again before the back-off ends.
        assertEquals(0, service.execute(new PurgeDueRetentionCommand(
                dueAt.plusSeconds(1), 100, actorId, CorrelationId.generate())).packagesFullyPurged());
        assertEquals(1, visibility.attempts, "not tried again while backing off");
        var retry = service.execute(new PurgeDueRetentionCommand(
                dueAt.plus(PackageLifecycleService.FIRST_BACK_OFF), 100, actorId, CorrelationId.generate()));

        assertEquals(1, retry.packagesFullyPurged());
        assertEquals(2, visibility.attempts);
        assertTrue(lifecycle.purgedAt().isPresent());
    }

    @Test
    void alreadyPurgedCompletedExportIsReconciledWithoutRepurgingArtifacts() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(
                tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(
                tenantId, pkg.id(), FileName.of("legacy-purged.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("legacy-purged-document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        document.startExtraction();
        document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
        document.startRedaction();
        document.completeProcessing();
        pkg.completeSuccessfully();

        Instant purgedAt = Instant.parse("2026-09-18T12:00:00Z");
        PackageLifecycle alreadyPurged = PackageLifecycle.reconstitute(
                pkg.id(), tenantId, 1, purgedAt.minus(Duration.ofHours(25)),
                purgedAt.minus(Duration.ofHours(1)), purgedAt.minus(Duration.ofHours(24)),
                null, purgedAt, purgedAt, purgedAt, false, purgedAt);

        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        lifecycles.lifecycle = Optional.of(alreadyPurged);
        lifecycles.includePurgedReconciliationCandidates = true;
        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact legacyArtifact = availableArtifact(
                tenantId, document.id(), ArtifactType.ORIGINAL, "legacy-should-not-be-repurged.pdf");
        artifacts.values.add(legacyArtifact);
        CapturingStorage storage = new CapturingStorage();
        CapturingVisibility visibility = new CapturingVisibility();
        CapturingAudit audit = new CapturingAudit();

        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 24), lifecycles, new CapturingExportRepository(),
                new MutablePackageRepository(pkg), visibility, new MutableDocumentRepository(document),
                artifacts, new com.securedoc.platform.application.port.out.DirectErasure(artifacts, storage), new AuditService(audit));

        var result = service.execute(new PurgeDueRetentionCommand(
                Instant.parse("2026-09-21T12:00:00Z"), 100, actorId, CorrelationId.generate()));

        assertEquals(0, result.packagesFullyPurged(),
                "reconciliation must not pretend to perform the already-completed final purge again");
        assertEquals(ArtifactStatus.AVAILABLE, legacyArtifact.status(),
                "upgrade reconciliation must not re-run artifact deletion");
        assertTrue(storage.deleted.isEmpty(), "upgrade reconciliation must only synchronize Dashboard visibility");
        assertEquals(1, visibility.hidden.size());
        assertEquals(pkg.id(), visibility.hidden.get(0).packageId());
        assertEquals(purgedAt, visibility.hidden.get(0).hiddenAt(),
                "reconciled visibility should retain the authoritative final-purge timestamp");
        assertTrue(audit.records.stream().anyMatch(record ->
                        record.action() == com.securedoc.platform.domain.audit.AuditAction.PACKAGE_HIDDEN_FROM_DASHBOARD),
                "reconciliation should leave an audit trail");
        assertTrue(alreadyPurged.purgedAt().isPresent(), "durable lifecycle history remains intact");
    }

    @Test
    void alreadyPurgedTechnicalAttentionIsReconciledWithoutRepurgingArtifacts() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(
                tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(
                tenantId, pkg.id(), FileName.of("legacy-failed.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("legacy-failed-document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        pkg.fail();

        Instant purgedAt = Instant.parse("2026-09-14T12:00:00Z");
        PackageLifecycle alreadyPurged = PackageLifecycle.reconstitute(
                pkg.id(), tenantId, 0, null, null, null,
                purgedAt.minus(Duration.ofHours(1)), null, purgedAt, purgedAt, false, purgedAt);
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        lifecycles.lifecycle = Optional.of(alreadyPurged);
        lifecycles.includePurgedReconciliationCandidates = true;
        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact legacyArtifact = availableArtifact(
                tenantId, document.id(), ArtifactType.ORIGINAL, "legacy-failed-should-not-be-repurged.pdf");
        artifacts.values.add(legacyArtifact);
        CapturingStorage storage = new CapturingStorage();
        CapturingVisibility visibility = new CapturingVisibility();

        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 24), lifecycles, new CapturingExportRepository(),
                new MutablePackageRepository(pkg), visibility, new MutableDocumentRepository(document),
                artifacts, new com.securedoc.platform.application.port.out.DirectErasure(artifacts, storage), new AuditService(new CapturingAudit()));

        var result = service.execute(new PurgeDueRetentionCommand(
                Instant.parse("2026-09-21T12:00:00Z"), 100, actorId, CorrelationId.generate()));

        assertEquals(0, result.packagesFullyPurged());
        assertEquals(ArtifactStatus.AVAILABLE, legacyArtifact.status(),
                "legacy Technical Attention reconciliation must not repeat physical artifact deletion");
        assertTrue(storage.deleted.isEmpty());
        assertEquals(1, visibility.hidden.size());
        assertEquals(pkg.id(), visibility.hidden.get(0).packageId());
        assertEquals(purgedAt, visibility.hidden.get(0).hiddenAt(),
                "Dashboard visibility should inherit the historical purge timestamp");
        assertTrue(alreadyPurged.purgedAt().isPresent());
    }

    @Test
    void alreadyPurgedDashboardReconciliationFailureRetriesWithoutChangingRetentionHistory() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(
                tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(
                tenantId, pkg.id(), FileName.of("legacy-retry.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("legacy-retry-document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        document.startExtraction();
        document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
        document.startRedaction();
        document.completeProcessing();
        pkg.completeSuccessfully();

        Instant purgedAt = Instant.parse("2026-09-18T12:00:00Z");
        PackageLifecycle alreadyPurged = PackageLifecycle.reconstitute(
                pkg.id(), tenantId, 1, purgedAt.minus(Duration.ofHours(25)),
                purgedAt.minus(Duration.ofHours(1)), purgedAt.minus(Duration.ofHours(24)),
                null, purgedAt, purgedAt, purgedAt, false, purgedAt);
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        lifecycles.lifecycle = Optional.of(alreadyPurged);
        lifecycles.includePurgedReconciliationCandidates = true;
        FailingThenVisibility visibility = new FailingThenVisibility();
        CapturingStorage storage = new CapturingStorage();

        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 24), lifecycles, new CapturingExportRepository(),
                new MutablePackageRepository(pkg), visibility, new MutableDocumentRepository(document),
                new MutableArtifactRepository(), new com.securedoc.platform.application.port.out.DirectErasure(new MutableArtifactRepository(), storage), new AuditService(new CapturingAudit()));

        service.execute(new PurgeDueRetentionCommand(
                Instant.parse("2026-09-21T12:00:00Z"), 100, actorId, CorrelationId.generate()));
        assertEquals(1, visibility.attempts);
        assertEquals(purgedAt, alreadyPurged.purgedAt().orElseThrow(),
                "failed visibility reconciliation must not rewrite completed retention history");
        assertTrue(storage.deleted.isEmpty());

        visibility.fail = false;
        service.execute(new PurgeDueRetentionCommand(
                Instant.parse("2026-09-21T12:15:00Z"), 100, actorId, CorrelationId.generate()));

        assertEquals(2, visibility.attempts,
                "a still-visible previously purged package must be safe to retry on the next maintenance cycle");
        assertEquals(purgedAt, alreadyPurged.purgedAt().orElseThrow());
        assertTrue(storage.deleted.isEmpty());
    }

    /**
     * Task 0017 A5 (0015 answer 1): the final purge deletes the stored extracted text and OCR text together with
     * the original, artifacts and stored files alike, and not before the original is due.
     */
    @Test
    void finalPurgeDeletesExtractedTextAndOcrTextTogetherWithTheOriginal() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(
                tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(
                tenantId, pkg.id(), FileName.of("text-purge.pdf"), MimeType.pdf(), 128,
                Checksum.sha256("text-purge-document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        document.startExtraction();
        document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
        document.startRedaction();
        document.completeProcessing();
        pkg.completeSuccessfully();

        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact original = availableArtifact(tenantId, document.id(), ArtifactType.ORIGINAL, "a5/original.pdf");
        Artifact extracted = availableArtifact(tenantId, document.id(), ArtifactType.EXTRACTED_TEXT, "a5/extracted.txt");
        Artifact ocr = availableArtifact(tenantId, document.id(), ArtifactType.OCR_TEXT, "a5/ocr.txt");
        artifacts.values.addAll(List.of(original, extracted, ocr));
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        CapturingStorage storage = new CapturingStorage();
        CapturingAudit audit = new CapturingAudit();
        var erasure = new com.securedoc.platform.application.port.out.DirectErasure(artifacts, storage);
        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 72), lifecycles, new CapturingExportRepository(),
                new MutablePackageRepository(pkg), new CapturingVisibility(), new MutableDocumentRepository(document),
                artifacts, erasure, new AuditService(audit));

        service.recordSuccessfulExport(pkg.id(), tenantId, 1, "LOCAL_FOLDER",
                List.of(new PackageExportRecord.ExportedDocument(
                        document.id(), "text-purge.pdf", 128, Checksum.sha256("x"), "local/text-purge.pdf")),
                CorrelationId.generate());
        Instant dueAt = lifecycles.lifecycle.orElseThrow().originalDeleteAt().orElseThrow();

        service.execute(new PurgeDueRetentionCommand(dueAt.minusSeconds(1), 100, actorId, CorrelationId.generate()));
        assertEquals(ArtifactStatus.AVAILABLE, original.status());
        assertEquals(ArtifactStatus.AVAILABLE, extracted.status(), "extracted text is kept while the original is");
        assertEquals(ArtifactStatus.AVAILABLE, ocr.status(), "OCR text is kept while the original is");
        assertFalse(storage.deleted.contains(ArtifactStorageReference.local("a5/extracted.txt")));
        assertFalse(storage.deleted.contains(ArtifactStorageReference.local("a5/ocr.txt")));

        // Task 0060: the erase log can't be written: nothing is erased or marked, the failure has its code; done at the next run.
        erasure.refuse = new com.securedoc.platform.application.exception.TechnicalDependencyException(
                com.securedoc.platform.application.exception.TechnicalDependency.ERASE_LOG,
                com.securedoc.platform.application.exception.TechnicalFailureCode.ERASE_LOG_UNAVAILABLE, true, "synthetic");
        assertEquals(0, service.execute(new PurgeDueRetentionCommand(dueAt, 100, actorId, CorrelationId.generate())).packagesFullyPurged());
        assertEquals(ArtifactStatus.AVAILABLE, original.status());
        assertFalse(storage.deleted.contains(ArtifactStorageReference.local("a5/original.pdf")));
        assertTrue(lifecycles.lifecycle.orElseThrow().purgedAt().isEmpty());
        assertTrue(audit.records.stream().anyMatch(r -> r.action() == com.securedoc.platform.domain.audit.AuditAction.PACKAGE_PURGED
                && r.outcome() == com.securedoc.platform.domain.audit.AuditOutcome.FAILURE && r.detail().contains("code=LV-SYS-014")));
        erasure.refuse = null;

        // Task 0137 (X-15): tried again once the failing row's back-off has ended.
        var result = service.execute(new PurgeDueRetentionCommand(dueAt.plus(PackageLifecycleService.FIRST_BACK_OFF), 100,
                actorId, CorrelationId.generate()));

        assertEquals(1, result.packagesFullyPurged());
        assertTrue(erasure.asked.contains("CASE retention-case"), "the whole case as one entry: " + erasure.asked);
        assertEquals(ArtifactStatus.DELETED, original.status());
        assertEquals(ArtifactStatus.DELETED, extracted.status());
        assertEquals(ArtifactStatus.DELETED, ocr.status());
        assertTrue(storage.deleted.containsAll(List.of(
                ArtifactStorageReference.local("a5/original.pdf"),
                ArtifactStorageReference.local("a5/extracted.txt"),
                ArtifactStorageReference.local("a5/ocr.txt"))), "every stored file is deleted: " + storage.deleted);
        assertTrue(audit.records.stream().anyMatch(r -> r.action() == com.securedoc.platform.domain.audit.AuditAction.ORIGINAL_ARTIFACT_PURGED
                && r.outcome() == com.securedoc.platform.domain.audit.AuditOutcome.SUCCESS));
    }

    private static Artifact availableArtifact(TenantId tenantId, DocumentId documentId,
                                              ArtifactType type, String path) {
        Artifact artifact = Artifact.create(tenantId, documentId, type, MimeType.pdf(), 64, Checksum.sha256(path));
        artifact.markAvailable(ArtifactStorageReference.local(path));
        return artifact;
    }

    /**
     * Task 0115 (owner 2026-11-28): a case waiting to deliver after a failure (its export keeps failing) is stopped and its
     * files deleted 7 days after the first failure; before that nothing is deleted, and the case record says why.
     */
    @Test
    void aCaseNotDeliveredIsNeverDeletedAutomaticallyEvenAfterSevenDays() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(tenantId, pkg.id(), FileName.of("waiting.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("waiting-document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        pkg.completeSuccessfully(); // processed; its delivery keeps failing (it waits for IT)

        MutablePackageRepository packages = new MutablePackageRepository(pkg);
        MutableDocumentRepository documents = new MutableDocumentRepository(document);
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact original = availableArtifact(tenantId, document.id(), ArtifactType.ORIGINAL, "waiting-original.pdf");
        artifacts.values.add(original);
        CapturingAudit audit = new CapturingAudit();
        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 24), lifecycles, new CapturingExportRepository(), packages,
                new CapturingVisibility(), documents, artifacts,
                new com.securedoc.platform.application.port.out.DirectErasure(artifacts, new CapturingStorage()),
                new AuditService(audit));
        Instant failedAt = Instant.parse("2026-11-20T08:00:00Z");

        for (int days : new int[] {1, 7, 8, 30, 365}) {
            var sweep = service.execute(new PurgeDueRetentionCommand(failedAt.plus(Duration.ofDays(days)), 100, actorId,
                    CorrelationId.generate()));
            assertEquals(0, sweep.packagesFullyPurged(), "not deleted after " + days + " days");
        }
        assertEquals(PackageStatus.COMPLETED, pkg.status(), "not stopped either");
        assertEquals(ArtifactStatus.AVAILABLE, original.status());
        assertNull(service.execute(pkg.id(), tenantId).filesDeleted());
        assertTrue(audit.records.stream().noneMatch(r -> r.action() == com.securedoc.platform.domain.audit.AuditAction.UNDELIVERED_CASE_STOPPED
                || r.action() == com.securedoc.platform.domain.audit.AuditAction.PACKAGE_PURGED));
    }

    @Test
    void aDeliveredCaseSaysDeliveredFilesDeletedAfterItsKeepPeriod() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document delivered = Document.create(tenantId, pkg.id(), FileName.of("delivered.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("delivered-document"), DocumentType.PDF);
        pkg.addDocument(delivered);
        pkg.submit();
        pkg.startProcessing();
        pkg.completeSuccessfully();
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 168), lifecycles, new CapturingExportRepository(),
                new MutablePackageRepository(pkg), new CapturingVisibility(), new EmptyDocumentRepository(),
                new MutableArtifactRepository(),
                new com.securedoc.platform.application.port.out.DirectErasure(new MutableArtifactRepository(), new CapturingStorage()),
                new AuditService(new CapturingAudit()));
        service.recordSuccessfulExport(pkg.id(), tenantId, 1, "LOCAL_FOLDER",
                List.of(new PackageExportRecord.ExportedDocument(delivered.id(), "delivered.pdf", 64,
                        Checksum.sha256("exported"), "local/delivered.pdf")), CorrelationId.generate());
        Instant deleteAt = lifecycles.lifecycle.orElseThrow().originalDeleteAt().orElseThrow();
        assertEquals(Duration.ofDays(7), Duration.between(lifecycles.lifecycle.orElseThrow().lastExportedAt().orElseThrow(), deleteAt));

        service.execute(new PurgeDueRetentionCommand(deleteAt, 100, actorId, CorrelationId.generate()));
        var summary = service.execute(pkg.id(), tenantId);
        assertEquals("DELIVERED", summary.filesDeleted());
        assertEquals("KEEP_PERIOD_ENDED", summary.filesDeletedReason());
    }

    private static final class FixedPolicyRepository implements TenantLifecyclePolicyRepository {
        private final TenantId tenantId;
        private final int originalRetentionHours;
        private final int redactedCacheHours;

        private FixedPolicyRepository(TenantId tenantId, int originalRetentionHours) {
            this(tenantId, originalRetentionHours, TenantLifecyclePolicy.DEFAULT_REDACTED_CACHE_HOURS);
        }

        private FixedPolicyRepository(TenantId tenantId, int originalRetentionHours, int redactedCacheHours) {
            this.tenantId = tenantId;
            this.originalRetentionHours = originalRetentionHours;
            this.redactedCacheHours = redactedCacheHours;
        }

        @Override
        public Optional<TenantLifecyclePolicy> findByTenantId(TenantId requestedTenantId) {
            return requestedTenantId.equals(tenantId)
                    ? Optional.of(new TenantLifecyclePolicy(
                    tenantId, originalRetentionHours, redactedCacheHours,
                    TenantLifecyclePolicy.DEFAULT_NEVER_EXPORTED_HOLD_HOURS,
                    false, Instant.now()))
                    : Optional.empty();
        }

        @Override public void save(TenantLifecyclePolicy policy) { }
    }

    private static final class MutableLifecycleRepository implements PackageLifecycleRepository {
        private Optional<PackageLifecycle> lifecycle = Optional.empty();
        private boolean includePurgedReconciliationCandidates;

        @Override
        public Optional<PackageLifecycle> findByPackageIdAndTenantId(PackageId packageId, TenantId tenantId) {
            return lifecycle.filter(value -> value.packageId().equals(packageId) && value.tenantId().equals(tenantId));
        }

        @Override public void save(PackageLifecycle value) { lifecycle = Optional.of(value); }

        @Override
        public List<PackageLifecycle> findDueRedactedPurge(Instant now, int limit) {
            return lifecycle.filter(value -> value.isRedactedPurgeDue(now)).map(List::of).orElseGet(List::of);
        }

        @Override
        public List<PackageLifecycle> findDueFinalPurge(Instant now, int limit) {
            return lifecycle.filter(value -> value.isFinalPurgeDue(now)).map(List::of).orElseGet(List::of);
        }

        @Override
        public List<PackageLifecycle> findPurgedPackagesNeedingDashboardHide(int limit) {
            if (!includePurgedReconciliationCandidates) return List.of();
            return lifecycle
                    .filter(value -> value.purgedAt().isPresent())
                    .map(List::of)
                    .orElseGet(List::of);
        }
    }

    private static final class MutablePackageRepository implements PackageRepository {
        private DocumentPackage pkg;
        private MutablePackageRepository(DocumentPackage pkg) { this.pkg = pkg; }
        @Override public void save(DocumentPackage value) { pkg = value; }
        @Override public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId tenantId) {
            return pkg.id().equals(id) && pkg.tenantId().equals(tenantId) ? Optional.of(pkg) : Optional.empty();
        }
        @Override public List<DocumentPackage> findByTenantId(TenantId tenantId, int offset, int limit) { return List.of(pkg); }
        @Override public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId tenantId, String fingerprint) { return Optional.empty(); }
        @Override public List<DocumentPackage> findByStatus(PackageStatus status, int limit) { return pkg.status() == status ? List.of(pkg) : List.of(); }
    }

    private static final class MutableDocumentRepository implements DocumentRepository {
        private Document document;
        private MutableDocumentRepository(Document document) { this.document = document; }
        @Override public void save(Document value) { document = value; }
        @Override public Optional<Document> findByIdAndTenantId(DocumentId id, TenantId tenantId) {
            return document.id().equals(id) && document.tenantId().equals(tenantId) ? Optional.of(document) : Optional.empty();
        }
        @Override public List<Document> findByPackageIdAndTenantId(PackageId packageId, TenantId tenantId) {
            return document.packageId().equals(packageId) && document.tenantId().equals(tenantId) ? List.of(document) : List.of();
        }
    }

    private static final class EmptyDocumentRepository implements DocumentRepository {
        @Override public void save(Document document) { }
        @Override public Optional<Document> findByIdAndTenantId(DocumentId id, TenantId tenantId) { return Optional.empty(); }
        @Override public List<Document> findByPackageIdAndTenantId(PackageId packageId, TenantId tenantId) { return List.of(); }
    }

    private static final class MutableArtifactRepository implements ArtifactRepository {
        private final List<Artifact> values = new ArrayList<>();
        @Override public void save(Artifact artifact) { }
        @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId tenantId) {
            return values.stream().filter(a -> a.id().equals(id) && a.tenantId().equals(tenantId)).findFirst();
        }
        @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) {
            return values.stream().filter(a -> a.documentId().equals(documentId) && a.tenantId().equals(tenantId)).toList();
        }
    }

    private static final class CapturingStorage implements StoragePort {
        private final List<ArtifactStorageReference> deleted = new ArrayList<>();
        @Override public ArtifactStorageReference store(TenantId tenantId, String path, InputStream content, long sizeBytes, String mimeType) {
            return ArtifactStorageReference.local(path);
        }
        @Override public InputStream retrieve(ArtifactStorageReference reference) { return new ByteArrayInputStream(new byte[0]); }
        @Override public void delete(ArtifactStorageReference reference) { deleted.add(reference); }
    }

    private static final class CapturingVisibility implements PackageDashboardVisibilityPort {
        private final List<Hidden> hidden = new ArrayList<>();
        @Override public void hide(PackageId packageId, TenantId tenantId, ActorId actorId, Instant hiddenAt) {
            hidden.add(new Hidden(packageId, tenantId, actorId, hiddenAt));
        }
        private record Hidden(PackageId packageId, TenantId tenantId, ActorId actorId, Instant hiddenAt) { }
    }

    private static final class FailingThenVisibility implements PackageDashboardVisibilityPort {
        private boolean fail = true;
        private int attempts;
        @Override public void hide(PackageId packageId, TenantId tenantId, ActorId actorId, Instant hiddenAt) {
            attempts++;
            if (fail) throw new IllegalStateException("simulated dashboard visibility persistence failure");
        }
    }

    private static final class CapturingExportRepository implements PackageExportRecordRepository {
        private final List<PackageExportRecord> records = new ArrayList<>();
        @Override public void save(PackageExportRecord record) { records.add(record); }
        @Override public List<PackageExportRecord> findByPackageIdAndTenantId(PackageId packageId, TenantId tenantId) {
            return records.stream().filter(record -> record.packageId().equals(packageId) && record.tenantId().equals(tenantId)).toList();
        }
    }

    /**
     * P1-B audit sweep, must 2: the files of a case are erased and its purge saved before the purge is audited. When that
     * audit row then cannot be written (full disk, a broken connection), the trail used to get a PACKAGE_PURGED FAILURE
     * row for a purge that did happen, and the case was counted as not purged. Now the purge stands as done, no failure
     * row claims otherwise, and the missing row is logged (AUDIT_NOT_WRITTEN) for IT.
     */
    @Test
    void aPurgeThatHappenedIsNeverRecordedAsFailedWhenItsAuditCannotBeWritten() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(tenantId, pkg.id(), FileName.of("retention.pdf"), MimeType.pdf(), 128,
                Checksum.sha256("document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        document.startExtraction();
        document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
        document.startRedaction();
        document.completeProcessing();
        pkg.completeSuccessfully();
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact original = availableArtifact(tenantId, document.id(), ArtifactType.ORIGINAL, "original.pdf");
        artifacts.values.add(original);
        CapturingStorage storage = new CapturingStorage();
        AuditThatFailsOn audit = new AuditThatFailsOn(com.securedoc.platform.domain.audit.AuditAction.PACKAGE_PURGED);
        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 48), lifecycles, new CapturingExportRepository(),
                new MutablePackageRepository(pkg), new CapturingVisibility(), new MutableDocumentRepository(document),
                artifacts, new com.securedoc.platform.application.port.out.DirectErasure(artifacts, storage),
                new AuditService(audit));
        service.recordSuccessfulExport(pkg.id(), tenantId, 1, "LOCAL_FOLDER",
                List.of(new PackageExportRecord.ExportedDocument(document.id(), "retention.pdf", 128,
                        Checksum.sha256("exported"), "local/retention.pdf")), CorrelationId.generate());
        PackageLifecycle lifecycle = lifecycles.lifecycle.orElseThrow();

        var result = service.execute(new PurgeDueRetentionCommand(lifecycle.originalDeleteAt().orElseThrow(), 100, actorId,
                CorrelationId.generate()));

        assertEquals(ArtifactStatus.DELETED, original.status(), "the files are gone");
        assertTrue(lifecycle.purgedAt().isPresent(), "and the purge is saved");
        assertEquals(1, result.packagesFullyPurged(), "so the case counts as purged");
        assertTrue(audit.records.stream().noneMatch(r -> r.outcome() == com.securedoc.platform.domain.audit.AuditOutcome.FAILURE),
                "no row says the purge failed");
        assertTrue(audit.records.stream().anyMatch(r -> r.action() == com.securedoc.platform.domain.audit.AuditAction.ORIGINAL_ARTIFACT_PURGED),
                "the rows that could be written are kept");
    }

    /** As above, for the redacted copies' purge (REDACTED_ARTIFACT_PURGED). */
    @Test
    void aRedactedCopyPurgeThatHappenedIsNeverRecordedAsFailedWhenItsAuditCannotBeWritten() {
        TenantId tenantId = TenantId.generate();
        ActorId actorId = ActorId.generate();
        DocumentPackage pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, actorId, PackageMetadata.empty());
        Document document = Document.create(tenantId, pkg.id(), FileName.of("retention.pdf"), MimeType.pdf(), 128,
                Checksum.sha256("document"), DocumentType.PDF);
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        document.startExtraction();
        document.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
        document.startRedaction();
        document.completeProcessing();
        pkg.completeSuccessfully();
        MutableLifecycleRepository lifecycles = new MutableLifecycleRepository();
        MutableArtifactRepository artifacts = new MutableArtifactRepository();
        Artifact redacted = availableArtifact(tenantId, document.id(), ArtifactType.REDACTED, "redacted.pdf");
        artifacts.values.add(redacted);
        AuditThatFailsOn audit = new AuditThatFailsOn(com.securedoc.platform.domain.audit.AuditAction.REDACTED_ARTIFACT_PURGED);
        PackageLifecycleService service = new PackageLifecycleService(
                new FixedPolicyRepository(tenantId, 48), lifecycles, new CapturingExportRepository(),
                new MutablePackageRepository(pkg), new CapturingVisibility(), new MutableDocumentRepository(document),
                artifacts, new com.securedoc.platform.application.port.out.DirectErasure(artifacts, new CapturingStorage()),
                new AuditService(audit));
        service.recordSuccessfulExport(pkg.id(), tenantId, 1, "LOCAL_FOLDER",
                List.of(new PackageExportRecord.ExportedDocument(document.id(), "retention.pdf", 128,
                        Checksum.sha256("exported"), "local/retention.pdf")), CorrelationId.generate());
        PackageLifecycle lifecycle = lifecycles.lifecycle.orElseThrow();

        var result = service.execute(new PurgeDueRetentionCommand(lifecycle.redactedDeleteAt().orElseThrow(), 100,
                actorId, CorrelationId.generate()));

        assertEquals(ArtifactStatus.DELETED, redacted.status());
        assertEquals(1, result.redactedCachesPurged());
        assertTrue(audit.records.stream().noneMatch(r -> r.outcome() == com.securedoc.platform.domain.audit.AuditOutcome.FAILURE),
                "no row says the purge failed");
    }

    /** Keeps every row except a SUCCESS row of the one action, whose write fails as a full disk would. */
    private static final class AuditThatFailsOn implements AuditPort {
        private final com.securedoc.platform.domain.audit.AuditAction failing;
        private final List<AuditRecord> records = new ArrayList<>();
        AuditThatFailsOn(com.securedoc.platform.domain.audit.AuditAction failing) { this.failing = failing; }
        @Override public void record(AuditRecord auditRecord) {
            if (auditRecord.action() == failing && auditRecord.outcome() == com.securedoc.platform.domain.audit.AuditOutcome.SUCCESS) {
                throw new IllegalStateException("could not write the audit row");
            }
            records.add(auditRecord);
        }
    }

    private static final class CapturingAudit implements AuditPort {
        private final List<AuditRecord> records = new ArrayList<>();
        @Override public void record(AuditRecord auditRecord) { records.add(auditRecord); }
    }
}
