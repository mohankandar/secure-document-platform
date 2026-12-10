package com.securedoc.platform.application.footprint;

import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldType;
import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.casefields.TestCaseFields;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0311: the recorder names the case by its primary field's keyed fingerprint and writes counts and codes only. */
class CaseFootprintRecorderTest {
    private final TenantId tenant = TenantId.generate();
    private final List<FootprintEvent> written = new ArrayList<>();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC);

    private static FieldSpec.Builder contract() {
        return FieldSpec.builder("contract_number", "Contract Number", FieldType.TEXT).required(true).primary(true)
                .searchable(true).displayOrder(1);
    }

    private DocumentPackage caseOf(BusinessRecordId record) {
        return DocumentPackage.createIntake(tenant, PackageType.API_SUBMISSION, record, null, null, ActorId.generate(),
                PackageMetadata.empty());
    }

    @Test
    void intakeNamesTheCaseByItsKeyAndCountsItsDocuments() {
        TestCaseFields fields = new TestCaseFields();
        fields.add(tenant, contract());
        CaseFieldService service = fields.service();
        BusinessRecordId record = service.resolveOrCreate(tenant, Map.of("contract_number", "C-100")).businessRecordId();
        DocumentPackage pkg = caseOf(record);

        new CaseFootprintRecorder(written::add, service, clock).intake(pkg, 2);

        FootprintEvent e = written.getFirst();
        assertEquals(FootprintEvent.Kind.INTAKE, e.kind());
        assertEquals(pkg.id().value(), e.packageId());
        assertEquals(tenant.value(), e.tenantId());
        assertEquals(clock.instant(), e.occurredAt());
        assertEquals(service.footprintIdentifier(tenant, Map.of("contract_number", "C-100")).orElseThrow().key(),
                e.identifierKey(), "the same key typing the contract number finds");
        assertEquals("C-100", e.identifierShown());
        assertEquals(Map.of("intakeType", "LIVE", "documents", 2), e.about());
    }

    @Test
    void withoutARecordOrAKeyServiceTheRowIsStillWrittenWithoutItsIdentifier() {
        new CaseFootprintRecorder(written::add, new TestCaseFields().service(), clock).intake(caseOf(null), 1);
        TestCaseFields noKeys = new TestCaseFields(false);
        noKeys.add(tenant, contract());
        BusinessRecordId record = noKeys.service().resolveOrCreate(tenant, Map.of("contract_number", "C-1"))
                .businessRecordId();
        new CaseFootprintRecorder(written::add, noKeys.service(), clock).intake(caseOf(record), 1);
        assertEquals(2, written.size());
        written.forEach(e -> {
            assertNull(e.identifierKey());
            assertNull(e.identifierShown());
        });
    }

    @Test
    void aFactNotAllowedForTheKindIsRefusedAndNothingIsWritten() {
        CaseFootprintRecorder recorder = new CaseFootprintRecorder(written::add, null, clock);
        assertThrows(IllegalArgumentException.class, () -> recorder.record(caseOf(null), FootprintEvent.Kind.INTAKE,
                Map.of("borrowerName", "Quill")));
        assertTrue(written.isEmpty());
    }
}
