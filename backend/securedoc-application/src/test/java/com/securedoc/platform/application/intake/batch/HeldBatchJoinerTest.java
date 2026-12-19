package com.securedoc.platform.application.intake.batch;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.intake.command.UploadDocumentResult;
import com.securedoc.platform.application.port.in.SubmitPackageUseCase;
import com.securedoc.platform.application.port.in.UploadDocumentUseCase;
import com.securedoc.platform.application.port.out.*;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.document.*;
import com.securedoc.platform.domain.document.version.DocumentVersionRecognition;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.lifecycle.PackageLifecycle;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0104: an API, polling or scanner intake for a contract with an open case is received into a holding case and
 * joins the contract's case once all its documents have arrived. Synthetic content only.
 */
class HeldBatchJoinerTest {

    private final TenantId tenant = TenantId.generate();
    private final ActorId actor = ActorId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(actor, tenant, "push-client", Set.of());

    @Test
    void allDocumentsArrivedJoinTheContractsCaseAndOnlyTheNewOneIsProcessed() {
        Harness h = new Harness(PackageStatus.COMPLETED, Map.of("first.pdf", "first", "second.pdf", "second"));

        var outcome = h.joiner.complete(principal, h.holding.id(), "PUSH_API", h.sourceIds, CorrelationId.generate());

        assertEquals(HeldBatchJoiner.Outcome.JOINED, outcome);
        assertEquals(List.of("second.pdf"), h.uploaded, "the copy of first.pdf is not stored again");
        assertEquals(PackageStatus.SUBMITTED, h.target.status());
        assertEquals(1, h.dispatched.size());
        assertEquals(h.target.id(), h.dispatched.getFirst());
        assertEquals(PackageStatus.CANCELLED, h.holding.status(), "the holding case is done");
        assertEquals(2, h.erased.size(), "its stored files are erased");
        assertEquals("JOINED", h.done);
        assertTrue(h.sourceIdHashes.contains(CaseBatchService.sha256("DOC-2".getBytes(StandardCharsets.UTF_8))),
                "the source's document id is kept for the next version");
    }

    @Test
    void aHeldFileKeptAsReceivedJoinsTheCaseWithItsUnlockedCopy() throws Exception {
        Harness h = new Harness(PackageStatus.COMPLETED, Map.of("first.pdf", "first", "second.pdf", "second"));
        h.keepAsReceived("second.pdf", "second, locked as sent");

        assertEquals(HeldBatchJoiner.Outcome.JOINED,
                h.joiner.complete(principal, h.holding.id(), "PUSH_API", h.sourceIds, CorrelationId.generate()));

        assertEquals(List.of("second.pdf"), h.uploaded);
        assertEquals("second, locked as sent", h.asReceived.get("second.pdf"), "the file as sent goes with it");
        assertEquals(3, h.erased.size(), "the holding case's stored files are erased, the kept one too");
    }

    @Test
    void aBusyCaseMakesTheHeldDocumentsWaitUntouched() {
        Harness h = new Harness(PackageStatus.IN_REVIEW, Map.of("second.pdf", "second"));

        var outcome = h.joiner.complete(principal, h.holding.id(), "PUSH_API", h.sourceIds, CorrelationId.generate());

        assertEquals(HeldBatchJoiner.Outcome.WAITING, outcome);
        assertEquals(PackageStatus.CREATED, h.holding.status());
        assertTrue(h.erased.isEmpty());
        assertTrue(h.uploaded.isEmpty());
        assertNull(h.done, "still waiting: a later pass joins it");
        assertEquals(PackageStatus.IN_REVIEW, h.target.status());
    }

    @Test
    void heldFilesAllReceivedBeforeAreRefusedAndNothingIsRecordedInTheCase() {
        Harness h = new Harness(PackageStatus.COMPLETED, Map.of("first-again.pdf", "first"));

        var outcome = h.joiner.complete(principal, h.holding.id(), "POLLING", h.sourceIds, CorrelationId.generate());

        assertEquals(HeldBatchJoiner.Outcome.ALL_COPIES, outcome);
        assertEquals(0, h.opened, "no batch");
        assertTrue(h.recorded.isEmpty());
        assertTrue(h.dispatched.isEmpty());
        assertEquals(PackageStatus.CANCELLED, h.holding.status());
        assertEquals(1, h.erased.size());
        assertEquals("ALL_COPIES", h.done);
        assertEquals(PackageStatus.COMPLETED, h.target.status());
    }

    @Test
    void whenTheContractsCaseWasRejectedMeanwhileTheHeldCaseBecomesItsNewCase() {
        Harness h = new Harness(PackageStatus.REJECTED, Map.of("second.pdf", "second"));

        var outcome = h.joiner.complete(principal, h.holding.id(), "PUSH_API", h.sourceIds, CorrelationId.generate());

        assertEquals(HeldBatchJoiner.Outcome.OWN_CASE, outcome, "the intake submits it as an ordinary case");
        assertEquals(PackageStatus.CREATED, h.holding.status());
        assertEquals(1, h.shown, "back on the dashboard");
        assertEquals("OWN_CASE", h.done);
        assertTrue(h.erased.isEmpty());
    }

