package com.securedoc.platform.application.technical.service;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ProcessingIncidentRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.processing.ProcessingIncident;
import com.securedoc.platform.domain.processing.ProcessingIncidentEvent;
import com.securedoc.platform.domain.processing.ProcessingStage;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0297 (4): retry every case stopped as too busy since a time: the count first, exactly those, one audit line. */
class ReadingBusyRetryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
    private static final Instant SINCE = Instant.parse("2026-12-09T05:00:00Z");

    private final TenantId tenant = TenantId.generate();
    private final ActorId actor = ActorId.of(UUID.randomUUID());
    private final CorrelationId cid = CorrelationId.generate();
    private final List<ProcessingIncident> stored = new ArrayList<>();
    private final Map<PackageId, PackageStatus> statuses = new HashMap<>();
    private final List<PackageId> retried = new ArrayList<>();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final List<PackageId> refuse = new ArrayList<>();

    private final ProcessingIncidentRepository incidents = new ProcessingIncidentRepository() {
        @Override public void save(ProcessingIncident incident) { stored.add(incident); }
        @Override public Optional<ProcessingIncident> findByIdAndTenantId(UUID id, TenantId t) { return Optional.empty(); }
        @Override public Optional<ProcessingIncident> findLatestByPackageIdAndTenantId(PackageId p, TenantId t) {
            return stored.stream().filter(i -> i.packageId().equals(p) && i.tenantId().equals(t))
                    .reduce((a, b) -> b);
        }
        @Override public List<ProcessingIncident> findRecentByPackageIdAndTenantId(PackageId p, TenantId t, int limit) { return List.of(); }
        @Override public List<ProcessingIncident> findRecentByTenantId(TenantId t, int limit) { return List.of(); }
        @Override public void saveEvent(ProcessingIncidentEvent event) { }
        @Override public List<ProcessingIncidentEvent> findEvents(UUID id, TenantId t, int limit) { return List.of(); }
        @Override public List<ProcessingIncident> findByReasonCodeSince(TenantId t, String reason, Instant since, int limit) {
            return stored.stream().filter(i -> i.tenantId().equals(t) && i.reasonCode().equals(reason)
                    && !i.lastObservedAt().isBefore(since)).limit(limit).toList();
        }
    };

    private final PackageRepository packages = (PackageRepository) Proxy.newProxyInstance(
            PackageRepository.class.getClassLoader(), new Class<?>[] {PackageRepository.class}, (proxy, method, args) -> {
                if (method.getName().equals("findByIdAndTenantId")) {
                    PackageId id = (PackageId) args[0];
                    PackageStatus status = statuses.get(id);
                    return status == null ? Optional.empty() : Optional.of(DocumentPackage.reconstitute(id, (TenantId) args[1],
                            PackageType.FOLDER_INTAKE, BusinessRecordId.generate(), null, null, actor, NOW, status,
                            PackageMetadata.empty(), List.of(), NOW));
                }
                throw new UnsupportedOperationException(method.getName());
            });

    private final ReadingBusyRetryService service = new ReadingBusyRetryService(incidents, packages, command -> {
        if (refuse.contains(command.packageId())) throw new ValidationException("Only a failed package can be retried");
        retried.add(command.packageId());
    }, new AuditService(audits::add), Clock.fixed(NOW, ZoneOffset.UTC));

    private PackageId stopped(String reason, Instant at, PackageStatus status) {
        PackageId id = PackageId.generate();
        statuses.put(id, status);
        incident(id, reason, at);
        return id;
    }

    private void incident(PackageId id, String reason, Instant at) {
        stored.add(ProcessingIncident.open(tenant, id, null, ProcessingStage.OCR, "OCR", "DEPENDENCY", reason, true, 1, cid,
                "A page was not read", Map.of(), Map.of(), at));
    }

    @Test
    void countsOnlyCasesStillStoppedAsTooBusySinceTheTime() {
        PackageId a = stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(60), PackageStatus.FAILED);
        PackageId b = stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(120), PackageStatus.FAILED);
        stopped("READING_SERVICE_BUSY", SINCE.minusSeconds(60), PackageStatus.FAILED);           // before the time
        stopped("READING_SERVICE_UNAVAILABLE", SINCE.plusSeconds(60), PackageStatus.FAILED);     // another reason
        stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(60), PackageStatus.PROCESSING);        // retried already
        PackageId later = stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(60), PackageStatus.FAILED);
        incident(later, "AI_TIMEOUT", SINCE.plusSeconds(300));                                    // stopped since for another reason
        incident(a, "READING_SERVICE_BUSY", SINCE.plusSeconds(400));                              // a second incident, one case

        var preview = service.preview(tenant, SINCE);
        assertEquals(List.of(a, b), preview.cases());
        assertFalse(preview.more());
        assertTrue(retried.isEmpty(), "counting retries nothing");
        assertTrue(audits.isEmpty());
    }

    @Test
    void retriesExactlyTheCountedCasesOnceAndAuditsTheStep() {
        PackageId a = stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(60), PackageStatus.FAILED);
        PackageId b = stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(120), PackageStatus.FAILED);
        refuse.add(b); // someone retried it a moment ago: counted, never stops the rest

        var result = service.retryAll(tenant, actor, SINCE, 2, cid);
        assertEquals(List.of(a), retried);
        assertEquals(1, result.retried());
        assertEquals(1, result.notRetried());
        assertEquals(1, audits.size());
        assertEquals(AuditAction.READING_BUSY_RETRY_REQUESTED, audits.get(0).action());
        assertEquals("lvCode=LV-PRC-012 since=2026-12-09T05:00:00Z cases=2 retried=1 notRetried=1", audits.get(0).detail());
    }

    @Test
    void refusedWhenTheCountChangedSinceThePersonSawIt() {
        stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(60), PackageStatus.FAILED);
        stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(90), PackageStatus.FAILED);
        assertThrows(ValidationException.class, () -> service.retryAll(tenant, actor, SINCE, 1, cid));
        assertTrue(retried.isEmpty());
        assertTrue(audits.isEmpty());
    }

    @Test
    void moreThanTheLimitIsRefusedNeverCutSilently() {
        for (int i = 0; i <= ReadingBusyRetryService.MOST; i++) {
            stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(i), PackageStatus.FAILED);
        }
        assertTrue(service.preview(tenant, SINCE).more());
        assertThrows(ValidationException.class,
                () -> service.retryAll(tenant, actor, SINCE, ReadingBusyRetryService.MOST, cid));
        assertTrue(retried.isEmpty());
    }

    @Test
    void anotherEntitysCasesAndAFutureTimeAreNeverTaken() {
        stopped("READING_SERVICE_BUSY", SINCE.plusSeconds(60), PackageStatus.FAILED);
        assertEquals(0, service.preview(TenantId.generate(), SINCE).count());
        assertThrows(ValidationException.class, () -> service.preview(tenant, NOW.plusSeconds(60)));
        assertThrows(ValidationException.class, () -> service.preview(tenant, null));
    }
}
