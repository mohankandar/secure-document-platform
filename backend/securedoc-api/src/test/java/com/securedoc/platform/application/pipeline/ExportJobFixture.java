package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.export.service.PackageDocumentExportService;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.port.in.ProcessDerivedRoutingUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.CasePrimaryIdentifierLookup;
import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DeliverySubmissionRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.ExportDestinationProbePort;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.routing.service.DerivedDeliveryService;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.delivery.DeliverySubmission;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0027/0028 test set-up: the real export service ({@link PackageDocumentExportService}, which owns the
 * idempotency key and the rebuild) and the real job service, with a fake destination, in-memory queue, destination
 * states and alert, and a hand-moved clock.
 */
final class ExportJobFixture {
    /** The stored redacted copy's bytes, and their real checksum (the rebuild reads the copy back). */
    static final byte[] STORED_COPY = "PDF".getBytes(StandardCharsets.UTF_8);
    static final String STORED_COPY_SHA256 = sha256(STORED_COPY);

    final TenantId tenant = TenantId.generate();
    final TestClock clock = new TestClock();
    final InMemoryDestinationStates states = new InMemoryDestinationStates(clock);
    final InMemoryPipelineJobs jobs = new InMemoryPipelineJobs(clock, states);
    final InMemoryAlerts alerts = new InMemoryAlerts(clock);
    final FakeDestination destination = new FakeDestination();
    /** The health check's answer per destination; the master destination follows {@link FakeDestination#probeAnswers}. */
    final Map<IntegrationConnectionId, Boolean> checks = new ConcurrentHashMap<>();
    final List<IntegrationConnectionId> checked = new ArrayList<>();
    /** The tenant's other export destinations (split destinations), as enabled connections. */
    final List<IntegrationConnection> otherDestinations = new ArrayList<>();

    final Map<PackageId, DocumentPackage> packages = new HashMap<>();
    final Map<PackageId, List<Document>> documents = new HashMap<>();
    final Map<String, Artifact> artifacts = new HashMap<>();
    final Map<PackageId, Integer> nextCycle = new HashMap<>();
    /** Task 0036: the case number (the main ID) per case, as the IT card lists them; a case without one is left out. */
    final Map<PackageId, String> caseNumbers = new HashMap<>();
    final Map<String, DeliverySubmission> submissions = new HashMap<>();

    final AuditService audit = mock(AuditService.class);
    final ProcessingIncidentService incidents = mock(ProcessingIncidentService.class);
    final ProcessDerivedRoutingUseCase routing = mock(ProcessDerivedRoutingUseCase.class);
    final DerivedDeliveryService derived = mock(DerivedDeliveryService.class);
    final PackageLifecycleService lifecycle = mock(PackageLifecycleService.class);
    final PackageRepository packageRepository = mock(PackageRepository.class);
    final IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
    final StoragePort storage = mock(StoragePort.class);

    final ExportJobSettings settings;
    final ExportJobQueue queue;
    final ExportJobService service;
    /** Task 0052: the stores the queue and the service use (in memory unless the test gives real ones). */
    final com.securedoc.platform.application.port.out.PipelineJobRepository jobStore;
    final com.securedoc.platform.application.port.out.ExportDestinationStateRepository stateStore;
    final com.securedoc.platform.application.port.out.ExportReachabilityAlertRepository alertStore;
    final DocumentRepository documentRepository = mock(DocumentRepository.class);
    final PackageDocumentExportService export;
    private final ExportDestinationProbePort probe;

    ExportJobFixture() {
        this(ExportJobSettings.defaults(ExportMode.JOB));
    }

    ExportJobFixture(ExportJobSettings settings) {
        this(settings, null, null, null);
    }

