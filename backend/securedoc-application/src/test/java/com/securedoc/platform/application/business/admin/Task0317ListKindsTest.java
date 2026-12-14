package com.securedoc.platform.application.business.admin;

import com.securedoc.platform.application.casefields.TestCaseFields;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ListKindSettings;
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
import com.securedoc.platform.domain.kinds.KindsList;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0317: a kind that exists as data only in the kinds list is switched by its key, audited, only with the switch on. */
class Task0317ListKindsTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final ActorId ACTOR = ActorId.generate();
    private static final CorrelationId CORRELATION = CorrelationId.generate();

    private final Map<TenantId, Set<String>> stored = new HashMap<>();
    private final List<AuditRecord> audit = new ArrayList<>();
    private final ListKindSettings settings = new ListKindSettings() {
        public Set<String> enabled(TenantId tenantId) {
            return stored.getOrDefault(tenantId, Set.of());
        }

        public void save(TenantId tenantId, Set<String> enabled, Instant at) {
            stored.put(tenantId, Set.copyOf(enabled));
        }
    };

    @Test
    void withTheSwitchOnADataOnlyKindIsSavedByKeyAndAudited() throws Exception {
        BusinessAdminConfigurationService service = service(true);
        assertTrue(service.isListKind("MEDICAL_RECORD_NUMBER"));
        assertFalse(service.isListKind("SSN"), "a catalog kind is saved as before");
        assertFalse(service.isListKind("NO_SUCH_KIND"));

        assertEquals(Set.of("MEDICAL_RECORD_NUMBER"),
                service.updateListKinds(TENANT, ACTOR, CORRELATION, Set.of("MEDICAL_RECORD_NUMBER")));
        assertEquals(Set.of("MEDICAL_RECORD_NUMBER"), service.listKindsOn(TENANT));
        assertEquals(1, audit.size());
        assertEquals(AuditAction.SENSITIVE_DATA_POLICY_CHANGED, audit.get(0).action());
        assertTrue(audit.get(0).detail().contains("listKinds=MEDICAL_RECORD_NUMBER, previous=[listKinds=]"),
                audit.get(0).detail());
        assertTrue(audit.get(0).detail().contains("kindsListVersion=test.1"), audit.get(0).detail());

        service.updateListKinds(TENANT, ACTOR, CORRELATION, Set.of("MEDICAL_RECORD_NUMBER"));
        assertEquals(1, audit.size(), "a save that changes nothing writes no audit record");

        service.updateListKinds(TENANT, ACTOR, CORRELATION, Set.of());
        assertEquals(Set.of(), service.listKindsOn(TENANT));
        assertEquals(2, audit.size());
    }

    @Test
    void withTheSwitchOffADataOnlyKindIsNotLookedForSoItCannotBeTurnedOn() throws Exception {
        BusinessAdminConfigurationService service = service(false);
        assertFalse(service.isListKind("MEDICAL_RECORD_NUMBER"));
        assertThrows(ValidationException.class,
                () -> service.updateListKinds(TENANT, ACTOR, CORRELATION, Set.of("MEDICAL_RECORD_NUMBER")));
        assertEquals(Set.of(), service.updateListKinds(TENANT, ACTOR, CORRELATION, Set.of()));
        assertEquals(Set.of(), service.listKindsOn(TENANT));
        assertTrue(audit.isEmpty());
    }

    @Test
    void aKeyThatIsNoDataOnlyKindIsRefused() throws Exception {
        BusinessAdminConfigurationService service = service(true);
        assertThrows(ValidationException.class,
                () -> service.updateListKinds(TENANT, ACTOR, CORRELATION, Set.of("SSN")));
        assertThrows(ValidationException.class,
                () -> service.updateListKinds(TENANT, ACTOR, CORRELATION, Set.of("NO_SUCH_KIND")));
        assertTrue(stored.isEmpty());
    }

    private BusinessAdminConfigurationService service(boolean switchOn) throws Exception {
        TenantRedactionPolicyRepository policies = new TenantRedactionPolicyRepository() {
            public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenantId) { return Optional.empty(); }
            public void save(TenantRedactionPolicy policy) { }
        };
        TenantLifecyclePolicyRepository lifecycle = new TenantLifecyclePolicyRepository() {
            public Optional<TenantLifecyclePolicy> findByTenantId(TenantId tenantId) { return Optional.empty(); }
            public void save(TenantLifecyclePolicy policy) { }
        };
        ReportingConfigurationRepository reporting = new ReportingConfigurationRepository() {
            private ReportingConfiguration value = ReportingConfiguration.defaults();
            public ReportingConfiguration findByTenantId(TenantId tenantId) { return value; }
            public void save(TenantId tenantId, ReportingConfiguration configuration) { value = configuration; }
        };
        return new BusinessAdminConfigurationService(new TestCaseFields().settings(), policies, lifecycle, reporting,
                new AuditService(audit::add)).withListKinds(settings, switchOn, withMedicalRecordNumber());
    }

    /** The shipped list with a made-up data-only kind added (the plug-in test's kind). */
    static KindsList withMedicalRecordNumber() throws Exception {
        Properties p = new Properties();
        try (var in = KindsList.class.getClassLoader().getResourceAsStream(KindsList.RESOURCE)) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        p.setProperty("list.version", "test.1");
        p.setProperty("kinds.order", p.getProperty("kinds.order") + "|MEDICAL_RECORD_NUMBER");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.name", "Medical record number");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.group", "health");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.detection", "pattern");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.finders", "pattern");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.proof", "label-only");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.shapes", "AA-N{6,8}");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.whose", "person");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.default", "off");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.suggested", "off");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.locked", "false");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.styles", "remove");
        return KindsList.read(p);
    }
}
