package com.securedoc.platform.application.business.admin;

import com.securedoc.platform.application.casefields.TestCaseFields;
import com.securedoc.platform.application.compliance.PolicyHistory;
import com.securedoc.platform.application.port.out.ReportingConfigurationRepository;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.ReadingEngine;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0218: the entity's Business Admin "Reading" setting, Standard by default. */
class Task0218ReadingSettingTest {

    private final TenantId tenant = TenantId.generate();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final InMemoryPolicies policies = new InMemoryPolicies();
    private final BusinessAdminConfigurationService service = new BusinessAdminConfigurationService(
            new TestCaseFields().settings(), policies, new NoLifecycle(), new DefaultReporting(), new AuditService(audits::add));
    private final Set<EntityType> types = EnumSet.of(EntityType.SSN);

    @Test
    void standardByDefault_andForAPolicyBuiltTheOldWay() {
        assertEquals(ReadingEngine.STANDARD, TenantRedactionPolicy.defaults(tenant).readingEngine());
        save(null);
        assertEquals(ReadingEngine.STANDARD, policies.saved.readingEngine());
        assertFalse(lastDetail().contains("readingEngine"), "standard is not written: details stay as before");
    }

    @Test
    void pythonIsSavedAndAudited_nullKeepsIt_noChangeWritesNothing_andBackToStandard() {
        save(ReadingEngine.PYTHON);
        assertEquals(ReadingEngine.PYTHON, policies.saved.readingEngine());
        assertTrue(lastDetail().contains("readingEngine=PYTHON, previous=none"), lastDetail());

        // A save that does not send the reading (every older call) keeps it.
        service.updateSensitiveDataPolicy(tenant, ActorId.generate(), CorrelationId.generate(), types, 0.7,
                ReviewMode.UNCERTAIN_ONLY, true);
        assertEquals(ReadingEngine.PYTHON, policies.saved.readingEngine());

        int before = audits.size();
        save(ReadingEngine.PYTHON);
        assertEquals(before, audits.size(), "nothing changed: no audit record");

        save(ReadingEngine.STANDARD);
        assertEquals(ReadingEngine.STANDARD, policies.saved.readingEngine());
        assertTrue(lastDetail().endsWith("readingEngine=PYTHON]"), "the previous policy shows it was Python");
    }

    @Test
    void theComplianceReportNamesTheChange() {
        save(ReadingEngine.PYTHON);
        List<String> lines = PolicyHistory.changeLines(PolicyHistory.parseSensitive(lastDetail()));
        assertTrue(lines.stream().noneMatch(l -> l.startsWith("Reading")), "a first save lists no change: " + lines);
        save(ReadingEngine.STANDARD);
        lines = PolicyHistory.changeLines(PolicyHistory.parseSensitive(lastDetail()));
        assertTrue(lines.contains("Reading: Python → Standard"), lines.toString());
        assertEquals("STANDARD", PolicyHistory.parseSensitive("Sensitive-data policy changed: threshold=0.80, "
                + "reviewMode=UNCERTAIN_ONLY, previous=none").now().reading(), "a record from before 0218");
    }

    @Test
    void onlyTheTwoNamesAreAccepted() {
        assertEquals(ReadingEngine.PYTHON, ReadingEngine.of(" python "));
        assertNull(ReadingEngine.of(null));
        assertThrows(IllegalArgumentException.class, () -> ReadingEngine.of("PADDLE"));
        assertThrows(IllegalArgumentException.class, () -> ReadingEngine.of(""));
    }

    private void save(ReadingEngine reading) {
        service.updateSensitiveDataPolicy(tenant, ActorId.generate(), CorrelationId.generate(), types, 0.7,
                ReviewMode.UNCERTAIN_ONLY, true, true, null, null, null, null, null, null, null, null, null, reading);
    }

    private String lastDetail() {
        return audits.stream().filter(r -> r.action() == AuditAction.SENSITIVE_DATA_POLICY_CHANGED)
                .reduce((a, b) -> b).orElseThrow().detail();
    }

    private static final class InMemoryPolicies implements TenantRedactionPolicyRepository {
        private TenantRedactionPolicy saved;
        public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenantId) { return Optional.ofNullable(saved); }
        public void save(TenantRedactionPolicy policy) { saved = policy; }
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