    @Test
    void aCaseThatIsNotHeldIsLeftToTheIntake() {
        Harness h = new Harness(PackageStatus.COMPLETED, Map.of("second.pdf", "second"));
        h.holdRow = false;

        assertEquals(HeldBatchJoiner.Outcome.NOT_HELD,
                h.joiner.complete(principal, h.holding.id(), "PUSH_API", h.sourceIds, CorrelationId.generate()));
        assertEquals(PackageStatus.CREATED, h.holding.status());
    }

    private final class Harness {
        final DocumentPackage target;
        final DocumentPackage holding;
        final Map<DocumentId, String> sourceIds = new HashMap<>();
        final Map<String, byte[]> stored = new HashMap<>();
        final Map<DocumentId, Artifact> originals = new HashMap<>();
        final Map<DocumentId, Artifact> kept = new HashMap<>();
        final Map<String, DocumentId> byName = new HashMap<>();
        final Map<String, String> asReceived = new HashMap<>();
        final List<String> uploaded = new ArrayList<>();
        final List<PackageId> dispatched = new ArrayList<>();
        final List<Artifact> erased = new ArrayList<>();
        final List<CaseBatchStore.ReceivedFile> recorded = new ArrayList<>();
        final List<String> sourceIdHashes = new ArrayList<>();
        final HeldBatchJoiner joiner;
        boolean holdRow = true;
        String done;
        int opened;
        int shown;

