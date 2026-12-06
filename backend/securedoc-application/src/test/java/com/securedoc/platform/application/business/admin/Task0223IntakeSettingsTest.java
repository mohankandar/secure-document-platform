package com.securedoc.platform.application.business.admin;

import com.securedoc.platform.application.casefields.TestCaseFields;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ReportingConfigurationRepository;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0223 (owner 5 Dec): the Business Admin's "Accept duplicate documents", on by default, saved on its own card. */
class Task0223IntakeSettingsTest {

    private final TenantId tenant = TenantId.generate();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final InMemoryPolicies policies = new InMemoryPolicies();
    private final BusinessAdminConfigurationService service = new BusinessAdminConfigurationService(
            new TestCaseFields().settings(), policies, new NoLifecycle(), new DefaultReporting(),
            new AuditService(audits::add));

    @Test
    void onByDefaultForANewEntityAndForAPolicyFromBefore0223() {
        assertTrue(TenantRedactionPolicy.defaults(tenant).acceptDuplicateDocuments());
        assertTrue(TenantRedactionPolicy.defaultsBeforeCatalog(tenant).acceptDuplicateDocuments());
        assertTrue(service.getConfiguration(tenant).sensitiveDataPolicy().acceptDuplicateDocuments(), "no row: the default");
    }

    @Test
    void switchingItOffIsSavedAndAuditedWithTheValueBefore() {
        saveSensitive(); // a stored policy, like every entity's
        int before = policies.saves;
        service.updateIntakeSettings(tenant, ActorId.generate(), CorrelationId.generate(), false);

        assertFalse(policies.saved.acceptDuplicateDocuments());
        assertEquals(before + 1, policies.saves);
        List<AuditRecord> changed = audits.stream().filter(r -> r.action() == AuditAction.INTAKE_SETTINGS_CHANGED).toList();
        assertEquals(1, changed.size());
        assertEquals("Intake settings changed: acceptDuplicateDocuments=false, previous=[acceptDuplicateDocuments=true]",
                changed.get(0).detail());
    }

    @Test
    void everyOtherPolicyValueStaysAsStored() {
        saveSensitive();
        TenantRedactionPolicy stored = policies.saved;
        service.updateIntakeSettings(tenant, ActorId.generate(), CorrelationId.generate(), false);
        TenantRedactionPolicy after = policies.saved;
        assertEquals(stored.enabledEntityTypes(), after.enabledEntityTypes());
        assertEquals(stored.autoRedactThreshold(), after.autoRedactThreshold());
        assertEquals(stored.reviewMode(), after.reviewMode());
        assertEquals(stored.maskSsnLastFour(), after.maskSsnLastFour());
        assertEquals(stored.searchableRedactedPages(), after.searchableRedactedPages());
        assertEquals(stored.pageBatches(), after.pageBatches());
        assertEquals(stored.packs(), after.packs());
        assertEquals(stored.keepLastFour(), after.keepLastFour());
        assertEquals(stored.vision(), after.vision());
        assertEquals(stored.secondCheck(), after.secondCheck());
        assertEquals(stored.documentContext(), after.documentContext());
        assertEquals(stored.finalCheckReread(), after.finalCheckReread());
    }

    @Test
    void aSaveThatChangesNothingWritesNothing() {
        saveSensitive();
        int before = policies.saves;
        service.updateIntakeSettings(tenant, ActorId.generate(), CorrelationId.generate(), true);
        assertEquals(before, policies.saves);
        assertEquals(0, audits.stream().filter(r -> r.action() == AuditAction.INTAKE_SETTINGS_CHANGED).count());
    }

    @Test
    void theSensitiveDataCardsSaveNeverUndoesIt() {
        saveSensitive();
        service.updateIntakeSettings(tenant, ActorId.generate(), CorrelationId.generate(), false);
        // The Sensitive data card saves with another threshold: the duplicate setting stays off.
        service.updateSensitiveDataPolicy(tenant, ActorId.generate(), CorrelationId.generate(),
                EnumSet.of(EntityType.SSN), 0.85, ReviewMode.UNCERTAIN_ONLY, true);
        assertEquals(0.85, policies.saved.autoRedactThreshold());
        assertFalse(policies.saved.acceptDuplicateDocuments());
    }

    @Test
    void neitherOnNorOffIsRefused() {
        ValidationException refused = assertThrows(ValidationException.class,
                () -> service.updateIntakeSettings(tenant, ActorId.generate(), CorrelationId.generate(), null));
        assertTrue(refused.getMessage().contains("on or off"));
    }

    private void saveSensitive() {
        service.updateSensitiveDataPolicy(tenant, ActorId.generate(), CorrelationId.generate(),
                EnumSet.of(EntityType.SSN), 0.80, ReviewMode.UNCERTAIN_ONLY, true);
    }

    private static final class InMemoryPolicies implements TenantRedactionPolicyRepository {
        private TenantRedactionPolicy saved;
        private int saves;
        public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenantId) { return Optional.ofNullable(saved); }
        public void save(TenantRedactionPolicy policy) { saved = policy; saves++; }
    }

    private static final class NoLifecycle implements TenantLifecyclePolicyRepository {
        public Optional<TenantLifecyclePolicy> findByTenantId(TenantId tenantId) { return Optional.empty(); }
        public void save(TenantLifecyclePolicy policy) { }
    }

    private static final class DefaultReporting implements ReportingConfigurationRepository {
        public ReportingConfiguration findByTenantId(TenantId tenantId) { return ReportingConfiguration.defaults(); }
        public void save(TenantId tenantId, ReportingConfiguration configuration) { }
    }
}