    /** Task 0052: with real stores for the queue, the destination states and the alert. */
    ExportJobFixture(ExportJobSettings settings,
                     com.securedoc.platform.application.port.out.PipelineJobRepository realJobs,
                     com.securedoc.platform.application.port.out.ExportDestinationStateRepository realStates,
                     com.securedoc.platform.application.port.out.ExportReachabilityAlertRepository realAlerts) {
        this.settings = settings;
        jobStore = realJobs == null ? jobs : realJobs;
        stateStore = realStates == null ? states : realStates;
        alertStore = realAlerts == null ? alerts : realAlerts;
        ArtifactRepository artifactRepository = mock(ArtifactRepository.class);
        when(packageRepository.findByIdAndTenantId(any(), any()))
                .thenAnswer(i -> Optional.ofNullable(packages.get(i.<PackageId>getArgument(0))));
        when(documentRepository.findByPackageIdAndTenantId(any(), any()))
                .thenAnswer(i -> documents.getOrDefault(i.<PackageId>getArgument(0), List.of()));
        when(artifactRepository.findByDocumentIdAndTenantId(any(), any()))
                .thenAnswer(i -> List.of(artifacts.get(i.getArgument(0).toString())));
        when(storage.retrieve(any())).thenAnswer(i -> new ByteArrayInputStream(STORED_COPY));
        when(lifecycle.nextExportCycle(any(), any())).thenAnswer(i -> nextCycle.getOrDefault(i.<PackageId>getArgument(0), 1));
        doAnswer(i -> {
            PackageId id = i.getArgument(0);
            nextCycle.put(id, nextCycle.getOrDefault(id, 1) + 1);
            return null;
        }).when(lifecycle).recordSuccessfulExport(any(), any(), anyInt(), anyString(), anyList(), any());
        when(connections.findByTenantIdAndId(any(), any())).thenReturn(Optional.empty());
        when(connections.findByTenantId(any())).thenAnswer(i -> List.copyOf(otherDestinations));

        DeliverySubmissionRepository submissionRepository = new DeliverySubmissionRepository() {
            @Override
            public Optional<DeliverySubmission> findByTenantIdAndPackageIdAndExportCycle(TenantId t, PackageId p, int c) {
                return Optional.ofNullable(submissions.get(p + "#" + c));
            }

            @Override
            public void save(DeliverySubmission submission) {
                submissions.put(submission.packageId() + "#" + submission.exportCycle(), submission);
            }

            @Override
            public void saveAttempt(com.securedoc.platform.domain.delivery.DeliveryAttempt attempt) { }
        };

        export = new PackageDocumentExportService(documentRepository, packageRepository,
                mock(CaseFieldService.class), artifactRepository, storage,
                // The gate asks the same hold the job service asks, as in the app.
                new com.securedoc.platform.application.lifecycle.hold.HeldSendGate((entity, caseId) -> lifecycle.heldByOperations(caseId, entity)).gated(destination),
                submissionRepository,
                lifecycle, audit);
        probe = (tenantId, connectionId) -> {
            synchronized (checked) {
                checked.add(connectionId);
            }
            boolean answers = connectionId.equals(destination.id) ? destination.answersProbe()
                    : checks.getOrDefault(connectionId, true);
            if (!answers) {
                throw new TechnicalDependencyException(TechnicalDependency.DELIVERY, TechnicalFailureCode.DELIVERY_IO,
                        true, "down").withLvCode(LvErrorCode.DLV_001);
            }
        };
        queue = queueFor(settings);
        service = serviceFor(settings);
    }

    /** Another server's queue, or the same server's after a restart with other settings (task 0052). */
    ExportJobQueue queueFor(ExportJobSettings chosen) {
        return new ExportJobQueue(jobStore, destination, audit, chosen, clock);
    }

    ExportJobService serviceFor(ExportJobSettings chosen) {
        return new ExportJobService(jobStore, stateStore, alertStore, export, export, derived, packageRepository, lifecycle,
                new MasterExportCompletion(packageRepository, routing, incidents, audit), incidents, audit, probe,
                connections, queueFor(chosen), chosen, clock,
                (tenantId, ids) -> {
                    Map<PackageId, CasePrimaryIdentifierLookup.CasePrimaryIdentifier> numbers = new HashMap<>();
                    ids.forEach(id -> {
                        String number = caseNumbers.get(id);
                        if (number != null) numbers.put(id, new CasePrimaryIdentifierLookup.CasePrimaryIdentifier(
                                "Case number", number));
                    });
                    return numbers;
                });
    }

    /** A case whose documents are all redacted, still PROCESSING, with its EXPORT job queued. */
    DocumentPackage caseReadyForExport() {
        return caseReadyForExport(1);
    }

    DocumentPackage caseReadyForExport(int documentCount) {
        DocumentPackage pkg = finishedCase(documentCount);
        queue.queueCaseExport(tenant, pkg.id(), 1, CorrelationId.generate());
        return pkg;
    }

    /** A case whose documents are all redacted, still PROCESSING, with no job. */
    DocumentPackage finishedCase() {
        return finishedCase(1);
    }

