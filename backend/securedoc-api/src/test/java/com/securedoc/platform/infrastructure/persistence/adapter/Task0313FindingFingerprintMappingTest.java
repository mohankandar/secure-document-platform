package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.infrastructure.persistence.entity.FindingEntity;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataFindingRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0313 (a): a finding's value fingerprint is stored with a new finding, read back, and kept by a later decision. */
class Task0313FindingFingerprintMappingTest {

    private final List<FindingEntity> rows = new ArrayList<>();
    private final JpaFindingRepositoryAdapter adapter = new JpaFindingRepositoryAdapter(stored());
    private final TenantId tenant = TenantId.of(UUID.randomUUID());

    @Test
    void theFingerprintIsStoredReadBackAndKeptByTheGatesDecision() {
        Finding hold = finding();
        hold.applyValueFingerprint("B:k1:synthetic");
        adapter.save(hold);
        assertEquals("B:k1:synthetic", rows.get(0).getValueFingerprint());

        Finding read = adapter.findByIdAndTenantId(hold.id(), tenant).orElseThrow();
        assertEquals("B:k1:synthetic", read.valueFingerprint());

        read.dismiss(Finding.SYSTEM, "test");
        assertTrue(adapter.saveDecisionIfPending(read));
        assertEquals(FindingStatus.DISMISSED.name(), rows.get(0).getStatus());
        assertEquals("B:k1:synthetic", rows.get(0).getValueFingerprint());
    }

    @Test
    void aFindingWithoutOneStoresNone() {
        Finding plain = finding();
        plain.applyValueFingerprint("  ");
        adapter.save(plain);
        assertNull(rows.get(0).getValueFingerprint());
        assertNull(adapter.findByIdAndTenantId(plain.id(), tenant).orElseThrow().valueFingerprint());
    }

    private Finding finding() {
        return Finding.create(tenant, DocumentId.of(UUID.randomUUID()), EntityType.SSN, FindingLocation.unlocated(1),
                Confidence.of(0.9), DetectorSource.of("test", "1"));
    }

    private SpringDataFindingRepository stored() {
        return (SpringDataFindingRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SpringDataFindingRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByIdAndTenantId" -> rows.stream().filter(r -> r.getId().equals(args[0])).findFirst();
                    case "save" -> {
                        FindingEntity row = (FindingEntity) args[0];
                        if (!rows.contains(row)) rows.add(row);
                        yield row;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "SpringDataFindingRepositoryStub";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
