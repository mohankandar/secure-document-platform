package com.securedoc.platform.application.intake.watched.trigger;

import com.documentplatform.fields.FieldDefinition;
import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldType;
import com.securedoc.platform.application.casefields.TestCaseFields;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.application.port.out.TriggerMappingRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0293: versions, go back, the audit (no path, no value) and Test (a sensitive value is never returned). */
class TriggerMappingServiceTest {

    private final TenantId tenant = TenantId.generate();
    private final ActorId actor = ActorId.of(UUID.randomUUID());
    private final CorrelationId cid = CorrelationId.generate();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final MemoryMappings store = new MemoryMappings();
    private final TestCaseFields fields = new TestCaseFields();
    /** A reader that answers what the test sets (the real one is tested in infrastructure). */
    private TriggerFileReading answer = new TriggerFileReading(null, null, Map.of(), null, null, null, List.of());
    private final TriggerMappingService service;

    TriggerMappingServiceTest() {
        fields.add(tenant, FieldSpec.builder("contract_number", "Contract Number", FieldType.TEXT).displayOrder(1)
                .required(true).primary(true));
        fields.add(tenant, FieldSpec.builder("member_ssn", "Member SSN", FieldType.TEXT).displayOrder(2).sensitive(true));
        TriggerFileReaderPort reader = (rule, content) -> answer;
        service = new TriggerMappingService(store, reader, t -> fields.service().active(t),
                new AuditService(audits::add), null, "manifest.json");
    }

    private static TriggerFileRule xml(String contractPath) {
        return new TriggerFileRule(Format.XML, "*.xml", Map.of("contract_number", contractPath), null, null, null, null,
                "/P/Handling", Map.of("RUSH", "URGENT"), null, Map.of(), null, null);
    }

    @Test
    void theScreenIsToldWhichFieldsAreRequiredSoItCanWarnAboutMarkerDrops() {
        // Design chat 23:14 (a): a marker drop on an entity with a required or Primary field is refused; the screen warns.
        var listed = service.fields(tenant);
        assertEquals(List.of("contract_number", "member_ssn"), listed.stream().map(TriggerMappingService.MappableField::key).toList());
        assertTrue(listed.get(0).required(), "required and Primary");
        assertFalse(listed.get(1).required(), "neither required nor Primary");
    }

    @Test
    void withNoVersionAFolderReadsTheInstalledFileAsToday() {
        var current = service.current(tenant, "connection:x");
        assertNull(current.version());
        assertEquals(TriggerFileRule.lexaVaultJson("manifest.json"), current.rule());
    }

    @Test
    void everySaveIsANewVersionAndTheAuditNamesNoPath() {
        var first = service.save(tenant, actor, "connection:x", xml("/P/Contract/Number"), cid);
        var second = service.save(tenant, actor, "connection:x", xml("/P/Number"), cid);
        assertEquals(1, first.version());
        assertEquals(2, second.version());
        assertEquals(2, service.current(tenant, "connection:x").version());
        assertEquals(List.of(2, 1), service.versions(tenant, "connection:x").stream().map(StoredTriggerMapping::version).toList());
        assertEquals(AuditAction.WATCHED_FOLDER_TRIGGER_MAPPING_CHANGED, audits.get(1).action());
        assertEquals("version=2 format=XML changed=fields.contract_number", audits.get(1).detail());
        for (AuditRecord audit : audits) assertFalse(audit.detail().contains("/P"), "no path in the audit");
    }

    @Test
    void goingBackAddsAVersionEqualToTheEarlierOne() {
        service.save(tenant, actor, "connection:x", xml("/P/Contract/Number"), cid);
        service.save(tenant, actor, "connection:x", xml("/P/Number"), cid);
        var back = service.restore(tenant, actor, "connection:x", 1, cid);
        assertEquals(3, back.version());
        assertEquals(1, back.restoredFrom());
        assertEquals(xml("/P/Contract/Number"), service.current(tenant, "connection:x").rule());
        assertEquals(3, service.versions(tenant, "connection:x").size(), "nothing is changed or deleted");
        assertTrue(audits.get(2).detail().contains("restoredFrom=1"));
        assertThrows(ValidationException.class, () -> service.restore(tenant, actor, "connection:x", 9, cid));
    }