        Harness(PackageStatus targetStatus, Map<String, String> heldFiles) {
            Document first = Document.create(tenant, PackageId.generate(), FileName.of("first.pdf"),
                    MimeType.of("application/pdf"), 5, Checksum.sha256(sha("first")), DocumentType.PDF);
            first.startExtraction();
            first.completeExtraction(List.of(Page.withText(1, 612, 792, "synthetic")));
            first.startRedaction();
            first.completeProcessing();
            target = DocumentPackage.reconstitute(PackageId.generate(), tenant, PackageType.FOLDER_INTAKE,
                    BusinessRecordId.generate(), "fp-1", "folder:drop-1", actor, Instant.now(), targetStatus,
                    PackageMetadata.empty(), new ArrayList<>(List.of(first)), Instant.now());
            holding = DocumentPackage.create(tenant, PackageType.API_SUBMISSION, actor, PackageMetadata.empty());
            int n = 0;
            for (Map.Entry<String, String> file : new TreeMap<>(heldFiles).entrySet()) {
                byte[] bytes = file.getValue().getBytes(StandardCharsets.UTF_8);
                Document d = Document.create(tenant, holding.id(), FileName.of(file.getKey()), MimeType.of("application/pdf"),
                        bytes.length, Checksum.sha256(sha(file.getValue())), DocumentType.PDF);
                holding.addDocument(d);
                byName.put(file.getKey(), d.id());
                String key = "held/" + (++n);
                stored.put(key, bytes);
                originals.put(d.id(), Artifact.reconstitute(ArtifactId.generate(), tenant, d.id(), ArtifactType.ORIGINAL,
                        MimeType.of("application/pdf"), bytes.length, Checksum.sha256(sha(file.getValue())), Instant.now(),
                        ArtifactStatus.AVAILABLE, ArtifactStorageReference.of("local", "test", key), Instant.now()));
                sourceIds.put(d.id(), "DOC-" + n);
            }
            PackageLifecycle life = PackageLifecycle.create(target.id(), tenant);
            life.recordSuccessfulExport(1, Instant.now(), com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy.defaults(tenant));

            PackageRepository packages = new PackageRepository() {
                @Override public void save(DocumentPackage p) { }
                @Override public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId t) {
                    if (id.equals(target.id())) return Optional.of(target);
                    if (id.equals(holding.id())) return Optional.of(holding);
                    return Optional.empty();
                }
                @Override public List<DocumentPackage> findByTenantId(TenantId t, int offset, int limit) { return List.of(); }
                @Override public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId t, String f) { return Optional.empty(); }
                @Override public List<DocumentPackage> findByStatus(PackageStatus s, int limit) { return List.of(); }
            };
            UUID firstId = first.id().value();
            CaseBatchStore store = new CaseBatchStore() {
                @Override public List<DocumentVersionRecognition.Known> knownVersions(TenantId t, PackageId p) {
                    return List.of(new DocumentVersionRecognition.Known(firstId, firstId, 1, sha("first"), 5,
                            CaseBatchService.nameHash("first.pdf"), null, null, null));
                }
                @Override public Optional<PackageId> openCaseFor(TenantId t, UUID r) { return Optional.empty(); }
                @Override public Batch openBatch(TenantId t, PackageId p, String s, Instant at) {
                    opened++;
                    return new Batch(UUID.randomUUID(), 2);
                }
                @Override public Optional<BatchState> latestBatch(TenantId t, PackageId p) { return Optional.empty(); }
                @Override public Set<String> recordedFiles(TenantId t, UUID b) { return Set.of(); }
                @Override public void markNothingNew(TenantId t, UUID b) { }
                @Override public void recordFile(TenantId t, PackageId p, UUID b, ReceivedFile f) { recorded.add(f); }
                @Override public void setVersion(TenantId t, UUID d, UUID b, DocumentVersionRecognition.Result r,
                                                 String pdf, String xmp, String src) { sourceIdHashes.add(src); }
                @Override public Optional<PackageId> heldFor(TenantId t, PackageId h) {
                    return holdRow && h.equals(holding.id()) ? Optional.of(target.id()) : Optional.empty();
                }
                @Override public void holdDone(TenantId t, PackageId h, String outcome) { done = outcome; }
            };
            PackageLifecycleRepository lifecycles = new PackageLifecycleRepository() {
                @Override public Optional<PackageLifecycle> findByPackageIdAndTenantId(PackageId p, TenantId t) {
                    return Optional.of(life);
                }
                @Override public void save(PackageLifecycle l) { }
                @Override public List<PackageLifecycle> findDueRedactedPurge(Instant now, int limit) { return List.of(); }
                @Override public List<PackageLifecycle> findDueFinalPurge(Instant now, int limit) { return List.of(); }
            };
            UploadDocumentUseCase upload = (command, p) -> {
                assertTrue(command.isForNextBatch());
                uploaded.add(command.fileName());
                if (command.asReceived() != null) {
                    try (InputStream in = command.asReceived().openStream()) {
                        asReceived.put(command.fileName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
                Document d = Document.createWithId(command.nextBatchDocumentId(), tenant, target.id(),
                        FileName.of(command.fileName()), MimeType.of("application/pdf"), command.contentLength(),
                        Checksum.sha256(sha(command.fileName())), DocumentType.PDF, command.sensitivityLevel());
                target.addBatchDocument(d);
                return UploadDocumentResult.of(d.id(), ArtifactId.generate(), d.status());
            };
            SubmitPackageUseCase submit = (command, p) -> target.submitNextBatch();
            ArtifactRepository artifacts = new ArtifactRepository() {
                @Override public void save(Artifact artifact) { }
                @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId t) { return Optional.empty(); }
                @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId documentId, TenantId t) {
                    List<Artifact> found = new ArrayList<>();
                    if (originals.containsKey(documentId)) found.add(originals.get(documentId));
                    if (kept.containsKey(documentId)) found.add(kept.get(documentId));
                    return found;
                }
            };
            StoragePort storage = new StoragePort() {
                @Override public ArtifactStorageReference store(TenantId t, String path, InputStream content, long size, String mime) {
                    throw new AssertionError("nothing is stored here");
                }
                @Override public InputStream retrieve(ArtifactStorageReference reference) {
                    return new ByteArrayInputStream(stored.get(reference.key()));
                }
                @Override public void delete(ArtifactStorageReference reference) { }
            };
            ErasurePort erasure = new ErasurePort() {
                @Override public void eraseArtifact(Artifact artifact, Reason reason) { erased.add(artifact); }
                @Override public void eraseUnsavedFile(PackageId p, Artifact artifact, Reason reason) { }
                @Override public void eraseCaseFiles(TenantId t, PackageId p, Reason reason) { }
                @Override public int eraseUnusedCaseFields(int limit, Reason reason) { return 0; }
            };
            PackageDashboardVisibilityPort visibility = new PackageDashboardVisibilityPort() {
                @Override public void hide(PackageId p, TenantId t, ActorId a, Instant at) { }
                @Override public void show(PackageId p, TenantId t) { shown++; }
            };
            CaseBatchIntake batches = new CaseBatchIntake(store, packages, lifecycles, upload, submit,
                    in -> PdfFileIdentityPort.PdfIdentity.NONE, Clock.systemUTC());
            joiner = new HeldBatchJoiner(store, batches, packages, artifacts, storage, erasure, visibility,
                    command -> dispatched.add(command.packageId()));
        }

        /** The held document of this name was a password-protected PDF: the file as sent is stored beside it. */
        void keepAsReceived(String fileName, String content) {
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            String key = "kept/" + fileName;
            stored.put(key, bytes);
            DocumentId id = byName.get(fileName);
            kept.put(id, Artifact.reconstitute(ArtifactId.generate(), tenant, id, ArtifactType.ORIGINAL_AS_RECEIVED,
                    MimeType.of("application/pdf"), bytes.length, Checksum.sha256(sha(content)), Instant.now(),
                    ArtifactStatus.AVAILABLE, ArtifactStorageReference.of("local", "test", key), Instant.now()));
        }
    }

    private static String sha(String content) {
        return CaseBatchService.sha256(content.getBytes(StandardCharsets.UTF_8));
    }
}
