package com.securedoc.platform.application.business.admin;

import com.securedoc.platform.application.casefields.TestCaseFields;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ReportingConfigurationRepository;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The years the records about the work are kept: 1 to 30, 7 until a Business admin sets them, saved on their own card,
 * and never changed by saving the files' keep times.
 */
class RecordRetentionSettingTest {
    private final TenantId tenant = TenantId.generate();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final InMemoryLifecycle lifecycle = new InMemoryLifecycle();
    private final BusinessAdminConfigurationService service = new BusinessAdminConfigurationService(
            new TestCaseFields().settings(), new NoPolicies(), lifecycle, new DefaultReporting(), new AuditService(audits::add));

    @Test
    void anEntityThatNeverSetThemKeepsItsRecordsSevenYears() {
        assertEquals(7, TenantLifecyclePolicy.defaults(tenant).recordRetentionYears());
    }

    @Test
    void oneToThirtyYearsAreAcceptedAndAnythingElseIsRefused() {
        service.updateRecordRetentionYears(tenant, ActorId.generate(), CorrelationId.generate(), 1);
        service.updateRecordRetentionYears(tenant, ActorId.generate(), CorrelationId.generate(), 30);
        assertEquals(30, lifecycle.saved.recordRetentionYears());
        for (int years : new int[]{0, 31, -1}) {
            assertThrows(ValidationException.class,
                    () -> service.updateRecordRetentionYears(tenant, ActorId.generate(), CorrelationId.generate(), years));
        }
        assertEquals(30, lifecycle.saved.recordRetentionYears(), "a refused value changes nothing");
    }

    @Test
    void aChangeIsAuditedWithTheOldAndNewYearsAndTheSameYearsWriteNothing() {
        service.updateRecordRetentionYears(tenant, ActorId.generate(), CorrelationId.generate(), 10);
        service.updateRecordRetentionYears(tenant, ActorId.generate(), CorrelationId.generate(), 10);
        assertEquals(1, lifecycle.saves);
        List<AuditRecord> changed = audits.stream().filter(a -> a.action() == AuditAction.LIFECYCLE_POLICY_CHANGED).toList();
        assertEquals(1, changed.size());
        assertTrue(changed.get(0).detail().contains("recordRetentionYears=10, previous=7"), changed.get(0).detail());
    }

    @Test
    void savingTheFilesKeepTimesLeavesTheYearsAsTheyAre() {
        service.updateRecordRetentionYears(tenant, ActorId.generate(), CorrelationId.generate(), 12);
        service.updateLifecyclePolicy(tenant, ActorId.generate(), CorrelationId.generate(), 48, 12, 168, true);
        assertEquals(12, lifecycle.saved.recordRetentionYears());
        assertEquals(48, lifecycle.saved.originalRetentionHours());
    }

    private static final class InMemoryLifecycle implements TenantLifecyclePolicyRepository {
        private TenantLifecyclePolicy saved;
        private int saves;
        public Optional<TenantLifecyclePolicy> findByTenantId(TenantId tenantId) { return Optional.ofNullable(saved); }
        public void save(TenantLifecyclePolicy policy) { saved = policy; saves++; }
    }

    private static final class NoPolicies implements TenantRedactionPolicyRepository {
        public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenantId) { return Optional.empty(); }
        public void save(TenantRedactionPolicy policy) { }
    }

    private static final class DefaultReporting implements ReportingConfigurationRepository {
        public ReportingConfiguration findByTenantId(TenantId tenantId) { return ReportingConfiguration.defaults(); }
        public void save(TenantId tenantId, ReportingConfiguration configuration) { }
    }
}