    @Test
    void aFieldTheEntityDoesNotHaveOrABadRuleIsRefused() {
        TriggerFileRule unknown = new TriggerFileRule(Format.XML, "*.xml", Map.of("branch", "/P/B"), null, null, null,
                null, null, Map.of(), null, Map.of(), null, null);
        var e = assertThrows(ValidationException.class, () -> service.save(tenant, actor, "connection:x", unknown, cid));
        assertTrue(e.getMessage().contains("branch"));
        assertThrows(ValidationException.class,
                () -> service.save(tenant, actor, "connection:x", new TriggerFileRule(Format.XML, "*.pdf",
                        Map.of("contract_number", "/P/N"), null, null, null, null, null, Map.of(), null, Map.of(), null, null), cid));
        assertTrue(store.rows.isEmpty());
        assertTrue(audits.isEmpty());
    }

    @Test
    void aFolderBelongsToOneEntity() {
        service.save(tenant, actor, "connection:x", xml("/P/Contract/Number"), cid);
        assertNull(service.current(TenantId.generate(), "connection:x").version());
    }

    @Test
    void testShowsFoundValuesButNeverASensitiveOne() {
        TriggerFileRule rule = new TriggerFileRule(Format.XML, "*.xml",
                Map.of("contract_number", "/P/N", "member_ssn", "/P/S"), null, null, null, null, "/P/H",
                Map.of(), null, Map.of(), null, null);
        answer = new TriggerFileReading(null, null, Map.of("contract_number", "4471200981", "member_ssn", "123-45-6789"),
                PipelinePriority.URGENT, null, null, List.of());
        var result = service.test(tenant, "connection:x", rule, "<P/>");
        assertNull(result.refusalCode());
        var byKey = new HashMap<String, TriggerMappingService.FieldResult>();
        result.fields().forEach(f -> byKey.put(f.key(), f));
        assertEquals("4471200981", byKey.get("contract_number").value());
        assertTrue(byKey.get("member_ssn").found());
        assertTrue(byKey.get("member_ssn").masked());
        assertNull(byKey.get("member_ssn").value());
        assertEquals("URGENT", result.priority());
        assertTrue(store.rows.isEmpty(), "Test stores nothing");
        assertTrue(audits.isEmpty());
    }

