package com.securedoc.platform.application.lifecycle.service;

import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.port.out.WorkRecordsPort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Each entity's records about the work are erased after its own years, once a day, and a failing case holds back no other. */
class RecordRetentionServiceTest {
    private static final Instant NOW = Instant.parse("2030-06-01T03:00:00Z");
    private final TenantId sevenYears = TenantId.generate();
    private final TenantId twoYears = TenantId.generate();
    private final Map<TenantId, TenantLifecyclePolicy> policies = new HashMap<>();
    private final Records records = new Records();
    private final Erasure erasure = new Erasure();
    private final RecordRetentionService service = new RecordRetentionService(records, new Policies(), erasure);

    @Test
    void eachEntityIsErasedBeforeItsOwnYearsCasesFirst() {
        policies.put(twoYears, TenantLifecyclePolicy.defaults(twoYears).withRecordRetentionYears(2, NOW));
        PackageId a = PackageId.generate();
        PackageId b = PackageId.generate();
        records.due.put(sevenYears, List.of(a));
        records.due.put(twoYears, List.of(b));
        records.left.put(sevenYears, new WorkRecordsPort.Due(0, 3, 0));
        records.left.put(twoYears, new WorkRecordsPort.Due(0, 0, 0));

        RecordRetentionService.Erased erased = service.run(NOW);

        assertEquals(List.of("case " + a + " before " + cutoff(7), "before " + sevenYears.value() + " " + cutoff(7),
                "case " + b + " before " + cutoff(2)), erasure.asked);
        assertEquals(2, erased.cases());
        assertEquals(1, erased.entities(), "an entity with nothing old left gets no erase entry");
    }

    @Test
    void itRunsAtMostOnceADay() {
        records.left.put(sevenYears, new WorkRecordsPort.Due(0, 1, 0));
        service.run(NOW);
        service.run(NOW.plus(23, ChronoUnit.HOURS));
        assertEquals(1, erasure.asked.size());
        service.run(NOW.plus(24, ChronoUnit.HOURS));
        assertEquals(2, erasure.asked.size());
    }

    @Test
    void aCaseThatFailsIsSkippedAndTheOthersStillGo() {
        PackageId failing = PackageId.generate();
        PackageId next = PackageId.generate();
        records.due.put(sevenYears, List.of(failing, next));
        erasure.failing = failing;
        RecordRetentionService.Erased erased = service.run(NOW);
        assertEquals(1, erased.cases());
        assertEquals("case " + next + " before " + cutoff(7), erasure.asked.get(erasure.asked.size() - 1));
    }

    @Test
    void thePreviewTakesOnlyOneToThirtyYears() {
        records.left.put(sevenYears, new WorkRecordsPort.Due(4, 5, 6));
        assertEquals(new WorkRecordsPort.Due(4, 5, 6), service.due(sevenYears, 30));
        assertThrows(IllegalArgumentException.class, () -> service.due(sevenYears, 0));
        assertThrows(IllegalArgumentException.class, () -> service.due(sevenYears, 31));
    }

    private static Instant cutoff(int years) {
        return NOW.minus(years * 365L, ChronoUnit.DAYS);
    }

    private final class Records implements WorkRecordsPort {
        final Map<TenantId, List<PackageId>> due = new HashMap<>();
        final Map<TenantId, Due> left = new HashMap<>();

        @Override public Instant cutoff(int years) { return RecordRetentionServiceTest.cutoff(years); }
        @Override public List<TenantId> entities() { return List.of(sevenYears, twoYears); }
        @Override public List<PackageId> dueCases(TenantId t, Instant cutoff, int limit) {
            return due.getOrDefault(t, List.of()).stream().limit(limit).toList();
        }
        @Override public Due due(TenantId t, Instant cutoff) { return left.getOrDefault(t, new Due(0, 0, 0)); }
    }

    private final class Policies implements TenantLifecyclePolicyRepository {
        @Override public Optional<TenantLifecyclePolicy> findByTenantId(TenantId t) { return Optional.ofNullable(policies.get(t)); }
        @Override public void save(TenantLifecyclePolicy policy) { }
    }

    private static final class Erasure implements ErasurePort {
        final List<String> asked = new ArrayList<>();
        PackageId failing;

        @Override public void eraseArtifact(Artifact artifact, Reason reason) { }
        @Override public void eraseCaseFiles(TenantId t, PackageId p, Reason reason) { }
        @Override public int eraseUnusedCaseFields(int limit, Reason reason) { return 0; }
        @Override public void eraseCaseRecords(TenantId t, PackageId p, Instant cutoff, Reason reason) {
            if (p.equals(failing)) throw new IllegalStateException("refused");
            asked.add("case " + p + " before " + cutoff);
        }
        @Override public void eraseWorkRecordsBefore(TenantId t, Instant cutoff, Reason reason) {
            asked.add("before " + t.value() + " " + cutoff);
        }
    }
}