    DocumentPackage finishedCase(int documentCount) {
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(),
                PackageMetadata.empty());
        Instant now = Instant.now();
        List<Document> made = new ArrayList<>();
        for (int n = 0; n < documentCount; n++) {
            Document document = Document.reconstitute(com.securedoc.platform.domain.identity.DocumentId.generate(), tenant,
                    pkg.id(), FileName.of("case.pdf"), MimeType.pdf(), 10, Checksum.sha256("a".repeat(64)),
                    DocumentType.PDF, now, DocumentStatus.PROCESSED, List.of(), now);
            pkg.addDocument(document);
            Artifact artifact = Artifact.create(tenant, document.id(), ArtifactType.REDACTED, MimeType.pdf(),
                    STORED_COPY.length, Checksum.sha256(STORED_COPY_SHA256));
            artifact.markAvailable(ArtifactStorageReference.local("redacted/" + document.id() + ".pdf"));
            artifacts.put(document.id().toString(), artifact);
            made.add(document);
        }
        pkg.submit();
        pkg.startProcessing();
        packages.put(pkg.id(), pkg);
        documents.put(pkg.id(), List.copyOf(made));
        return pkg;
    }

    /** Another enabled export destination of the tenant (a split destination), with its own health check. */
    IntegrationConnectionId addDestination(boolean answers) {
        IntegrationConnectionId id = IntegrationConnectionId.generate();
        IntegrationConnection c = mock(IntegrationConnection.class);
        when(c.id()).thenReturn(id);
        when(c.enabled()).thenReturn(true);
        when(c.name()).thenReturn("Split destination");
        when(c.purpose()).thenReturn(IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY);
        otherDestinations.add(c);
        checks.put(id, answers);
        return id;
    }

    /** One worker step: claim the next due job and run it. Empty when nothing is due. */
    Optional<PipelineJob> step(String owner) {
        Optional<PipelineJob> claimed = service.claimNext(owner);
        claimed.ifPresent(service::run);
        return claimed;
    }

    /** A worker until nothing is due. */
    int drain() {
        int runs = 0;
        while (step("worker-1").isPresent()) runs++;
        return runs;
    }

    PipelineJob jobOf(DocumentPackage pkg) {
        return jobs.onlyJobOf(pkg.id(), com.securedoc.platform.domain.pipeline.PipelineStage.EXPORT);
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A destination the test switches between answers. It stores each idempotency key once, as a real destination does. */
    static final class FakeDestination implements DeliveryPort {
        final IntegrationConnectionId id = IntegrationConnectionId.generate();
        volatile LvErrorCode failWith;
        /** Task 0030: the destination's own code its refusal carries (null: none). */
        volatile String destinationCode;
        volatile boolean answerAlreadyReceived;
        volatile boolean stopServerOnNextCall;
        volatile boolean probeAnswers = true;
        /** The next calls answer 429, with this Retry-After (null: none). */
        volatile int rateLimitCalls;
        volatile Duration retryAfter;
        final List<String> keys = new ArrayList<>();
        /** The submission reference each call carried: null when the export starts afresh (a rebuild). */
        final List<String> existingReferences = new ArrayList<>();
        final Set<String> stored = new LinkedHashSet<>();
        final List<PackageId> deliveredInOrder = new ArrayList<>();
        /** Task 0052: every call the destination accepted, also a repeated one, and whether an export job made it. */
        final List<String> acceptedCalls = new ArrayList<>();
        final List<Boolean> acceptedFromJob = new ArrayList<>();
        /** Task 0086: a real destination that does the work of the calls this one accepts (null: none). */
        volatile DeliveryPort real;
        /** Task 0052: runs inside a call, before the destination answers. */
        volatile Runnable duringCall = () -> { };

        void up() { failWith = null; probeAnswers = true; }

        void down() { failWith = LvErrorCode.DLV_001; probeAnswers = false; }

        boolean answersProbe() { return probeAnswers; }

        @Override
        public DeliveryDescriptor describe(TenantId tenantId) {
            return new DeliveryDescriptor("document-store", id, 1);
        }

        @Override
        public synchronized BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
            keys.add(batch.sourceSubmissionId());
            existingReferences.add(batch.existingDestinationSubmissionReference());
            duringCall.run();
            BatchDeliveryReference done = real == null ? null : real.deliverBatch(batch);
            if (stopServerOnNextCall) {
                stopServerOnNextCall = false;
                // The request reached the destination, then LexaVault's server stopped before it saved anything.
                if (stored.add(batch.sourceSubmissionId())) deliveredInOrder.add(batch.packageId());
                throw new ServerStopped();
            }
            if (rateLimitCalls > 0) {
                rateLimitCalls--;
                throw failure(LvErrorCode.DLV_002).asRateLimited(retryAfter);
            }
            if (failWith != null) throw failure(failWith).withDestinationCode(destinationCode);
            acceptedCalls.add(batch.sourceSubmissionId());
            acceptedFromJob.add(ExportJobAttempt.running());
            if (stored.add(batch.sourceSubmissionId())) deliveredInOrder.add(batch.packageId());
            if (done != null) return done;
            List<DeliveryReference> refs = batch.items().stream().map(item -> new DeliveryReference(item.documentId(),
                    item.sourceDocumentId(), "document-store", "remote-" + item.sourceDocumentId(), "store://remote")).toList();
            return new BatchDeliveryReference("document-store", "remote-" + batch.sourceSubmissionId(), refs,
                    answerAlreadyReceived);
        }

        static TechnicalDependencyException failure(LvErrorCode code) {
            boolean transientFailure = code == LvErrorCode.DLV_001 || code == LvErrorCode.DLV_002;
            TechnicalFailureCode reason = switch (code) {
                case DLV_003 -> TechnicalFailureCode.DELIVERY_SENSITIVITY_REFUSED;
                case DLV_004, DLV_005, DLV_006 -> TechnicalFailureCode.DELIVERY_DESTINATION_INVALID;
                default -> TechnicalFailureCode.DELIVERY_IO;
            };
            return new TechnicalDependencyException(TechnicalDependency.DELIVERY, reason, transientFailure,
                    "fake destination answer").withLvCode(code);
        }
    }

    /** Stands in for the process dying mid-export: not an Exception, so nothing catches it and nothing is saved. */
    static final class ServerStopped extends Error {
        ServerStopped() { super("server stopped"); }
    }

    static Duration minutes(int m) {
        return Duration.ofMinutes(m);
    }
}