    @Test
    void task0304TestSaysWhetherADropWithTheseNamesWouldBeTakenNowOrWait() {
        TriggerFileRule rule = new TriggerFileRule(Format.XML, "batch.xml", Map.of("contract_number", "/P/N"), null,
                null, null, null, null, Map.of(), null, Map.of(), null, null, null,
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, "*.done", 60));
        answer = new TriggerFileReading(null, null, Map.of("contract_number", "4471200981"), null, null, null, List.of());
        var waits = service.test(tenant, "connection:x", rule, "<P/>".getBytes(), List.of("a.pdf", "batch.xml"));
        assertFalse(waits.drop().takenNow());
        assertEquals("marker", waits.drop().waiting());
        var taken = service.test(tenant, "connection:x", rule, "<P/>".getBytes(),
                List.of("a.pdf", "batch.xml", "batch.xml.done"));
        assertTrue(taken.drop().takenNow());
        assertEquals(60, taken.drop().settleSeconds(), "taken once nothing has changed for the settle time");
        assertNull(service.test(tenant, "connection:x", rule, "<P/>").drop(), "no names sent: no drop answer");
        assertTrue(store.rows.isEmpty(), "Test stores nothing");
        assertTrue(audits.isEmpty());
    }

    @Test
    void task0304TooManyDropNamesOrATooLongNameIsRefused() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i <= TriggerMappingService.MAX_DROP_NAMES; i++) many.add("f" + i + ".pdf");
        assertThrows(ValidationException.class,
                () -> service.test(tenant, "connection:x", xml("/P/N"), new byte[0], many));
        assertThrows(ValidationException.class, () -> service.test(tenant, "connection:x", xml("/P/N"), new byte[0],
                List.of("x".repeat(TriggerMappingService.MAX_DROP_NAME + 1))));
    }

    @Test
    void testGivesARefusalsCode() {
        answer = TriggerFileReading.refused(IntakeRejectionCode.WRONG_ENTITY, "entityCheck");
        var result = service.test(tenant, "connection:x", xml("/P/N"), "<P/>");
        assertEquals("LV-INT-039", result.refusalCode());
        assertEquals("entityCheck", result.refusedAt());
    }

    @Test
    void changedNamesSettingsOnly() {
        TriggerFileRule a = xml("/a");
        TriggerFileRule b = new TriggerFileRule(Format.XML, "*.xml", Map.of("contract_number", "/a"), "/F", null, null,
                null, "/P/Handling", Map.of("RUSH", "LOW"), null, Map.of(), "/E", "NORTH");
        assertEquals(List.of("entityCheck", "files", "priority"), TriggerMappingService.changed(a, b));
        assertEquals(List.of("none"), TriggerMappingService.changed(a, a));
    }

    // ---- task 0304 ----

    @Test
    void testTakesTheSamplesOwnBytes() {
        byte[][] seen = new byte[1][];
        TriggerMappingService bytes = new TriggerMappingService(store, (rule, content) -> {
            seen[0] = content;
            return answer;
        }, t -> fields.service().active(t), new AuditService(audits::add), null, "manifest.json");
        byte[] sample = {'P', 'K', 3, 4, 0, (byte) 0xFF};
        bytes.test(tenant, "connection:x", xml("/P/N"), sample);
        assertArrayEquals(sample, seen[0], "an .xlsx is read as it was sent, never as text");
    }

    @Test
    void discoverHandsTheExampleToTheDiscoveryAndStoresNothing() {
        TriggerFileDiscoveryPort.Discovery found = new TriggerFileDiscoveryPort.Discovery(Format.KEY_VALUE,
                TriggerFileRule.Layout.NONE, 0, List.of(new TriggerFileDiscoveryPort.FoundField("contract", "contract",
                        false, null, "10 digits", null)), null, null);
        TriggerMappingService discovering = new TriggerMappingService(store, (rule, content) -> answer,
                t -> fields.service().active(t), new AuditService(audits::add), null, "manifest.json", example -> found);
        assertSame(found, discovering.discover(tenant, "connection:x", "contract=4471200981".getBytes()));
        assertTrue(store.rows.isEmpty());
        assertTrue(audits.isEmpty(), "like Test: the example is never audited");
        assertThrows(ValidationException.class, () -> discovering.discover(tenant, "connection:x", new byte[0]));
        assertThrows(ValidationException.class, () -> discovering.discover(tenant, "connection:x",
                new byte[TriggerFileReaderPort.MAX_BYTES + 1]));
        assertThrows(ValidationException.class, () -> service.discover(tenant, "connection:x", new byte[] {1}),
                "without a discovery: refused, never guessed");
    }

    @Test
    void changedNamesTheLayoutAndTheReadiness() {
        TriggerFileRule a = new TriggerFileRule(Format.DELIMITED, "*.csv", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null, new TriggerFileRule.Layout(",", true, null, null), null);
        TriggerFileRule b = new TriggerFileRule(Format.DELIMITED, "*.csv", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null, new TriggerFileRule.Layout(";", true, null, null),
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.MANIFEST_AND_MARKER, "*.ok", 0));
        assertEquals(List.of("layout", "readiness"), TriggerMappingService.changed(a, b));
    }

    /** In memory, insert only. */
    private static final class MemoryMappings implements TriggerMappingRepository {
        final Map<String, List<StoredTriggerMapping>> rows = new HashMap<>();
        final Map<String, Integer> active = new HashMap<>();

        private static String key(TenantId t, String f) { return t.value() + "|" + f; }

        @Override public Optional<StoredTriggerMapping> active(TenantId t, String f) {
            Integer v = active.get(key(t, f));
            return v == null ? Optional.empty() : version(t, f, v);
        }
        @Override public List<StoredTriggerMapping> versions(TenantId t, String f) {
            List<StoredTriggerMapping> out = new ArrayList<>(rows.getOrDefault(key(t, f), List.of()));
            out.sort((x, y) -> Integer.compare(y.version(), x.version()));
            return out;
        }
        @Override public Optional<StoredTriggerMapping> version(TenantId t, String f, int v) {
            return rows.getOrDefault(key(t, f), List.of()).stream().filter(s -> s.version() == v).findFirst();
        }
        @Override public StoredTriggerMapping add(TenantId t, String f, TriggerFileRule rule, Integer restoredFrom,
                                                  ActorId by, Instant at) {
            List<StoredTriggerMapping> list = rows.computeIfAbsent(key(t, f), k -> new ArrayList<>());
            StoredTriggerMapping saved = new StoredTriggerMapping(list.size() + 1, rule, restoredFrom, by, at);
            list.add(saved);
            active.put(key(t, f), saved.version());
            return saved;
        }
    }
}
